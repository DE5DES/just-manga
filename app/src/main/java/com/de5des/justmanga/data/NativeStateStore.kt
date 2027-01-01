package com.de5des.justmanga.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * High-performance split hot/cold native state store with debounced atomic writes,
 * lossless legacy migration, and monotonic anti-rollback merge for zero-bridge reader paging.
 *
 * File layout under filesDir:
 * - jm_prefs_progress.json : hot state (prefs, progress, readChapters, update metadata, stateVersion)
 * - jm_scraped_meta.json   : cold state (Bangumi scraped metadata array, written only when changed)
 * - jm_library_index.json  : incremental library scan cache keyed by rootPath
 */
object NativeStateStore {
  private const val HOT_FILE = "jm_prefs_progress.json"
  private const val COLD_FILE = "jm_scraped_meta.json"
  private const val INDEX_FILE = "jm_library_index.json"
  private const val LEGACY_STATE_FILE = "just_manga_state.json"
  private const val LEGACY_BLOOD_FILE = "blood-native.json"
  private const val DEBOUNCE_MS = 800L

  private data class ProgressRecord(
    val seriesId: String,
    val seriesTitle: String,
    val chapterId: String,
    val chapterTitle: String,
    val chapterIndex: Int,
    val page: Int,
    val total: Int,
    val updatedAt: Long,
  ) {
    fun toJson(): JSONObject = JSONObject().apply {
      put("seriesId", seriesId)
      put("seriesTitle", seriesTitle)
      put("chapterId", chapterId)
      put("chapterTitle", chapterTitle)
      put("chapterIndex", chapterIndex)
      put("page", page)
      put("total", total)
      put("updatedAt", updatedAt)
    }
  }

