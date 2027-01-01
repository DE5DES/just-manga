package com.de5des.justmanga.engine

import com.de5des.justmanga.data.NativeStateStore

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class StorageAndScannerTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun migratesLegacyJustMangaStateLosslesslyIntoSplitHotAndColdFiles() {
    val filesDir = tempFolder.newFolder("files_migrate_v2")
    val legacyJson = JSONObject().apply {
      put("libraryDir", "/storage/emulated/0/Just Manga")
      put("defaultMode", "Webtoon")
      put("volumeKeys", false)
      put("progress", JSONArray().put(JSONObject().apply {
        put("seriesId", "s_pres")
        put("seriesTitle", "我老婆是学生会长！")
        put("chapterId", "c_06")
        put("chapterTitle", "6 第06卷")
        put("chapterIndex", 5)
        put("page", 46)
        put("total", 180)
        put("updatedAt", 1798539900000L)
      }))
      put("readChapters", JSONArray().put("c_01").put("c_02"))
      put("scraped", JSONArray().put(JSONObject().apply {
        put("seriesId", "s_pres")
        put("bangumiId", 92043)
        put("title", "我老婆是学生会长！")
        put("author", "中田ゆみ")
        put("summary", "星风高中简介")
        put("genres", "校园, 恋爱")
        put("coverUri", "file:///bgm_92043.jpg")
        put("attempted", true)
      }))
      put("lastUpdateCheckAt", 1798539900111L)
      put("latestVersionCode", 29976500L)
      put("latestVersionName", "2026.12.30-0100Z")
      put("latestNotes", "Perf upgrade")
      put("latestReleaseUrl", "https://github.com/DE5DES/just-manga/releases/tag/v1")
      put("latestApkUrl", "https://github.com/DE5DES/just-manga/releases/download/v1/app.apk")
    }

    val legacyFile = File(filesDir, "just_manga_state.json")
    legacyFile.writeText(legacyJson.toString(), Charsets.UTF_8)

    NativeStateStore.initWithDir(filesDir, forceReload = true)

    // Verify new split files exist AND legacy backup file is preserved intact
    val hotFile = File(filesDir, "jm_prefs_progress.json")
    val coldFile = File(filesDir, "jm_scraped_meta.json")
    assertTrue("Hot file must be created on migration", hotFile.exists() && hotFile.length() > 0)
    assertTrue("Cold file must be created on migration", coldFile.exists() && coldFile.length() > 0)
    assertTrue("Legacy file must remain intact as backup", legacyFile.exists() && legacyFile.length() > 0)

    // Verify hot file carries stateVersion and does NOT carry scraped array
    val hotObj = JSONObject(hotFile.readText(Charsets.UTF_8))
    assertTrue(hotObj.optLong("stateVersion", 0L) >= 1L)
    assertFalse("Hot file must not contain cold scraped data", hotObj.has("scraped"))

    // Verify cold file carries scraped metadata
    val coldArr = JSONArray(coldFile.readText(Charsets.UTF_8))
    assertEquals(1, coldArr.length())
    assertEquals(92043, coldArr.getJSONObject(0).getInt("bangumiId"))

    // Verify reconstructed loadFullStateJson matches PersistedData schema 100% (without stateVersion)
    val loaded = JSONObject(NativeStateStore.loadFullStateJson())
    assertFalse("Reconstructed PersistedData JSON must not leak stateVersion", loaded.has("stateVersion"))
    assertEquals("/storage/emulated/0/Just Manga", loaded.getString("libraryDir"))
    assertEquals("Webtoon", loaded.getString("defaultMode"))
    assertEquals(false, loaded.getBoolean("volumeKeys"))
    assertEquals(1, loaded.getJSONArray("progress").length())
    assertEquals(46, loaded.getJSONArray("progress").getJSONObject(0).getInt("page"))
    assertEquals("6 第06卷", loaded.getJSONArray("progress").getJSONObject(0).getString("chapterTitle"))
    assertEquals(2, loaded.getJSONArray("readChapters").length())
    assertEquals(1, loaded.getJSONArray("scraped").length())
    assertEquals("中田ゆみ", loaded.getJSONArray("scraped").getJSONObject(0).getString("author"))
    assertEquals(29976500L, loaded.getLong("latestVersionCode"))

    // Verify cold reload from split files produces identical state even if legacy file is removed later
    legacyFile.delete()
    NativeStateStore.initWithDir(filesDir, forceReload = true)
    val reloaded = JSONObject(NativeStateStore.loadFullStateJson())
    assertEquals(46, reloaded.getJSONArray("progress").getJSONObject(0).getInt("page"))
    assertEquals("中田ゆみ", reloaded.getJSONArray("scraped").getJSONObject(0).getString("author"))
  }

  @Test
  fun migratesLegacyBloodNativeJsonWhenJustMangaStateMissing() {
    val filesDir = tempFolder.newFolder("files_migrate_v1")
    val inner = JSONObject().apply {
      put("libraryDir", "/storage/emulated/0/CustomManga")
      put("defaultMode", "Rtl")
      put("volumeKeys", true)
      put("progress", JSONArray())
      put("readChapters", JSONArray().put("c9"))
      put("scraped", JSONArray())
    }
    File(filesDir, "blood-native.json").writeText(
      JSONObject().put("just_manga_v1", inner.toString()).toString(),
      Charsets.UTF_8,
    )

    NativeStateStore.initWithDir(filesDir, forceReload = true)
    val loaded = JSONObject(NativeStateStore.loadFullStateJson())
    assertEquals("/storage/emulated/0/CustomManga", loaded.getString("libraryDir"))
    assertEquals(1, loaded.getJSONArray("readChapters").length())
    assertEquals("c9", loaded.getJSONArray("readChapters").getString(0))
    assertTrue(File(filesDir, "jm_prefs_progress.json").exists())
    assertTrue(File(filesDir, "blood-native.json").exists())
  }

  @Test
  fun staleBloodSnapshotNeverRollsBackNewerNativeProgressOrAutoReadChapters() {
    val filesDir = tempFolder.newFolder("files_anti_rollback")
    NativeStateStore.initWithDir(filesDir, forceReload = true)

    val tOld = System.currentTimeMillis() - 60_000L
    val initialBloodSnapshot = JSONObject().apply {
      put("libraryDir", "/storage/emulated/0/Just Manga")
      put("defaultMode", "Rtl")
      put("volumeKeys", true)
      put("progress", JSONArray().put(JSONObject().apply {
        put("seriesId", "s1")
        put("seriesTitle", "亲吻姐姐")
        put("chapterId", "c1")
        put("chapterTitle", "1 第01卷")
        put("chapterIndex", 0)
        put("page", 5)
        put("total", 120)
        put("updatedAt", tOld)
      }))
      put("readChapters", JSONArray().put("c0"))
      put("scraped", JSONArray().put(JSONObject().apply {
        put("seriesId", "s1")
        put("bangumiId", 10425)
        put("title", "亲吻姐姐")
        put("attempted", true)
      }))
    }.toString()

    NativeStateStore.saveFullStateAsync(initialBloodSnapshot, versionTs = tOld)
    NativeStateStore.flushNow()
    val coldFile = File(filesDir, "jm_scraped_meta.json")
    val coldMtimeAfterInitial = coldFile.lastModified()

    // Simulate zero-bridge native paging advancing to last page and auto-marking c1 read
    NativeStateStore.recordReaderProgress(
      seriesId = "s1",
      seriesTitle = "亲吻姐姐",
      chapterId = "c1",
      chapterTitle = "1 第01卷",
      chapterIndex = 0,
      page = 119,
      total = 120,
      markRead = true,
    )
    // Also advance another series s2 so s2 moves to progress[0]
    NativeStateStore.recordReaderProgress(
      seriesId = "s2",
      seriesTitle = "浪客行",
      chapterId = "c2_1",
      chapterTitle = "第01卷",
      chapterIndex = 0,
      page = 12,
      total = 200,
      markRead = false,
    )

    // Now Blood sends a stale full-state snapshot (still at s1 page 5, missing s2, missing c1 read)
    NativeStateStore.saveFullStateAsync(initialBloodSnapshot, versionTs = tOld)
    NativeStateStore.flushNow()

    val merged = JSONObject(NativeStateStore.loadFullStateJson())
    val progressArr = merged.getJSONArray("progress")
    assertEquals(2, progressArr.length())
    // Most recently read series (s2) must be at index 0
    assertEquals("s2", progressArr.getJSONObject(0).getString("seriesId"))
    assertEquals(12, progressArr.getJSONObject(0).getInt("page"))
    // s1 must NOT have been rolled back from 119 to 5
    assertEquals("s1", progressArr.getJSONObject(1).getString("seriesId"))
    assertEquals(119, progressArr.getJSONObject(1).getInt("page"))

    // Read chapters must union c0 (Blood) and c1 (native auto-read)
    val readSet = HashSet<String>()
    val readArr = merged.getJSONArray("readChapters")
    for (i in 0 until readArr.length()) readSet.add(readArr.getString(i))
    assertTrue("Existing Blood read chapter must remain", readSet.contains("c0"))
    assertTrue("Native auto-read chapter must not be dropped by stale snapshot", readSet.contains("c1"))

    // Cold scraped file should NOT have been rewritten since scraped did not change
    assertEquals(coldMtimeAfterInitial, coldFile.lastModified())

    // Once Blood acknowledges c1 and then user explicitly marks c1 unread, removal must be honored
    val syncedBlood = JSONObject(merged.toString())
    NativeStateStore.saveFullStateAsync(syncedBlood.toString())
    val unmarkedBlood = JSONObject(merged.toString()).apply {
      put("readChapters", JSONArray().put("c0"))
    }
    NativeStateStore.saveFullStateAsync(unmarkedBlood.toString())
    NativeStateStore.flushNow()

    val afterUnmark = JSONObject(NativeStateStore.loadFullStateJson()).getJSONArray("readChapters")
    assertEquals(1, afterUnmark.length())
    assertEquals("c0", afterUnmark.getString(0))
  }

  @Test
  fun incrementalScannerHitsCacheWhenUnchangedAndRescansOnlyModifiedSeries() {
    val filesDir = tempFolder.newFolder("files_scanner")
    val coverDir = tempFolder.newFolder("covers_scanner")
    val libRoot = tempFolder.newFolder("library_root")
    NativeStateStore.initWithDir(filesDir, forceReload = true)

    // Create 2 series folders with CBZ placeholder files
    val seriesA = File(libRoot, "Series A").apply { mkdirs() }
    File(seriesA, "01.cbz").writeBytes(ByteArray(1024))
    val seriesB = File(libRoot, "Series B").apply { mkdirs() }
    File(seriesB, "01.cbz").writeBytes(ByteArray(2048))

    val extractedPaths = ArrayList<String>()
    val extractCount = AtomicInteger(0)
    val stubCoverExtractor: (String, File) -> String = { chapterPath, cacheDir ->
      extractCount.incrementAndGet()
      synchronized(extractedPaths) { extractedPaths.add(chapterPath) }
      val fakeCover = File(cacheDir, "cov_${chapterPath.hashCode()}.jpg")
      fakeCover.writeBytes(byteArrayOf(1, 2, 3, 4))
      "file://${fakeCover.absolutePath}"
    }
    val stubMetaExtractor: (File, Boolean) -> LocalComicMeta? = { _, _ -> null }

    // 1. Initial scan: must scan both series and persist index
    val first = MangaLibraryScanner.scanLibraryIncrementalInternal(
      rootPath = libRoot.absolutePath,
      coverCacheDir = coverDir,
      forceFull = false,
      coverExtractor = stubCoverExtractor,
      metadataExtractor = stubMetaExtractor,
    )
    assertTrue(first.getBoolean("changed"))
    assertTrue(first.getBoolean("exists"))
    assertEquals(2, first.getJSONArray("series").length())
    assertEquals(2, extractCount.get())

    // Flush index and verify loadCachedLibrary works cleanly for cold-start bootstrap
    NativeStateStore.flushNow()
    val bootstrapCached = MangaLibraryScanner.loadCachedLibrary(libRoot.absolutePath)
    assertNotNull(bootstrapCached)
    assertTrue(bootstrapCached!!.getBoolean("fromCache"))
    assertEquals(2, bootstrapCached.getJSONArray("series").length())

    // 2. Second scan with NO changes: 100% cache hit -> changed=false, series=[], 0 cover extractions
    extractedPaths.clear()
    extractCount.set(0)
    val second = MangaLibraryScanner.scanLibraryIncrementalInternal(
      rootPath = libRoot.absolutePath,
      coverCacheDir = coverDir,
      forceFull = false,
      coverExtractor = stubCoverExtractor,
      metadataExtractor = stubMetaExtractor,
    )
    assertFalse("Unchanged library must return changed=false", second.getBoolean("changed"))
    assertEquals(0, second.getJSONArray("series").length())
    assertEquals("Unchanged library must perform 0 rescans", 0, extractCount.get())

    // 3. Add a new chapter ONLY inside Series B -> only Series B is rescanned; Series A stays cached!
    File(seriesB, "02.cbz").writeBytes(ByteArray(3072))
    extractedPaths.clear()
    extractCount.set(0)
    val third = MangaLibraryScanner.scanLibraryIncrementalInternal(
      rootPath = libRoot.absolutePath,
      coverCacheDir = coverDir,
      forceFull = false,
      coverExtractor = stubCoverExtractor,
      metadataExtractor = stubMetaExtractor,
    )
    assertTrue("Adding a file must return changed=true", third.getBoolean("changed"))
    val thirdSeries = third.getJSONArray("series")
    assertEquals(2, thirdSeries.length())
    assertEquals("Only modified Series B should be rescanned", 1, extractCount.get())
    assertTrue(extractedPaths.single().contains("Series B"))
    // Verify Series B now has 2 chapters while Series A still has 1
    assertEquals(1, thirdSeries.getJSONObject(0).getInt("chapterCount"))
    assertEquals(2, thirdSeries.getJSONObject(1).getInt("chapterCount"))

    // 4. Delete cached cover for Series A -> scanner automatically detects missing cover and re-extracts ONLY Series A
    val coverAUri = thirdSeries.getJSONObject(0).getString("coverUri")
    assertTrue(File(coverAUri.removePrefix("file://")).delete())
    extractedPaths.clear()
    extractCount.set(0)
    val fourth = MangaLibraryScanner.scanLibraryIncrementalInternal(
      rootPath = libRoot.absolutePath,
      coverCacheDir = coverDir,
      forceFull = false,
      coverExtractor = stubCoverExtractor,
      metadataExtractor = stubMetaExtractor,
    )
    assertTrue(fourth.getBoolean("changed"))
    assertEquals(1, extractCount.get())
    assertTrue(extractedPaths.single().contains("Series A"))

    // 5. forceFull=true -> rescans all series regardless of cache
    extractedPaths.clear()
    extractCount.set(0)
    val fifth = MangaLibraryScanner.scanLibraryIncrementalInternal(
      rootPath = libRoot.absolutePath,
      coverCacheDir = coverDir,
      forceFull = true,
      coverExtractor = stubCoverExtractor,
      metadataExtractor = stubMetaExtractor,
    )
    assertTrue(fifth.getBoolean("changed"))
    assertEquals(2, extractCount.get())
  }

  @Test
  fun debouncedAsyncFlushPersistsAndScrapedOnlyWriteKeepsHotClean() {
    val filesDir = tempFolder.newFolder("files_debounce")
    NativeStateStore.initWithDir(filesDir, forceReload = true)

    NativeStateStore.recordReaderProgress(
      seriesId = "s_deb",
      seriesTitle = "防抖测试",
      chapterId = "c_deb_1",
      chapterTitle = "第01卷",
      chapterIndex = 0,
      page = 7,
      total = 50,
      markRead = false,
    )
    // Wait slightly past 800ms debounce window without calling flushNow()
    Thread.sleep(1050L)

    val hotFile = File(filesDir, "jm_prefs_progress.json")
    assertTrue("Debounced flush must persist hot file automatically", hotFile.exists() && hotFile.length() > 0)
    val hotVerBefore = JSONObject(hotFile.readText(Charsets.UTF_8)).getLong("stateVersion")

    // Update cold scraped metadata only
    val scrapedJson = JSONArray().put(JSONObject().apply {
      put("seriesId", "s_deb")
      put("bangumiId", 12345)
      put("title", "防抖测试（BGM）")
      put("attempted", true)
    }).toString()
    NativeStateStore.saveScrapedOnlyAsync(scrapedJson)
    NativeStateStore.flushNow()

    val coldFile = File(filesDir, "jm_scraped_meta.json")
    assertTrue("Cold file must be written by saveScrapedOnlyAsync", coldFile.exists() && coldFile.length() > 0)
    val hotVerAfter = JSONObject(hotFile.readText(Charsets.UTF_8)).getLong("stateVersion")
    assertEquals("Scraped-only write must not bump hot stateVersion", hotVerBefore, hotVerAfter)

    val full = JSONObject(NativeStateStore.loadFullStateJson())
    assertEquals(12345, full.getJSONArray("scraped").getJSONObject(0).getInt("bangumiId"))
  }

  @Test
  fun incrementalScannerRunsParallelPoolForMultiSeriesAndHandlesDeletionWithoutRescanningSurvivors() {
    val filesDir = tempFolder.newFolder("files_parallel_scan")
    val coverDir = tempFolder.newFolder("covers_parallel_scan")
    val libRoot = tempFolder.newFolder("library_parallel_root")
    NativeStateStore.initWithDir(filesDir, forceReload = true)

    // Create 6 series folders to exercise the 4-thread concurrent scan pool
    for (i in 1..6) {
      val sDir = File(libRoot, "Manga $i").apply { mkdirs() }
      File(sDir, "vol1.cbz").writeBytes(ByteArray(512 * i))
    }

    val extractCount = AtomicInteger(0)
    val stubCoverExtractor: (String, File) -> String = { chapterPath, cacheDir ->
      extractCount.incrementAndGet()
      val fakeCover = File(cacheDir, "cov_${chapterPath.hashCode()}.jpg")
      fakeCover.writeBytes(byteArrayOf(9, 8, 7))
      "file://${fakeCover.absolutePath}"
    }
    val stubMetaExtractor: (File, Boolean) -> LocalComicMeta? = { _, _ -> null }

    val initial = MangaLibraryScanner.scanLibraryIncrementalInternal(
      rootPath = libRoot.absolutePath,
      coverCacheDir = coverDir,
      forceFull = false,
      coverExtractor = stubCoverExtractor,
      metadataExtractor = stubMetaExtractor,
    )
    assertTrue(initial.getBoolean("changed"))
    assertEquals(6, initial.getJSONArray("series").length())
    assertEquals(6, extractCount.get())

    // Delete Manga 3 -> changed=true, returns 5 remaining series with 0 rescans of survivors
    assertTrue(File(libRoot, "Manga 3").deleteRecursively())
    extractCount.set(0)
    val afterDelete = MangaLibraryScanner.scanLibraryIncrementalInternal(
      rootPath = libRoot.absolutePath,
      coverCacheDir = coverDir,
      forceFull = false,
      coverExtractor = stubCoverExtractor,
      metadataExtractor = stubMetaExtractor,
    )
    assertTrue(afterDelete.getBoolean("changed"))
    assertEquals(5, afterDelete.getJSONArray("series").length())
    assertEquals("Deleting one series must not rescan untouched survivors", 0, extractCount.get())
  }
}
