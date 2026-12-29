package com.de5des.justmanga

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.ReactContext
import com.facebook.react.uimanager.UIManagerHelper
import com.facebook.react.uimanager.events.Event
import java.util.concurrent.Executors

class MangaReaderView(context: Context) : FrameLayout(context) {
  private val mainHandler = Handler(Looper.getMainLooper())
  private val openExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "JustManga-Open")
  }

  private var chapterPath: String = ""
  private var readingMode: String = "webtoon"
  private var initialPage: Int = 0
  private var lastJumpNonce: Int = 0
  private var hasNextChapter: Boolean = false
  private var nextChapterTitle: String = ""
  private var hasPrevChapter: Boolean = false
  private var lastBoundaryEmitMs: Long = 0L

  // Boundary overscroll tracking for paged RTL/LTR seamless next/prev chapter switch
  private var pagedDownX: Float = 0f
  private var pagedDownY: Float = 0f
  private var pagedDownPage: Int = -1
  private var pagedMultiTouch: Boolean = false

  @Volatile
  private var source: MangaPageSource? = null
  private var currentPage: Int = 0
  private var lastReportedPage: Int = -1
  private var openGeneration: Int = 0

  private var webtoonList: RecyclerView? = null
  private var pagedView: ViewPager2? = null

  // Webtoon container-level zoom (double-tap & pinch)
  private var webtoonScale = 1f
  private var webtoonTx = 0f
  private var webtoonTy = 0f
  private var webtoonLastX = 0f
  private var webtoonLastY = 0f
  private var webtoonZoomAnim: ValueAnimator? = null

  private val webtoonScaleDetector = ScaleGestureDetector(
    context,
    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScale(detector: ScaleGestureDetector): Boolean {
        webtoonZoomAnim?.cancel()
        val next = (webtoonScale * detector.scaleFactor).coerceIn(1f, 3.0f)
        applyWebtoonZoom(next, detector.focusX, detector.focusY)
        return true
      }
    }
  )

  private val webtoonGestureDetector = GestureDetector(
    context,
    object : GestureDetector.SimpleOnGestureListener() {
      override fun onDoubleTap(e: MotionEvent): Boolean {
        if (webtoonScale > 1.2f) {
          animateWebtoonZoom(1f, 0f)
        } else {
          val targetScale = 2.15f
          val cx = width * 0.5f
          val maxX = width * (targetScale - 1f) * 0.5f
          val targetTx = (-(e.x - cx) * (targetScale - 1f)).coerceIn(-maxX, maxX)
          animateWebtoonZoom(targetScale, targetTx)
        }
        return true
      }

      override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        dispatchCenterTap()
        return true
      }
    }
  )

  init {
    setBackgroundColor(Color.BLACK)
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    MangaReaderKeyBus.attach(this)
  }

  override fun onDetachedFromWindow() {
    MangaReaderKeyBus.detach(this)
    super.onDetachedFromWindow()
  }

  override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
    if (readingMode == "webtoon" && webtoonList != null) {
      webtoonScaleDetector.onTouchEvent(ev)
      webtoonGestureDetector.onTouchEvent(ev)
      if (webtoonScale > 1.02f && !webtoonScaleDetector.isInProgress) {
        when (ev.actionMasked) {
          MotionEvent.ACTION_DOWN -> {
            webtoonLastX = ev.x
            webtoonLastY = ev.y
          }
          MotionEvent.ACTION_MOVE -> {
            if (ev.pointerCount == 1) {
              val dx = ev.x - webtoonLastX
              webtoonLastX = ev.x
              webtoonLastY = ev.y
              val maxX = width * (webtoonScale - 1f) * 0.5f
              webtoonTx = (webtoonTx + dx).coerceIn(-maxX, maxX)
              webtoonList?.translationX = webtoonTx
            }
          }
        }
      }
    } else if (pagedView != null) {
      when (ev.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          pagedDownX = ev.x
          pagedDownY = ev.y
          pagedDownPage = currentPage
          pagedMultiTouch = false
        }
        MotionEvent.ACTION_POINTER_DOWN -> {
          pagedMultiTouch = true
        }
        MotionEvent.ACTION_UP -> {
          val src = source
          if (!pagedMultiTouch && src != null && src.pageCount > 0 && currentPage == pagedDownPage && !isCurrentPagedViewZoomed()) {
            val dx = ev.x - pagedDownX
            val dy = ev.y - pagedDownY
            val threshold = (width * 0.17f).coerceAtLeast(120f)
            if (kotlin.math.abs(dx) >= threshold && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.35f) {
              val wantsNext = if (readingMode == "rtl") dx > 0f else dx < 0f
              if (wantsNext && currentPage >= src.pageCount - 1) {
                emitBoundaryStep(+1)
              } else if (!wantsNext && currentPage <= 0) {
                emitBoundaryStep(-1)
              }
            }
          }
        }
      }
    }
    return super.dispatchTouchEvent(ev)
  }

  private fun isCurrentPagedViewZoomed(): Boolean {
    val pager = pagedView ?: return false
    val rv = pager.getChildAt(0) as? RecyclerView ?: return false
    val holder = rv.findViewHolderForAdapterPosition(pager.currentItem) as? PagedHolder
    return holder?.pageView?.isZoomed() == true
  }

  private fun applyWebtoonZoom(nextScale: Float, focusX: Float, focusY: Float) {
    val list = webtoonList ?: return
    val delta = nextScale / webtoonScale
    webtoonScale = nextScale
    if (webtoonScale <= 1.02f) {
      resetWebtoonZoom()
      return
    }
    val cx = width * 0.5f
    webtoonTx = (webtoonTx - (focusX - cx) * (delta - 1f))
      .coerceIn(-width * (webtoonScale - 1f) * 0.5f, width * (webtoonScale - 1f) * 0.5f)
    list.scaleX = webtoonScale
    list.scaleY = webtoonScale
    list.translationX = webtoonTx
    webtoonTy = 0f
  }

  private fun animateWebtoonZoom(targetScale: Float, targetTx: Float) {
    val list = webtoonList ?: return
    webtoonZoomAnim?.cancel()
    val startScale = webtoonScale
    val startTx = webtoonTx
    webtoonZoomAnim = ValueAnimator.ofFloat(0f, 1f).apply {
      duration = 200L
      interpolator = DecelerateInterpolator(2.2f)
      addUpdateListener { anim ->
        val t = anim.animatedValue as Float
        webtoonScale = startScale + (targetScale - startScale) * t
        webtoonTx = startTx + (targetTx - startTx) * t
        list.scaleX = webtoonScale
        list.scaleY = webtoonScale
        list.translationX = webtoonTx
      }
      start()
    }
  }

  private fun resetWebtoonZoom() {
    webtoonZoomAnim?.cancel()
    webtoonScale = 1f
    webtoonTx = 0f
    webtoonTy = 0f
    webtoonList?.apply {
      scaleX = 1f
      scaleY = 1f
      translationX = 0f
      translationY = 0f
    }
  }

  private var pendingChapterPath: String? = null
  private var pendingReadingMode: String? = null
  private var pendingInitialPage: Int? = null
  private var pendingJumpPage: Int? = null
  private var pendingJumpNonce: Int = 0
  private var pendingHasNext: Boolean? = null
  private var pendingNextTitle: String? = null
  private var pendingHasPrev: Boolean? = null

  fun queueChapterPath(path: String) {
    pendingChapterPath = path
  }

  fun queueReadingMode(mode: String) {
    pendingReadingMode = mode
  }

  fun queueInitialPage(page: Int) {
    pendingInitialPage = page.coerceAtLeast(0)
  }

  fun queueJumpRequest(page: Int, nonce: Int) {
    if (nonce > 0 && nonce != lastJumpNonce) {
      pendingJumpPage = page
      pendingJumpNonce = nonce
    }
  }

  fun queueHasNextChapter(v: Boolean) {
    pendingHasNext = v
  }

  fun queueNextChapterTitle(t: String) {
    pendingNextTitle = t
  }

  fun queueHasPrevChapter(v: Boolean) {
    pendingHasPrev = v
  }

  fun commitProps() {
    var footerChanged = false
    pendingHasNext?.let {
      if (it != hasNextChapter) footerChanged = true
      hasNextChapter = it
      pendingHasNext = null
    }
    pendingNextTitle?.let {
      if (it != nextChapterTitle) footerChanged = true
      nextChapterTitle = it
      pendingNextTitle = null
    }
    pendingHasPrev?.let {
      hasPrevChapter = it
      pendingHasPrev = null
    }
    pendingInitialPage?.let {
      initialPage = it
      pendingInitialPage = null
    }

    val nextMode = pendingReadingMode
    pendingReadingMode = null
    val normalizedMode = when (nextMode) {
      "rtl", "ltr", "webtoon" -> nextMode
      null -> readingMode
      else -> "webtoon"
    }
    val modeChanged = normalizedMode != readingMode
    readingMode = normalizedMode

    val nextPath = pendingChapterPath
    pendingChapterPath = null
    val pathChanged = nextPath != null && nextPath != chapterPath
    if (nextPath != null) {
      chapterPath = nextPath
    }

    if (pathChanged) {
      pendingJumpPage = null
      pendingJumpNonce = 0
      if (chapterPath.isBlank()) {
        source = null
        removeAllViews()
        webtoonList = null
        pagedView = null
      } else {
        openActiveChapter()
      }
      return
    }

    if (modeChanged) {
      val src = source
      if (src != null) {
        rebuildReaderUi(src, currentPage)
      }
    } else if (footerChanged && readingMode == "webtoon") {
      val src = source
      if (src != null) {
        webtoonList?.adapter?.notifyItemChanged(src.pageCount)
      }
    }

    val jp = pendingJumpPage
    val jn = pendingJumpNonce
    if (jp != null && jn > 0 && jn != lastJumpNonce) {
      pendingJumpPage = null
      pendingJumpNonce = 0
      lastJumpNonce = jn
      jumpToPage(jp, smooth = false)
    }
  }

  fun stepPage(delta: Int) {
    val src = source ?: return
    if (src.pageCount <= 0) return
    if (readingMode == "webtoon") {
      val list = webtoonList ?: return
      if (delta > 0 && !list.canScrollVertically(1)) {
        emitBoundaryStep(+1)
        return
      }
      if (delta < 0 && !list.canScrollVertically(-1)) {
        emitBoundaryStep(-1)
        return
      }
      val scrollStep = (height * 0.82f).toInt().coerceAtLeast(240)
      list.smoothScrollBy(0, if (delta > 0) scrollStep else -scrollStep)
    } else {
      if (delta > 0 && currentPage >= src.pageCount - 1) {
        emitBoundaryStep(+1)
        return
      }
      if (delta < 0 && currentPage <= 0) {
        emitBoundaryStep(-1)
        return
      }
      val target = (currentPage + delta).coerceIn(0, src.pageCount - 1)
      if (target != currentPage) {
        jumpToPage(target, smooth = true)
      }
    }
  }

  fun jumpToPage(logicalPage: Int, smooth: Boolean = false) {
    val src = source ?: return
    if (src.pageCount <= 0) return
    val clamped = logicalPage.coerceIn(0, src.pageCount - 1)
    currentPage = clamped
    val (reqW, reqH) = decodeTargetSize()
    MangaPagePipeline.prefetchAround(src, clamped, reqW, reqH)

    if (readingMode == "webtoon") {
      val lm = webtoonList?.layoutManager as? LinearLayoutManager
      lm?.scrollToPositionWithOffset(clamped, 0)
    } else {
      val adapterPos = logicalToAdapterPos(clamped, src.pageCount)
      pagedView?.setCurrentItem(adapterPos, smooth)
    }
    emitPageChange(clamped, src.pageCount, cacheHit = MangaPagePipeline.getCached(src.sourceId, clamped) != null, decodeMs = 0L)
  }

  private fun openActiveChapter() {
    val path = chapterPath
    val gen = ++openGeneration
    val startPage = initialPage
    openExecutor.execute {
      val t0 = System.nanoTime()
      val opened = MangaPagePipeline.openChapter(context, path)
      val openMs = (System.nanoTime() - t0) / 1_000_000L
      if (gen != openGeneration) return@execute
      mainHandler.post {
        if (gen != openGeneration) return@post
        source = opened
        if (opened == null || opened.pageCount <= 0) {
          removeAllViews()
          webtoonList = null
          pagedView = null
          emitChapterLoaded(0, 0, openMs)
          return@post
        }
        val clampedStart = startPage.coerceIn(0, opened.pageCount - 1)
        currentPage = clampedStart
        lastReportedPage = -1
        rebuildReaderUi(opened, clampedStart)
        emitChapterLoaded(opened.pageCount, clampedStart, openMs)
      }
    }
  }

  private fun rebuildReaderUi(src: MangaPageSource, startPage: Int) {
    removeAllViews()
    webtoonList = null
    pagedView = null
    resetWebtoonZoom()

    val (reqW, reqH) = decodeTargetSize()
    MangaPagePipeline.prefetchAround(src, startPage, reqW, reqH)

    if (readingMode == "webtoon") {
      val rv = RecyclerView(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.BLACK)
        itemAnimator = null
        setItemViewCacheSize(6)
        layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
        adapter = WebtoonAdapter(src)
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
          override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
            val first = lm.findFirstVisibleItemPosition()
            val last = lm.findLastVisibleItemPosition()
            if (first >= 0 && src.pageCount > 0) {
              val clampedFirst = first.coerceAtMost(src.pageCount - 1)
              val clampedLast = last.coerceAtMost(src.pageCount - 1)
              val focus = if (clampedLast >= clampedFirst) (clampedFirst + clampedLast) / 2 else clampedFirst
              if (focus != currentPage) {
                currentPage = focus
                val (w, h) = decodeTargetSize()
                MangaPagePipeline.prefetchAround(src, focus, w, h)
                val hit = MangaPagePipeline.getCached(src.sourceId, focus) != null
                emitPageChange(focus, src.pageCount, hit, 0L)
              }
            }
          }
        })
      }
      addView(rv)
      webtoonList = rv
      (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(startPage, 0)
    } else {
      val isRtl = readingMode == "rtl"
      val pager = ViewPager2(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.BLACK)
        orientation = ViewPager2.ORIENTATION_HORIZONTAL
        offscreenPageLimit = 2
        setPageTransformer(PaperDepthPageTransformer(isRtl))
        adapter = PagedAdapter(src)
        registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
          override fun onPageSelected(position: Int) {
            val logical = adapterToLogicalPos(position, src.pageCount)
            currentPage = logical
            val (w, h) = decodeTargetSize()
            MangaPagePipeline.prefetchAround(src, logical, w, h)
            val hit = MangaPagePipeline.getCached(src.sourceId, logical) != null
            emitPageChange(logical, src.pageCount, hit, 0L)
          }
        })
      }
      addView(pager)
      pagedView = pager
      pager.setCurrentItem(logicalToAdapterPos(startPage, src.pageCount), false)
    }

    // Request layout so Fabric child view immediately measures to full frame
    requestLayout()
    post { forceMeasureChildren() }
  }

  private var layoutPostQueued = false
  private val layoutRunnable = Runnable {
    layoutPostQueued = false
    forceMeasureChildren()
  }

  private fun forceMeasureChildren() {
    if (!isAttachedToWindow || isInLayout) return
    val w = width
    val h = height
    if (w > 0 && h > 0) {
      measure(
        MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
      )
      layout(left, top, right, bottom)
    }
  }

  override fun requestLayout() {
    super.requestLayout()
    if (!layoutPostQueued && isAttachedToWindow) {
      layoutPostQueued = true
      post(layoutRunnable)
    }
  }

  private fun logicalToAdapterPos(logical: Int, total: Int): Int {
    return if (readingMode == "rtl") (total - 1 - logical).coerceIn(0, total - 1)
    else logical.coerceIn(0, total - 1)
  }

  private fun adapterToLogicalPos(adapterPos: Int, total: Int): Int {
    return if (readingMode == "rtl") (total - 1 - adapterPos).coerceIn(0, total - 1)
    else adapterPos.coerceIn(0, total - 1)
  }

  private fun decodeTargetSize(): Pair<Int, Int> {
    val dm = resources.displayMetrics
    val screenW = (if (width > 0) width else dm.widthPixels).coerceAtLeast(720)
    val screenH = (if (height > 0) height else dm.heightPixels).coerceAtLeast(1280)
    // Decode at 1.4x screen width so pinch-zoom stays crisp while keeping RAM lean
    val targetW = (screenW * 1.4f).toInt().coerceIn(1080, 2200)
    val targetH = (screenH * 1.6f).toInt().coerceIn(1600, 3800)
    return Pair(targetW, targetH)
  }

  private inner class PagedHolder(val pageView: ZoomablePageView) : RecyclerView.ViewHolder(pageView)

  private inner class PagedAdapter(private val src: MangaPageSource) : RecyclerView.Adapter<PagedHolder>() {
    override fun getItemCount(): Int = src.pageCount

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PagedHolder {
      val v = ZoomablePageView(parent.context).apply {
        layoutParams = ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.MATCH_PARENT,
        )
        onCenterTap = { dispatchCenterTap() }
        onLeftTap = {
          // In RTL manga mode, tapping the left edge advances to the next page!
          stepPage(if (readingMode == "rtl") +1 else -1)
        }
        onRightTap = {
          stepPage(if (readingMode == "rtl") -1 else +1)
        }
      }
      return PagedHolder(v)
    }

    override fun onBindViewHolder(holder: PagedHolder, position: Int) {
      val logical = adapterToLogicalPos(position, src.pageCount)
      holder.pageView.setLoadingPlaceholder(logical)
      val cached = MangaPagePipeline.getCached(src.sourceId, logical)
      if (cached != null && !cached.isRecycled) {
        holder.pageView.setBitmap(logical, cached)
        return
      }
      val (reqW, reqH) = decodeTargetSize()
      MangaPagePipeline.loadPageAsync(src, logical, reqW, reqH) { decoded ->
        if (decoded == null) return@loadPageAsync
        mainHandler.post {
          if (holder.pageView.boundPageIndex == logical) {
            holder.pageView.setBitmap(logical, decoded.bitmap)
            if (logical == currentPage) {
              emitPageChange(logical, src.pageCount, decoded.cacheHit, decoded.decodeMs, force = true)
            }
          }
        }
      }
    }
  }

  private inner class WebtoonHolder(val img: ImageView) : RecyclerView.ViewHolder(img) {
    var boundPage: Int = -1
  }

  private inner class WebtoonFooterHolder(
    root: LinearLayout,
    val kickerView: TextView,
    val titleView: TextView,
    val actionBtn: TextView,
  ) : RecyclerView.ViewHolder(root)

  private inner class WebtoonAdapter(private val src: MangaPageSource) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private val TYPE_PAGE = 0
    private val TYPE_FOOTER = 1

    override fun getItemCount(): Int = src.pageCount + 1

    override fun getItemViewType(position: Int): Int = if (position < src.pageCount) TYPE_PAGE else TYPE_FOOTER

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
      if (viewType == TYPE_FOOTER) {
        val dp = resources.displayMetrics.density
        val root = LinearLayout(parent.context).apply {
          orientation = LinearLayout.VERTICAL
          gravity = Gravity.CENTER_HORIZONTAL
          setBackgroundColor(Color.parseColor("#08080A"))
          setPadding((24 * dp).toInt(), (42 * dp).toInt(), (24 * dp).toInt(), (64 * dp).toInt())
          layoutParams = RecyclerView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
          )
        }
        val rule = View(parent.context).apply {
          setBackgroundColor(Color.parseColor("#26FFFFFF"))
          layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (1 * dp).toInt().coerceAtLeast(1),
          ).apply {
            bottomMargin = (28 * dp).toInt()
          }
        }
        val kicker = TextView(parent.context).apply {
          setTextColor(Color.parseColor("#6D6B67"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
          gravity = Gravity.CENTER
          layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
          ).apply {
            bottomMargin = (8 * dp).toInt()
          }
        }
        val title = TextView(parent.context).apply {
          setTextColor(Color.parseColor("#F4F2EE"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
          gravity = Gravity.CENTER
          layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
          ).apply {
            bottomMargin = (20 * dp).toInt()
          }
        }
        val btn = TextView(parent.context).apply {
          setTextColor(Color.parseColor("#F4F2EE"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
          gravity = Gravity.CENTER
          setPadding((26 * dp).toInt(), (13 * dp).toInt(), (26 * dp).toInt(), (13 * dp).toInt())
          layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
          )
        }
        root.addView(rule)
        root.addView(kicker)
        root.addView(title)
        root.addView(btn)
        return WebtoonFooterHolder(root, kicker, title, btn)
      }

      val iv = ImageView(parent.context).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        adjustViewBounds = false
        setBackgroundColor(Color.BLACK)
        layoutParams = RecyclerView.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          (resources.displayMetrics.widthPixels / 0.707f).toInt(),
        )
      }
      return WebtoonHolder(iv)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
      if (holder is WebtoonFooterHolder) {
        val dp = resources.displayMetrics.density
        if (hasNextChapter) {
          holder.kickerView.text = "本卷已读完"
          holder.titleView.text = if (nextChapterTitle.isNotBlank()) nextChapterTitle else "下一卷"
          holder.titleView.visibility = View.VISIBLE
          holder.actionBtn.text = "继续阅读下一卷  →"
          holder.actionBtn.background = GradientDrawable().apply {
            setColor(Color.parseColor("#E11D2E"))
            cornerRadius = 4f * dp
          }
          holder.actionBtn.setOnClickListener { emitBoundaryStep(+1) }
        } else {
          holder.kickerView.text = "已是最后一卷"
          holder.titleView.visibility = View.GONE
          holder.actionBtn.text = "返回目录"
          holder.actionBtn.background = GradientDrawable().apply {
            setColor(Color.parseColor("#18181D"))
            setStroke((1 * dp).toInt().coerceAtLeast(1), Color.parseColor("#33FFFFFF"))
            cornerRadius = 4f * dp
          }
          holder.actionBtn.setOnClickListener { emitBoundaryStep(0) }
        }
        return
      }
      if (holder !is WebtoonHolder) return
      holder.boundPage = position
      val screenW = (if (width > 0) width else resources.displayMetrics.widthPixels).coerceAtLeast(720)
      val estAspect = MangaPagePipeline.getAspectRatio(src, position).coerceIn(0.15f, 4.0f)
      val estH = (screenW / estAspect).toInt().coerceIn(200, 12000)
      val lp = holder.img.layoutParams
      if (lp != null && lp.height != estH) {
        lp.height = estH
        holder.img.layoutParams = lp
      }

      val cached = MangaPagePipeline.getCached(src.sourceId, position)
      if (cached != null && !cached.isRecycled) {
        applyWebtoonBitmap(holder, cached, screenW)
        return
      }

      holder.img.setImageDrawable(null)
      val (reqW, reqH) = decodeTargetSize()
      MangaPagePipeline.loadPageAsync(src, position, reqW, reqH) { decoded ->
        if (decoded == null) return@loadPageAsync
        mainHandler.post {
          if (holder.boundPage == position) {
            applyWebtoonBitmap(holder, decoded.bitmap, screenW)
            if (position == currentPage) {
              emitPageChange(position, src.pageCount, decoded.cacheHit, decoded.decodeMs, force = true)
            }
          }
        }
      }
    }

    private fun applyWebtoonBitmap(holder: WebtoonHolder, bmp: Bitmap, screenW: Int) {
      if (bmp.width > 0 && bmp.height > 0) {
        val exactH = (screenW.toFloat() * bmp.height.toFloat() / bmp.width.toFloat()).toInt().coerceIn(120, 12000)
        val lp = holder.img.layoutParams
        if (lp != null && lp.height != exactH) {
          lp.height = exactH
          holder.img.layoutParams = lp
        }
      }
      holder.img.setImageBitmap(bmp)
    }
  }

  private fun dispatchCenterTap() {
    val reactContext = context as? ReactContext ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(this)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    dispatcher.dispatchEvent(SimpleMapEvent(surfaceId, id, "topCenterTap") {
      putInt("page", currentPage)
      putString("mode", readingMode)
    })
  }

  private fun emitPageChange(page: Int, total: Int, cacheHit: Boolean, decodeMs: Long, force: Boolean = false) {
    if (!force && page == lastReportedPage) return
    lastReportedPage = page
    val reactContext = context as? ReactContext ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(this)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    dispatcher.dispatchEvent(SimpleMapEvent(surfaceId, id, "topPageChange") {
      putInt("page", page)
      putInt("total", total)
      putBoolean("cacheHit", cacheHit)
      putDouble("decodeMs", decodeMs.toDouble())
    })
  }

  private fun emitChapterLoaded(pageCount: Int, page: Int, openMs: Long) {
    val reactContext = context as? ReactContext ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(this)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    dispatcher.dispatchEvent(SimpleMapEvent(surfaceId, id, "topChapterLoaded") {
      putInt("pageCount", pageCount)
      putInt("page", page)
      putDouble("openMs", openMs.toDouble())
    })
  }

  private fun emitBoundaryStep(delta: Int) {
    val now = SystemClock.uptimeMillis()
    if (now - lastBoundaryEmitMs < 550L) return
    lastBoundaryEmitMs = now
    val reactContext = context as? ReactContext ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(this)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    dispatcher.dispatchEvent(SimpleMapEvent(surfaceId, id, "topBoundaryStep") {
      putInt("delta", delta)
    })
  }

  private class SimpleMapEvent(
    surfaceId: Int,
    viewTag: Int,
    private val name: String,
    private val builder: com.facebook.react.bridge.WritableMap.() -> Unit,
  ) : Event<SimpleMapEvent>(surfaceId, viewTag) {
    override fun getEventName(): String = name
    override fun getEventData() = Arguments.createMap().apply(builder)
  }

  /**
   * Subtle physical paper-stack page turn transition:
   * the receding page gently settles back (scale 0.965, slight dim) while the incoming page
   * slides cleanly over it at full scale, honoring both RTL Japanese manga and LTR reading order.
   */
  private class PaperDepthPageTransformer(private val isRtl: Boolean) : ViewPager2.PageTransformer {
    override fun transformPage(page: View, position: Float) {
      val w = page.width.toFloat().coerceAtLeast(1f)
      // Normalize so `rel > 0` always means the page underneath (being covered or uncovered)
      val rel = if (isRtl) -position else position
      when {
        position < -1f || position > 1f -> {
          page.alpha = 0f
          page.scaleX = 1f
          page.scaleY = 1f
          page.translationX = 0f
          page.translationZ = 0f
        }
        rel <= 0f -> {
          // Active / incoming top sheet: razor-sharp full scale
          page.alpha = 1f
          page.scaleX = 1f
          page.scaleY = 1f
          page.translationX = 0f
          page.translationZ = 1f
        }
        else -> {
          // Underlying sheet gently recedes like stacked manga paper
          val depth = rel.coerceIn(0f, 1f)
          val scale = 1f - 0.035f * depth
          page.scaleX = scale
          page.scaleY = scale
          page.alpha = 1f - 0.42f * depth
          page.translationX = (if (isRtl) w else -w) * depth * 0.22f
          page.translationZ = 0f
        }
      }
    }
  }
}
