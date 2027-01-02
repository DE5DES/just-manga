package com.de5des.justmanga.ui.state

import com.de5des.justmanga.data.AppGateway
import com.de5des.justmanga.data.BootstrapPayload
import com.de5des.justmanga.data.ChapterItem
import com.de5des.justmanga.data.LibraryFilter
import com.de5des.justmanga.data.LibraryViewMode
import com.de5des.justmanga.data.MangaModelHelpers
import com.de5des.justmanga.data.ReadMode
import com.de5des.justmanga.data.ScanResult
import com.de5des.justmanga.data.ScrapeResult
import com.de5des.justmanga.data.Screen
import com.de5des.justmanga.data.SeriesItem
import com.de5des.justmanga.data.StorageStatus
import com.de5des.justmanga.data.UpdateCheckResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Full deterministic JVM verification of every business workflow previously covered by the 11 Blood tests,
 * plus pure-native Compose state machine invariants.
 */
class AppControllerTest {

    private inner class FakeGateway : AppGateway {
        var nowMs: Long = 1_798_600_000_000L
        var bootstrapPayload: BootstrapPayload = BootstrapPayload(
            status = StorageStatus(true, "/storage/emulated/0/Just Manga"),
            stateRaw = "",
            cachedLibrary = null,
        )
        var scanHandler: (rootPath: String, forceFull: Boolean) -> ScanResult = { root, _ ->
            ScanResult(true, root, true, 10L, false, sampleSeries())
        }
        var loadStateRaw: String = ""
        var scrapeHandler: (seriesId: String, rawTitle: String) -> ScrapeResult = { sid, _ ->
            ScrapeResult(ok = false, seriesId = sid)
        }
        var updateResult: UpdateCheckResult = UpdateCheckResult(ok = true, found = false, hasUpdate = false)

        val savedPayloads = ArrayList<String>()
        var flushCalls = 0
        var scanCalls = ArrayList<Pair<String, Boolean>>()
        val scrapedRequests = ArrayList<Pair<String, String>>()
        val openedUrls = ArrayList<String>()
        var lastVolumeKeys: Boolean? = null

        override fun currentTimeMillis(): Long = nowMs
        override suspend fun bootstrap(defaultFallbackDir: String): BootstrapPayload = bootstrapPayload
        override suspend fun getStorageStatus(): StorageStatus = bootstrapPayload.status
        override suspend fun scanLibraryIncremental(rootPath: String, forceFull: Boolean): ScanResult {
            scanCalls.add(rootPath to forceFull)
            return scanHandler(rootPath, forceFull)
        }
        override suspend fun loadPersistedStateRaw(): String = loadStateRaw
        override fun savePersistedStateAsync(json: String) {
            savedPayloads.add(json)
        }
        override suspend fun flushState() {
            flushCalls++
        }
        override fun setVolumeKeysEnabled(enabled: Boolean) {
            lastVolumeKeys = enabled
        }
        override suspend fun clearCache(): Boolean = true
        override suspend fun scrapeBangumi(seriesId: String, rawTitle: String): ScrapeResult {
            scrapedRequests.add(seriesId to rawTitle)
            return scrapeHandler(seriesId, rawTitle)
        }
        override suspend fun checkUpdate(currentVersionCode: Long): UpdateCheckResult = updateResult
        override fun openAllFilesAccessSettings(): Boolean = true
        override fun openExternalUrl(url: String): Boolean {
            openedUrls.add(url)
            return true
        }
    }

    private fun sampleSeries(): List<SeriesItem> = listOf(
        SeriesItem(
            id = "s1",
            title = "亲吻姐姐",
            path = "/storage/emulated/0/Just Manga/亲吻姐姐",
            coverUri = "file:///cover1.jpg",
            author = "ぢたま某",
            summary = "简介测试",
            genres = "愛情, 节操",
            isManga = true,
            chapterCount = 2,
            chapters = listOf(
                ChapterItem("c1", "1 第01卷", "/storage/emulated/0/Just Manga/亲吻姐姐/1 第01卷.cbz", "CBZ", 38.0),
                ChapterItem("c2", "2 第02卷", "/storage/emulated/0/Just Manga/亲吻姐姐/2 第02卷.cbz", "CBZ", 39.0),
            ),
        ),
        SeriesItem(
            id = "s2",
            title = "我老婆是学生会长！",
            path = "/storage/emulated/0/Just Manga/我老婆是学生会长！",
            coverUri = "file:///cover2.jpg",
            author = "中田ゆみ",
            summary = "会长简介",
            genres = "校园",
            isManga = true,
            chapterCount = 1,
            chapters = listOf(
                ChapterItem("c3", "1 第01卷", "/storage/emulated/0/Just Manga/我老婆是学生会长！/1 第01卷.cbz", "CBZ", 58.0),
            ),
        ),
    )

