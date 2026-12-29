package com.de5des.justmanga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Xml
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import org.xmlpull.v1.XmlPullParser
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class DecodedPage(
  val bitmap: Bitmap,
  val width: Int,
  val height: Int,
  val cacheHit: Boolean,
  val decodeMs: Long,
)

interface MangaPageSource : Closeable {
  val sourceId: String
  val pageCount: Int
  fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap?
  fun probeAspectRatio(index: Int): Float = 0.707f
}

object BitmapDecodeUtil {
  private fun isModernSystemFormat(name: String): Boolean {
    val ext = NaturalOrder.extOf(name)
    return ext == "avif" || ext == "heic" || ext == "heif"
  }

  fun decodeBytes(bytes: ByteArray, nameHint: String, maxWidth: Int, maxHeight: Int): Bitmap? {
    if (bytes.isEmpty()) return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isModernSystemFormat(nameHint)) {
      try {
        val src = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
          decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
          val size = info.size
          val scale = computeScale(size.width, size.height, maxWidth, maxHeight)
          if (scale < 1f) {
            decoder.setTargetSize(
              (size.width * scale).toInt().coerceAtLeast(1),
              (size.height * scale).toInt().coerceAtLeast(1)
            )
          }
        }
      } catch (_: Exception) {
        // Fall through to BitmapFactory
      }
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return try {
          val src = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
          ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = computeScale(info.size.width, info.size.height, maxWidth, maxHeight)
            if (scale < 1f) {
              decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1)
              )
            }
          }
        } catch (_: Exception) {
          null
        }
      }
      return null
    }

    val opts = BitmapFactory.Options().apply {
      inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight)
      inPreferredConfig = Bitmap.Config.RGB_565
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
  }

  fun decodeFile(file: File, maxWidth: Int, maxHeight: Int): Bitmap? {
    if (!file.exists() || !file.isFile) return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isModernSystemFormat(file.name)) {
      try {
        val src = ImageDecoder.createSource(file)
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
          decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
          val scale = computeScale(info.size.width, info.size.height, maxWidth, maxHeight)
          if (scale < 1f) {
            decoder.setTargetSize(
              (info.size.width * scale).toInt().coerceAtLeast(1),
              (info.size.height * scale).toInt().coerceAtLeast(1)
            )
          }
        }
      } catch (_: Exception) {
        // Fallback below
      }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
      return decodeBytes(file.readBytes(), file.name, maxWidth, maxHeight)
    }
    val opts = BitmapFactory.Options().apply {
      inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight)
      inPreferredConfig = Bitmap.Config.RGB_565
    }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
  }

  fun probeFileAspect(file: File): Float {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    return if (bounds.outWidth > 0 && bounds.outHeight > 0) {
      bounds.outWidth.toFloat() / bounds.outHeight.toFloat()
    } else 0.707f
  }

  fun probeStreamAspect(stream: InputStream): Float {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeStream(stream, null, bounds)
    return if (bounds.outWidth > 0 && bounds.outHeight > 0) {
      bounds.outWidth.toFloat() / bounds.outHeight.toFloat()
    } else 0.707f
  }

  fun computeInSampleSize(rawW: Int, rawH: Int, reqW: Int, reqH: Int): Int {
    var sample = 1
    if (rawW > reqW || rawH > reqH) {
      val halfW = rawW / 2
      val halfH = rawH / 2
      while ((halfW / sample) >= reqW && (halfH / sample) >= reqH) {
        sample *= 2
      }
      // Also protect against ultra-tall webtoon strips exceeding max GPU texture size (4096px)
      while ((rawH / sample) > 4096 || (rawW / sample) > 4096) {
        sample *= 2
      }
    }
    return sample.coerceAtLeast(1)
  }

  private fun computeScale(rawW: Int, rawH: Int, reqW: Int, reqH: Int): Float {
    val sw = if (rawW > reqW) reqW.toFloat() / rawW else 1f
    val sh = if (rawH > reqH) reqH.toFloat() / rawH else 1f
    val capH = if (rawH > 4096) 4096f / rawH else 1f
    return minOf(sw, sh, capH)
  }
}

