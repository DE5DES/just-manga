package com.de5des.justmanga.engine

import com.de5des.justmanga.data.NativeStateStore

import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.ZipFile

data class ScannedChapter(
  val id: String,
  val title: String,
  val path: String,
  val format: String,
  val sizeMb: Double,
)

data class ScannedSeries(
  val id: String,
  val title: String,
  val path: String,
  val coverUri: String,
  val author: String,
  val summary: String,
  val genres: String,
  val isManga: Boolean,
  val chapters: List<ScannedChapter>,
)

object MangaLibraryScanner {
  private const val MAX_SCAN_THREADS = 4

  private data class CachedIndexEntry(
    val path: String,
    val dirMtime: Long,
    val childSig: String,
    val seriesJson: JSONObject?,
  )

  private data class CandidateEntry(
    val file: File,
    val path: String,
    val dirMtime: Long,
    val childSig: String,
  )

  fun defaultLibraryDir(): File {
    val root = Environment.getExternalStorageDirectory()
    return File(root, "Just Manga")
  }

  fun ensureDirectory(path: String): Boolean {
    val dir = File(path)
    return if (dir.exists()) dir.isDirectory else dir.mkdirs()
  }

  /**
   * Computes a lightweight microsecond-level fingerprint for a series folder or single-file series.
   * Captures directory mtime, child count, direct child (name:size:mtime), and subfolder (mtime:childCount).
   */
  fun computeDirSignature(target: File): Pair<Long, String> {
    val mtime = target.lastModified()
    if (!target.exists()) return Pair(0L, "missing")
    if (target.isFile) {
      val raw = "F|${target.name}|${target.length()}|$mtime"
      return Pair(mtime, "1:${stableId(raw)}")
    }
    val children = (target.listFiles() ?: emptyArray())
      .filter { !it.name.startsWith(".") }
      .sortedBy { it.name }
    val sb = StringBuilder(children.size * 48)
    for (c in children) {
      if (c.isFile) {
        sb.append("f:").append(c.name).append(':').append(c.length()).append(':').append(c.lastModified()).append(';')
      } else if (c.isDirectory) {
        val subCount = c.list()?.size ?: 0
        sb.append("d:").append(c.name).append(':').append(c.lastModified()).append(':').append(subCount).append(';')
      }
    }
    return Pair(mtime, "${children.size}:${stableId(sb.toString())}")
  }

  /**
   * Returns cached library snapshot immediately for cold-start bootstrap (zero filesystem walk).
   */
  fun loadCachedLibrary(rootPath: String): JSONObject? {
    val root = File(rootPath)
    if (!root.exists() || !root.isDirectory) return null
    val rawIndex = NativeStateStore.loadLibraryIndexJson(root.absolutePath) ?: return null
    return try {
      val obj = JSONObject(rawIndex)
      val entries = obj.optJSONArray("entries") ?: return null
      val seriesArr = JSONArray()
      for (i in 0 until entries.length()) {
        val entry = entries.optJSONObject(i) ?: continue
        val seriesObj = entry.optJSONObject("series") ?: continue
        seriesArr.put(seriesObj)
      }
      JSONObject().apply {
        put("rootPath", root.absolutePath)
        put("exists", true)
        put("scanMs", 0L)
        put("fromCache", true)
        put("series", seriesArr)
      }
    } catch (_: Exception) {
      null
    }
  }

  fun scanLibrary(context: Context, rootPath: String): JSONObject {
    val result = scanLibraryIncremental(context, rootPath, forceFull = true)
    return JSONObject().apply {
      put("rootPath", result.optString("rootPath", File(rootPath).absolutePath))
      put("exists", result.optBoolean("exists", false))
      put("scanMs", result.optLong("scanMs", 0L))
      put("fromCache", false)
      put("series", result.optJSONArray("series") ?: JSONArray())
    }
  }