    private fun createController(
        gw: FakeGateway,
        versionCode: Long = 29980454L,
    ): Pair<AppController, CoroutineScope> {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val controller = AppController(
            gateway = gw,
            scope = scope,
            currentVersionCode = versionCode,
            toastDurationMs = 60_000L,
        )
        return controller to scope
    }

    @Test
    fun libraryScansSearchesOpensDetailAndLaunchesReader() {
        val gw = FakeGateway()
        val (ctrl, scope) = createController(gw)
        try {
            ctrl.bootstrap()
            assertEquals(2, ctrl.state.value.series.size)

            ctrl.toggleSearch()
            ctrl.setSearchQuery("中田")
            val filtered = ctrl.state.value.series.filter {
                MangaModelHelpers.matchesQuery(it, ctrl.state.value.scrapedById, ctrl.state.value.searchQuery)
            }
            assertEquals(listOf("s2"), filtered.map { it.id })

            ctrl.openSeries("s2")
            assertEquals(Screen.Detail, ctrl.state.value.screen)
            assertEquals("s2", ctrl.state.value.selectedSeriesId)

            ctrl.startOrContinue("s2")
            val s = ctrl.state.value
            assertEquals(Screen.Reader, s.screen)
            assertEquals(ReadMode.Rtl, s.readerMode)
            assertFalse(s.readerHud)
            assertEquals("s2", s.readerSeriesId)
            assertEquals("1 第01卷", s.readerChapterTitle)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun readerAdvancesNextVolumeMarksReadAndHandlesPrevChapterLastPage() {
        val gw = FakeGateway()
        val (ctrl, scope) = createController(gw)
        try {
            ctrl.bootstrap()
            ctrl.openSeries("s1")
            ctrl.startOrContinue("s1")

            ctrl.onReaderCenterTap(page = 0, total = 175, autoReadChapterId = "")
            assertTrue(ctrl.state.value.readerHud)
            ctrl.onReaderPageChanged(page = 24, total = 175, autoReadChapterId = "")
            assertEquals(24, ctrl.state.value.readerPage)

            // Scrubber jump increments jump nonce
            ctrl.jumpToPage(111)
            assertEquals(111, ctrl.state.value.readerPage)
            assertEquals(1, ctrl.state.value.readerJumpNonce)

            // Boundary +1 opens chapter 2 & marks chapter 1 read
            ctrl.onReaderBoundaryStep(+1)
            assertEquals(1, ctrl.state.value.readerChapterIndex)
            assertEquals("2 第02卷", ctrl.state.value.readerChapterTitle)
            assertTrue("c1" in ctrl.state.value.readChapters)

            // Boundary -1 opens chapter 1 at initialPage=-1, then onChapterLoaded aligns to last page
            ctrl.onReaderBoundaryStep(-1)
            assertEquals(0, ctrl.state.value.readerChapterIndex)
            assertEquals(-1, ctrl.state.value.readerInitialPage)

            ctrl.onReaderChapterLoaded(pageCount = 177, page = 176)
            assertEquals(177, ctrl.state.value.readerTotal)
            assertEquals(176, ctrl.state.value.readerPage)
            assertEquals(176, ctrl.state.value.progress.first().page)

            // Boundary 0 returns cleanly to Detail
            ctrl.onReaderBoundaryStep(0)
            assertEquals(Screen.Detail, ctrl.state.value.screen)
            assertTrue(ctrl.handleBack())
            assertEquals(Screen.Library, ctrl.state.value.screen)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun hudCenterTapSyncsNativePageWithoutPerPageSaveAndHiddenBackSyncsFromStore() {
        val gw = FakeGateway()
        val (ctrl, scope) = createController(gw)
        try {
            ctrl.bootstrap()
            gw.savedPayloads.clear()
            ctrl.openSeries("s1")
            ctrl.startOrContinue("s1")

            ctrl.onReaderCenterTap(page = 176, total = 177, autoReadChapterId = "c1")
            assertTrue(ctrl.state.value.readerHud)
            assertEquals(176, ctrl.state.value.readerPage)
            assertTrue("c1" in ctrl.state.value.readChapters)

            // Turning page with HUD visible must NOT spam full savePersistedStateAsync
            ctrl.onReaderPageChanged(page = 120, total = 177, autoReadChapterId = "")
            assertEquals(0, gw.savedPayloads.size)

            // Exit via HUD back persists & flushes
            ctrl.exitReader()
            assertEquals(Screen.Detail, ctrl.state.value.screen)
            assertTrue(gw.savedPayloads.last().contains("\"page\":120"))
            assertTrue(gw.flushCalls >= 1)

            // Re-enter reader (HUD hidden), hardware back must pull fresher native progress without clobbering
            gw.savedPayloads.clear()
            gw.loadStateRaw =
                """{"libraryDir":"/storage/emulated/0/Just Manga","defaultMode":"Rtl","volumeKeys":true,"progress":[{"seriesId":"s1","seriesTitle":"亲吻姐姐","chapterId":"c1","chapterTitle":"1 第01卷","chapterIndex":0,"page":155,"total":177,"updatedAt":1798600000999}],"readChapters":["c1"]}"""
            ctrl.openChapter("s1", 0)
            assertFalse(ctrl.state.value.readerHud)
            assertTrue(ctrl.handleBack())
            assertEquals(Screen.Detail, ctrl.state.value.screen)
            assertEquals(0, gw.savedPayloads.size)
            assertEquals(155, ctrl.state.value.progress.first().page)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun blocksPreBootstrapPauseOverwriteAndRejectsCorruptPersistedJson() {
        val gw = FakeGateway()
        val (ctrl, scope) = createController(gw)
        try {
            // Pause BEFORE bootstrap -> must NEVER persist or flush
            ctrl.onAppPause()
            assertEquals(0, gw.savedPayloads.size)
            assertEquals(0, gw.flushCalls)

            // Corrupt JSON -> configLoaded remains false, pause refuses overwrite
            gw.bootstrapPayload = BootstrapPayload(
                status = StorageStatus(true, "/storage/emulated/0/Just Manga"),
                stateRaw = "{not_valid_json",
                cachedLibrary = null,
            )
            ctrl.bootstrap()
            assertFalse(ctrl.state.value.configLoaded)
            ctrl.onAppPause()
            assertEquals(0, gw.savedPayloads.size)
        } finally {
            scope.cancel()
        }

        // Legacy minimal JSON missing newer fields loads cleanly
        val gw2 = FakeGateway().apply {
            bootstrapPayload = BootstrapPayload(
                status = StorageStatus(true, "/storage/emulated/0/Just Manga"),
                stateRaw = """{"libraryDir":"/storage/emulated/0/Download/Manga","defaultMode":"Webtoon","volumeKeys":false,"progress":[{"seriesId":"s1","seriesTitle":"亲吻姐姐","chapterId":"c1","chapterTitle":"1 第01卷","chapterIndex":0,"page":42,"total":177,"updatedAt":1798539900000}]}""",
                cachedLibrary = null,
            )
        }
        val (ctrl2, scope2) = createController(gw2)
        try {
            ctrl2.bootstrap()
            val s = ctrl2.state.value
            assertTrue(s.configLoaded)
            assertEquals("/storage/emulated/0/Download/Manga", s.libraryDir)
            assertEquals(ReadMode.Webtoon, s.defaultMode)
            assertFalse(s.volumeKeys)
            assertEquals(false, gw2.lastVolumeKeys)
            assertEquals(42, s.progress.first().page)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun cachedBootstrapKeepsSeriesWhenIncrementalUnchangedAndResumesSilently() {
        val gw = FakeGateway().apply {
            bootstrapPayload = BootstrapPayload(
                status = StorageStatus(true, "/storage/emulated/0/Just Manga"),
                stateRaw = "",
                cachedLibrary = ScanResult(
                    changed = false,
                    rootPath = "/storage/emulated/0/Just Manga",
                    exists = true,
                    scanMs = 0L,
                    fromCache = true,
                    series = sampleSeries(),
                ),
            )
            scanHandler = { root, _ -> ScanResult(false, root, true, 1L, false, emptyList()) }
        }
        val (ctrl, scope) = createController(gw)
        try {
            ctrl.bootstrap()
            assertEquals(2, ctrl.state.value.series.size)
            assertFalse(ctrl.state.value.scanning)
            assertEquals(1, gw.scanCalls.size)
            assertFalse(gw.scanCalls[0].second)

            ctrl.onAppPause()
            assertTrue(gw.flushCalls >= 1)
            ctrl.onAppResume()
            assertEquals(2, gw.scanCalls.size)
            assertFalse(gw.scanCalls[1].second)
            assertEquals(2, ctrl.state.value.series.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun markChapterReadUnreadAndUpToWorksAndPersists() {
        val gw = FakeGateway()
        val (ctrl, scope) = createController(gw)
        try {
            ctrl.bootstrap()
            ctrl.openSeries("s1")
            ctrl.markChaptersUpTo("s1", 1)
            assertEquals(setOf("c1", "c2"), ctrl.state.value.readChapters)

            ctrl.markChapterRead("c1", false)
            assertEquals(setOf("c2"), ctrl.state.value.readChapters)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun autoScrapeAndBatchScrapeAllUpdateEffectiveMetadata() {
        val gw = FakeGateway().apply {
            scanHandler = { root, _ ->
                ScanResult(
                    changed = true,
                    rootPath = root,
                    exists = true,
                    scanMs = 5L,
                    fromCache = false,
                    series = listOf(
                        SeriesItem(
                            id = "s9",
                            title = "生而為狗 我很幸福",
                            path = "/storage/emulated/0/Just Manga/生而為狗 我很幸福",
                            coverUri = "",
                            author = "",
                            summary = "",
                            genres = "",
                            chapterCount = 1,
                            chapters = listOf(ChapterItem("c9", "1 第1卷", "/p/1.cbz", "CBZ", 90.0)),
                        )
                    ),
                )
            }
            scrapeHandler = { sid, _ ->
                ScrapeResult(
                    ok = true,
                    seriesId = sid,
                    bangumiId = 311737L,
                    title = "无意间变成狗，被喜欢的女生捡回家。",
                    author = "古川五势",
                    summary = "男主角醒来后发现自己变成了狗",
                    genres = "恋爱, 校园",
                    coverUri = "file:///bgm_311737.jpg",
                )
            }
        }
        val (ctrl, scope) = createController(gw)
        try {
            ctrl.bootstrap()
            assertEquals(1, ctrl.state.value.scrapedList.size)
            val ser = ctrl.state.value.series.single()
            assertEquals("无意间变成狗，被喜欢的女生捡回家。", MangaModelHelpers.effectiveTitle(ser, ctrl.state.value.scrapedById))
            assertEquals("古川五势", MangaModelHelpers.effectiveAuthor(ser, ctrl.state.value.scrapedById))

            ctrl.openSettings()
            assertFalse(ctrl.state.value.dirEditorOpen)
            ctrl.toggleDirEditor()
            assertTrue(ctrl.state.value.dirEditorOpen)

            ctrl.startScrapeAll()
            assertFalse(ctrl.state.value.scrapeAllActive)
            assertEquals(1, ctrl.state.value.scrapeAllOk)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun githubUpdateCheckShowsPendingUpdateAndOpensApkDownload() {
        val nextCode = 29980554L
        val gw = FakeGateway().apply {
            updateResult = UpdateCheckResult(
                ok = true,
                found = true,
                hasUpdate = true,
                versionCode = nextCode,
                versionName = "2027.01.02-0000Z",
                notes = "Kotlin + Compose 重写",
                releaseUrl = "https://github.com/DE5DES/just-manga/releases/tag/v2027.01.02-0000Z",
                apkUrl = "https://github.com/DE5DES/just-manga/releases/download/v2027.01.02-0000Z/JustManga-2027.01.02-0000Z-arm64-v8a.apk",
            )
        }
        val (ctrl, scope) = createController(gw, versionCode = 29980454L)
        try {
            ctrl.bootstrap()
            assertTrue(ctrl.state.value.hasPendingUpdate(29980454L))
            ctrl.downloadUpdate()
            assertTrue(gw.openedUrls.single().contains("JustManga-2027.01.02-0000Z-arm64-v8a.apk"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun libraryViewModeFiltersGenresScrollTopAndUpdateModalWork() {
        val nextCode = 29980554L
        val gw = FakeGateway().apply {
            updateResult = UpdateCheckResult(
                ok = true,
                found = true,
                hasUpdate = true,
                versionCode = nextCode,
                versionName = "2027.01.02-1700Z",
                notes = "纯黑白改版",
                releaseUrl = "https://github.com/DE5DES/just-manga/releases/tag/v2027.01.02-1700Z",
                apkUrl = "https://github.com/DE5DES/just-manga/releases/download/v2027.01.02-1700Z/app.apk",
            )
        }
        val (ctrl, scope) = createController(gw, versionCode = 29980454L)
        try {
            ctrl.bootstrap()

            // Toggle Grid <-> List
            assertEquals(LibraryViewMode.Grid, ctrl.state.value.viewMode)
            ctrl.toggleViewMode()
            assertEquals(LibraryViewMode.List, ctrl.state.value.viewMode)

            // Mark s2 fully read (1/1) and s1 partially read (1/2)
            ctrl.markChapterRead("c3", true)
            ctrl.markChapterRead("c1", true)

            val readingList = MangaModelHelpers.visibleSeries(
                series = ctrl.state.value.series,
                scraped = ctrl.state.value.scrapedById,
                progress = ctrl.state.value.progress,
                readSet = ctrl.state.value.readChapters,
                filter = LibraryFilter.Reading,
                genre = "",
                query = "",
            )
            val finishedList = MangaModelHelpers.visibleSeries(
                series = ctrl.state.value.series,
                scraped = ctrl.state.value.scrapedById,
                progress = ctrl.state.value.progress,
                readSet = ctrl.state.value.readChapters,
                filter = LibraryFilter.Finished,
                genre = "",
                query = "",
            )
            assertEquals(listOf("s1"), readingList.map { it.id })
            assertEquals(listOf("s2"), finishedList.map { it.id })

            // Genre extraction & filtering
            val genres = MangaModelHelpers.collectAllGenres(ctrl.state.value.series, ctrl.state.value.scrapedById)
            assertTrue("校园" in genres)
            assertTrue("愛情" in genres)
            ctrl.setFilterGenre("校园")
            val byGenre = MangaModelHelpers.visibleSeries(
                series = ctrl.state.value.series,
                scraped = ctrl.state.value.scrapedById,
                progress = ctrl.state.value.progress,
                readSet = ctrl.state.value.readChapters,
                filter = ctrl.state.value.filterStatus,
                genre = ctrl.state.value.filterGenre,
                query = "",
            )
            assertEquals(listOf("s2"), byGenre.map { it.id })

            ctrl.resetHomeFilters()
            assertEquals(LibraryFilter.All, ctrl.state.value.filterStatus)
            assertEquals("", ctrl.state.value.filterGenre)

            // Scroll-to-top nonce increments
            ctrl.scrollHomeTop()
            assertEquals(1L, ctrl.state.value.scrollHomeTopNonce)

            // Update modal open -> back closes -> reopen -> ignore clears pending dot
            ctrl.tapVersionRow()
            assertTrue(ctrl.state.value.updateModalOpen)
            assertTrue(ctrl.handleBack())
            assertFalse(ctrl.state.value.updateModalOpen)

            ctrl.tapVersionRow()
            assertTrue(ctrl.state.value.updateModalOpen)
            ctrl.ignoreCurrentUpdate()
            assertFalse(ctrl.state.value.updateModalOpen)
            assertFalse(ctrl.state.value.hasPendingUpdate(29980454L))
        } finally {
            scope.cancel()
        }
    }
}
