package com.de5des.justmanga.engine

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller

class ZoomablePageView(context: Context) : View(context) {
  var onCenterTap: (() -> Unit)? = null
  var onLeftTap: (() -> Unit)? = null
  var onRightTap: (() -> Unit)? = null

  var boundPageIndex: Int = -1
  private var bitmap: Bitmap? = null
  private var pageNumberHint: Int = 1

  fun isZoomed(): Boolean = userScale > 1.05f

  private val drawMatrix = Matrix()
  private var baseScale = 1f
  private var userScale = 1f
  private var transX = 0f
  private var transY = 0f
  private val minScale = 1f
  private val maxScale = 4.0f

  private var lastTouchX = 0f
  private var lastTouchY = 0f
  private var isDragging = false
  private var zoomAnim: ValueAnimator? = null

  private val flingScroller = OverScroller(context)
  private var isFlinging = false
  private val flingRunnable = object : Runnable {
    override fun run() {
      if (!flingScroller.computeScrollOffset()) {
        isFlinging = false
        return
      }
      transX = flingScroller.currX.toFloat()
      transY = flingScroller.currY.toFloat()
      clampTranslation()
      updateMatrix()
      invalidate()
      if (!flingScroller.isFinished) {
        postOnAnimation(this)
      } else {
        isFlinging = false
      }
    }
  }

