package com.de5des.justmanga.engine

import android.graphics.Rect
import kotlin.math.abs

/**
 * Represents either a normal single-image webtoon page (`srcRect == null`) or one vertical
 * slice of an ultra-tall webtoon strip (`srcRect != null`).
 */
data class WebtoonSlot(
  val logicalPage: Int,
  val tileIndex: Int,
  val tileCount: Int,
  val srcRect: Rect?, // null means normal single-image page
  val aspectRatio: Float, // slot width / slot height
  val srcTop: Int = 0,
  val srcBottom: Int = 0,
  val rawWidth: Int = 0,
  val rawHeight: Int = 0,
)

/**
 * Maintains bidirectional mapping between logical comic pages (`0 until pageCount`) and
 * RecyclerView adapter slots, splitting ultra-tall webtoon strips into crisp <=2048px vertical
 * tiles decoded via [android.graphics.BitmapRegionDecoder].
 */
class WebtoonTileModel @JvmOverloads constructor(
  val pageCount: Int,
  private val rectFactory: (left: Int, top: Int, right: Int, bottom: Int) -> Rect? = { l, t, r, b ->
    Rect(l, t, r, b)
  },
) {
  private val safePageCount = pageCount.coerceAtLeast(0)
  private val pageSlots: Array<List<WebtoonSlot>> = Array(safePageCount) { page ->
    listOf(
      WebtoonSlot(
        logicalPage = page,
        tileIndex = 0,
        tileCount = 1,
        srcRect = null,
        aspectRatio = DEFAULT_ASPECT_RATIO,
      )
    )
  }
  private val pageRawW = IntArray(safePageCount)
  private val pageRawH = IntArray(safePageCount)
  private val pageStartPos = IntArray(safePageCount + 1) { it }
  private val flatSlots = ArrayList<WebtoonSlot>(safePageCount).apply {
    for (p in 0 until safePageCount) {
      add(pageSlots[p][0])
    }
  }

  /**
   * Updates the real pixel dimensions `(rawW, rawH)` of [logicalPage].
   *
   * If `rawH > 4096 || (rawW > 0 && rawH / rawW > 3.5f)` (and `rawH > MAX_TILE_HEIGHT_PX`),
   * splits `[0, rawH)` into consecutive `<= 2048px` vertical tiles with exact aspect ratios.
   * Otherwise updates the single slot's exact aspect ratio.
   *
   * @return `true` if the model changed (slot count or aspect ratio updated).
   */
  @Synchronized
  fun updatePageDimensions(logicalPage: Int, rawW: Int, rawH: Int): Boolean {
    if (logicalPage !in 0 until safePageCount || rawW <= 0 || rawH <= 0) return false
    if (pageRawW[logicalPage] == rawW && pageRawH[logicalPage] == rawH) return false

    val ratio = rawH.toFloat() / rawW.toFloat()
    val shouldTile = (rawH > LONG_STRIP_HEIGHT_THRESHOLD || ratio > LONG_STRIP_RATIO_THRESHOLD) &&
      rawH > MAX_TILE_HEIGHT_PX

    val newSlots: List<WebtoonSlot> = if (shouldTile) {
      val tileCount = ((rawH + MAX_TILE_HEIGHT_PX - 1) / MAX_TILE_HEIGHT_PX).coerceAtLeast(1)
      val list = ArrayList<WebtoonSlot>(tileCount)
      var top = 0
      var tileIdx = 0
      while (top < rawH) {
        val bottom = minOf(top + MAX_TILE_HEIGHT_PX, rawH)
        val tileH = (bottom - top).coerceAtLeast(1)
        list.add(
          WebtoonSlot(
            logicalPage = logicalPage,
            tileIndex = tileIdx,
            tileCount = tileCount,
            srcRect = rectFactory(0, top, rawW, bottom),
            aspectRatio = rawW.toFloat() / tileH.toFloat(),
            srcTop = top,
            srcBottom = bottom,
            rawWidth = rawW,
            rawHeight = rawH,
          )
        )
        top = bottom
        tileIdx++
      }
      list
    } else {
      listOf(
        WebtoonSlot(
          logicalPage = logicalPage,
          tileIndex = 0,
          tileCount = 1,
          srcRect = null,
          aspectRatio = rawW.toFloat() / rawH.toFloat(),
          srcTop = 0,
          srcBottom = rawH,
          rawWidth = rawW,
          rawHeight = rawH,
        )
      )
    }

    val oldSlots = pageSlots[logicalPage]
    pageRawW[logicalPage] = rawW
    pageRawH[logicalPage] = rawH

    if (slotsEquivalent(oldSlots, newSlots)) {
      return false
    }

    pageSlots[logicalPage] = newSlots
    rebuildIndex()
    return true
  }

  @Synchronized
  fun slotCount(): Int = flatSlots.size

  @Synchronized
  fun slotAt(adapterPos: Int): WebtoonSlot {
    if (flatSlots.isEmpty()) {
      return WebtoonSlot(
        logicalPage = 0,
        tileIndex = 0,
        tileCount = 1,
        srcRect = null,
        aspectRatio = DEFAULT_ASPECT_RATIO,
      )
    }
    return flatSlots[adapterPos.coerceIn(0, flatSlots.lastIndex)]
  }

  @Synchronized
  fun firstAdapterPosForPage(logicalPage: Int): Int {
    if (safePageCount == 0) return 0
    val clamped = logicalPage.coerceIn(0, safePageCount - 1)
    return pageStartPos[clamped]
  }

  @Synchronized
  fun logicalPageAt(adapterPos: Int): Int {
    if (flatSlots.isEmpty()) return 0
    return flatSlots[adapterPos.coerceIn(0, flatSlots.lastIndex)].logicalPage
  }

  @Synchronized
  fun snapshotSlots(): List<WebtoonSlot> = ArrayList(flatSlots)

  private fun rebuildIndex() {
    flatSlots.clear()
    var cursor = 0
    for (p in 0 until safePageCount) {
      pageStartPos[p] = cursor
      val list = pageSlots[p]
      flatSlots.addAll(list)
      cursor += list.size
    }
    pageStartPos[safePageCount] = cursor
  }

  private fun slotsEquivalent(a: List<WebtoonSlot>, b: List<WebtoonSlot>): Boolean {
    if (a.size != b.size) return false
    for (i in a.indices) {
      val sa = a[i]
      val sb = b[i]
      if (sa.tileIndex != sb.tileIndex || sa.tileCount != sb.tileCount) return false
      if ((sa.srcRect == null) != (sb.srcRect == null)) return false
      if (sa.srcTop != sb.srcTop || sa.srcBottom != sb.srcBottom) return false
      if (abs(sa.aspectRatio - sb.aspectRatio) > 1e-4f) return false
    }
    return true
  }

  companion object {
    const val DEFAULT_ASPECT_RATIO = 0.707f
    const val MAX_TILE_HEIGHT_PX = 2048
    const val LONG_STRIP_HEIGHT_THRESHOLD = 4096
    const val LONG_STRIP_RATIO_THRESHOLD = 3.5f
  }
}
