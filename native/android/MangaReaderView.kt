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
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.OverScroller
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.ReactContext
import com.facebook.react.uimanager.UIManagerHelper
import com.facebook.react.uimanager.events.Event
import java.util.concurrent.atomic.AtomicInteger

class MangaReaderView(context: Context) : FrameLayout(context) {
  companion object {
    private val PAYLOAD_RESIZE = Any()

    /**
     * React Native Fabric swallows child requestLayout() calls on native ViewGroups.
     * Any jump backed by RecyclerView.scrollToPosition / ViewPager2.setCurrentItem(..., false)
     * must explicitly schedule a controlled measure+layout pass, while adjacent smooth page
     * turns keep the 120Hz zero-relayout hot path.
     */
    internal fun requiresMeasureAfterJump(
      readingMode: String,
      smooth: Boolean,
      jumpDistance: Int,
      layoutRequested: Boolean,
    ): Boolean {
      if (readingMode == "webtoon") return true
      return !smooth || jumpDistance > 3 || layoutRequested
    }
  }

  private val mainHandler = Handler(Looper.getMainLooper())
  private val openGeneration = AtomicInteger(0)
  private var disposed = false

  // Chapter & UI props
  private var chapterPath: String = ""
  private var readingMode: String = "webtoon"
  private var initialPage: Int = 0
  private var lastJumpNonce: Int = 0
  private var hasNextChapter: Boolean = false
  private var nextChapterTitle: String = ""
  private var hasPrevChapter: Boolean = false
  private var hudVisible: Boolean = false
  private var seriesId: String = ""
  private var seriesTitle: String = ""
  private var chapterId: String = ""
  private var chapterTitle: String = ""
  private var chapterIndex: Int = 0
  private var nextChapterPath: String = ""

  private var lastBoundaryEmitMs: Long = 0L
  private var lastFooterClickMs: Long = 0L
  private var reachedEndChapterId: String = ""
  private var hasUnsyncedNativeProgress: Boolean = false
  private var prefetchedNextChapterPath: String = ""
  private var lastWebtoonProbePage: Int = -1000

  // Cached decode dimensions (recomputed only in init / onSizeChanged)
  private var cachedScreenW: Int = 1080
  private var cachedDecodeW: Int = 1440
  private var cachedDecodeH: Int = 2560

  // Boundary overscroll tracking for paged RTL/LTR seamless next/prev chapter switch
  private var pagedDownX: Float = 0f
  private var pagedDownY: Float = 0f
  private var pagedDownPage: Int = -1
  private var pagedMultiTouch: Boolean = false

  @Volatile
  private var sourceRef: RefCountedSource? = null
  private var currentPage: Int = 0
  private var lastReportedPage: Int = -1

  private var webtoonList: RecyclerView? = null
  private var webtoonAdapter: WebtoonAdapter? = null
  private var pagedView: ViewPager2? = null

  // Webtoon container-level zoom & gesture state machine
  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
  private var webtoonScale = 1f
  private var webtoonTx = 0f
  private var webtoonDownX = 0f
  private var webtoonDownY = 0f
  private var webtoonLastX = 0f
  private var webtoonLastY = 0f
  private var webtoonPinchActive = false
  private var webtoonHorizontalPanning = false
  private var webtoonCancelledChild = false
  private var webtoonZoomAnim: ValueAnimator? = null
  private val webtoonFlingScroller = OverScroller(context)
  private var webtoonFlingActive = false
  private val webtoonFlingRunnable = object : Runnable {
    override fun run() {
      val list = webtoonList
      if (list == null || !webtoonFlingScroller.computeScrollOffset()) {
        webtoonFlingActive = false
        return
      }
      val maxX = width * (webtoonScale - 1f) * 0.5f
      webtoonTx = webtoonFlingScroller.currX.toFloat().coerceIn(-maxX, maxX)
      list.translationX = webtoonTx
      if (!webtoonFlingScroller.isFinished) {
        postOnAnimation(this)
      } else {
        webtoonFlingActive = false
      }
    }
  }

  private val webtoonScaleDetector = ScaleGestureDetector(
    context,
    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
        webtoonZoomAnim?.cancel()
        cancelWebtoonFling()
        webtoonPinchActive = true
        return true
      }