  fun scanLibraryIncremental(context: Context, rootPath: String, forceFull: Boolean): JSONObject {
    val coverCacheDir = File(context.cacheDir, "covers").apply { mkdirs() }
    return scanLibraryIncrementalInternal(
      rootPath = rootPath,
      coverCacheDir = coverCacheDir,
      forceFull = forceFull,
      coverExtractor = { chapterPath, cacheDir -> resolveOrExtractCover(chapterPath, cacheDir) },
      metadataExtractor = null,
    )
  }

  /**
   * Core incremental + 4-thread parallel library scanner.
   * Injectable extractors allow pure JVM unit tests without Android Bitmap/Xml runtime.
   */
  internal fun scanLibraryIncrementalInternal(
    rootPath: String,
    coverCacheDir: File,
    forceFull: Boolean,
    coverExtractor: (chapterPath: String, coverCacheDir: File) -> String,
    metadataExtractor: ((file: File, isSeriesDir: Boolean) -> LocalComicMeta?)? = null,
  ): JSONObject {
    val t0 = System.nanoTime()
    val root = File(rootPath)
    val rootAbs = root.absolutePath
    coverCacheDir.mkdirs()

    val cachedMap = LinkedHashMap<String, CachedIndexEntry>()
    val rawIndex = NativeStateStore.loadLibraryIndexJson(rootAbs)
    var hasValidCache = false
    if (rawIndex != null) {
      try {
        val obj = JSONObject(rawIndex)
        val entries = obj.optJSONArray("entries")
        if (entries != null) {
          hasValidCache = true
          for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val p = e.optString("path", "")
            if (p.isEmpty()) continue
            cachedMap[p] = CachedIndexEntry(
              path = p,
              dirMtime = e.optLong("dirMtime", -1L),
              childSig = e.optString("childSig", ""),
              seriesJson = e.optJSONObject("series"),
            )
          }
        }
      } catch (_: Exception) {
        cachedMap.clear()
        hasValidCache = false
      }
    }

    val exists = root.exists() && root.isDirectory
    if (!exists) {
      val hadCached = cachedMap.isNotEmpty()
      if (hadCached) {
        val emptyIndex = JSONObject().apply {
          put("rootPath", rootAbs)
          put("entries", JSONArray())
        }
        NativeStateStore.saveLibraryIndexAsync(rootAbs, emptyIndex.toString())
      }
      val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
      return JSONObject().apply {
        put("changed", forceFull || hadCached)
        put("rootPath", rootAbs)
        put("exists", false)
        put("scanMs", elapsedMs)
        put("series", JSONArray())
      }
    }

    val children = (root.listFiles() ?: emptyArray())
      .filter { !it.name.startsWith(".") }
      .filter { it.isDirectory || (it.isFile && NaturalOrder.isSupportedChapterFile(it.name)) }
      .sortedWith(compareBy(NaturalOrder) { it.name })

    val candidates = ArrayList<CandidateEntry>(children.size)
    val currentPathSet = HashSet<String>(children.size)
    for (child in children) {
      val (mtime, sig) = computeDirSignature(child)
      val abs = child.absolutePath
      currentPathSet.add(abs)
      candidates.add(CandidateEntry(child, abs, mtime, sig))
    }

    val resolvedByPath = HashMap<String, JSONObject?>(candidates.size)
    val misses = ArrayList<CandidateEntry>()

    for (cand in candidates) {
      val cached = cachedMap[cand.path]
      val hit = !forceFull &&
        hasValidCache &&
        cached != null &&
        cached.dirMtime == cand.dirMtime &&
        cached.childSig == cand.childSig &&
        isCachedCoverValid(cached.seriesJson)

      if (hit) {
        resolvedByPath[cand.path] = cached!!.seriesJson
      } else {
        misses.add(cand)
      }
    }

    val removedAny = cachedMap.keys.any { it !in currentPathSet }
    val orderChanged = hasValidCache && cachedMap.keys.toList() != candidates.map { it.path }

    if (!forceFull && hasValidCache && misses.isEmpty() && !removedAny && !orderChanged) {
      val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
      return JSONObject().apply {
        put("changed", false)
        put("rootPath", rootAbs)
        put("exists", true)
        put("scanMs", elapsedMs)
        put("series", JSONArray())
      }
    }

