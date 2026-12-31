package com.de5des.justmanga

import com.facebook.react.uimanager.SimpleViewManager
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.annotations.ReactProp

class MangaReaderViewManager : SimpleViewManager<MangaReaderView>() {
  override fun getName(): String = "MangaReaderView"

  override fun createViewInstance(reactContext: ThemedReactContext): MangaReaderView {
    return MangaReaderView(reactContext)
  }

  @ReactProp(name = "chapterPath")
  fun setChapterPath(view: MangaReaderView, path: String?) {
    view.queueChapterPath(path.orEmpty())
  }

  @ReactProp(name = "readingMode")
  fun setReadingMode(view: MangaReaderView, mode: String?) {
    view.queueReadingMode(mode ?: "webtoon")
  }

  @ReactProp(name = "initialPage", defaultInt = 0)
  fun setInitialPage(view: MangaReaderView, page: Int) {
    view.queueInitialPage(page)
  }

  @ReactProp(name = "jumpSpec")
  fun setJumpSpec(view: MangaReaderView, spec: String?) {
    if (spec.isNullOrBlank()) return
    val parts = spec.split(':')
    if (parts.size == 2) {
      val page = parts[0].toIntOrNull() ?: return
      val nonce = parts[1].toIntOrNull() ?: return
      view.queueJumpRequest(page, nonce)
    }
  }

  @ReactProp(name = "volumeKeys", defaultBoolean = true)
  fun setVolumeKeys(view: MangaReaderView, enabled: Boolean) {
    MangaReaderKeyBus.volumePagingEnabled = enabled
  }

  @ReactProp(name = "hasNextChapter", defaultBoolean = false)
  fun setHasNextChapter(view: MangaReaderView, hasNext: Boolean) {
    view.queueHasNextChapter(hasNext)
  }

  @ReactProp(name = "nextChapterTitle")
  fun setNextChapterTitle(view: MangaReaderView, title: String?) {
    view.queueNextChapterTitle(title.orEmpty())
  }

  @ReactProp(name = "hasPrevChapter", defaultBoolean = false)
  fun setHasPrevChapter(view: MangaReaderView, hasPrev: Boolean) {
    view.queueHasPrevChapter(hasPrev)
  }

  @ReactProp(name = "hudVisible", defaultBoolean = false)
  fun setHudVisible(view: MangaReaderView, visible: Boolean) {
    view.queueHudVisible(visible)
  }

  @ReactProp(name = "seriesId")
  fun setSeriesId(view: MangaReaderView, id: String?) {
    view.queueSeriesId(id.orEmpty())
  }

  @ReactProp(name = "seriesTitle")
  fun setSeriesTitle(view: MangaReaderView, title: String?) {
    view.queueSeriesTitle(title.orEmpty())
  }

  @ReactProp(name = "chapterId")
  fun setChapterId(view: MangaReaderView, id: String?) {
    view.queueChapterId(id.orEmpty())
  }

  @ReactProp(name = "chapterTitle")
  fun setChapterTitle(view: MangaReaderView, title: String?) {
    view.queueChapterTitle(title.orEmpty())
  }

  @ReactProp(name = "chapterIndex", defaultInt = 0)
  fun setChapterIndex(view: MangaReaderView, index: Int) {
    view.queueChapterIndex(index)
  }

  @ReactProp(name = "nextChapterPath")
  fun setNextChapterPath(view: MangaReaderView, path: String?) {
    view.queueNextChapterPath(path.orEmpty())
  }

  override fun onAfterUpdateTransaction(view: MangaReaderView) {
    super.onAfterUpdateTransaction(view)
    view.commitProps()
  }

  override fun onDropViewInstance(view: MangaReaderView) {
    view.dispose()
    super.onDropViewInstance(view)
  }

  override fun getExportedCustomDirectEventTypeConstants(): MutableMap<String, Any> {
    return hashMapOf(
      "topCenterTap" to hashMapOf("registrationName" to "onCenterTap"),
      "topPageChange" to hashMapOf("registrationName" to "onPageChange"),
      "topChapterLoaded" to hashMapOf("registrationName" to "onChapterLoaded"),
      "topBoundaryStep" to hashMapOf("registrationName" to "onBoundaryStep"),
    )
  }
}
