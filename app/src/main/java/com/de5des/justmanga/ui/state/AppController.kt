package com.de5des.justmanga.ui.state

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.de5des.justmanga.BuildConfig
import com.de5des.justmanga.data.AppGateway
import com.de5des.justmanga.data.LibraryFilter
import com.de5des.justmanga.data.LibraryViewMode
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.PersistedData
import com.de5des.justmanga.data.ProgressEntry
import com.de5des.justmanga.data.ReadMode
import com.de5des.justmanga.data.ScrapedMeta
import com.de5des.justmanga.data.Screen
import com.de5des.justmanga.data.SeriesItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class AppUiState(
    val screen: Screen = Screen.Library,
    val bootstrapped: Boolean = false,
    val configLoaded: Boolean = false,
    val hasAllFiles: Boolean = false,
    val defaultLibraryDir: String = "/storage/emulated/0/Just Manga",
    val libraryDir: String = "/storage/emulated/0/Just Manga",
    val libraryDirInput: String = "/storage/emulated/0/Just Manga",
    val libraryExists: Boolean = false,
    val scanning: Boolean = false,

    // Library, search, filters & detail
    val series: List<SeriesItem> = emptyList(),
    val viewMode: LibraryViewMode = LibraryViewMode.Grid,
    val filterStatus: LibraryFilter = LibraryFilter.All,
    val filterGenre: String = "",
    val searchOpen: Boolean = false,
    val searchQuery: String = "",
    val selectedSeriesId: String = "",
    val summaryExpanded: Boolean = false,
    val dirEditorOpen: Boolean = false,
    val scrollHomeTopNonce: Long = 0L,

    // Preferences, progress & scraped metadata
    val defaultMode: ReadMode = ReadMode.Rtl,
    val volumeKeys: Boolean = true,
    val progress: List<ProgressEntry> = emptyList(),
    val readChapters: Set<String> = emptySet(),
    val scrapedList: List<ScrapedMeta> = emptyList(),
    val scrapedById: Map<String, ScrapedMeta> = emptyMap(),

    // Scraper status
    val scrapeBusy: Boolean = false,
    val scrapeSeriesId: String = "",
    val scrapeAllActive: Boolean = false,
    val scrapeAllIndex: Int = 0,
    val scrapeAllOk: Int = 0,
    val scrapeAllTotal: Int = 0,

    // Update check status
    val updateChecking: Boolean = false,
    val updateModalOpen: Boolean = false,
    val ignoredVersionCode: Long = 0L,
    val lastUpdateCheckAt: Long = 0L,
    val latestVersionCode: Long = 0L,
    val latestVersionName: String = "",
    val latestNotes: String = "",
    val latestReleaseUrl: String = "",
    val latestApkUrl: String = "",

    // Reader session & interactive scrubber
    val readerSeriesId: String = "",
    val readerChapterIndex: Int = 0,
    val readerChapterPath: String = "",
    val readerChapterTitle: String = "",
    val readerMode: ReadMode = ReadMode.Rtl,
    val readerInitialPage: Int = 0,
    val readerPage: Int = 0,
    val readerTotal: Int = 0,
    val readerHud: Boolean = false,
    val readerJumpPage: Int = 0,
    val readerJumpNonce: Int = 0,

    // Transient toast feedback
    val toast: String = "",
    val toastNonce: Long = 0L,
) {
    fun hasPendingUpdate(currentVersionCode: Long = BuildConfig.APP_VERSION_CODE): Boolean {
        return latestVersionCode > currentVersionCode &&
            latestVersionCode != ignoredVersionCode &&
            latestVersionName.isNotEmpty()
    }

    fun selectedSeries(): SeriesItem? = series.firstOrNull { it.id == selectedSeriesId }
    fun readerSeries(): SeriesItem? = series.firstOrNull { it.id == readerSeriesId }
    fun progressFor(seriesId: String): ProgressEntry? = progress.firstOrNull { it.seriesId == seriesId }
}