    // Scan only missed/changed directories using up to 4 concurrent worker threads
    if (misses.size == 1) {
      val cand = misses[0]
      val scanned = scanCandidate(cand.file, coverCacheDir, coverExtractor, metadataExtractor)
      resolvedByPath[cand.path] = scanned?.let { seriesToJson(it) }
    } else if (misses.size > 1) {
      val threadCount = minOf(MAX_SCAN_THREADS, misses.size)
      val pool = Executors.newFixedThreadPool(threadCount) { r ->
        Thread(r, "JustManga-Scan").apply { isDaemon = true }
      }
      try {
        val futures = misses.map { cand ->
          cand.path to pool.submit(Callable {
            val scanned = scanCandidate(cand.file, coverCacheDir, coverExtractor, metadataExtractor)
            scanned?.let { seriesToJson(it) }
          })
        }
        for ((path, fut) in futures) {
          resolvedByPath[path] = try {
            fut.get()
          } catch (_: Exception) {
            null
          }
        }
      } finally {
        pool.shutdown()
      }
    }

    val seriesArr = JSONArray()
    val indexEntriesArr = JSONArray()
    for (cand in candidates) {
      val sJson = resolvedByPath[cand.path]
      if (sJson != null) {
        seriesArr.put(sJson)
      }
      indexEntriesArr.put(JSONObject().apply {
        put("path", cand.path)
        put("dirMtime", cand.dirMtime)
        put("childSig", cand.childSig)
        if (sJson != null) {
          put("series", sJson)
        }
      })
    }

    val newIndexObj = JSONObject().apply {
      put("rootPath", rootAbs)
      put("entries", indexEntriesArr)
    }
    NativeStateStore.saveLibraryIndexAsync(rootAbs, newIndexObj.toString())