      override fun onScale(detector: ScaleGestureDetector): Boolean {
        webtoonZoomAnim?.cancel()
        cancelWebtoonFling()
        val next = (webtoonScale * detector.scaleFactor).coerceIn(1f, 3.0f)
        applyWebtoonZoom(next, detector.focusX)
        return true
      }
    }
  )

  private val webtoonGestureDetector = GestureDetector(
    context,
    object : GestureDetector.SimpleOnGestureListener() {
      override fun onDoubleTap(e: MotionEvent): Boolean {
        cancelWebtoonFling()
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
        if (SystemClock.uptimeMillis() - lastFooterClickMs < 450L) return true
        dispatchCenterTap()
        return true
      }

      override fun onFling(
        e1: MotionEvent?,
        e2: MotionEvent,
        velocityX: Float,
        velocityY: Float,
      ): Boolean {
        if (webtoonScale <= 1.02f || webtoonPinchActive || !webtoonHorizontalPanning) return false
        val maxX = (width * (webtoonScale - 1f) * 0.5f).toInt()
        if (maxX <= 0) return false
        cancelWebtoonFling()
        webtoonFlingScroller.fling(
          webtoonTx.toInt(),
          0,
          velocityX.toInt(),
          0,
          -maxX,
          maxX,
          0,
          0,
        )
        webtoonFlingActive = true
        postOnAnimation(webtoonFlingRunnable)
        return true
      }
    }
  )

  // Controlled Fabric layout sync (only triggered on addView/rebuildReaderUi/onSizeChanged)
  private var layoutPostQueued = false
  private val layoutRunnable = Runnable {
    layoutPostQueued = false
    forceMeasureChildren()
  }

  init {
    setBackgroundColor(Color.BLACK)
    recomputeDecodeMetrics(0, 0)
  }

  private fun recomputeDecodeMetrics(w: Int, h: Int) {
    val dm = resources.displayMetrics
    val screenW = (if (w > 0) w else dm.widthPixels).coerceAtLeast(720)
    val screenH = (if (h > 0) h else dm.heightPixels).coerceAtLeast(1280)
    cachedScreenW = screenW
    // Decode at 1.4x screen width so pinch-zoom stays crisp while keeping RAM lean
    cachedDecodeW = (screenW * 1.4f).toInt().coerceIn(1080, 2200)
    cachedDecodeH = (screenH * 1.6f).toInt().coerceIn(1600, 3800)
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    if (w > 0 && h > 0) {
      recomputeDecodeMetrics(w, h)
      if (w != oldw || h != oldh) {
        scheduleControlledMeasure()
      }
    }
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    if (disposed) return
    MangaReaderKeyBus.attach(this)
    if (sourceRef == null && chapterPath.isNotBlank()) {
      openActiveChapter()
    } else if (childCount > 0) {
      scheduleControlledMeasure()
    }
  }

  override fun onDetachedFromWindow() {
    syncProgressToNative(forceFlush = true)
    cancelAllAnimationsAndCallbacks()
    MangaReaderKeyBus.detach(this)
    openGeneration.incrementAndGet()
    releaseLocalSourceRef()
    super.onDetachedFromWindow()
  }

  fun dispose() {
    if (disposed) return
    disposed = true
    syncProgressToNative(forceFlush = true)
    cancelAllAnimationsAndCallbacks()
    MangaReaderKeyBus.detach(this)
    openGeneration.incrementAndGet()
    releaseLocalSourceRef()
    removeAllViews()
    webtoonList = null
    webtoonAdapter = null
    pagedView = null
    if (!MangaReaderKeyBus.hasActiveReader()) {
      MangaPagePipeline.closeChapter()
    }
  }

  private fun releaseLocalSourceRef() {
    val prev = sourceRef
    sourceRef = null
    prev?.release()
  }

  private fun cancelAllAnimationsAndCallbacks() {
    webtoonZoomAnim?.cancel()
    webtoonZoomAnim = null
    cancelWebtoonFling()
    mainHandler.removeCallbacksAndMessages(null)
    removeCallbacks(layoutRunnable)
    layoutPostQueued = false

    val pager = pagedView
    val rv = pager?.getChildAt(0) as? RecyclerView
    if (rv != null) {
      for (i in 0 until rv.childCount) {
        val child = rv.getChildAt(i)
        if (child is ZoomablePageView) {
          child.cancelAnimations()
        }
      }
    }
  }

  private fun cancelWebtoonFling() {
    if (webtoonFlingActive || !webtoonFlingScroller.isFinished) {
      webtoonFlingScroller.forceFinished(true)
      webtoonFlingActive = false
      removeCallbacks(webtoonFlingRunnable)
    }
  }

  private fun cancelWebtoonChildTouch(ev: MotionEvent) {
    if (webtoonCancelledChild) return
    webtoonCancelledChild = true
    val list = webtoonList ?: return
    val cancelEvent = MotionEvent.obtain(ev).apply {
      action = MotionEvent.ACTION_CANCEL
    }
    try {
      list.dispatchTouchEvent(cancelEvent)
    } finally {
      cancelEvent.recycle()
    }
  }

  override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
    if (readingMode == "webtoon" && webtoonList != null) {
      webtoonScaleDetector.onTouchEvent(ev)
      webtoonGestureDetector.onTouchEvent(ev)

      when (ev.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          cancelWebtoonFling()
          webtoonPinchActive = false
          webtoonHorizontalPanning = false
          webtoonCancelledChild = false
          webtoonDownX = ev.x
          webtoonDownY = ev.y
          webtoonLastX = ev.x
          webtoonLastY = ev.y
        }
        MotionEvent.ACTION_POINTER_DOWN -> {
          cancelWebtoonFling()
          webtoonPinchActive = true
          cancelWebtoonChildTouch(ev)
          return true
        }
        MotionEvent.ACTION_MOVE -> {
          if (webtoonPinchActive || webtoonScaleDetector.isInProgress || ev.pointerCount >= 2) {
            webtoonPinchActive = true
            cancelWebtoonChildTouch(ev)
            return true
          }
          if (webtoonScale > 1.02f && ev.pointerCount == 1) {
            val dx = ev.x - webtoonLastX
            webtoonLastX = ev.x
            webtoonLastY = ev.y

            val totalDx = kotlin.math.abs(ev.x - webtoonDownX)
            val totalDy = kotlin.math.abs(ev.y - webtoonDownY)
            if (!webtoonHorizontalPanning && totalDx > touchSlop && totalDx > totalDy * 1.25f) {
              webtoonHorizontalPanning = true
              cancelWebtoonChildTouch(ev)
            }

            val maxX = width * (webtoonScale - 1f) * 0.5f
            webtoonTx = (webtoonTx + dx).coerceIn(-maxX, maxX)
            webtoonList?.translationX = webtoonTx

            if (webtoonHorizontalPanning) {
              return true
            }
          }
        }
        MotionEvent.ACTION_POINTER_UP -> {
          if (ev.pointerCount == 2) {
            val remainIndex = if (ev.actionIndex == 0) 1 else 0
            webtoonLastX = ev.getX(remainIndex)
            webtoonLastY = ev.getY(remainIndex)
          }
          if (webtoonPinchActive) {
            return true
          }
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          val intercepted = webtoonPinchActive || webtoonHorizontalPanning || webtoonCancelledChild
          webtoonPinchActive = false
          webtoonHorizontalPanning = false
          webtoonCancelledChild = false
          if (intercepted) {
            return true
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
          val ref = sourceRef
          if (!pagedMultiTouch && ref != null && ref.pageCount > 0 && currentPage == pagedDownPage && !isCurrentPagedViewZoomed()) {
            val dx = ev.x - pagedDownX
            val dy = ev.y - pagedDownY
            val threshold = (width * 0.17f).coerceAtLeast(120f)
            if (kotlin.math.abs(dx) >= threshold && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.35f) {
              val wantsNext = if (readingMode == "rtl") dx > 0f else dx < 0f
              if (wantsNext && currentPage >= ref.pageCount - 1) {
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

  private fun applyWebtoonZoom(nextScale: Float, focusX: Float) {
    val list = webtoonList ?: return
    val delta = nextScale / webtoonScale
    webtoonScale = nextScale
    if (webtoonScale <= 1.02f) {
      resetWebtoonZoom()
      return
    }
    val cx = width * 0.5f
    val maxX = width * (webtoonScale - 1f) * 0.5f
    webtoonTx = (webtoonTx - (focusX - cx) * (delta - 1f)).coerceIn(-maxX, maxX)
    list.scaleX = webtoonScale
    list.scaleY = webtoonScale
    list.translationX = webtoonTx
  }

  private fun animateWebtoonZoom(targetScale: Float, targetTx: Float) {
    val list = webtoonList ?: return
    webtoonZoomAnim?.cancel()
    cancelWebtoonFling()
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
    webtoonZoomAnim = null
    cancelWebtoonFling()
    webtoonScale = 1f
    webtoonTx = 0f
    webtoonPinchActive = false
    webtoonHorizontalPanning = false
    webtoonCancelledChild = false
    webtoonList?.apply {
      scaleX = 1f
      scaleY = 1f
      translationX = 0f
      translationY = 0f
    }
  }

  // Queued React props
  private var pendingChapterPath: String? = null
  private var pendingReadingMode: String? = null
  private var pendingInitialPage: Int? = null
  private var pendingJumpPage: Int? = null
  private var pendingJumpNonce: Int = 0
  private var pendingHasNext: Boolean? = null
  private var pendingNextTitle: String? = null
  private var pendingHasPrev: Boolean? = null
  private var pendingHudVisible: Boolean? = null
  private var pendingSeriesId: String? = null
  private var pendingSeriesTitle: String? = null
  private var pendingChapterId: String? = null
  private var pendingChapterTitle: String? = null
  private var pendingChapterIndex: Int? = null
  private var pendingNextChapterPath: String? = null

  fun queueChapterPath(path: String) {
    pendingChapterPath = path
  }

  fun queueReadingMode(mode: String) {
    pendingReadingMode = mode
  }

  fun queueInitialPage(page: Int) {
    // Allow -1 to mean "open at last page" (e.g. stepping back to previous chapter)
    pendingInitialPage = if (page < 0) -1 else page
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

  fun queueHudVisible(v: Boolean) {
    pendingHudVisible = v
  }

  fun queueSeriesId(id: String) {
    pendingSeriesId = id
  }

  fun queueSeriesTitle(title: String) {
    pendingSeriesTitle = title
  }

  fun queueChapterId(id: String) {
    pendingChapterId = id
  }

  fun queueChapterTitle(title: String) {
    pendingChapterTitle = title
  }

  fun queueChapterIndex(index: Int) {
    pendingChapterIndex = index
  }

  fun queueNextChapterPath(path: String) {
    pendingNextChapterPath = path
  }

  fun commitProps() {
    if (disposed) return

    val nextPath = pendingChapterPath
    pendingChapterPath = null
    val pathChanged = nextPath != null && nextPath != chapterPath

    // If switching chapters, record old chapter progress BEFORE overwriting metadata props
    if (pathChanged && sourceRef != null) {
      syncProgressToNative(forceFlush = false)
    }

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
    pendingSeriesId?.let {
      seriesId = it
      pendingSeriesId = null
    }
    pendingSeriesTitle?.let {
      seriesTitle = it
      pendingSeriesTitle = null
    }
    pendingChapterId?.let {
      chapterId = it
      pendingChapterId = null
    }
    pendingChapterTitle?.let {
      chapterTitle = it
      pendingChapterTitle = null
    }
    pendingChapterIndex?.let {
      chapterIndex = it
      pendingChapterIndex = null
    }
    pendingNextChapterPath?.let {
      if (it != nextChapterPath) {
        nextChapterPath = it
        prefetchedNextChapterPath = ""
      }
      pendingNextChapterPath = null
    }

    val prevHudVisible = hudVisible
    pendingHudVisible?.let {
      hudVisible = it
      pendingHudVisible = null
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

    if (nextPath != null) {
      chapterPath = nextPath
    }

    if (pathChanged) {
      if (pendingJumpNonce > 0) {
        lastJumpNonce = pendingJumpNonce
      }
      pendingJumpPage = null
      pendingJumpNonce = 0
      reachedEndChapterId = ""
      hasUnsyncedNativeProgress = false
      prefetchedNextChapterPath = ""
      lastWebtoonProbePage = -1000
      if (chapterPath.isBlank()) {
        openGeneration.incrementAndGet()
        releaseLocalSourceRef()
        removeAllViews()
        webtoonList = null
        webtoonAdapter = null
        pagedView = null
        if (MangaReaderKeyBus.isActive(this)) {
          MangaPagePipeline.closeChapter()
        }
      } else {
        openActiveChapter()
      }
      return
    }

    val ref = sourceRef
    if (modeChanged && ref != null) {
      rebuildReaderUi(ref, currentPage)
    } else if (footerChanged && readingMode == "webtoon") {
      val adapter = webtoonAdapter
      if (adapter != null) {
        adapter.notifyItemChanged(adapter.tileModel.slotCount())
        scheduleControlledMeasure()
      }
    }

    // When HUD transitions from hidden -> visible, sync any native-only progress to Blood immediately
    if (!prevHudVisible && hudVisible && ref != null && ref.pageCount > 0) {
      if (hasUnsyncedNativeProgress || currentPage != lastReportedPage) {
        val hit = MangaPagePipeline.getCached(ref.sourceId, currentPage) != null
        emitPageChange(currentPage, ref.pageCount, hit, 0L, force = true)
        hasUnsyncedNativeProgress = false
      }
    }

    val jp = pendingJumpPage
    val jn = pendingJumpNonce
    if (jp != null && jn > 0 && jn != lastJumpNonce) {
      pendingJumpPage = null
      pendingJumpNonce = 0
      lastJumpNonce = jn
      jumpToPage(jp, smooth = false, fromExternalJump = true)
    }
  }

  fun stepPage(delta: Int) {
    val ref = sourceRef ?: return
    if (ref.pageCount <= 0) return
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
      if (delta > 0 && currentPage >= ref.pageCount - 1) {
        emitBoundaryStep(+1)
        return
      }
      if (delta < 0 && currentPage <= 0) {
        emitBoundaryStep(-1)
        return
      }
      val target = (currentPage + delta).coerceIn(0, ref.pageCount - 1)
      if (target != currentPage) {
        jumpToPage(target, smooth = true, fromExternalJump = false)
      }
    }
  }

  fun jumpToPage(logicalPage: Int, smooth: Boolean = false, fromExternalJump: Boolean = false) {
    val ref = sourceRef ?: return
    if (ref.pageCount <= 0) return
    val clamped = logicalPage.coerceIn(0, ref.pageCount - 1)
    currentPage = clamped
    MangaPagePipeline.prefetchAround(ref, clamped, cachedDecodeW, cachedDecodeH)

    if (readingMode == "webtoon") {
      val adapter = webtoonAdapter
      val adapterPos = adapter?.tileModel?.firstAdapterPosForPage(clamped) ?: clamped
      val lm = webtoonList?.layoutManager as? LinearLayoutManager
      lm?.scrollToPositionWithOffset(adapterPos, 0)
      if (adapter != null) {
        maybeTriggerWebtoonProbe(ref, adapter, clamped, force = true)
        prefetchNearbyTiles(ref, adapter.tileModel, adapterPos)
      }
      if (requiresMeasureAfterJump(readingMode, smooth, 0, webtoonList?.isLayoutRequested == true)) {
        scheduleControlledMeasure()
      }
    } else {
      val adapterPos = logicalToAdapterPos(clamped, ref.pageCount)
      val pager = pagedView
      if (pager != null) {
        val jumpDistance = kotlin.math.abs(adapterPos - pager.currentItem)
        pager.setCurrentItem(adapterPos, smooth)
        if (requiresMeasureAfterJump(readingMode, smooth, jumpDistance, pager.isLayoutRequested)) {
          scheduleControlledMeasure()
        }
      }
    }
    val hit = MangaPagePipeline.getCached(ref.sourceId, clamped) != null
    onPageChangedInternal(
      page = clamped,
      total = ref.pageCount,
      cacheHit = hit,
      decodeMs = 0L,
      forceEmit = fromExternalJump,
    )
  }

  private fun openActiveChapter() {
    val path = chapterPath
    val gen = openGeneration.incrementAndGet()
    val startPage = initialPage
    val appCtx = context.applicationContext
    MangaPagePipeline.openExecutor.execute {
      val t0 = System.nanoTime()
      val opened = MangaPagePipeline.openChapter(appCtx, path)
      val openMs = (System.nanoTime() - t0) / 1_000_000L
      if (gen != openGeneration.get() || disposed) {
        opened?.release()
        return@execute
      }
      mainHandler.post {
        if (gen != openGeneration.get() || disposed || !isAttachedToWindow) {
          opened?.release()
          return@post
        }
        val prev = sourceRef
        sourceRef = opened
        prev?.release()

        if (opened == null || opened.pageCount <= 0) {
          removeAllViews()
          webtoonList = null
          webtoonAdapter = null
          pagedView = null
          emitChapterLoaded(0, 0, openMs)
          return@post
        }

        val clampedStart = if (startPage < 0) {
          (opened.pageCount - 1).coerceAtLeast(0)
        } else {
          startPage.coerceIn(0, opened.pageCount - 1)
        }
        currentPage = clampedStart
        lastReportedPage = clampedStart
        hasUnsyncedNativeProgress = false

        val markRead = opened.pageCount > 0 && clampedStart + 1 >= opened.pageCount
        if (markRead && chapterId.isNotBlank()) {
          reachedEndChapterId = chapterId
        }
        recordNativeProgressIfValid(clampedStart, opened.pageCount, markRead)
        maybePrefetchNextChapter(clampedStart, opened.pageCount)

        rebuildReaderUi(opened, clampedStart)
        emitChapterLoaded(opened.pageCount, clampedStart, openMs)
      }
    }
  }

  private fun rebuildReaderUi(ref: RefCountedSource, startPage: Int) {
    cancelAllAnimationsAndCallbacks()
    removeAllViews()
    webtoonList = null
    webtoonAdapter = null
    pagedView = null
    resetWebtoonZoom()
    lastWebtoonProbePage = -1000

    MangaPagePipeline.prefetchAround(ref, startPage, cachedDecodeW, cachedDecodeH)

    if (readingMode == "webtoon") {
      val adapter = WebtoonAdapter(ref)
      // Pre-seed any already cached page sizes near startPage before initial scroll
      val seedFrom = (startPage - 15).coerceAtLeast(0)
      val seedTo = (startPage + 15).coerceAtMost(ref.pageCount - 1)
      for (p in seedFrom..seedTo) {
        val sz = MangaPagePipeline.getPageSize(ref.source, p)
        if (sz != null && sz.first > 0 && sz.second > 0) {
          adapter.tileModel.updatePageDimensions(p, sz.first, sz.second)
        }
      }

      val rv = RecyclerView(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.BLACK)
        itemAnimator = null
        setItemViewCacheSize(6)
        layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
        this.adapter = adapter
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
          override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if (disposed || sourceRef !== ref) return
            val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
            val first = lm.findFirstVisibleItemPosition()
            val last = lm.findLastVisibleItemPosition()
            val totalSlots = adapter.tileModel.slotCount()
            if (first >= 0 && totalSlots > 0 && ref.pageCount > 0) {
              val clampedFirst = first.coerceAtMost(totalSlots - 1)
              val clampedLast = last.coerceAtMost(totalSlots - 1)
              val midPos = when {
                last >= totalSlots || !recyclerView.canScrollVertically(1) -> totalSlots - 1
                first == 0 && !recyclerView.canScrollVertically(-1) -> 0
                clampedLast >= clampedFirst -> (clampedFirst + clampedLast) / 2
                else -> clampedFirst
              }
              prefetchNearbyTiles(ref, adapter.tileModel, midPos)

              val focus = adapter.tileModel.logicalPageAt(midPos).coerceIn(0, ref.pageCount - 1)
              if (focus != currentPage) {
                currentPage = focus
                MangaPagePipeline.prefetchAround(ref, focus, cachedDecodeW, cachedDecodeH)
                maybeTriggerWebtoonProbe(ref, adapter, focus, force = false)
                val slot = adapter.tileModel.slotAt(midPos)
                val hit = if (slot.srcRect != null) {
                  MangaPagePipeline.getCachedTile(ref.sourceId, slot.logicalPage, slot.tileIndex) != null
                } else {
                  MangaPagePipeline.getCached(ref.sourceId, focus) != null
                }
                onPageChangedInternal(focus, ref.pageCount, hit, 0L, forceEmit = false)
              }
            }
          }
        })
      }
      addView(rv)
      webtoonList = rv
      webtoonAdapter = adapter

      val startAdapterPos = adapter.tileModel.firstAdapterPosForPage(startPage)
      (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(startAdapterPos, 0)
      maybeTriggerWebtoonProbe(ref, adapter, startPage, force = true)
      prefetchNearbyTiles(ref, adapter.tileModel, startAdapterPos)
    } else {
      val isRtl = readingMode == "rtl"
      val pager = ViewPager2(context).apply {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.BLACK)
        orientation = ViewPager2.ORIENTATION_HORIZONTAL
        offscreenPageLimit = 2
        setPageTransformer(PaperDepthPageTransformer(isRtl))
        adapter = PagedAdapter(ref)
        registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
          override fun onPageSelected(position: Int) {
            if (disposed || sourceRef !== ref) return
            val logical = adapterToLogicalPos(position, ref.pageCount)
            val changed = logical != currentPage
            currentPage = logical
            MangaPagePipeline.prefetchAround(ref, logical, cachedDecodeW, cachedDecodeH)
            if (changed) {
              val hit = MangaPagePipeline.getCached(ref.sourceId, logical) != null
              onPageChangedInternal(logical, ref.pageCount, hit, 0L, forceEmit = false)
            }
          }
        })
      }
      addView(pager)
      pagedView = pager
      pager.setCurrentItem(logicalToAdapterPos(startPage, ref.pageCount), false)
    }

    // Single controlled measure pass so Fabric immediately lays out newly added native child
    scheduleControlledMeasure()
  }

  private fun maybeTriggerWebtoonProbe(
    ref: RefCountedSource,
    adapter: WebtoonAdapter,
    centerPage: Int,
    force: Boolean,
  ) {
    if (!force && kotlin.math.abs(centerPage - lastWebtoonProbePage) < 6) return
    lastWebtoonProbePage = centerPage
    MangaPagePipeline.probeAspectsAround(ref, centerPage, 15) { pageIdx, rawW, rawH ->
      mainHandler.post {
        applyProbedDimension(ref, adapter, pageIdx, rawW, rawH)
      }
    }
  }

  private fun applyProbedDimension(
    ref: RefCountedSource,
    adapter: WebtoonAdapter,
    pageIdx: Int,
    rawW: Int,
    rawH: Int,
  ) {
    if (disposed || sourceRef !== ref || webtoonAdapter !== adapter) return
    val rv = webtoonList ?: return
    if (rv.isComputingLayout) {
      rv.post { applyProbedDimension(ref, adapter, pageIdx, rawW, rawH) }
      return
    }
    if (pageIdx < 0 || pageIdx >= adapter.tileModel.pageCount) return
    if (rawW <= 0 || rawH <= 0) return

    val oldFirstPos = adapter.tileModel.firstAdapterPosForPage(pageIdx)
    val oldTileCount = adapter.tileModel.slotAt(oldFirstPos).tileCount
    val changed = adapter.tileModel.updatePageDimensions(pageIdx, rawW, rawH)
    if (!changed) return

    val newFirstPos = adapter.tileModel.firstAdapterPosForPage(pageIdx)
    val newTileCount = adapter.tileModel.slotAt(newFirstPos).tileCount
    val delta = newTileCount - oldTileCount

    when {
      delta == 0 -> {
        adapter.notifyItemRangeChanged(newFirstPos, newTileCount, PAYLOAD_RESIZE)
      }
      delta > 0 -> {
        adapter.notifyItemRangeChanged(newFirstPos, oldTileCount)
        adapter.notifyItemRangeInserted(newFirstPos + oldTileCount, delta)
        prefetchNearbyTiles(ref, adapter.tileModel, newFirstPos)
      }
      else -> {
        adapter.notifyItemRangeRemoved(newFirstPos + newTileCount, -delta)
        adapter.notifyItemRangeChanged(newFirstPos, newTileCount)
      }
    }
    scheduleControlledMeasure()
  }

  private fun prefetchNearbyTiles(ref: RefCountedSource, tileModel: WebtoonTileModel, centerAdapterPos: Int) {
    val totalSlots = tileModel.slotCount()
    if (totalSlots <= 0) return
    val offsets = intArrayOf(1, 2, 3, -1)
    for (offset in offsets) {
      val pos = centerAdapterPos + offset
      if (pos !in 0 until totalSlots) continue
      val slot = tileModel.slotAt(pos)
      val rect = slot.srcRect ?: continue
      if (MangaPagePipeline.getCachedTile(ref.sourceId, slot.logicalPage, slot.tileIndex) != null) continue
      val prio = 500 + kotlin.math.abs(offset) * 10 + if (offset < 0) 3 else 0
      MangaPagePipeline.loadTileAsync(ref, slot.logicalPage, rect, slot.tileIndex, cachedDecodeW, prio) {}
    }
  }

  private fun scheduleControlledMeasure() {
    if (!layoutPostQueued && isAttachedToWindow) {
      layoutPostQueued = true
      post(layoutRunnable)
    }
  }

  private fun forceMeasureChildren() {
    if (!isAttachedToWindow || disposed) return
    val pagerRv = pagedView?.getChildAt(0) as? RecyclerView
    if (isInLayout || webtoonList?.isComputingLayout == true || pagerRv?.isComputingLayout == true) {
      scheduleControlledMeasure()
      return
    }
    val w = width
    val h = height
    if (w > 0 && h > 0) {
      measure(
        MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
      )
      layout(left, top, right, bottom)
      pagedView?.requestTransform()
    }
  }

  private fun onPageChangedInternal(
    page: Int,
    total: Int,
    cacheHit: Boolean,
    decodeMs: Long,
    forceEmit: Boolean,
  ) {
    val markRead = total > 0 && page + 1 >= total
    if (markRead && chapterId.isNotBlank()) {
      reachedEndChapterId = chapterId
    }
    recordNativeProgressIfValid(page, total, markRead)
    maybePrefetchNextChapter(page, total)

    if (!hudVisible && !forceEmit) {
      // Zero-bridge hot path while reading with HUD hidden
      hasUnsyncedNativeProgress = true
      return
    }
    emitPageChange(page, total, cacheHit, decodeMs, force = forceEmit)
    hasUnsyncedNativeProgress = false
  }

  private fun recordNativeProgressIfValid(page: Int, total: Int, markRead: Boolean) {
    if (seriesId.isNotBlank() && chapterId.isNotBlank() && total > 0) {
      NativeStateStore.recordReaderProgress(
        seriesId = seriesId,
        seriesTitle = seriesTitle,
        chapterId = chapterId,
        chapterTitle = chapterTitle,
        chapterIndex = chapterIndex,
        page = page,
        total = total,
        markRead = markRead || (reachedEndChapterId == chapterId && chapterId.isNotBlank()),
      )
    }
  }

  private fun syncProgressToNative(forceFlush: Boolean) {
    val ref = sourceRef
    if (ref != null && ref.pageCount > 0) {
      val markRead = (currentPage + 1 >= ref.pageCount) || (reachedEndChapterId == chapterId && chapterId.isNotBlank())
      recordNativeProgressIfValid(currentPage, ref.pageCount, markRead)
    }
    if (forceFlush) {
      NativeStateStore.flushNow()
    }
  }

  private fun maybePrefetchNextChapter(page: Int, total: Int) {
    if (!hasNextChapter || nextChapterPath.isBlank() || total <= 0) return
    if (page < (total - 2).coerceAtLeast(0)) return
    if (prefetchedNextChapterPath == nextChapterPath) return
    prefetchedNextChapterPath = nextChapterPath
    MangaPagePipeline.prefetchNextChapter(
      context.applicationContext,
      nextChapterPath,
      cachedDecodeW,
      cachedDecodeH,
    )
  }

  private fun logicalToAdapterPos(logical: Int, total: Int): Int {
    return if (readingMode == "rtl") (total - 1 - logical).coerceIn(0, total - 1)
    else logical.coerceIn(0, total - 1)
  }

  private fun adapterToLogicalPos(adapterPos: Int, total: Int): Int {
    return if (readingMode == "rtl") (total - 1 - adapterPos).coerceIn(0, total - 1)
    else adapterPos.coerceIn(0, total - 1)
  }

  private inner class PagedHolder(val pageView: ZoomablePageView) : RecyclerView.ViewHolder(pageView)

  private inner class PagedAdapter(private val ref: RefCountedSource) : RecyclerView.Adapter<PagedHolder>() {
    override fun getItemCount(): Int = ref.pageCount

    private fun resetPageTransform(view: View) {
      view.alpha = 1f
      view.scaleX = 1f
      view.scaleY = 1f
      view.translationX = 0f
      view.translationZ = 0f
    }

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
      resetPageTransform(holder.pageView)
      val logical = adapterToLogicalPos(position, ref.pageCount)
      holder.pageView.setLoadingPlaceholder(logical)
      val cached = MangaPagePipeline.getCached(ref.sourceId, logical)
      if (cached != null && !cached.isRecycled) {
        holder.pageView.setBitmap(logical, cached)
        return
      }
      MangaPagePipeline.loadPageAsync(ref, logical, cachedDecodeW, cachedDecodeH, priority = 0) { decoded ->
        if (decoded == null) return@loadPageAsync
        mainHandler.post {
          if (disposed || sourceRef !== ref) return@post
          if (!decoded.bitmap.isRecycled && holder.pageView.boundPageIndex == logical) {
            holder.pageView.setBitmap(logical, decoded.bitmap)
          }
        }
      }
    }

    override fun onViewRecycled(holder: PagedHolder) {
      super.onViewRecycled(holder)
      holder.pageView.cancelAnimations()
      resetPageTransform(holder.pageView)
    }
  }

  private inner class WebtoonHolder(val img: ImageView) : RecyclerView.ViewHolder(img) {
    var boundPage: Int = -1
    var boundTileIndex: Int = -1
    var boundTileCount: Int = 1
  }

  private inner class WebtoonFooterHolder(
    root: LinearLayout,
    val kickerView: TextView,
    val titleView: TextView,
    val actionBtn: TextView,
  ) : RecyclerView.ViewHolder(root)

  private inner class WebtoonAdapter(private val ref: RefCountedSource) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private val TYPE_PAGE = 0
    private val TYPE_FOOTER = 1

    val tileModel = WebtoonTileModel(ref.pageCount)

    private val dp = resources.displayMetrics.density
    private val nextBtnBg = GradientDrawable().apply {
      setColor(Color.parseColor("#E11D2E"))
      cornerRadius = 4f * dp
    }
    private val endBtnBg = GradientDrawable().apply {
      setColor(Color.parseColor("#18181D"))
      setStroke((1 * dp).toInt().coerceAtLeast(1), Color.parseColor("#33FFFFFF"))
      cornerRadius = 4f * dp
    }

    override fun getItemCount(): Int = tileModel.slotCount() + 1

    override fun getItemViewType(position: Int): Int = if (position < tileModel.slotCount()) TYPE_PAGE else TYPE_FOOTER

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
      if (viewType == TYPE_FOOTER) {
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
          (cachedScreenW / 0.707f).toInt(),
        )
      }
      return WebtoonHolder(iv)
    }

    override fun onBindViewHolder(
      holder: RecyclerView.ViewHolder,
      position: Int,
      payloads: MutableList<Any>,
    ) {
      if (payloads.isNotEmpty() && holder is WebtoonHolder && position < tileModel.slotCount()) {
        val slot = tileModel.slotAt(position)
        val screenW = cachedScreenW
        val estH = computeSlotHeight(slot, screenW)
        updateHeightInPlace(holder.img, estH)
        return
      }
      onBindViewHolder(holder, position)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
      if (holder is WebtoonFooterHolder) {
        if (hasNextChapter) {
          holder.kickerView.text = "本卷已读完"
          holder.titleView.text = if (nextChapterTitle.isNotBlank()) nextChapterTitle else "下一卷"
          holder.titleView.visibility = View.VISIBLE
          holder.actionBtn.text = "继续阅读下一卷  →"
          holder.actionBtn.background = nextBtnBg
          holder.actionBtn.setOnClickListener {
            lastFooterClickMs = SystemClock.uptimeMillis()
            emitBoundaryStep(+1)
          }
        } else {
          holder.kickerView.text = "已是最后一卷"
          holder.titleView.visibility = View.GONE
          holder.actionBtn.text = "返回目录"
          holder.actionBtn.background = endBtnBg
          holder.actionBtn.setOnClickListener {
            lastFooterClickMs = SystemClock.uptimeMillis()
            emitBoundaryStep(0)
          }
        }
        return
      }
      if (holder !is WebtoonHolder) return
      if (position < 0 || position >= tileModel.slotCount()) return

      val slot = tileModel.slotAt(position)
      val logicalPage = slot.logicalPage
      val tileIndex = slot.tileIndex
      val tileCount = slot.tileCount

      holder.boundPage = logicalPage
      holder.boundTileIndex = tileIndex
      holder.boundTileCount = tileCount

      val screenW = cachedScreenW
      val estH = computeSlotHeight(slot, screenW)
      updateHeightInPlace(holder.img, estH)

      val srcRect = slot.srcRect
      if (srcRect != null) {
        val cachedTile = MangaPagePipeline.getCachedTile(ref.sourceId, logicalPage, tileIndex)
        if (cachedTile != null && !cachedTile.isRecycled) {
          applyWebtoonBitmap(holder, cachedTile, screenW)
          return
        }
        holder.img.setImageDrawable(null)
        MangaPagePipeline.loadTileAsync(ref, logicalPage, srcRect, tileIndex, cachedDecodeW, priority = 0) { decoded ->
          if (decoded == null) return@loadTileAsync
          mainHandler.post {
            if (disposed || sourceRef !== ref) return@post
            if (
              !decoded.bitmap.isRecycled &&
              holder.boundPage == logicalPage &&
              holder.boundTileIndex == tileIndex &&
              holder.boundTileCount == tileCount
            ) {
              applyWebtoonBitmap(holder, decoded.bitmap, screenW)
            }
          }
        }
      } else {
        val cached = MangaPagePipeline.getCached(ref.sourceId, logicalPage)
        if (cached != null && !cached.isRecycled) {
          applyWebtoonBitmap(holder, cached, screenW)
          return
        }
        holder.img.setImageDrawable(null)
        MangaPagePipeline.loadPageAsync(ref, logicalPage, cachedDecodeW, cachedDecodeH, priority = 0) { decoded ->
          if (decoded == null) return@loadPageAsync
          mainHandler.post {
            if (disposed || sourceRef !== ref) return@post
            if (
              !decoded.bitmap.isRecycled &&
              holder.boundPage == logicalPage &&
              holder.boundTileIndex == tileIndex &&
              holder.boundTileCount == tileCount
            ) {
              applyWebtoonBitmap(holder, decoded.bitmap, screenW)
            }
          }
        }
      }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
      super.onViewRecycled(holder)
      if (holder is WebtoonHolder) {
        holder.boundPage = -1
        holder.boundTileIndex = -1
        holder.boundTileCount = 1
        holder.img.setImageDrawable(null)
      }
    }

    private fun computeSlotHeight(slot: WebtoonSlot, screenW: Int): Int {
      val aspect = if (slot.srcRect != null) {
        slot.aspectRatio
      } else if (kotlin.math.abs(slot.aspectRatio - 0.707f) > 0.001f) {
        slot.aspectRatio
      } else {
        MangaPagePipeline.getAspectRatio(ref.source, slot.logicalPage)
      }.coerceIn(0.08f, 6.0f)
      return (screenW / aspect).toInt().coerceIn(80, 12000)
    }

    /**
     * IRON RULE: Always mutate lp.height in-place.
     * NEVER construct a new RecyclerView.LayoutParams (would wipe out mViewHolder -> NPE crash).
     */
    private fun updateHeightInPlace(view: View, targetHeight: Int) {
      val lp = view.layoutParams
      if (lp != null && lp.height != targetHeight) {
        lp.height = targetHeight
        view.layoutParams = lp
        scheduleControlledMeasure()
      }
    }

    private fun applyWebtoonBitmap(holder: WebtoonHolder, bmp: Bitmap, screenW: Int) {
      if (bmp.width > 0 && bmp.height > 0) {
        val exactH = (screenW.toFloat() * bmp.height.toFloat() / bmp.width.toFloat()).toInt().coerceIn(80, 12000)
        updateHeightInPlace(holder.img, exactH)
      }
      holder.img.setImageBitmap(bmp)
    }
  }

  private fun dispatchCenterTap() {
    val ref = sourceRef
    val total = ref?.pageCount ?: 0
    if (ref != null && total > 0) {
      val markRead = (currentPage + 1 >= total) || (reachedEndChapterId == chapterId && chapterId.isNotBlank())
      recordNativeProgressIfValid(currentPage, total, markRead)
    }
    lastReportedPage = currentPage
    hasUnsyncedNativeProgress = false

    val reactContext = context as? ReactContext ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(this)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    val autoRead = reachedEndChapterId
    dispatcher.dispatchEvent(SimpleMapEvent(surfaceId, id, "topCenterTap") {
      putInt("page", currentPage)
      putInt("total", total)
      putString("mode", readingMode)
      putString("autoReadChapterId", autoRead)
    })
  }

  private fun emitPageChange(page: Int, total: Int, cacheHit: Boolean, decodeMs: Long, force: Boolean = false) {
    if (!force && page == lastReportedPage) return
    lastReportedPage = page
    val reactContext = context as? ReactContext ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(this)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    val autoRead = reachedEndChapterId
    dispatcher.dispatchEvent(SimpleMapEvent(surfaceId, id, "topPageChange") {
      putInt("page", page)
      putInt("total", total)
      putBoolean("cacheHit", cacheHit)
      putDouble("decodeMs", decodeMs.toDouble())
      putString("autoReadChapterId", autoRead)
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

    val ref = sourceRef
    if (ref != null && ref.pageCount > 0) {
      val markRead = (delta > 0 && currentPage + 1 >= ref.pageCount) ||
        (currentPage + 1 >= ref.pageCount) ||
        (reachedEndChapterId == chapterId && chapterId.isNotBlank())
      if (markRead && chapterId.isNotBlank()) {
        reachedEndChapterId = chapterId
      }
      recordNativeProgressIfValid(currentPage, ref.pageCount, markRead)
      if (hasUnsyncedNativeProgress) {
        val hit = MangaPagePipeline.getCached(ref.sourceId, currentPage) != null
        emitPageChange(currentPage, ref.pageCount, hit, 0L, force = true)
        hasUnsyncedNativeProgress = false
      }
    }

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