class FolderPageSource(dir: File) : MangaPageSource {
  override val sourceId: String = dir.absolutePath
  private val files: List<File> = (dir.listFiles() ?: emptyArray())
    .filter { it.isFile && NaturalOrder.isImageName(it.name) && !NaturalOrder.isCoverFileName(it.name) }
    .sortedWith(compareBy(NaturalOrder) { it.name })
    .ifEmpty {
      (dir.listFiles() ?: emptyArray())
        .filter { it.isFile && NaturalOrder.isImageName(it.name) }
        .sortedWith(compareBy(NaturalOrder) { it.name })
    }

  override val pageCount: Int = files.size

  override fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
    val f = files.getOrNull(index) ?: return null
    return BitmapDecodeUtil.decodeFile(f, maxWidth, maxHeight)
  }

  override fun probeAspectRatio(index: Int): Float {
    val f = files.getOrNull(index) ?: return 0.707f
    return BitmapDecodeUtil.probeFileAspect(f)
  }

  override fun close() {}
}

class ZipPageSource(private val file: File, private val orderedNames: List<String>? = null) : MangaPageSource {
  override val sourceId: String = file.absolutePath
  private val zipFile = ZipFile(file)
  private val entries: List<ZipEntry>

  init {
    if (!orderedNames.isNullOrEmpty()) {
      entries = orderedNames.mapNotNull { zipFile.getEntry(it) }
    } else {
      val list = ArrayList<ZipEntry>()
      val en = zipFile.entries()
      while (en.hasMoreElements()) {
        val e = en.nextElement()
        if (!e.isDirectory && NaturalOrder.isImageName(e.name)) {
          list.add(e)
        }
      }
      list.sortWith(compareBy(NaturalOrder) { it.name })
      entries = list
    }
  }

  override val pageCount: Int = entries.size

  override fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
    val entry = entries.getOrNull(index) ?: return null
    val bytes = synchronized(zipFile) {
      zipFile.getInputStream(entry).use { it.readBytes() }
    }
    return BitmapDecodeUtil.decodeBytes(bytes, entry.name, maxWidth, maxHeight)
  }

  override fun probeAspectRatio(index: Int): Float {
    val entry = entries.getOrNull(index) ?: return 0.707f
    return try {
      synchronized(zipFile) {
        zipFile.getInputStream(entry).use { BitmapDecodeUtil.probeStreamAspect(it) }
      }
    } catch (_: Exception) {
      0.707f
    }
  }

  override fun close() {
    try { zipFile.close() } catch (_: Exception) {}
  }
}

object EpubOrderResolver {
  fun resolveImageEntries(file: File): List<String> {
    return try {
      ZipFile(file).use { zf ->
        val opfPath = ComicInfoParser.findEpubOpfPath(zf) ?: return emptyList()
        val opfDir = opfPath.substringBeforeLast('/', "")
        val opfEntry = zf.getEntry(opfPath) ?: return emptyList()
        val manifest = HashMap<String, String>()
        val spineIds = ArrayList<String>()

        zf.getInputStream(opfEntry).buffered().use { stream ->
          val parser = Xml.newPullParser()
          parser.setInput(stream, "UTF-8")
          var ev = parser.eventType
          while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
              when (parser.name.lowercase()) {
                "item" -> {
                  val id = parser.getAttributeValue(null, "id")
                  val href = parser.getAttributeValue(null, "href")
                  if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                    manifest[id] = resolveRelative(opfDir, href)
                  }
                }
                "itemref" -> {
                  val idref = parser.getAttributeValue(null, "idref")
                  if (!idref.isNullOrBlank()) spineIds.add(idref)
                }
              }
            }
            ev = parser.next()
          }
        }