    val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
    return JSONObject().apply {
      put("changed", true)
      put("rootPath", rootAbs)
      put("exists", true)
      put("scanMs", elapsedMs)
      put("series", seriesArr)
    }
  }

  private fun isCachedCoverValid(seriesJson: JSONObject?): Boolean {
    if (seriesJson == null) return true
    val coverUri = seriesJson.optString("coverUri", "")
    if (coverUri.isEmpty()) return true
    if (coverUri.startsWith("file://")) {
      val f = File(coverUri.removePrefix("file://"))
      return f.exists() && f.length() > 0L
    }
    return true
  }

  private fun scanCandidate(
    child: File,
    coverCacheDir: File,
    coverExtractor: (String, File) -> String,
    metadataExtractor: ((File, Boolean) -> LocalComicMeta?)?,
  ): ScannedSeries? {
    return if (child.isDirectory) {
      scanSeriesFolder(child, coverCacheDir, coverExtractor, metadataExtractor)
    } else if (child.isFile && NaturalOrder.isSupportedChapterFile(child.name)) {
      scanSingleFileSeries(child, coverCacheDir, coverExtractor, metadataExtractor)
    } else {
      null
    }
  }

  private fun seriesToJson(s: ScannedSeries): JSONObject {
    val chArr = JSONArray()
    for (c in s.chapters) {
      chArr.put(JSONObject().apply {
        put("id", c.id)
        put("title", c.title)
        put("path", c.path)
        put("format", c.format)
        put("sizeMb", c.sizeMb)
      })
    }
    return JSONObject().apply {
      put("id", s.id)
      put("title", s.title)
      put("path", s.path)
      put("coverUri", s.coverUri)
      put("author", s.author)
      put("summary", s.summary)
      put("genres", s.genres)
      put("isManga", s.isManga)
      put("chapterCount", s.chapters.size)
      put("chapters", chArr)
    }
  }

  private fun scanSeriesFolder(
    dir: File,
    coverCacheDir: File,
    coverExtractor: (String, File) -> String,
    metadataExtractor: ((File, Boolean) -> LocalComicMeta?)?,
  ): ScannedSeries? {
    val entries = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
    val chapterFiles = entries
      .filter { it.isFile && NaturalOrder.isSupportedChapterFile(it.name) }
      .sortedWith(compareBy(NaturalOrder) { it.name })

    val subChapterDirs = entries
      .filter { it.isDirectory && hasDirectImages(it) }
      .sortedWith(compareBy(NaturalOrder) { it.name })

    val directImages = entries
      .filter { it.isFile && NaturalOrder.isImageName(it.name) && !NaturalOrder.isCoverFileName(it.name) }
      .sortedWith(compareBy(NaturalOrder) { it.name })

    val chapters = ArrayList<ScannedChapter>()
    for (f in chapterFiles) {
      chapters.add(
        ScannedChapter(
          id = stableId(f.absolutePath),
          title = NaturalOrder.stripExtension(f.name),
          path = f.absolutePath,
          format = NaturalOrder.extOf(f.name).uppercase(),
          sizeMb = Math.round(f.length() * 10.0 / (1024.0 * 1024.0)) / 10.0,
        )
      )
    }
    for (sub in subChapterDirs) {
      chapters.add(
        ScannedChapter(
          id = stableId(sub.absolutePath),
          title = sub.name,
          path = sub.absolutePath,
          format = "DIR",
          sizeMb = 0.0,
        )
      )
    }
    if (chapters.isEmpty() && directImages.isNotEmpty()) {
      chapters.add(
        ScannedChapter(
          id = stableId(dir.absolutePath),
          title = dir.name,
          path = dir.absolutePath,
          format = "DIR",
          sizeMb = 0.0,
        )
      )
    }
    if (chapters.isEmpty()) return null

    chapters.sortWith(compareBy(NaturalOrder) { it.title })

    // Local metadata priority: ComicInfo.xml in series folder -> first CBZ/EPUB internal metadata -> folder name
    var meta: LocalComicMeta? = if (metadataExtractor != null) {
      metadataExtractor(dir, true)
    } else {
      ComicInfoParser.parseFile(File(dir, "ComicInfo.xml"))
    }
    if (meta == null) {
      val firstFile = chapterFiles.firstOrNull()
      if (firstFile != null) {
        meta = if (metadataExtractor != null) {
          metadataExtractor(firstFile, false)
        } else {
          when (NaturalOrder.extOf(firstFile.name)) {
            "cbz", "zip" -> ComicInfoParser.parseFromZip(firstFile)
            "epub" -> ComicInfoParser.parseFromEpub(firstFile)
            else -> null
          }
        }
      }
    }

    // Cover priority: cover.jpg/png/webp in series folder -> cached thumbnail extracted from first chapter
    val explicitCover = entries.firstOrNull { it.isFile && NaturalOrder.isCoverFileName(it.name) }
    val coverUri = if (explicitCover != null) {
      "file://${explicitCover.absolutePath}"
    } else {
      coverExtractor(chapters.first().path, coverCacheDir)
    }

    return ScannedSeries(
      id = stableId(dir.absolutePath),
      title = meta?.title?.ifBlank { dir.name } ?: dir.name,
      path = dir.absolutePath,
      coverUri = coverUri,
      author = meta?.author.orEmpty(),
      summary = meta?.summary.orEmpty(),
      genres = meta?.genres.orEmpty(),
      isManga = meta?.isManga ?: true,
      chapters = chapters,
    )
  }

  private fun scanSingleFileSeries(
    file: File,
    coverCacheDir: File,
    coverExtractor: (String, File) -> String,
    metadataExtractor: ((File, Boolean) -> LocalComicMeta?)?,
  ): ScannedSeries {
    val ext = NaturalOrder.extOf(file.name)
    val meta = if (metadataExtractor != null) {
      metadataExtractor(file, false)
    } else {
      when (ext) {
        "cbz", "zip" -> ComicInfoParser.parseFromZip(file)
        "epub" -> ComicInfoParser.parseFromEpub(file)
        else -> null
      }
    }
    val stem = NaturalOrder.stripExtension(file.name)
    val ch = ScannedChapter(
      id = stableId(file.absolutePath),
      title = stem,
      path = file.absolutePath,
      format = ext.uppercase(),
      sizeMb = Math.round(file.length() * 10.0 / (1024.0 * 1024.0)) / 10.0,
    )
    return ScannedSeries(
      id = stableId(file.absolutePath),
      title = meta?.title?.ifBlank { stem } ?: stem,
      path = file.absolutePath,
      coverUri = coverExtractor(file.absolutePath, coverCacheDir),
      author = meta?.author.orEmpty(),
      summary = meta?.summary.orEmpty(),
      genres = meta?.genres.orEmpty(),
      isManga = meta?.isManga ?: true,
      chapters = listOf(ch),
    )
  }

  private fun hasDirectImages(dir: File): Boolean {
    val files = dir.listFiles() ?: return false
    return files.any { it.isFile && NaturalOrder.isImageName(it.name) }
  }

  private fun resolveOrExtractCover(chapterPath: String, coverCacheDir: File): String {
    val f = File(chapterPath)
    val key = stableId("${f.absolutePath}:${f.lastModified()}")
    val cached = File(coverCacheDir, "$key.jpg")
    if (cached.exists() && cached.length() > 0) {
      return "file://${cached.absolutePath}"
    }
    return try {
      val bmp: Bitmap? = when {
        f.isDirectory -> {
          val firstImg = (f.listFiles() ?: emptyArray())
            .filter { it.isFile && NaturalOrder.isImageName(it.name) }
            .sortedWith(compareBy(NaturalOrder) { it.name })
            .firstOrNull()
          if (firstImg != null) BitmapDecodeUtil.decodeFile(firstImg, 420, 630) else null
        }
        NaturalOrder.extOf(f.name) in setOf("cbz", "zip", "epub") -> {
          ZipFile(f).use { zf ->
            val firstEntry = if (NaturalOrder.extOf(f.name) == "epub") {
              // Fix B10: reuse already-opened ZipFile instead of opening EPUB twice
              val ordered = EpubOrderResolver.resolveImageEntries(zf)
              ordered.firstOrNull()?.let { zf.getEntry(it) }
            } else {
              null
            } ?: run {
              val imgs = ArrayList<java.util.zip.ZipEntry>()
              val en = zf.entries()
              while (en.hasMoreElements()) {
                val e = en.nextElement()
                if (!e.isDirectory && NaturalOrder.isImageName(e.name)) imgs.add(e)
              }
              imgs.minWithOrNull(compareBy(NaturalOrder) { it.name })
            }
            if (firstEntry != null) {
              val bytes = zf.getInputStream(firstEntry).use { it.readBytes() }
              BitmapDecodeUtil.decodeBytes(bytes, firstEntry.name, 420, 630)
            } else null
          }
        }
        NaturalOrder.extOf(f.name) == "pdf" -> {
          PdfPageSource(f).use { it.decodePage(0, 420, 630) }
        }
        NaturalOrder.extOf(f.name) in setOf("cbr", "rar", "cb7", "7z", "cbt", "tar") -> {
          val tmp = File(coverCacheDir, "$key.${System.nanoTime()}.raw")
          val ok = LibArchivePageSource.extractFirstImage(f, tmp)
          val decoded = if (ok) BitmapDecodeUtil.decodeFile(tmp, 420, 630) else null
          tmp.delete()
          decoded
        }
        else -> null
      }
      if (bmp != null) {
        val tmpOut = File(coverCacheDir, "$key.${System.nanoTime()}.tmp")
        FileOutputStream(tmpOut).use { out ->
          bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        }
        bmp.recycle()
        if (!tmpOut.renameTo(cached)) {
          tmpOut.copyTo(cached, overwrite = true)
          tmpOut.delete()
        }
        "file://${cached.absolutePath}"
      } else {
        ""
      }
    } catch (_: Exception) {
      ""
    }
  }

  private fun stableId(raw: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
    return digest.take(8).joinToString("") { "%02x".format(it) }
  }
}