/**
 * Deterministic application state controller decoupled from Android ViewModel internals so every
 * user journey can be thoroughly exercised in pure JVM unit tests.
 */
class AppController(
    private val gateway: AppGateway,
    private val scope: CoroutineScope,
    private val currentVersionCode: Long = BuildConfig.APP_VERSION_CODE,
    private val toastDurationMs: Long = 2400L,
) {
    companion object {
        const val UPDATE_THROTTLE_MS = 86_400_000L
    }

    private val _state = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var scrapeJob: Job? = null
    private var updateJob: Job? = null
    private var toastJob: Job? = null

    fun bootstrap() {
        if (_state.value.bootstrapped) return
        scope.launch {
            val payload = try {
                gateway.bootstrap(_state.value.libraryDir)
            } catch (_: Exception) {
                return@launch
            }

            val parsedSaved = if (payload.stateRaw.isNotEmpty()) {
                MangaModelHelpers.parsePersistedData(payload.stateRaw) ?: return@launch
            } else {
                null
            }

            val prev = _state.value
            val defaultDir = payload.status.defaultLibraryDir.ifBlank { prev.defaultLibraryDir }
            val resolvedLibDir = when {
                parsedSaved != null && parsedSaved.libraryDir.isNotBlank() -> parsedSaved.libraryDir
                prev.libraryDir == prev.defaultLibraryDir || prev.libraryDir.isBlank() -> defaultDir
                else -> prev.libraryDir
            }
            val scrapedList = parsedSaved?.scraped ?: prev.scrapedList
            val cachedLib = payload.cachedLibrary
            val useCached = cachedLib != null &&
                (cachedLib.fromCache || cachedLib.series.isNotEmpty()) &&
                (cachedLib.rootPath.isEmpty() || cachedLib.rootPath == resolvedLibDir)

            val volumeEnabled = parsedSaved?.volumeKeys ?: prev.volumeKeys
            gateway.setVolumeKeysEnabled(volumeEnabled)

            _state.update { s ->
                s.copy(
                    bootstrapped = true,
                    configLoaded = true,
                    hasAllFiles = payload.status.hasAllFilesAccess,
                    defaultLibraryDir = defaultDir,
                    libraryDir = resolvedLibDir,
                    libraryDirInput = resolvedLibDir,
                    defaultMode = parsedSaved?.defaultMode ?: s.defaultMode,
                    volumeKeys = volumeEnabled,
                    progress = parsedSaved?.progress ?: s.progress,
                    readChapters = (parsedSaved?.readChapters ?: emptyList()).toSet(),
                    scrapedList = scrapedList,
                    scrapedById = scrapedList.associateBy { it.seriesId },
                    lastUpdateCheckAt = parsedSaved?.lastUpdateCheckAt ?: s.lastUpdateCheckAt,
                    latestVersionCode = parsedSaved?.latestVersionCode ?: s.latestVersionCode,
                    latestVersionName = parsedSaved?.latestVersionName ?: s.latestVersionName,
                    latestNotes = parsedSaved?.latestNotes ?: s.latestNotes,
                    latestReleaseUrl = parsedSaved?.latestReleaseUrl ?: s.latestReleaseUrl,
                    latestApkUrl = parsedSaved?.latestApkUrl ?: s.latestApkUrl,
                    libraryExists = if (useCached) cachedLib!!.exists else s.libraryExists,
                    series = if (useCached) cachedLib!!.series else s.series,
                )
            }

            val after = _state.value
            if (after.hasAllFiles) {
                triggerScan(forceFull = false, showSpinner = after.series.isEmpty())
            }

            val now = gateway.currentTimeMillis()
            if (!after.updateChecking && (after.lastUpdateCheckAt == 0L || now - after.lastUpdateCheckAt >= UPDATE_THROTTLE_MS)) {
                triggerUpdateCheck(manual = false)
            }
        }
    }

    fun onAppResume() {
        val s = _state.value
        if (!s.bootstrapped) return
        if (!s.hasAllFiles) {
            scope.launch {
                val status = try {
                    gateway.getStorageStatus()
                } catch (_: Exception) {
                    return@launch
                }
                val prevAccess = _state.value.hasAllFiles
                val defaultDir = status.defaultLibraryDir.ifBlank { _state.value.defaultLibraryDir }
                _state.update { cur ->
                    val nextLib = if (cur.libraryDir == cur.defaultLibraryDir || cur.libraryDir.isBlank()) {
                        defaultDir
                    } else {
                        cur.libraryDir
                    }
                    cur.copy(
                        hasAllFiles = status.hasAllFilesAccess,
                        defaultLibraryDir = defaultDir,
                        libraryDir = nextLib,
                        libraryDirInput = nextLib,
                    )
                }
                if (status.hasAllFilesAccess && _state.value.configLoaded && (!prevAccess || _state.value.series.isEmpty())) {
                    triggerScan(forceFull = true, showSpinner = true)
                }
            }
        } else if (s.screen == Screen.Library && s.configLoaded) {
            triggerScan(forceFull = false, showSpinner = false)
        }
    }

    fun onAppPause() {
        val s = _state.value
        if (!s.configLoaded) return
        if (s.screen == Screen.Reader) {
            if (s.readerHud) {
                recordReaderProgressInState()
                persistState()
            }
        } else {
            persistState()
        }
        scope.launch {
            gateway.flushState()
        }
    }

    fun requestAllFilesAccess() {
        gateway.openAllFilesAccessSettings()
    }

    fun scanNow() {
        triggerScan(forceFull = true, showSpinner = true)
    }

    private fun triggerScan(forceFull: Boolean, showSpinner: Boolean) {
        if (!_state.value.hasAllFiles) return
        val dir = _state.value.libraryDir
        scanJob?.cancel()
        if (showSpinner) {
            _state.update { it.copy(scanning = true) }
        }
        scanJob = scope.launch {
            val result = try {
                gateway.scanLibraryIncremental(dir, forceFull)
            } catch (e: Exception) {
                _state.update { it.copy(scanning = false) }
                showToast("扫描失败：${e.message ?: "未知错误"}")
                return@launch
            }
            _state.update { cur ->
                cur.copy(
                    scanning = false,
                    libraryExists = result.exists,
                    series = if (result.changed || forceFull) result.series else cur.series,
                )
            }
            queueNextAutoScrape()
        }
    }

    fun toggleViewMode() {
        _state.update { s ->
            s.copy(
                viewMode = if (s.viewMode == LibraryViewMode.Grid) LibraryViewMode.List else LibraryViewMode.Grid,
            )
        }
    }

    fun setFilterStatus(filter: LibraryFilter) {
        _state.update { s ->
            if (s.filterStatus == filter) s
            else s.copy(filterStatus = filter, filterGenre = "")
        }
    }

    fun setFilterGenre(genre: String) {
        _state.update { s ->
            val next = if (s.filterGenre == genre) "" else genre
            s.copy(filterGenre = next)
        }
    }

    fun resetHomeFilters() {
        _state.update { s ->
            s.copy(
                filterStatus = LibraryFilter.All,
                filterGenre = "",
                searchQuery = "",
            )
        }
    }

    fun scrollHomeTop() {
        _state.update { it.copy(scrollHomeTopNonce = it.scrollHomeTopNonce + 1L) }
    }

    fun toggleSearch() {
        _state.update { s ->
            val nextOpen = !s.searchOpen
            s.copy(
                searchOpen = nextOpen,
                searchQuery = if (nextOpen) s.searchQuery else "",
            )
        }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun clearSearch() {
        _state.update { it.copy(searchQuery = "") }
    }

    fun openSeries(seriesId: String) {
        _state.update {
            it.copy(
                selectedSeriesId = seriesId,
                summaryExpanded = false,
                screen = Screen.Detail,
            )
        }
    }

    fun resumeLatest() {
        val latest = _state.value.progress.firstOrNull() ?: return
        _state.update { it.copy(selectedSeriesId = latest.seriesId, summaryExpanded = false) }
        openChapterInternal(latest.seriesId, latest.chapterIndex, latest.page)
    }

    fun openSettings() {
        _state.update {
            it.copy(
                libraryDirInput = it.libraryDir,
                dirEditorOpen = false,
                screen = Screen.Settings,
            )
        }
    }

    fun toggleSummary() {
        _state.update { it.copy(summaryExpanded = !it.summaryExpanded) }
    }

    fun startOrContinue(seriesId: String) {
        val prog = _state.value.progressFor(seriesId)
        if (prog != null) {
            openChapterInternal(seriesId, prog.chapterIndex, prog.page)
        } else {
            openChapterInternal(seriesId, 0, 0)
        }
    }

    fun openChapter(seriesId: String, chapterIndex: Int) {
        val prog = _state.value.progressFor(seriesId)
        val startPage = if (prog != null && prog.chapterIndex == chapterIndex) prog.page else 0
        openChapterInternal(seriesId, chapterIndex, startPage)
    }

    private fun openChapterInternal(seriesId: String, chapterIndex: Int, startPage: Int) {
        val ser = _state.value.series.firstOrNull { it.id == seriesId } ?: return
        if (chapterIndex !in ser.chapters.indices) return
        val ch = ser.chapters[chapterIndex]
        val uiPage = startPage.coerceAtLeast(0)
        _state.update { s ->
            s.copy(
                readerSeriesId = ser.id,
                readerChapterIndex = chapterIndex,
                readerChapterPath = ch.path,
                readerChapterTitle = ch.title,
                readerMode = s.defaultMode,
                readerInitialPage = startPage,
                readerPage = uiPage,
                readerTotal = 0,
                readerHud = false,
                screen = Screen.Reader,
            )
        }
    }

    fun markChapterRead(chapterId: String, isRead: Boolean) {
        if (chapterId.isEmpty()) return
        _state.update { s ->
            val next = if (isRead) s.readChapters + chapterId else s.readChapters - chapterId
            s.copy(readChapters = next)
        }
        persistState()
        showToast(if (isRead) "已标记为已读" else "已恢复为未读")
    }

    fun markChaptersUpTo(seriesId: String, chapterIndex: Int) {
        val ser = _state.value.series.firstOrNull { it.id == seriesId } ?: return
        val toAdd = ser.chapters.take(chapterIndex + 1).mapNotNull { it.id.ifEmpty { null } }
        _state.update { s ->
            s.copy(readChapters = s.readChapters + toAdd)
        }
        persistState()
        showToast("已将本卷及之前标记为已读")
    }

    fun manualScrape(seriesId: String) {
        val s = _state.value
        if (s.scrapeBusy) return
        val ser = s.series.firstOrNull { it.id == seriesId } ?: return
        scrapeJob?.cancel()
        scrapeJob = scope.launch {
            runSingleScrape(ser, manual = true)
        }
    }

    fun startScrapeAll() {
        val s = _state.value
        if (s.series.isEmpty()) {
            showToast("当前书库没有可刮削的漫画")
            return
        }
        if (s.scrapeBusy || s.scrapeAllActive) return

        val snapshot = s.series.toList()
        scrapeJob?.cancel()
        scrapeJob = scope.launch {
            var okCount = 0
            _state.update {
                it.copy(
                    scrapeAllActive = true,
                    scrapeAllIndex = 0,
                    scrapeAllOk = 0,
                    scrapeAllTotal = snapshot.size,
                )
            }
            for ((idx, ser) in snapshot.withIndex()) {
                _state.update {
                    it.copy(
                        scrapeBusy = true,
                        scrapeSeriesId = ser.id,
                        scrapeAllIndex = idx,
                    )
                }
                val matched = runSingleScrape(ser, manual = false, batch = true)
                if (matched) okCount++
                _state.update { it.copy(scrapeAllOk = okCount) }
            }
            _state.update {
                it.copy(
                    scrapeBusy = false,
                    scrapeSeriesId = "",
                    scrapeAllActive = false,
                )
            }
            showToast("全部刮削完成：$okCount / ${snapshot.size} 部")
        }
    }

    private fun queueNextAutoScrape() {
        val s = _state.value
        if (s.scrapeBusy || s.scrapeAllActive) return
        val nextSer = s.series.firstOrNull { MangaModelHelpers.needsAutoScrape(it, s.scrapedById) } ?: return
        scrapeJob?.cancel()
        scrapeJob = scope.launch {
            var candidate: SeriesItem? = nextSer
            while (candidate != null && !_state.value.scrapeAllActive) {
                runSingleScrape(candidate, manual = false, batch = false)
                val cur = _state.value
                candidate = cur.series.firstOrNull { MangaModelHelpers.needsAutoScrape(it, cur.scrapedById) }
            }
        }
    }

    private suspend fun runSingleScrape(
        ser: SeriesItem,
        manual: Boolean,
        batch: Boolean = false,
    ): Boolean {
        _state.update { it.copy(scrapeBusy = true, scrapeSeriesId = ser.id) }
        val result = try {
            gateway.scrapeBangumi(ser.id, ser.title)
        } catch (_: Exception) {
            _state.update { it.copy(scrapeBusy = false, scrapeSeriesId = "") }
            if (manual) showToast("刮削失败，请检查网络")
            return false
        }
        _state.update { it.copy(scrapeBusy = false, scrapeSeriesId = "") }

        val targetId = result.seriesId.ifEmpty { ser.id }
        if (result.ok && targetId.isNotEmpty()) {
            val meta = ScrapedMeta(
                seriesId = targetId,
                bangumiId = result.bangumiId,
                title = result.title,
                author = result.author,
                summary = result.summary,
                genres = result.genres,
                coverUri = result.coverUri,
                attempted = true,
            )
            _state.update { cur ->
                val updated = MangaModelHelpers.upsertScraped(cur.scrapedList, meta)
                cur.copy(scrapedList = updated, scrapedById = updated.associateBy { it.seriesId })
            }
            persistState()
            if (manual) showToast("已从 Bangumi 同步漫画资料")
            return true
        } else {
            if (!manual && !batch && targetId.isNotEmpty()) {
                val miss = ScrapedMeta(seriesId = targetId, attempted = true)
                _state.update { cur ->
                    val updated = MangaModelHelpers.upsertScraped(cur.scrapedList, miss)
                    cur.copy(scrapedList = updated, scrapedById = updated.associateBy { it.seriesId })
                }
                persistState()
            } else if (manual) {
                showToast("Bangumi 未匹配到该漫画")
            }
            return false
        }
    }

    // ---- Reader callbacks & controls ----

    fun setReaderMode(mode: ReadMode) {
        _state.update { it.copy(readerMode = mode, defaultMode = mode) }
        persistState()
    }

    fun onReaderCenterTap(page: Int, total: Int, autoReadChapterId: String) {
        _state.update { s ->
            val nextTotal = if (total > 0) total else s.readerTotal
            val nextPage = if (total > 0 || page > 0) page else s.readerPage
            var nextRead = s.readChapters
            if (autoReadChapterId.isNotEmpty()) {
                nextRead = nextRead + autoReadChapterId
            } else if (nextTotal > 0 && nextPage + 1 >= nextTotal) {
                currentReaderChapterId(s)?.let { nextRead = nextRead + it }
            }
            s.copy(
                readerPage = nextPage,
                readerTotal = nextTotal,
                readChapters = nextRead,
                readerHud = !s.readerHud,
            )
        }
        if (_state.value.readerTotal > 0) {
            recordReaderProgressInState()
        }
    }

    fun onReaderChapterLoaded(pageCount: Int, page: Int) {
        _state.update { s ->
            var nextRead = s.readChapters
            if (pageCount > 0 && page + 1 >= pageCount) {
                currentReaderChapterId(s)?.let { nextRead = nextRead + it }
            }
            s.copy(
                readerTotal = pageCount,
                readerPage = page,
                readChapters = nextRead,
            )
        }
        recordReaderProgressInState()
        persistState()
    }

    fun onReaderPageChanged(page: Int, total: Int, autoReadChapterId: String) {
        _state.update { s ->
            val nextTotal = if (total > 0) total else s.readerTotal
            var nextRead = s.readChapters
            if (autoReadChapterId.isNotEmpty()) {
                nextRead = nextRead + autoReadChapterId
            } else if (nextTotal > 0 && page + 1 >= nextTotal) {
                currentReaderChapterId(s)?.let { nextRead = nextRead + it }
            }
            s.copy(
                readerPage = page,
                readerTotal = nextTotal,
                readChapters = nextRead,
            )
        }
        recordReaderProgressInState()
    }

    fun onReaderBoundaryStep(delta: Int) {
        if (delta == 0) {
            val hudWasOpen = _state.value.readerHud
            if (hudWasOpen) {
                recordReaderProgressInState()
                persistState()
            }
            _state.update { it.copy(readerHud = false, screen = Screen.Detail) }
            if (_state.value.configLoaded) {
                scope.launch {
                    gateway.flushState()
                    if (!hudWasOpen) syncProgressFromStore()
                }
            }
            return
        }

        val s = _state.value
        val ser = s.readerSeries() ?: return
        if (delta > 0 && s.readerChapterIndex in ser.chapters.indices) {
            val curChId = ser.chapters[s.readerChapterIndex].id
            if (curChId.isNotEmpty()) {
                _state.update { it.copy(readChapters = it.readChapters + curChId) }
            }
        }
        val nextIdx = s.readerChapterIndex + delta
        if (nextIdx in ser.chapters.indices) {
            val targetTitle = ser.chapters[nextIdx].title
            val startPage = if (delta < 0) -1 else 0
            openChapterInternal(ser.id, nextIdx, startPage)
            if (startPage >= 0) {
                recordReaderProgressInState()
                persistState()
            }
            showToast(targetTitle)
        } else {
            persistState()
            showToast(if (delta < 0) "已经是第一卷" else "已经是最后一卷")
        }
    }

    fun jumpToPage(targetPage: Int) {
        val total = _state.value.readerTotal
        if (total <= 0) return
        val clamped = targetPage.coerceIn(0, total - 1)
        _state.update { s ->
            s.copy(
                readerPage = clamped,
                readerJumpPage = clamped,
                readerJumpNonce = s.readerJumpNonce + 1,
            )
        }
    }

    fun stepChapter(delta: Int) {
        val s = _state.value
        val ser = s.readerSeries() ?: return
        val nextIdx = s.readerChapterIndex + delta
        if (nextIdx in ser.chapters.indices) {
            if (delta > 0 && s.readerChapterIndex in ser.chapters.indices) {
                val curChId = ser.chapters[s.readerChapterIndex].id
                if (curChId.isNotEmpty()) {
                    _state.update { it.copy(readChapters = it.readChapters + curChId) }
                }
            }
            val targetTitle = ser.chapters[nextIdx].title
            openChapterInternal(ser.id, nextIdx, 0)
            recordReaderProgressInState()
            persistState()
            showToast(targetTitle)
        } else {
            showToast(if (delta < 0) "已经是第一卷" else "已经是最后一卷")
        }
    }

    fun exitReader() {
        recordReaderProgressInState()
        persistState()
        _state.update { it.copy(readerHud = false, screen = Screen.Detail) }
        if (_state.value.configLoaded) {
            scope.launch { gateway.flushState() }
        }
    }

    /**
     * Handles system back button / predictive back gesture.
     * Returns true if consumed internally, false if the system should finish/background the Activity.
     */
    fun handleBack(): Boolean {
        val s = _state.value
        if (s.updateModalOpen) {
            _state.update { it.copy(updateModalOpen = false) }
            return true
        }
        return when (s.screen) {
            Screen.Reader -> {
                if (s.readerHud) {
                    _state.update { it.copy(readerHud = false) }
                } else {
                    _state.update { it.copy(screen = Screen.Detail) }
                    if (s.configLoaded) {
                        scope.launch {
                            gateway.flushState()
                            syncProgressFromStore()
                        }
                    }
                }
                true
            }
            Screen.Detail -> {
                _state.update { it.copy(screen = Screen.Library) }
                true
            }
            Screen.Settings -> {
                _state.update { it.copy(screen = Screen.Library) }
                true
            }
            Screen.Library -> {
                if (s.searchOpen) {
                    _state.update { it.copy(searchOpen = false, searchQuery = "") }
                    true
                } else {
                    false
                }
            }
        }
    }

    // ---- Settings & Updates ----

    fun toggleDirEditor() {
        _state.update { s ->
            val next = !s.dirEditorOpen
            s.copy(
                dirEditorOpen = next,
                libraryDirInput = if (next) s.libraryDir else s.libraryDirInput,
            )
        }
    }

    fun setLibraryDirInput(value: String) {
        _state.update { it.copy(libraryDirInput = value) }
    }

    fun applyLibraryDir(customPath: String? = null) {
        val trimmed = (customPath ?: _state.value.libraryDirInput).trim()
        if (trimmed.isEmpty()) return
        _state.update {
            it.copy(
                libraryDir = trimmed,
                libraryDirInput = trimmed,
                dirEditorOpen = false,
            )
        }
        persistState()
        triggerScan(forceFull = true, showSpinner = true)
        showToast("已切换漫画目录")
    }

    fun resetDefaultLibraryDir() {
        val def = _state.value.defaultLibraryDir
        _state.update {
            it.copy(
                libraryDir = def,
                libraryDirInput = def,
                dirEditorOpen = false,
            )
        }
        persistState()
        triggerScan(forceFull = true, showSpinner = true)
        showToast("已恢复默认目录")
    }

    fun setDefaultMode(mode: ReadMode) {
        _state.update { it.copy(defaultMode = mode) }
        persistState()
    }

    fun setVolumeKeys(enabled: Boolean) {
        gateway.setVolumeKeysEnabled(enabled)
        _state.update { it.copy(volumeKeys = enabled) }
        persistState()
    }

    fun clearCache() {
        scope.launch {
            val ok = gateway.clearCache()
            if (ok) {
                showToast("已清理封面与临时缓存")
            }
        }
    }

    fun tapVersionRow() {
        if (_state.value.hasPendingUpdate(currentVersionCode)) {
            _state.update { it.copy(updateModalOpen = true) }
        } else {
            checkUpdateManual()
        }
    }

    fun closeUpdateModal() {
        _state.update { it.copy(updateModalOpen = false) }
    }

    fun ignoreCurrentUpdate() {
        _state.update {
            it.copy(
                ignoredVersionCode = it.latestVersionCode,
                updateModalOpen = false,
            )
        }
    }

    fun dismissToast() {
        toastJob?.cancel()
        _state.update { it.copy(toast = "") }
    }

    fun checkUpdateManual() {
        if (_state.value.updateChecking) return
        triggerUpdateCheck(manual = true)
    }

    private fun triggerUpdateCheck(manual: Boolean) {
        updateJob?.cancel()
        _state.update { it.copy(updateChecking = true) }
        updateJob = scope.launch {
            val result = try {
                gateway.checkUpdate(currentVersionCode)
            } catch (_: Exception) {
                _state.update { it.copy(updateChecking = false) }
                if (manual) showToast("检查更新失败，请稍后重试")
                return@launch
            }
            val now = gateway.currentTimeMillis()
            if (!result.ok) {
                _state.update { it.copy(updateChecking = false) }
                if (manual) showToast("检查更新失败，请稍后重试")
                return@launch
            }
            if (result.hasUpdate && result.versionCode > currentVersionCode) {
                _state.update {
                    it.copy(
                        updateChecking = false,
                        lastUpdateCheckAt = now,
                        latestVersionCode = result.versionCode,
                        latestVersionName = result.versionName,
                        latestNotes = result.notes,
                        latestReleaseUrl = result.releaseUrl,
                        latestApkUrl = result.apkUrl,
                    )
                }
                persistState()
                if (manual) showToast("发现新版本 v${result.versionName}")
            } else {
                _state.update {
                    it.copy(
                        updateChecking = false,
                        lastUpdateCheckAt = now,
                        latestVersionCode = 0L,
                        latestVersionName = "",
                        latestNotes = "",
                        latestReleaseUrl = "",
                        latestApkUrl = "",
                    )
                }
                persistState()
                if (manual) showToast("当前已是最新版本")
            }
        }
    }

    fun downloadUpdate() {
        val s = _state.value
        _state.update { it.copy(updateModalOpen = false) }
        val target = s.latestApkUrl.ifBlank { s.latestReleaseUrl }
        if (target.isNotEmpty()) {
            gateway.openExternalUrl(target)
        }
    }

    private suspend fun syncProgressFromStore() {
        val raw = try {
            gateway.loadPersistedStateRaw()
        } catch (_: Exception) {
            return
        }
        val parsed = MangaModelHelpers.parsePersistedData(raw) ?: return
        _state.update { s ->
            s.copy(
                progress = parsed.progress,
                readChapters = parsed.readChapters.toSet(),
            )
        }
    }

    private fun currentReaderChapterId(s: AppUiState): String? {
        val ser = s.readerSeries() ?: return null
        return ser.chapters.getOrNull(s.readerChapterIndex)?.id?.ifEmpty { null }
    }

    private fun recordReaderProgressInState() {
        val s = _state.value
        val ser = s.readerSeries() ?: return
        val ch = ser.chapters.getOrNull(s.readerChapterIndex) ?: return
        val entry = ProgressEntry(
            seriesId = ser.id,
            seriesTitle = MangaModelHelpers.effectiveTitle(ser, s.scrapedById),
            chapterId = ch.id,
            chapterTitle = ch.title,
            chapterIndex = s.readerChapterIndex,
            page = s.readerPage,
            total = s.readerTotal,
            updatedAt = gateway.currentTimeMillis(),
        )
        _state.update { cur ->
            cur.copy(progress = MangaModelHelpers.upsertProgress(cur.progress, entry))
        }
    }

    private fun persistState() {
        val s = _state.value
        if (!s.configLoaded) return
        val data = PersistedData(
            libraryDir = s.libraryDir,
            defaultMode = s.defaultMode,
            volumeKeys = s.volumeKeys,
            progress = s.progress,
            readChapters = s.readChapters.toList(),
            scraped = s.scrapedList,
            lastUpdateCheckAt = s.lastUpdateCheckAt,
            latestVersionCode = s.latestVersionCode,
            latestVersionName = s.latestVersionName,
            latestNotes = s.latestNotes,
            latestReleaseUrl = s.latestReleaseUrl,
            latestApkUrl = s.latestApkUrl,
        )
        gateway.savePersistedStateAsync(MangaModelHelpers.encodePersistedData(data))
    }

    fun showToast(message: String) {
        val nextNonce = _state.value.toastNonce + 1L
        _state.update { it.copy(toast = message, toastNonce = nextNonce) }
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(toastDurationMs)
            _state.update { cur ->
                if (cur.toastNonce == nextNonce) cur.copy(toast = "") else cur
            }
        }
    }
}

class AppViewModel(gateway: AppGateway) : ViewModel() {
    val controller = AppController(gateway = gateway, scope = viewModelScope)
    val state: StateFlow<AppUiState> = controller.state

    init {
        controller.bootstrap()
    }

    class Factory(private val gateway: AppGateway) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AppViewModel(gateway) as T
        }
    }
}