        val orderedImages = ArrayList<String>()
        val seen = HashSet<String>()
        val imgRegex = Regex("""(?:src|xlink:href|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        for (id in spineIds) {
          val href = manifest[id] ?: continue
          if (NaturalOrder.isImageName(href)) {
            if (zf.getEntry(href) != null && seen.add(href)) orderedImages.add(href)
            continue
          }
          val docEntry = zf.getEntry(href) ?: continue
          val docDir = href.substringBeforeLast('/', "")
          val text = zf.getInputStream(docEntry).bufferedReader().use { it.readText() }
          for (m in imgRegex.findAll(text)) {
            val rawTarget = m.groupValues[1].substringBefore('#').substringBefore('?')
            val resolved = resolveRelative(docDir, rawTarget)
            if (NaturalOrder.isImageName(resolved) && zf.getEntry(resolved) != null && seen.add(resolved)) {
              orderedImages.add(resolved)
            }
          }
        }
        orderedImages
      }
    } catch (_: Exception) {
      emptyList()
    }
  }

  private fun resolveRelative(baseDir: String, rel: String): String {
    val cleanRel = rel.removePrefix("/")
    val joined = if (baseDir.isEmpty()) cleanRel else "$baseDir/$cleanRel"
    val parts = ArrayDeque<String>()
    for (seg in joined.split('/')) {
      when {
        seg.isEmpty() || seg == "." -> {}
        seg == ".." -> if (parts.isNotEmpty()) parts.removeLast()
        else -> parts.addLast(seg)
      }
    }
    return parts.joinToString("/")
  }
}

class PdfPageSource(file: File) : MangaPageSource {
  override val sourceId: String = file.absolutePath
  private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
  private val renderer = PdfRenderer(pfd)
  override val pageCount: Int = renderer.pageCount

  override fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
    if (index < 0 || index >= pageCount) return null
    return synchronized(renderer) {
      renderer.openPage(index).use { page ->
        val scale = (maxWidth.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.5f, 3.0f)
        val outW = (page.width * scale).toInt().coerceIn(1, 3200)
        val outH = (page.height * scale).toInt().coerceIn(1, 4096)
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bmp
      }
    }
  }

  override fun probeAspectRatio(index: Int): Float {
    if (index < 0 || index >= pageCount) return 0.707f
    return synchronized(renderer) {
      renderer.openPage(index).use { page ->
        if (page.height > 0) page.width.toFloat() / page.height.toFloat() else 0.707f
      }
    }
  }

  override fun close() {
    synchronized(renderer) {
      try { renderer.close() } catch (_: Exception) {}
      try { pfd.close() } catch (_: Exception) {}
    }
  }
}

/**
 * Supports CBR/RAR (including RAR5), CB7/7Z, CBT/TAR via native NDK libarchive.
 * Extracts into an app cache subfolder so solid RAR5/7z archives decompress sequentially
 * once without ever re-decompressing on random jumps.
 */
class LibArchivePageSource(private val file: File, cacheRoot: File) : MangaPageSource {
  override val sourceId: String = file.absolutePath
  private val workDir: File
  private val extractedFiles: List<File>

  init {
    val key = md5("${file.absolutePath}:${file.length()}:${file.lastModified()}")
    val baseDir = File(cacheRoot, "archive_work").apply { mkdirs() }
    pruneOldWorkDirs(baseDir, keepKey = key)
    workDir = File(baseDir, key).apply { mkdirs() }

    val marker = File(workDir, ".done")
    if (!marker.exists()) {
      extractAllImages(file, workDir)
      marker.writeText("ok")
    }
    extractedFiles = (workDir.listFiles() ?: emptyArray())
      .filter { it.isFile && NaturalOrder.isImageName(it.name) }
      .sortedWith(compareBy(NaturalOrder) { it.name })
  }

  override val pageCount: Int = extractedFiles.size

  override fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
    val f = extractedFiles.getOrNull(index) ?: return null
    return BitmapDecodeUtil.decodeFile(f, maxWidth, maxHeight)
  }

  override fun probeAspectRatio(index: Int): Float {
    val f = extractedFiles.getOrNull(index) ?: return 0.707f
    return BitmapDecodeUtil.probeFileAspect(f)
  }

  override fun close() {}

  companion object {
    fun extractFirstImage(file: File, targetFile: File): Boolean {
      var archive = 0L
      return try {
        archive = Archive.readNew()
        Archive.readSupportFilterAll(archive)
        Archive.readSupportFormatAll(archive)
        Archive.readOpenFileName(archive, file.absolutePath.toByteArray(Charsets.UTF_8), 65536L)
        while (true) {
          val entry = Archive.readNextHeader(archive)
          if (entry == 0L) break
          val name = ArchiveEntry.pathnameUtf8(entry)
            ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
            ?: continue
          val isReg = !ArchiveEntry.filetypeIsSet(entry) ||
            ((ArchiveEntry.filetype(entry) and ArchiveEntry.AE_IFMT) == ArchiveEntry.AE_IFREG)
          if (isReg && NaturalOrder.isImageName(name)) {
            ParcelFileDescriptor.open(
              targetFile,
              ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE
            ).use { pfd ->
              Archive.readDataIntoFd(archive, pfd.fd)
            }
            return targetFile.exists() && targetFile.length() > 0
          } else {
            Archive.readDataSkip(archive)
          }
        }
        false
      } catch (_: Exception) {
        false
      } finally {
        if (archive != 0L) {
          try { Archive.readFree(archive) } catch (_: Exception) {}
        }
      }
    }

    private fun extractAllImages(file: File, outDir: File) {
      var archive = 0L
      try {
        archive = Archive.readNew()
        Archive.readSupportFilterAll(archive)
        Archive.readSupportFormatAll(archive)
        Archive.readOpenFileName(archive, file.absolutePath.toByteArray(Charsets.UTF_8), 65536L)
        var counter = 0
        while (true) {
          val entry = Archive.readNextHeader(archive)
          if (entry == 0L) break
          val rawName = ArchiveEntry.pathnameUtf8(entry)
            ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
            ?: continue
          val isReg = !ArchiveEntry.filetypeIsSet(entry) ||
            ((ArchiveEntry.filetype(entry) and ArchiveEntry.AE_IFMT) == ArchiveEntry.AE_IFREG)
          if (isReg && NaturalOrder.isImageName(rawName)) {
            val safeName = rawName.replace('/', '_').replace('\\', '_')
            val outFile = File(outDir, String.format("%05d_%s", counter++, safeName))
            ParcelFileDescriptor.open(
              outFile,
              ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE
            ).use { pfd ->
              Archive.readDataIntoFd(archive, pfd.fd)
            }
          } else {
            Archive.readDataSkip(archive)
          }
        }
      } finally {
        if (archive != 0L) {
          try { Archive.readFree(archive) } catch (_: Exception) {}
        }
      }
    }

    private fun pruneOldWorkDirs(baseDir: File, keepKey: String) {
      val dirs = (baseDir.listFiles() ?: return)
        .filter { it.isDirectory && it.name != keepKey }
        .sortedByDescending { it.lastModified() }
      // Keep at most 2 recent extracted archives on disk
      dirs.drop(2).forEach { it.deleteRecursively() }
    }

    private fun md5(input: String): String {
      val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray())
      return bytes.joinToString("") { "%02x".format(it) }
    }
  }
}

object PageSourceFactory {
  fun open(context: Context, path: String): MangaPageSource? {
    val file = File(path)
    if (!file.exists()) return null
    if (file.isDirectory) return FolderPageSource(file)
    return when (NaturalOrder.extOf(file.name)) {
      "cbz", "zip" -> ZipPageSource(file)
      "epub" -> {
        val ordered = EpubOrderResolver.resolveImageEntries(file)
        ZipPageSource(file, ordered.ifEmpty { null })
      }
      "pdf" -> PdfPageSource(file)
      "cbr", "rar", "cb7", "7z", "cbt", "tar" -> LibArchivePageSource(file, context.cacheDir)
      else -> null
    }
  }
}

/**
 * Process-wide zero-latency page cache & 3-thread pre-decoder.
 * Bitmaps never cross the React Native JS/JSON bridge.
 */
object MangaPagePipeline {
  private val maxCacheBytes: Int = run {
    val maxMem = Runtime.getRuntime().maxMemory()
    (maxMem / 3L).coerceIn(48L * 1024L * 1024L, 192L * 1024L * 1024L).toInt()
  }

  private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
  }

  private val aspectCache = ConcurrentHashMap<String, Float>()
  private val inFlight = ConcurrentHashMap<String, Future<*>>()
  private val pool = Executors.newFixedThreadPool(3) { r ->
    Thread(r, "JustManga-Decode").apply { priority = Thread.NORM_PRIORITY }
  }

  @Volatile
  private var activeSource: MangaPageSource? = null
  private val sourceLock = Any()

  fun openChapter(context: Context, path: String): MangaPageSource? {
    synchronized(sourceLock) {
      val existing = activeSource
      if (existing != null && existing.sourceId == path) {
        return existing
      }
      cancelPending()
      try { existing?.close() } catch (_: Exception) {}
      val opened = PageSourceFactory.open(context, path)
      activeSource = opened
      return opened
    }
  }

  fun currentSource(): MangaPageSource? = activeSource

  fun closeChapter() {
    synchronized(sourceLock) {
      cancelPending()
      try { activeSource?.close() } catch (_: Exception) {}
      activeSource = null
    }
  }

  fun cacheKey(sourceId: String, pageIndex: Int): String = "$sourceId#$pageIndex"

  fun getCached(sourceId: String, pageIndex: Int): Bitmap? {
    return bitmapCache.get(cacheKey(sourceId, pageIndex))
  }

  fun getAspectRatio(source: MangaPageSource, pageIndex: Int): Float {
    val key = cacheKey(source.sourceId, pageIndex)
    aspectCache[key]?.let { return it }
    val bmp = bitmapCache.get(key)
    if (bmp != null && bmp.height > 0) {
      val ratio = bmp.width.toFloat() / bmp.height.toFloat()
      aspectCache[key] = ratio
      return ratio
    }
    return 0.707f
  }

  fun loadPageAsync(
    source: MangaPageSource,
    pageIndex: Int,
    reqWidth: Int,
    reqHeight: Int,
    onReady: (DecodedPage?) -> Unit,
  ) {
    if (pageIndex < 0 || pageIndex >= source.pageCount) {
      onReady(null)
      return
    }
    val key = cacheKey(source.sourceId, pageIndex)
    val cached = bitmapCache.get(key)
    if (cached != null && !cached.isRecycled) {
      onReady(DecodedPage(cached, cached.width, cached.height, cacheHit = true, decodeMs = 0L))
      return
    }
    pool.execute {
      val t0 = System.nanoTime()
      val again = bitmapCache.get(key)
      if (again != null && !again.isRecycled) {
        onReady(DecodedPage(again, again.width, again.height, cacheHit = true, decodeMs = 0L))
        return@execute
      }
      val bmp = try {
        source.decodePage(pageIndex, reqWidth, reqHeight)
      } catch (_: Exception) {
        null
      }
      val ms = (System.nanoTime() - t0) / 1_000_000L
      if (bmp != null && !bmp.isRecycled) {
        bitmapCache.put(key, bmp)
        if (bmp.height > 0) {
          aspectCache[key] = bmp.width.toFloat() / bmp.height.toFloat()
        }
        onReady(DecodedPage(bmp, bmp.width, bmp.height, cacheHit = false, decodeMs = ms))
      } else {
        onReady(null)
      }
    }
  }

  /**
   * Prefetch pages around current index: N+1, N+2, N-1, N+3, N+4.
   */
  fun prefetchAround(source: MangaPageSource, centerIndex: Int, reqWidth: Int, reqHeight: Int) {
    val offsets = intArrayOf(1, 2, -1, 3, 4)
    for (delta in offsets) {
      val idx = centerIndex + delta
      if (idx < 0 || idx >= source.pageCount) continue
      val key = cacheKey(source.sourceId, idx)
      if (bitmapCache.get(key) != null) continue
      if (inFlight.containsKey(key)) continue

      val fut = pool.submit {
        try {
          if (activeSource?.sourceId != source.sourceId) return@submit
          if (bitmapCache.get(key) != null) return@submit
          val bmp = source.decodePage(idx, reqWidth, reqHeight)
          if (bmp != null && !bmp.isRecycled) {
            bitmapCache.put(key, bmp)
            if (bmp.height > 0) {
              aspectCache[key] = bmp.width.toFloat() / bmp.height.toFloat()
            }
          }
        } catch (_: Exception) {
        } finally {
          inFlight.remove(key)
        }
      }
      inFlight[key] = fut
    }
  }

  private fun cancelPending() {
    for ((_, f) in inFlight) {
      f.cancel(false)
    }
    inFlight.clear()
  }

  fun clearMemoryCache() {
    bitmapCache.evictAll()
    aspectCache.clear()
  }
}