  private val stateLock = Any()
  private val ioLock = Any()
  private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
    Thread(r, "JustManga-StateIO").apply { isDaemon = true }
  }

  @Volatile
  private var baseDir: File? = null
  private var pendingFlush: ScheduledFuture<*>? = null

  // In-memory hot state mirror
  private var hasState: Boolean = false
  private var libraryDir: String = ""
  private var defaultModeValue: Any = "Rtl"
  private var volumeKeys: Boolean = true
  private val progressList = ArrayList<ProgressRecord>()
  private val readChapters = ArrayList<String>()
  private var lastUpdateCheckAt: Long = 0L
  private var latestVersionCode: Long = 0L
  private var latestVersionName: String = ""
  private var latestNotes: String = ""
  private var latestReleaseUrl: String = ""
  private var latestApkUrl: String = ""
  private var stateVersion: Long = 0L
  private var lastProgressTs: Long = 0L

  // Native-side progress/read tracking to protect against stale Blood snapshots rolling back fresh native state
  private val nativeMarkedRead = LinkedHashMap<String, Long>()
  private val nativeProgressTsBySeries = HashMap<String, Long>()

  // In-memory cold state mirror
  private var scrapedJsonStr: String = "[]"

  // In-memory library incremental index cache: rootPath -> indexJsonString
  private val libraryIndexes = LinkedHashMap<String, String>()

  // Dirty flags
  private var prefsDirty: Boolean = false
  private var scrapedDirty: Boolean = false
  private var indexDirty: Boolean = false
  private var lastHotFingerprint: String = ""

  fun init(context: Context) {
    initWithDir(context.filesDir, forceReload = false)
  }

  /**
   * Direct directory initializer (also used by JVM unit tests without Android Context).
   */
  fun initWithDir(dir: File, forceReload: Boolean = false) {
    val canonicalTarget = try { dir.canonicalFile } catch (_: Exception) { dir.absoluteFile }
    synchronized(ioLock) {
      synchronized(stateLock) {
        val current = baseDir?.let { try { it.canonicalFile } catch (_: Exception) { it.absoluteFile } }
        if (!forceReload && current != null && current == canonicalTarget) {
          return
        }
        pendingFlush?.cancel(false)
        pendingFlush = null
        resetMemoryLocked()
        baseDir = canonicalTarget
        canonicalTarget.mkdirs()
        loadOrMigrateLocked(canonicalTarget)
      }
    }
  }

  fun getLibraryDirHint(): String = synchronized(stateLock) { libraryDir }

  fun loadFullStateJson(): String {
    synchronized(stateLock) {
      if (!hasState) return ""
      return buildFullPersistedJsonLocked()
    }
  }

  fun saveFullStateAsync(json: String, versionTs: Long = System.currentTimeMillis()) {
    if (json.isBlank()) return
    val incoming = try {
      JSONObject(json)
    } catch (_: Exception) {
      return
    }
    synchronized(stateLock) {
      val prevHotFingerprint = buildHotContentFingerprintLocked()

      libraryDir = incoming.optString("libraryDir", libraryDir)
      val incomingMode = incoming.opt("defaultMode")
      if (incomingMode != null && incomingMode !== JSONObject.NULL) {
        defaultModeValue = incomingMode
      }
      if (incoming.has("volumeKeys")) {
        volumeKeys = incoming.optBoolean("volumeKeys", volumeKeys)
      }
      if (incoming.has("lastUpdateCheckAt")) {
        lastUpdateCheckAt = incoming.optLong("lastUpdateCheckAt", lastUpdateCheckAt)
      }
      if (incoming.has("latestVersionCode")) {
        latestVersionCode = incoming.optLong("latestVersionCode", latestVersionCode)
      }
      if (incoming.has("latestVersionName")) {
        latestVersionName = incoming.optString("latestVersionName", latestVersionName)
      }
      if (incoming.has("latestNotes")) {
        latestNotes = incoming.optString("latestNotes", latestNotes)
      }
      if (incoming.has("latestReleaseUrl")) {
        latestReleaseUrl = incoming.optString("latestReleaseUrl", latestReleaseUrl)
      }
      if (incoming.has("latestApkUrl")) {
        latestApkUrl = incoming.optString("latestApkUrl", latestApkUrl)
      }

      // Merge progress monotonically: never allow a stale Blood snapshot to roll back newer native progress
      val incomingProgress = parseProgressArray(incoming.optJSONArray("progress"))
      mergeProgressLocked(incomingProgress, versionTs)

      // Merge readChapters: honor Blood's list while preserving any native auto-reads not yet seen by Blood
      if (incoming.has("readChapters")) {
        val incomingReadArr = incoming.optJSONArray("readChapters")
        val mergedRead = LinkedHashSet<String>()
        if (incomingReadArr != null) {
          for (i in 0 until incomingReadArr.length()) {
            val chId = incomingReadArr.optString(i, "")
            if (chId.isNotEmpty()) {
              mergedRead.add(chId)
              // Blood now knows about this chapter, so clear pending native auto-read guard
              nativeMarkedRead.remove(chId)
            }
          }
        }
        // Union any native auto-read chapters that Blood's stale snapshot did not yet include
        for (chId in nativeMarkedRead.keys) {
          if (chId.isNotEmpty()) {
            mergedRead.add(chId)
          }
        }
        readChapters.clear()
        readChapters.addAll(mergedRead)
      }

      val newHotFingerprint = buildHotContentFingerprintLocked()
      if (!hasState || newHotFingerprint != prevHotFingerprint || newHotFingerprint != lastHotFingerprint) {
        stateVersion += 1L
        prefsDirty = true
      }

      // Cold scraped metadata: only mark dirty if actually changed
      if (incoming.has("scraped")) {
        val scrapedArr = incoming.optJSONArray("scraped") ?: JSONArray()
        val normalizedScraped = scrapedArr.toString()
        if (normalizedScraped != scrapedJsonStr) {
          scrapedJsonStr = normalizedScraped
          scrapedDirty = true
        }
      }

      hasState = true
      if (prefsDirty || scrapedDirty) {
        scheduleFlushLocked()
      }
    }
  }

  fun saveScrapedOnlyAsync(scrapedJsonArray: String) {
    if (scrapedJsonArray.isBlank()) return
    val normalized = try {
      JSONArray(scrapedJsonArray).toString()
    } catch (_: Exception) {
      return
    }
    synchronized(stateLock) {
      if (normalized != scrapedJsonStr) {
        scrapedJsonStr = normalized
        scrapedDirty = true
        hasState = true
        scheduleFlushLocked()
      }
    }
  }

  fun recordReaderProgress(
    seriesId: String,
    seriesTitle: String,
    chapterId: String,
    chapterTitle: String,
    chapterIndex: Int,
    page: Int,
    total: Int,
    markRead: Boolean,
  ) {
    if (seriesId.isBlank() || chapterId.isBlank()) return
    synchronized(stateLock) {
      val now = maxOf(System.currentTimeMillis(), lastProgressTs + 1L)
      lastProgressTs = now

      val existing = progressList.firstOrNull { it.seriesId == seriesId }
      val resolvedSeriesTitle = seriesTitle.ifBlank { existing?.seriesTitle.orEmpty() }
      val resolvedChapterTitle = chapterTitle.ifBlank { existing?.chapterTitle.orEmpty() }
      val record = ProgressRecord(
        seriesId = seriesId,
        seriesTitle = resolvedSeriesTitle,
        chapterId = chapterId,
        chapterTitle = resolvedChapterTitle,
        chapterIndex = chapterIndex.coerceAtLeast(0),
        page = page.coerceAtLeast(0),
        total = total.coerceAtLeast(0),
        updatedAt = now,
      )

      progressList.removeAll { it.seriesId == seriesId }
      progressList.add(0, record)
      nativeProgressTsBySeries[seriesId] = now

      if (markRead) {
        if (!readChapters.contains(chapterId)) {
          readChapters.add(chapterId)
        }
        nativeMarkedRead[chapterId] = now
      }

      hasState = true
      stateVersion += 1L
      prefsDirty = true
      scheduleFlushLocked()
    }
  }

  fun flushNow() {
    synchronized(ioLock) {
      val dir: File
      val hotPayload: String?
      val hotFingerprintSnapshot: String?
      val coldPayload: String?
      val indexPayload: String?

      synchronized(stateLock) {
        pendingFlush?.cancel(false)
        pendingFlush = null
        val d = baseDir ?: return
        if (!prefsDirty && !scrapedDirty && !indexDirty) return
        dir = d
        hotPayload = if (prefsDirty) buildHotFileJsonLocked() else null
        hotFingerprintSnapshot = if (prefsDirty) buildHotContentFingerprintLocked() else null
        coldPayload = if (scrapedDirty) scrapedJsonStr else null
        indexPayload = if (indexDirty) buildIndexFileJsonLocked() else null
        prefsDirty = false
        scrapedDirty = false
        indexDirty = false
      }

      var hotFailed = false
      var coldFailed = false
      var indexFailed = false
      try {
        if (hotPayload != null) {
          writeFileAtomic(File(dir, HOT_FILE), hotPayload)
          synchronized(stateLock) {
            if (hotFingerprintSnapshot != null) {
              lastHotFingerprint = hotFingerprintSnapshot
            }
          }
        }
      } catch (_: Exception) {
        hotFailed = true
      }
      try {
        if (coldPayload != null) {
          writeFileAtomic(File(dir, COLD_FILE), coldPayload)
        }
      } catch (_: Exception) {
        coldFailed = true
      }
      try {
        if (indexPayload != null) {
          writeFileAtomic(File(dir, INDEX_FILE), indexPayload)
        }
      } catch (_: Exception) {
        indexFailed = true
      }

      if (hotFailed || coldFailed || indexFailed) {
        synchronized(stateLock) {
          if (hotFailed) prefsDirty = true
          if (coldFailed) scrapedDirty = true
          if (indexFailed) indexDirty = true
        }
      }
    }
  }

  fun loadLibraryIndexJson(rootPath: String): String? {
    if (rootPath.isBlank()) return null
    val key = normalizeRootKey(rootPath)
    synchronized(stateLock) {
      return libraryIndexes[key]
    }
  }

  fun saveLibraryIndexAsync(rootPath: String, indexJson: String) {
    if (rootPath.isBlank() || indexJson.isBlank()) return
    val key = normalizeRootKey(rootPath)
    synchronized(stateLock) {
      if (libraryIndexes[key] == indexJson) return
      libraryIndexes[key] = indexJson
      indexDirty = true
      scheduleFlushLocked()
    }
  }

  private fun normalizeRootKey(rootPath: String): String {
    return rootPath.trim().trimEnd('/')
  }

  private fun resetMemoryLocked() {
    hasState = false
    libraryDir = ""
    defaultModeValue = "Rtl"
    volumeKeys = true
    progressList.clear()
    readChapters.clear()
    lastUpdateCheckAt = 0L
    latestVersionCode = 0L
    latestVersionName = ""
    latestNotes = ""
    latestReleaseUrl = ""
    latestApkUrl = ""
    stateVersion = 0L
    lastProgressTs = 0L
    nativeMarkedRead.clear()
    nativeProgressTsBySeries.clear()
    scrapedJsonStr = "[]"
    libraryIndexes.clear()
    prefsDirty = false
    scrapedDirty = false
    indexDirty = false
    lastHotFingerprint = ""
  }

  private fun loadOrMigrateLocked(dir: File) {
    // 1. Load library incremental index cache if present
    val indexFile = File(dir, INDEX_FILE)
    if (indexFile.exists() && indexFile.length() > 0L) {
      try {
        val rootObj = JSONObject(indexFile.readText(Charsets.UTF_8))
        val keys = rootObj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          val v = rootObj.opt(k)
          if (v is JSONObject) {
            libraryIndexes[normalizeRootKey(k)] = v.toString()
          } else if (v is String && v.isNotBlank()) {
            libraryIndexes[normalizeRootKey(k)] = v
          }
        }
      } catch (_: Exception) {
        // Ignore corrupted index cache; scanner will rebuild automatically
      }
    }

    // 2. Load new hot + cold split files if already migrated
    val hotFile = File(dir, HOT_FILE)
    if (hotFile.exists() && hotFile.length() > 0L) {
      val hotObj = try {
        JSONObject(hotFile.readText(Charsets.UTF_8))
      } catch (_: Exception) {
        null
      }
      if (hotObj != null) {
        applyHotJsonLocked(hotObj)
        val coldFile = File(dir, COLD_FILE)
        if (coldFile.exists() && coldFile.length() > 0L) {
          scrapedJsonStr = parseScrapedFile(coldFile)
        }
        hasState = true
        lastHotFingerprint = buildHotContentFingerprintLocked()
        return
      }
    }

    // 3. Seamless lossless migration from legacy just_manga_state.json -> blood-native.json
    val legacyObj = readLegacyStateObject(dir)
    if (legacyObj != null) {
      applyHotJsonLocked(legacyObj)
      val scrapedArr = legacyObj.optJSONArray("scraped")
      scrapedJsonStr = scrapedArr?.toString() ?: "[]"
      stateVersion = maxOf(stateVersion, 1L)
      hasState = true

      val hotPayload = buildHotFileJsonLocked()
      val coldPayload = scrapedJsonStr
      try {
        writeFileAtomic(File(dir, HOT_FILE), hotPayload)
        writeFileAtomic(File(dir, COLD_FILE), coldPayload)
        lastHotFingerprint = buildHotContentFingerprintLocked()
      } catch (_: Exception) {
        prefsDirty = true
        scrapedDirty = true
      }
      // Preserve legacy files intact (never delete) so rollback/upgrade is 100% lossless
    }
  }

  private fun readLegacyStateObject(dir: File): JSONObject? {
    val legacyPrimary = File(dir, LEGACY_STATE_FILE)
    if (legacyPrimary.exists() && legacyPrimary.length() > 0L) {
      try {
        return JSONObject(legacyPrimary.readText(Charsets.UTF_8))
      } catch (_: Exception) {
        // Fall through to older legacy file
      }
    }

    val legacyBlood = File(dir, LEGACY_BLOOD_FILE)
    if (legacyBlood.exists() && legacyBlood.length() > 0L) {
      try {
        val wrapper = JSONObject(legacyBlood.readText(Charsets.UTF_8))
        val raw = wrapper.optString("just_manga_v1", "")
        if (raw.isNotBlank()) {
          return JSONObject(raw)
        }
      } catch (_: Exception) {
        // Ignore corrupt legacy store
      }
    }
    return null
  }

  private fun parseScrapedFile(file: File): String {
    return try {
      val raw = file.readText(Charsets.UTF_8).trim()
      when {
        raw.startsWith("[") -> JSONArray(raw).toString()
        raw.startsWith("{") -> (JSONObject(raw).optJSONArray("scraped") ?: JSONArray()).toString()
        else -> "[]"
      }
    } catch (_: Exception) {
      "[]"
    }
  }

  private fun applyHotJsonLocked(obj: JSONObject) {
    libraryDir = obj.optString("libraryDir", "")
    val modeVal = obj.opt("defaultMode")
    if (modeVal != null && modeVal !== JSONObject.NULL) {
      defaultModeValue = modeVal
    }
    volumeKeys = obj.optBoolean("volumeKeys", true)
    progressList.clear()
    progressList.addAll(parseProgressArray(obj.optJSONArray("progress")))
    lastProgressTs = progressList.maxOfOrNull { it.updatedAt } ?: 0L

    readChapters.clear()
    val readArr = obj.optJSONArray("readChapters")
    if (readArr != null) {
      val seen = LinkedHashSet<String>()
      for (i in 0 until readArr.length()) {
        val chId = readArr.optString(i, "")
        if (chId.isNotEmpty() && seen.add(chId)) {
          readChapters.add(chId)
        }
      }
    }

    lastUpdateCheckAt = obj.optLong("lastUpdateCheckAt", 0L)
    latestVersionCode = obj.optLong("latestVersionCode", 0L)
    latestVersionName = obj.optString("latestVersionName", "")
    latestNotes = obj.optString("latestNotes", "")
    latestReleaseUrl = obj.optString("latestReleaseUrl", "")
    latestApkUrl = obj.optString("latestApkUrl", "")
    stateVersion = obj.optLong("stateVersion", 0L)
  }

  private fun parseProgressArray(arr: JSONArray?): List<ProgressRecord> {
    if (arr == null) return emptyList()
    val out = ArrayList<ProgressRecord>(arr.length())
    val seen = HashSet<String>()
    for (i in 0 until arr.length()) {
      val item = arr.optJSONObject(i) ?: continue
      val sid = item.optString("seriesId", "")
      if (sid.isEmpty() || !seen.add(sid)) continue
      out.add(
        ProgressRecord(
          seriesId = sid,
          seriesTitle = item.optString("seriesTitle", ""),
          chapterId = item.optString("chapterId", ""),
          chapterTitle = item.optString("chapterTitle", ""),
          chapterIndex = item.optInt("chapterIndex", 0).coerceAtLeast(0),
          page = item.optInt("page", 0).coerceAtLeast(0),
          total = item.optInt("total", 0).coerceAtLeast(0),
          updatedAt = item.optLong("updatedAt", 0L),
        )
      )
    }
    return out
  }

  private fun mergeProgressLocked(incoming: List<ProgressRecord>, versionTs: Long) {
    val existingBySeries = LinkedHashMap<String, ProgressRecord>(progressList.size)
    for (rec in progressList) {
      existingBySeries[rec.seriesId] = rec
    }
    val incomingBySeries = LinkedHashMap<String, ProgressRecord>(incoming.size)
    for (rec in incoming) {
      incomingBySeries[rec.seriesId] = rec
    }

    val allIds = LinkedHashSet<String>()
    for (rec in progressList) allIds.add(rec.seriesId)
    for (rec in incoming) allIds.add(rec.seriesId)

    val merged = ArrayList<ProgressRecord>(allIds.size)
    for (sid in allIds) {
      val cur = existingBySeries[sid]
      val inc = incomingBySeries[sid]
      val chosen = when {
        cur == null -> inc!!
        inc == null -> cur
        else -> {
          val nativeTs = nativeProgressTsBySeries[sid] ?: 0L
          val nativeIsFresher = cur.updatedAt > inc.updatedAt || (nativeTs > 0L && nativeTs > versionTs)
          if (nativeIsFresher) {
            // Keep fresher native progress, enriching title if native lacked it
            if (cur.seriesTitle.isBlank() && inc.seriesTitle.isNotBlank()) {
              cur.copy(seriesTitle = inc.seriesTitle)
            } else {
              cur
            }
          } else {
            inc
          }
        }
      }
      merged.add(chosen)
    }

    // Most recently updated series stays at index 0
    merged.sortWith(compareByDescending<ProgressRecord> { it.updatedAt })
    progressList.clear()
    progressList.addAll(merged)
    val maxTs = progressList.maxOfOrNull { it.updatedAt } ?: 0L
    if (maxTs > lastProgressTs) {
      lastProgressTs = maxTs
    }
  }

  private fun buildHotFieldsObjectLocked(): JSONObject {
    val progressArr = JSONArray()
    for (p in progressList) {
      progressArr.put(p.toJson())
    }
    val readArr = JSONArray()
    for (chId in readChapters) {
      readArr.put(chId)
    }
    return JSONObject().apply {
      put("libraryDir", libraryDir)
      put("defaultMode", defaultModeValue)
      put("volumeKeys", volumeKeys)
      put("progress", progressArr)
      put("readChapters", readArr)
      put("lastUpdateCheckAt", lastUpdateCheckAt)
      put("latestVersionCode", latestVersionCode)
      put("latestVersionName", latestVersionName)
      put("latestNotes", latestNotes)
      put("latestReleaseUrl", latestReleaseUrl)
      put("latestApkUrl", latestApkUrl)
    }
  }

  private fun buildHotContentFingerprintLocked(): String {
    return buildHotFieldsObjectLocked().toString()
  }

  private fun buildHotFileJsonLocked(): String {
    return buildHotFieldsObjectLocked().apply {
      put("stateVersion", stateVersion)
    }.toString()
  }

  private fun buildFullPersistedJsonLocked(): String {
    val obj = buildHotFieldsObjectLocked()
    val scrapedArr = try {
      JSONArray(scrapedJsonStr)
    } catch (_: Exception) {
      JSONArray()
    }
    obj.put("scraped", scrapedArr)
    return obj.toString()
  }

  private fun buildIndexFileJsonLocked(): String {
    val obj = JSONObject()
    for ((rootKey, rawJson) in libraryIndexes) {
      try {
        obj.put(rootKey, JSONObject(rawJson))
      } catch (_: Exception) {
        obj.put(rootKey, rawJson)
      }
    }
    return obj.toString()
  }

  private fun scheduleFlushLocked() {
    pendingFlush?.cancel(false)
    pendingFlush = scheduler.schedule({ flushNow() }, DEBOUNCE_MS, TimeUnit.MILLISECONDS)
  }

  private fun writeFileAtomic(dst: File, payload: String) {
    dst.parentFile?.mkdirs()
    val tmp = File(dst.parentFile, "${dst.name}.tmp")
    val bytes = payload.toByteArray(Charsets.UTF_8)
    FileOutputStream(tmp).use { fos ->
      fos.write(bytes)
      fos.flush()
      try {
        fos.fd.sync()
      } catch (_: Exception) {
        // Ignore fsync unsupported on virtual filesystems
      }
    }
    if (!tmp.renameTo(dst)) {
      tmp.copyTo(dst, overwrite = true)
      tmp.delete()
    }
  }
}