  private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = Color.parseColor("#3A3A3A")
    textAlign = Paint.Align.CENTER
  }

  private val scaleDetector = ScaleGestureDetector(
    context,
    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
      override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
        cancelAnimations()
        return true
      }

      override fun onScale(detector: ScaleGestureDetector): Boolean {
        cancelAnimations()
        val factor = detector.scaleFactor
        val nextScale = (userScale * factor).coerceIn(minScale, maxScale)
        val delta = nextScale / userScale
        if (delta != 1f) {
          userScale = nextScale
          val fx = detector.focusX
          val fy = detector.focusY
          transX = fx - (fx - transX) * delta
          transY = fy - (fy - transY) * delta
          clampTranslation()
          updateMatrix()
          invalidate()
        }
        return true
      }
    }
  )

  private val gestureDetector = GestureDetector(
    context,
    object : GestureDetector.SimpleOnGestureListener() {
      override fun onDown(e: MotionEvent): Boolean {
        cancelFling()
        return true
      }

      override fun onDoubleTap(e: MotionEvent): Boolean {
        cancelFling()
        if (userScale > 1.25f) {
          animateZoomTo(1f, width * 0.5f, height * 0.5f, resetCenter = true)
        } else {
          animateZoomTo(2.35f, e.x, e.y, resetCenter = false)
        }
        return true
      }

      override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        if (userScale > 1.05f) {
          onCenterTap?.invoke()
          return true
        }
        val w = width.toFloat().coerceAtLeast(1f)
        val ratio = e.x / w
        when {
          ratio < 0.28f -> onLeftTap?.invoke()
          ratio > 0.72f -> onRightTap?.invoke()
          else -> onCenterTap?.invoke()
        }
        return true
      }

      override fun onFling(
        e1: MotionEvent?,
        e2: MotionEvent,
        velocityX: Float,
        velocityY: Float,
      ): Boolean {
        if (userScale <= 1.03f || scaleDetector.isInProgress) return false
        val bmp = bitmap ?: return false
        if (bmp.isRecycled || width <= 0 || height <= 0) return false

        val totalScale = baseScale * userScale
        val contentW = bmp.width * totalScale
        val contentH = bmp.height * totalScale

        val minX: Int
        val maxX: Int
        if (contentW <= width) {
          val cx = ((width - contentW) * 0.5f).toInt()
          minX = cx
          maxX = cx
        } else {
          minX = (width - contentW).toInt()
          maxX = 0
        }

        val minY: Int
        val maxY: Int
        if (contentH <= height) {
          val cy = ((height - contentH) * 0.5f).toInt()
          minY = cy
          maxY = cy
        } else {
          minY = (height - contentH).toInt()
          maxY = 0
        }

        if (minX >= maxX && minY >= maxY) return false

        cancelAnimations()
        flingScroller.fling(
          transX.toInt(),
          transY.toInt(),
          velocityX.toInt(),
          velocityY.toInt(),
          minX,
          maxX,
          minY,
          maxY,
        )
        isFlinging = true
        postOnAnimation(flingRunnable)
        return true
      }
    }
  )

  fun setLoadingPlaceholder(pageIndex: Int) {
    boundPageIndex = pageIndex
    pageNumberHint = pageIndex + 1
    bitmap = null
    resetZoomInternal()
    invalidate()
  }

  fun setBitmap(pageIndex: Int, bmp: Bitmap) {
    if (boundPageIndex != pageIndex) return
    bitmap = bmp
    resetZoomInternal()
    invalidate()
  }

  fun resetZoom() {
    cancelAnimations()
    resetZoomInternal()
    invalidate()
  }

  fun cancelAnimations() {
    zoomAnim?.cancel()
    zoomAnim = null
    cancelFling()
  }

  private fun cancelFling() {
    if (isFlinging || !flingScroller.isFinished) {
      flingScroller.forceFinished(true)
      isFlinging = false
      removeCallbacks(flingRunnable)
    }
  }

  private fun animateZoomTo(targetScale: Float, focusX: Float, focusY: Float, resetCenter: Boolean) {
    val bmp = bitmap ?: return
    if (bmp.isRecycled) return
    cancelAnimations()
    val startScale = userScale
    val startX = transX
    val startY = transY

    val endX: Float
    val endY: Float
    if (resetCenter) {
      val scaledW = bmp.width * baseScale
      val scaledH = bmp.height * baseScale
      endX = (width - scaledW) * 0.5f
      endY = (height - scaledH) * 0.5f
    } else {
      val delta = targetScale / startScale
      val totalScale = baseScale * targetScale
      val contentW = bmp.width * totalScale
      val contentH = bmp.height * totalScale
      val rawX = focusX - (focusX - startX) * delta
      val rawY = focusY - (focusY - startY) * delta
      endX = if (contentW <= width) (width - contentW) * 0.5f else rawX.coerceIn(width - contentW, 0f)
      endY = if (contentH <= height) (height - contentH) * 0.5f else rawY.coerceIn(height - contentH, 0f)
    }

    zoomAnim = ValueAnimator.ofFloat(0f, 1f).apply {
      duration = 200L
      interpolator = DecelerateInterpolator(2.2f)
      addUpdateListener { anim ->
        val t = anim.animatedValue as Float
        userScale = startScale + (targetScale - startScale) * t
        transX = startX + (endX - startX) * t
        transY = startY + (endY - startY) * t
        updateMatrix()
        invalidate()
      }
      start()
    }
  }

  private fun resetZoomInternal() {
    cancelAnimations()
    userScale = 1f
    val bmp = bitmap
    if (bmp == null || bmp.isRecycled || width <= 0 || height <= 0) {
      baseScale = 1f
      transX = 0f
      transY = 0f
      drawMatrix.reset()
      return
    }
    val sx = width.toFloat() / bmp.width.toFloat()
    val sy = height.toFloat() / bmp.height.toFloat()
    baseScale = minOf(sx, sy)
    val scaledW = bmp.width * baseScale
    val scaledH = bmp.height * baseScale
    transX = (width - scaledW) * 0.5f
    transY = (height - scaledH) * 0.5f
    updateMatrix()
  }

  private fun clampTranslation() {
    val bmp = bitmap ?: return
    if (bmp.isRecycled) return
    val totalScale = baseScale * userScale
    val contentW = bmp.width * totalScale
    val contentH = bmp.height * totalScale

    transX = if (contentW <= width) {
      (width - contentW) * 0.5f
    } else {
      transX.coerceIn(width - contentW, 0f)
    }

    transY = if (contentH <= height) {
      (height - contentH) * 0.5f
    } else {
      transY.coerceIn(height - contentH, 0f)
    }
  }

  private fun updateMatrix() {
    drawMatrix.reset()
    val totalScale = baseScale * userScale
    drawMatrix.postScale(totalScale, totalScale)
    drawMatrix.postTranslate(transX, transY)
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    resetZoomInternal()
  }

  override fun onDetachedFromWindow() {
    cancelAnimations()
    super.onDetachedFromWindow()
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    canvas.drawColor(Color.BLACK)
    val bmp = bitmap
    if (bmp != null && !bmp.isRecycled) {
      canvas.drawBitmap(bmp, drawMatrix, bmpPaint)
    } else {
      hintPaint.textSize = 18f * resources.displayMetrics.density
      canvas.drawText("$pageNumberHint", width * 0.5f, height * 0.5f, hintPaint)
    }
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    scaleDetector.onTouchEvent(event)
    gestureDetector.onTouchEvent(event)

    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        cancelFling()
        lastTouchX = event.x
        lastTouchY = event.y
        isDragging = true
        if (userScale > 1.03f) {
          parent?.requestDisallowInterceptTouchEvent(true)
        }
      }
      MotionEvent.ACTION_POINTER_DOWN -> {
        cancelFling()
        parent?.requestDisallowInterceptTouchEvent(true)
      }
      MotionEvent.ACTION_MOVE -> {
        if (!scaleDetector.isInProgress && isDragging && userScale > 1.03f && event.pointerCount == 1) {
          val dx = event.x - lastTouchX
          val dy = event.y - lastTouchY
          lastTouchX = event.x
          lastTouchY = event.y

          val prevX = transX
          transX += dx
          transY += dy
          clampTranslation()
          updateMatrix()
          invalidate()

          // Release horizontal swipe to ViewPager2 when already hitting left/right edge
          val hitHorizontalEdge = (transX == prevX) && kotlin.math.abs(dx) > kotlin.math.abs(dy)
          parent?.requestDisallowInterceptTouchEvent(!hitHorizontalEdge)
        } else if (scaleDetector.isInProgress || event.pointerCount >= 2) {
          parent?.requestDisallowInterceptTouchEvent(true)
        }
      }
      MotionEvent.ACTION_POINTER_UP -> {
        if (event.pointerCount == 2) {
          val remainIndex = if (event.actionIndex == 0) 1 else 0
          lastTouchX = event.getX(remainIndex)
          lastTouchY = event.getY(remainIndex)
        }
      }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
        isDragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
      }
    }
    return true
  }
}
