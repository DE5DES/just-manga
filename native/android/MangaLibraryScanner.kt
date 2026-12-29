package com.de5des.justmanga

import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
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
  fun defaultLibraryDir(): File {
    val root = Environment.getExternalStorageDirectory()
    return File(root, "Just Manga")
  }

  fun ensureDirectory(path: String): Boolean {
    val dir = File(path)
    return if (dir.exists()) dir.isDirectory else dir.mkdirs()
  }

  fun scanLibrary(context: Context, rootPath: String): JSONObject {
    val t0 = System.nanoTime()
    val root = File(rootPath)
    val coverCacheDir = File(context.cacheDir, "covers").apply { mkdirs() }
    val seriesList = ArrayList<ScannedSeries>()

    if (root.exists() && root.isDirectory) {
      val children = (root.listFiles() ?: emptyArray())
        .filter { !it.name.startsWith(".") }
        .sortedWith(compareBy(NaturalOrder) { it.name })

      for (child in children) {
        if (child.isDirectory) {
          val scanned = scanSeriesFolder(context, child, coverCacheDir)
          if (scanned != null) seriesList.add(scanned)
        } else if (child.isFile && NaturalOrder.isSupportedChapterFile(child.name)) {
          val scanned = scanSingleFileSeries(context, child, coverCacheDir)
          if (scanned != null) seriesList.add(scanned)
        }
      }
    }

    val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
    val arr = JSONArray()
    for (s in seriesList) {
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
      arr.put(JSONObject().apply {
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
      })
    }

    return JSONObject().apply {
      put("rootPath", root.absolutePath)
      put("exists", root.exists() && root.isDirectory)
      put("scanMs", elapsedMs)
      put("series", arr)
    }
  }

  private fun scanSeriesFolder(context: Context, dir: File, coverCacheDir: File): ScannedSeries? {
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
    var meta = ComicInfoParser.parseFile(File(dir, "ComicInfo.xml"))
    if (meta == null) {
      val firstFile = chapterFiles.firstOrNull()
      if (firstFile != null) {
        meta = when (NaturalOrder.extOf(firstFile.name)) {
          "cbz", "zip" -> ComicInfoParser.parseFromZip(firstFile)
          "epub" -> ComicInfoParser.parseFromEpub(firstFile)
          else -> null
        }
      }
    }

    // Cover priority: cover.jpg/png/webp in series folder -> cached thumbnail extracted from first chapter
    val explicitCover = entries.firstOrNull { it.isFile && NaturalOrder.isCoverFileName(it.name) }
    val coverUri = if (explicitCover != null) {
      "file://${explicitCover.absolutePath}"
    } else {
      resolveOrExtractCover(context, chapters.first().path, coverCacheDir)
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

  private fun scanSingleFileSeries(context: Context, file: File, coverCacheDir: File): ScannedSeries {
    val ext = NaturalOrder.extOf(file.name)
    val meta = when (ext) {
      "cbz", "zip" -> ComicInfoParser.parseFromZip(file)
      "epub" -> ComicInfoParser.parseFromEpub(file)
      else -> null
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
      coverUri = resolveOrExtractCover(context, file.absolutePath, coverCacheDir),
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

  private fun resolveOrExtractCover(context: Context, chapterPath: String, coverCacheDir: File): String {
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
              val ordered = EpubOrderResolver.resolveImageEntries(f)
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
          val tmp = File(coverCacheDir, "$key.raw")
          val ok = LibArchivePageSource.extractFirstImage(f, tmp)
          val decoded = if (ok) BitmapDecodeUtil.decodeFile(tmp, 420, 630) else null
          tmp.delete()
          decoded
        }
        else -> null
      }
      if (bmp != null) {
        FileOutputStream(cached).use { out ->
          bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        }
        bmp.recycle()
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
