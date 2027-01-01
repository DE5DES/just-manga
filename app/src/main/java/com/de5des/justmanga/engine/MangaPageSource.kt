package com.de5des.justmanga.engine

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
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
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.math.abs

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

  fun probePageSize(index: Int): Pair<Int, Int>? = null

  fun probeAspectRatio(index: Int): Float {
    val size = probePageSize(index) ?: return 0.707f
    return if (size.second > 0) size.first.toFloat() / size.second.toFloat() else 0.707f
  }

  fun decodeTile(index: Int, tileRect: Rect, reqWidth: Int): Bitmap? = null
}

/**
 * Thread-safe reference-counted owner for [MangaPageSource].
 * Guarantees [MangaPageSource.close] runs at most once and strictly after all retained
 * background decode tasks and UI holders have released their references (eliminating UAF).
 */
class RefCountedSource(val source: MangaPageSource) {
  val sourceId: String get() = source.sourceId
  val pageCount: Int get() = source.pageCount

  private val refCount = AtomicInteger(1)
  private val closed = AtomicBoolean(false)

  fun retain(): Boolean {
    while (true) {
      val cur = refCount.get()
      if (cur <= 0) return false
      if (refCount.compareAndSet(cur, cur + 1)) return true
    }
  }

  fun release() {
    while (true) {
      val cur = refCount.get()
      if (cur <= 0) return
      val next = cur - 1
      if (refCount.compareAndSet(cur, next)) {
        if (next == 0 && closed.compareAndSet(false, true)) {
          try {
            source.close()
          } catch (_: Exception) {
          }
        }
        return
      }
    }
  }

  fun isClosed(): Boolean = closed.get() || refCount.get() <= 0

  internal fun currentRefCount(): Int = refCount.get()
}

internal class SafeRegionDecoder(private val decoder: BitmapRegionDecoder) {
  private var recycled = false

  @Synchronized
  fun decode(rect: Rect, opts: BitmapFactory.Options): Bitmap? {
    if (recycled || decoder.isRecycled) return null
    return decoder.decodeRegion(rect, opts)
  }

  @Synchronized
  fun release() {
    if (!recycled) {
      recycled = true
      try {
        decoder.recycle()
      } catch (_: Exception) {
      }
    }
  }
}

object BitmapDecodeUtil {
  private fun isModernSystemFormat(name: String): Boolean {
    val ext = NaturalOrder.extOf(name)
    return ext == "avif" || ext == "heic" || ext == "heif"
  }

  /**
   * Decodes image bytes into an `ARGB_8888` bitmap.
   *
   * IMPORTANT: [allowHardware] defaults to `false` so callers such as cover thumbnail generation
   * (`MangaLibraryScanner`, which calls `Bitmap.compress`) always receive a software bitmap.
   * Reader decode paths explicitly pass `allowHardware = true` for zero-copy GPU rendering on API 28+.
   */
  fun decodeBytes(
    bytes: ByteArray,
    nameHint: String,
    maxWidth: Int,
    maxHeight: Int,
    allowHardware: Boolean = false,
  ): Bitmap? {
    if (bytes.isEmpty()) return null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      if (allowHardware) {
        try {
          val src = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
          return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
            val scale = computeScale(info.size.width, info.size.height, maxWidth, maxHeight)
            if (scale < 1f) {
              decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
              )
            }
          }
        } catch (_: Exception) {
          // Automatically fall back to software ARGB_8888 below
        }
      }

      if (isModernSystemFormat(nameHint)) {
        try {
          val src = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
          return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
            val scale = computeScale(info.size.width, info.size.height, maxWidth, maxHeight)
            if (scale < 1f) {
              decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
              )
            }
          }
        } catch (_: Exception) {
          // Fall through to BitmapFactory
        }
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
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
            val scale = computeScale(info.size.width, info.size.height, maxWidth, maxHeight)
            if (scale < 1f) {
              decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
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
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
  }

  /**
   * Decodes an image file into an `ARGB_8888` bitmap.
   *
   * [allowHardware] defaults to `false` for safe `Bitmap.compress`/Canvas usage in thumbnailing.
   */
  fun decodeFile(
    file: File,
    maxWidth: Int,
    maxHeight: Int,
    allowHardware: Boolean = false,
  ): Bitmap? {
    if (!file.exists() || !file.isFile) return null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      if (allowHardware) {
        try {
          val src = ImageDecoder.createSource(file)
          return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_HARDWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
            val scale = computeScale(info.size.width, info.size.height, maxWidth, maxHeight)
            if (scale < 1f) {
              decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
              )
            }
          }
        } catch (_: Exception) {
          // Automatically fall back to software ARGB_8888 below
        }
      }

      if (isModernSystemFormat(file.name)) {
        try {
          val src = ImageDecoder.createSource(file)
          return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
            val scale = computeScale(info.size.width, info.size.height, maxWidth, maxHeight)
            if (scale < 1f) {
              decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
              )
            }
          }
        } catch (_: Exception) {
          // Fallback below
        }
      }
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
      return try {
        decodeBytes(file.readBytes(), file.name, maxWidth, maxHeight, allowHardware = false)
      } catch (_: Exception) {
        null
      }
    }

    val opts = BitmapFactory.Options().apply {
      inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight)
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
  }

  fun probeFileSize(file: File): Pair<Int, Int>? {
    if (!file.exists() || !file.isFile) return null
    return try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeFile(file.absolutePath, bounds)
      if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        Pair(bounds.outWidth, bounds.outHeight)
      } else {
        null
      }
    } catch (_: Exception) {
      null
    }
  }

  fun probeStreamSize(stream: InputStream): Pair<Int, Int>? {
    return try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeStream(stream, null, bounds)
      if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        Pair(bounds.outWidth, bounds.outHeight)
      } else {
        null
      }
    } catch (_: Exception) {
      null
    }
  }

  fun probeFileAspect(file: File): Float {
    val size = probeFileSize(file) ?: return 0.707f
    return size.first.toFloat() / size.second.toFloat()
  }

  fun probeStreamAspect(stream: InputStream): Float {
    val size = probeStreamSize(stream) ?: return 0.707f
    return size.first.toFloat() / size.second.toFloat()
  }

  @Suppress("DEPRECATION")
  fun createRegionDecoder(file: File): BitmapRegionDecoder? {
    if (!file.exists() || !file.isFile) return null
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        BitmapRegionDecoder.newInstance(file.absolutePath)
      } else {
        BitmapRegionDecoder.newInstance(file.absolutePath, false)
      }
    } catch (_: Exception) {
      null
    }
  }

  @Suppress("DEPRECATION")
  fun createRegionDecoder(bytes: ByteArray): BitmapRegionDecoder? {
    if (bytes.isEmpty()) return null
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
      } else {
        BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
      }
    } catch (_: Exception) {
      null
    }
  }

  fun computeInSampleSize(rawW: Int, rawH: Int, reqW: Int, reqH: Int): Int {
    var sample = 1
    if (rawW > reqW || rawH > reqH) {
      val halfW = rawW / 2
      val halfH = rawH / 2
      while ((halfW / sample) >= reqW && (halfH / sample) >= reqH) {
        sample *= 2
      }
      // Protect against ultra-tall webtoon strips exceeding max GPU texture size (4096px)
      while ((rawH / sample) > 4096 || (rawW / sample) > 4096) {
        sample *= 2
      }
    }
    return sample.coerceAtLeast(1)
  }

  fun computeTileInSampleSize(tileW: Int, tileH: Int, reqW: Int): Int {
    var sample = 1
    val safeReqW = reqW.coerceAtLeast(360)
    if (tileW > safeReqW) {
      val halfW = tileW / 2
      while ((halfW / sample) >= safeReqW) {
        sample *= 2
      }
    }
    while ((tileW / sample) > 4096 || (tileH / sample) > 4096) {
      sample *= 2
    }
    return sample.coerceAtLeast(1)
  }

  fun cropTileFallback(fullBmp: Bitmap, tileRect: Rect, rawW: Int, rawH: Int): Bitmap? {
    if (rawW <= 0 || rawH <= 0 || fullBmp.width <= 0 || fullBmp.height <= 0) return null
    val scaleX = fullBmp.width.toFloat() / rawW.toFloat()
    val scaleY = fullBmp.height.toFloat() / rawH.toFloat()
    val sx = (tileRect.left * scaleX).toInt().coerceIn(0, fullBmp.width - 1)
    val sy = (tileRect.top * scaleY).toInt().coerceIn(0, fullBmp.height - 1)
    val ex = (tileRect.right * scaleX).toInt().coerceIn(sx + 1, fullBmp.width)
    val ey = (tileRect.bottom * scaleY).toInt().coerceIn(sy + 1, fullBmp.height)
    return try {
      Bitmap.createBitmap(fullBmp, sx, sy, ex - sx, ey - sy)
    } catch (_: Exception) {
      null
    }
  }

  private fun computeScale(rawW: Int, rawH: Int, reqW: Int, reqH: Int): Float {
    val sw = if (rawW > reqW) reqW.toFloat() / rawW else 1f
    val sh = if (rawH > reqH) reqH.toFloat() / rawH else 1f
    val capH = if (rawH > 4096) 4096f / rawH else 1f
    val capW = if (rawW > 4096) 4096f / rawW else 1f
    return minOf(sw, sh, capH, capW)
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
    return BitmapDecodeUtil.decodeFile(f, maxWidth, maxHeight, allowHardware = true)
  }

  override fun probePageSize(index: Int): Pair<Int, Int>? {
    val f = files.getOrNull(index) ?: return null
    return BitmapDecodeUtil.probeFileSize(f)
  }

  override fun decodeTile(index: Int, tileRect: Rect, reqWidth: Int): Bitmap? {
    val f = files.getOrNull(index) ?: return null
    return MangaPagePipeline.decodeTileWithRegionDecoder(
      sourceId = sourceId,
      pageIndex = index,
      tileRect = tileRect,
      reqWidth = reqWidth,
      decoderFactory = { BitmapDecodeUtil.createRegionDecoder(f) },
      fallbackSize = { BitmapDecodeUtil.probeFileSize(f) },
      softwareFallbackFactory = {
        BitmapDecodeUtil.decodeFile(f, reqWidth.coerceAtLeast(1080), 4096, allowHardware = false)
      },
    )
  }

  override fun close() {}
}

/**
 * High-concurrency ZIP/CBZ/EPUB page source.
 * Uses [ZipConcurrentReader] (lock-free POSIX `pread` + thread-local `Inflater`) by default,
 * with automatic transparent fallback to [ZipFile] for Zip64, encrypted, or non-standard archives.
 */
class ZipPageSource(private val file: File, private val orderedNames: List<String>? = null) : MangaPageSource {
  override val sourceId: String = file.absolutePath

  private val concurrentReader: ZipConcurrentReader?
  private val concurrentEntries: List<ZipConcurrentEntry>

  private val fallbackLock = Any()
  @Volatile
  private var fallbackZipFile: ZipFile? = null
  private val fallbackEntries: List<ZipEntry>

  @Volatile
  private var closed = false

  init {
    val fast = ZipConcurrentReader.open(file)
    if (fast != null) {
      concurrentReader = fast
      concurrentEntries = if (!orderedNames.isNullOrEmpty()) {
        orderedNames.mapNotNull { fast.getEntry(it) }
      } else {
        fast.entries
          .filter { !it.isDirectory && NaturalOrder.isImageName(it.name) }
          .sortedWith(compareBy(NaturalOrder) { it.name })
      }
      fallbackEntries = emptyList()
    } else {
      concurrentReader = null
      concurrentEntries = emptyList()
      val zf = ZipFile(file)
      fallbackZipFile = zf
      fallbackEntries = if (!orderedNames.isNullOrEmpty()) {
        orderedNames.mapNotNull { zf.getEntry(it) }
      } else {
        val list = ArrayList<ZipEntry>()
        val en = zf.entries()
        while (en.hasMoreElements()) {
          val e = en.nextElement()
          if (!e.isDirectory && NaturalOrder.isImageName(e.name)) {
            list.add(e)
          }
        }
        list.sortWith(compareBy(NaturalOrder) { it.name })
        list
      }
    }
  }

  override val pageCount: Int =
    if (concurrentReader != null) concurrentEntries.size else fallbackEntries.size

  private fun entryNameAt(index: Int): String? {
    return if (concurrentReader != null) {
      concurrentEntries.getOrNull(index)?.name
    } else {
      fallbackEntries.getOrNull(index)?.name
    }
  }

  private fun getOrOpenFallbackZipLocked(): ZipFile? {
    if (closed) return null
    var zf = fallbackZipFile
    if (zf == null) {
      zf = ZipFile(file)
      fallbackZipFile = zf
    }
    return zf
  }

  private fun readEntryBytesFallback(entryName: String): ByteArray? {
    return synchronized(fallbackLock) {
      val zf = getOrOpenFallbackZipLocked() ?: return@synchronized null
      val entry = zf.getEntry(entryName) ?: return@synchronized null
      zf.getInputStream(entry).use { it.readBytes() }
    }
  }

  private fun probeEntrySizeFallback(entryName: String): Pair<Int, Int>? {
    return synchronized(fallbackLock) {
      val zf = getOrOpenFallbackZipLocked() ?: return@synchronized null
      val entry = zf.getEntry(entryName) ?: return@synchronized null
      zf.getInputStream(entry).use { BitmapDecodeUtil.probeStreamSize(it) }
    }
  }

  private fun readPageBytes(index: Int): ByteArray? {
    if (closed) return null
    val fast = concurrentReader
    if (fast != null) {
      val entry = concurrentEntries.getOrNull(index) ?: return null
      return try {
        fast.readEntryBytes(entry)
      } catch (_: ZipFormatFallbackException) {
        readEntryBytesFallback(entry.name)
      } catch (_: Exception) {
        if (closed) null else readEntryBytesFallback(entry.name)
      }
    }
    val entry = fallbackEntries.getOrNull(index) ?: return null
    return synchronized(fallbackLock) {
      val zf = fallbackZipFile ?: return@synchronized null
      zf.getInputStream(entry).use { it.readBytes() }
    }
  }

  override fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
    val name = entryNameAt(index) ?: return null
    val bytes = readPageBytes(index) ?: return null
    return BitmapDecodeUtil.decodeBytes(bytes, name, maxWidth, maxHeight, allowHardware = true)
  }

  override fun probePageSize(index: Int): Pair<Int, Int>? {
    if (closed) return null
    val fast = concurrentReader
    if (fast != null) {
      val entry = concurrentEntries.getOrNull(index) ?: return null
      return try {
        fast.openEntryStream(entry).use { BitmapDecodeUtil.probeStreamSize(it) }
      } catch (_: ZipFormatFallbackException) {
        probeEntrySizeFallback(entry.name)
      } catch (_: Exception) {
        if (closed) null else probeEntrySizeFallback(entry.name)
      }
    }
    val entry = fallbackEntries.getOrNull(index) ?: return null
    return try {
      synchronized(fallbackLock) {
        val zf = fallbackZipFile ?: return@synchronized null
        zf.getInputStream(entry).use { BitmapDecodeUtil.probeStreamSize(it) }
      }
    } catch (_: Exception) {
      null
    }
  }

  override fun decodeTile(index: Int, tileRect: Rect, reqWidth: Int): Bitmap? {
    val name = entryNameAt(index) ?: return null
    return MangaPagePipeline.decodeTileWithRegionDecoder(
      sourceId = sourceId,
      pageIndex = index,
      tileRect = tileRect,
      reqWidth = reqWidth,
      decoderFactory = {
        val bytes = readPageBytes(index) ?: return@decodeTileWithRegionDecoder null
        BitmapDecodeUtil.createRegionDecoder(bytes)
      },
      fallbackSize = { probePageSize(index) },
      softwareFallbackFactory = {
        val bytes = readPageBytes(index) ?: return@decodeTileWithRegionDecoder null
        BitmapDecodeUtil.decodeBytes(bytes, name, reqWidth.coerceAtLeast(1080), 4096, allowHardware = false)
      },
    )
  }

  override fun close() {
    closed = true
    try {
      concurrentReader?.close()
    } catch (_: Exception) {
    }
    synchronized(fallbackLock) {
      try {
        fallbackZipFile?.close()
      } catch (_: Exception) {
      }
      fallbackZipFile = null
    }
  }
}

object EpubOrderResolver {
  fun resolveImageEntries(file: File): List<String> {
    return try {
      ZipFile(file).use { zf -> resolveImageEntries(zf) }
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun resolveImageEntries(zf: ZipFile): List<String> {
    return try {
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

  override fun probePageSize(index: Int): Pair<Int, Int>? {
    if (index < 0 || index >= pageCount) return null
    return synchronized(renderer) {
      renderer.openPage(index).use { page ->
        if (page.width > 0 && page.height > 0) Pair(page.width, page.height) else null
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
 *
 * Two-phase streaming architecture (fixes B5 wrong physical order & eliminates multi-second init stalls):
 * 1. Fast header-only pass collects all image entry names, sorts them by [NaturalOrder] to establish
 *    exact logical indices and [pageCount] immediately.
 * 2. Background extractor streams entries directly to `%05d.<ext>` using atomic `.part` -> `renameTo`,
 *    waking any waiting [decodePage] thread as soon as its logical page lands on disk.
 */
class LibArchivePageSource(private val file: File, cacheRoot: File) : MangaPageSource {
  override val sourceId: String = file.absolutePath
  internal val workDir: File

  private val targetFiles: Array<File>
  private val waitLock = Object()
  private val readyFlags: BooleanArray

  @Volatile
  private var extractionFinished = false
  @Volatile
  private var cancelled = false
  private var extractThread: Thread? = null
  private val workDirHolders = AtomicInteger(1)
  private val ownerReleased = AtomicBoolean(false)

  override val pageCount: Int

  init {
    val key = md5("${file.absolutePath}:${file.length()}:${file.lastModified()}:v2")
    val baseDir = File(cacheRoot, "archive_work").apply { mkdirs() }
    pruneOldWorkDirs(baseDir, keepKey = key)
    workDir = File(baseDir, key).apply { mkdirs() }
    MangaPagePipeline.registerArchiveWorkDir(workDir)

    val doneMarker = File(workDir, DONE_MARKER)
    if (doneMarker.exists()) {
      val existing = (workDir.listFiles() ?: emptyArray())
        .filter { it.isFile && NaturalOrder.isImageName(it.name) && !it.name.endsWith(".part") }
        .sortedWith(compareBy(NaturalOrder) { it.name })
      targetFiles = existing.toTypedArray()
      pageCount = targetFiles.size
      readyFlags = BooleanArray(pageCount) { true }
      extractionFinished = true
    } else {
      val scannedNames = scanImageEntryNames(file)
      val orderedLogicalNames = scannedNames.sortedWith(NaturalOrder)
      pageCount = orderedLogicalNames.size
      // Clean up any leftover .part files from an interrupted previous extraction
      (workDir.listFiles() ?: emptyArray())
        .filter { it.isFile && it.name.endsWith(".part") }
        .forEach { it.delete() }
      targetFiles = Array(pageCount) { idx ->
        val ext = NaturalOrder.extOf(orderedLogicalNames[idx]).ifEmpty { "img" }
        File(workDir, String.format(Locale.ROOT, "%05d.%s", idx, ext))
      }
      readyFlags = BooleanArray(pageCount) { idx ->
        val f = targetFiles[idx]
        f.exists() && f.length() > 0L
      }

      if (pageCount == 0 || readyFlags.all { it }) {
        extractionFinished = true
        try { doneMarker.writeText("ok") } catch (_: Exception) {}
      } else {
        val nameToIndices = HashMap<String, ArrayDeque<Int>>(pageCount)
        for (idx in orderedLogicalNames.indices) {
          val q = nameToIndices.getOrPut(orderedLogicalNames[idx]) { ArrayDeque() }
          q.addLast(idx)
        }
        workDirHolders.incrementAndGet()
        val t = Thread(
          { runStreamingExtraction(nameToIndices, doneMarker) },
          "JustManga-ArchiveExtract",
        ).apply {
          isDaemon = true
          priority = Thread.NORM_PRIORITY
          start()
        }
        extractThread = t
      }
    }
  }

  private fun runStreamingExtraction(
    nameToIndices: HashMap<String, ArrayDeque<Int>>,
    doneMarker: File,
  ) {
    var archive = 0L
    var completedCleanly = false
    try {
      archive = Archive.readNew()
      Archive.readSupportFilterAll(archive)
      Archive.readSupportFormatAll(archive)
      Archive.readOpenFileName(archive, file.absolutePath.toByteArray(Charsets.UTF_8), 65536L)

      while (!cancelled) {
        val entry = Archive.readNextHeader(archive)
        if (entry == 0L) {
          completedCleanly = true
          break
        }
        val rawName = ArchiveEntry.pathnameUtf8(entry)
          ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
        if (rawName == null) {
          Archive.readDataSkip(archive)
          continue
        }
        val isReg = !ArchiveEntry.filetypeIsSet(entry) ||
          ((ArchiveEntry.filetype(entry) and ArchiveEntry.AE_IFMT) == ArchiveEntry.AE_IFREG)
        val logicalIdx = if (isReg && NaturalOrder.isImageName(rawName)) {
          nameToIndices[rawName]?.removeFirstOrNull()
        } else {
          null
        }

        if (logicalIdx == null) {
          Archive.readDataSkip(archive)
          continue
        }

        val outFile = targetFiles[logicalIdx]
        if (outFile.exists() && outFile.length() > 0L) {
          Archive.readDataSkip(archive)
          markReady(logicalIdx)
          continue
        }

        val tmpFile = File(workDir, "${outFile.name}.part")
        try {
          ParcelFileDescriptor.open(
            tmpFile,
            ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE,
          ).use { pfd ->
            Archive.readDataIntoFd(archive, pfd.fd)
          }
          if (!cancelled && tmpFile.exists() && tmpFile.length() > 0L) {
            if (!tmpFile.renameTo(outFile)) {
              tmpFile.copyTo(outFile, overwrite = true)
              tmpFile.delete()
            }
            markReady(logicalIdx)
          } else {
            tmpFile.delete()
          }
        } catch (_: Exception) {
          tmpFile.delete()
        }
      }

      if (completedCleanly && !cancelled) {
        try {
          doneMarker.writeText("ok")
        } catch (_: Exception) {
        }
      }
    } catch (_: Exception) {
    } finally {
      if (archive != 0L) {
        try { Archive.readFree(archive) } catch (_: Exception) {}
      }
      synchronized(waitLock) {
        extractionFinished = true
        waitLock.notifyAll()
      }
      releaseWorkDirHolder()
    }
  }

  private fun releaseWorkDirHolder() {
    if (workDirHolders.decrementAndGet() == 0) {
      MangaPagePipeline.unregisterArchiveWorkDir(workDir)
    }
  }

  private fun markReady(logicalIdx: Int) {
    synchronized(waitLock) {
      if (logicalIdx in readyFlags.indices) {
        readyFlags[logicalIdx] = true
      }
      waitLock.notifyAll()
    }
  }

  private fun isFileReady(index: Int): Boolean {
    if (index !in 0 until pageCount) return false
    synchronized(waitLock) {
      return readyFlags[index]
    }
  }

  private fun waitForFile(index: Int): File? {
    if (index !in 0 until pageCount) return null
    synchronized(waitLock) {
      while (!cancelled && !extractionFinished && !readyFlags[index]) {
        try {
          waitLock.wait(250L)
        } catch (_: InterruptedException) {
          Thread.currentThread().interrupt()
          return null
        }
      }
    }
    if (cancelled) return null
    val f = targetFiles[index]
    return if (f.exists() && f.length() > 0L) f else null
  }

  override fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
    val f = waitForFile(index) ?: return null
    return BitmapDecodeUtil.decodeFile(f, maxWidth, maxHeight, allowHardware = true)
  }

  override fun probePageSize(index: Int): Pair<Int, Int>? {
    if (!isFileReady(index)) return null
    val f = targetFiles.getOrNull(index) ?: return null
    return BitmapDecodeUtil.probeFileSize(f)
  }

  override fun decodeTile(index: Int, tileRect: Rect, reqWidth: Int): Bitmap? {
    val f = waitForFile(index) ?: return null
    return MangaPagePipeline.decodeTileWithRegionDecoder(
      sourceId = sourceId,
      pageIndex = index,
      tileRect = tileRect,
      reqWidth = reqWidth,
      decoderFactory = { BitmapDecodeUtil.createRegionDecoder(f) },
      fallbackSize = { BitmapDecodeUtil.probeFileSize(f) },
      softwareFallbackFactory = {
        BitmapDecodeUtil.decodeFile(f, reqWidth.coerceAtLeast(1080), 4096, allowHardware = false)
      },
    )
  }

  override fun close() {
    cancelled = true
    synchronized(waitLock) {
      waitLock.notifyAll()
    }
    try {
      extractThread?.interrupt()
    } catch (_: Exception) {
    }
    if (ownerReleased.compareAndSet(false, true)) {
      releaseWorkDirHolder()
    }
  }

  companion object {
    private const val DONE_MARKER = ".done_v2"

    private fun scanImageEntryNames(file: File): List<String> {
      val names = ArrayList<String>()
      var archive = 0L
      try {
        archive = Archive.readNew()
        Archive.readSupportFilterAll(archive)
        Archive.readSupportFormatAll(archive)
        Archive.readOpenFileName(archive, file.absolutePath.toByteArray(Charsets.UTF_8), 65536L)
        while (true) {
          val entry = Archive.readNextHeader(archive)
          if (entry == 0L) break
          val rawName = ArchiveEntry.pathnameUtf8(entry)
            ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
          val isReg = !ArchiveEntry.filetypeIsSet(entry) ||
            ((ArchiveEntry.filetype(entry) and ArchiveEntry.AE_IFMT) == ArchiveEntry.AE_IFREG)
          if (rawName != null && isReg && NaturalOrder.isImageName(rawName)) {
            names.add(rawName)
          }
          Archive.readDataSkip(archive)
        }
      } catch (_: Exception) {
      } finally {
        if (archive != 0L) {
          try { Archive.readFree(archive) } catch (_: Exception) {}
        }
      }
      return names
    }

    /**
     * Extracts the natural-order first image entry from an archive into [targetFile]
     * for cover thumbnailing in `MangaLibraryScanner`.
     */
    fun extractFirstImage(file: File, targetFile: File): Boolean {
      val targetName = scanImageEntryNames(file).minWithOrNull(NaturalOrder) ?: return false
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
          val isReg = !ArchiveEntry.filetypeIsSet(entry) ||
            ((ArchiveEntry.filetype(entry) and ArchiveEntry.AE_IFMT) == ArchiveEntry.AE_IFREG)
          if (name == targetName && isReg) {
            ParcelFileDescriptor.open(
              targetFile,
              ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE,
            ).use { pfd ->
              Archive.readDataIntoFd(archive, pfd.fd)
            }
            return targetFile.exists() && targetFile.length() > 0L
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

    private fun pruneOldWorkDirs(baseDir: File, keepKey: String) {
      val dirs = (baseDir.listFiles() ?: return)
        .filter { it.isDirectory && it.name != keepKey && !MangaPagePipeline.isActiveWorkDir(it) }
        .sortedByDescending { it.lastModified() }
      // Keep at most 2 recent inactive extracted archives on disk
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
 * Process-wide zero-latency page cache, reference-counted source lifecycle manager,
 * and priority-scheduled multi-core pre-decoder with unified in-flight deduplication.
 * Bitmaps never cross the React Native JS/JSON bridge.
 */
object MangaPagePipeline {
  /**
   * Process-wide shared single-thread executor for chapter open operations.
   * Replaces per-view `Executors.newSingleThreadExecutor()` instances (fixes B2 thread leak).
   */
  val openExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
    Thread(r, "JustManga-Open").apply {
      isDaemon = true
      priority = Thread.NORM_PRIORITY
    }
  }

  private val maxCacheBytes: Int = run {
    val maxMem = Runtime.getRuntime().maxMemory()
    (maxMem / 3L).coerceIn(48L * 1024L * 1024L, 192L * 1024L * 1024L).toInt()
  }

  private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
    override fun sizeOf(key: String, value: Bitmap): Int {
      val alloc = value.allocationByteCount
      val est = if (value.width > 0 && value.height > 0) value.width * value.height * 4 else 1
      return maxOf(alloc, est).coerceAtLeast(1)
    }
  }

  private val regionDecoderCache = object : LruCache<String, SafeRegionDecoder>(3) {
    override fun entryRemoved(
      evicted: Boolean,
      key: String,
      oldValue: SafeRegionDecoder,
      newValue: SafeRegionDecoder?,
    ) {
      if (oldValue !== newValue) {
        oldValue.release()
      }
    }
  }

  private val aspectCache = ConcurrentHashMap<String, Float>()
  private val sizeCache = ConcurrentHashMap<String, Pair<Int, Int>>()
  private val activeArchiveWorkDirs = ConcurrentHashMap<String, AtomicInteger>()

  private val taskSeq = AtomicLong(0L)
  private val decodeQueue = PriorityBlockingQueue<Runnable>()
  private val decodeThreadCount: Int = minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2))
  private val pool = ThreadPoolExecutor(
    decodeThreadCount,
    decodeThreadCount,
    0L,
    TimeUnit.MILLISECONDS,
    decodeQueue,
  ) { r ->
    Thread(r, "JustManga-Decode").apply {
      isDaemon = true
      priority = Thread.NORM_PRIORITY
    }
  }

  private val inFlight = ConcurrentHashMap<String, InFlightEntry>()
  private val probeInFlight = ConcurrentHashMap<String, Boolean>()

  private val sourceLock = Any()
  @Volatile
  private var activeSourceRef: RefCountedSource? = null
  @Volatile
  private var nextSourceRef: RefCountedSource? = null
  private var prewarmingNextPath: String? = null

  private class PrioritizedTask(
    @Volatile var priority: Int,
    private val seq: Long,
    private val block: () -> Unit,
  ) : Runnable, Comparable<PrioritizedTask> {
    val cancelled = AtomicBoolean(false)
    val started = AtomicBoolean(false)

    override fun compareTo(other: PrioritizedTask): Int {
      val p = priority.compareTo(other.priority)
      return if (p != 0) p else seq.compareTo(other.seq)
    }

    override fun run() {
      if (cancelled.get()) return
      if (!started.compareAndSet(false, true)) return
      block()
    }
  }

  private class InFlightEntry(
    val key: String,
    val sourceId: String,
    val pageIndex: Int,
    val isPrewarm: Boolean,
    val releaseRefOnce: () -> Unit,
  ) {
    var task: PrioritizedTask? = null
    var completed: Boolean = false
    var result: DecodedPage? = null
    val callbacks = ArrayList<(DecodedPage?) -> Unit>()
  }

  private fun canonicalDirPath(dir: File): String {
    return try {
      dir.canonicalPath
    } catch (_: Exception) {
      dir.absolutePath
    }
  }

  internal fun registerArchiveWorkDir(dir: File) {
    val path = canonicalDirPath(dir)
    activeArchiveWorkDirs.compute(path) { _, existing ->
      (existing ?: AtomicInteger(0)).apply { incrementAndGet() }
    }
  }

  internal fun unregisterArchiveWorkDir(dir: File) {
    val path = canonicalDirPath(dir)
    activeArchiveWorkDirs.computeIfPresent(path) { _, count ->
      if (count.decrementAndGet() <= 0) null else count
    }
  }

  /**
   * Returns `true` if [dir] is the working extraction directory of any active, prewarmed,
   * or still-referenced [LibArchivePageSource] (used by `clearCache` to fix B4).
   */
  fun isActiveWorkDir(dir: File): Boolean {
    val target = canonicalDirPath(dir)
    if ((activeArchiveWorkDirs[target]?.get() ?: 0) > 0) return true
    val active = activeSourceRef?.source as? LibArchivePageSource
    if (active != null && canonicalDirPath(active.workDir) == target) return true
    val next = nextSourceRef?.source as? LibArchivePageSource
    if (next != null && canonicalDirPath(next.workDir) == target) return true
    return false
  }

  /**
   * Opens [path] and returns a caller-retained [RefCountedSource] (pipeline holds 1 ref,
   * caller receives 1 additional ref; caller MUST call `ref.release()` when done).
   *
   * Seamlessly promotes a prewarmed [nextSourceRef] in O(1) when [path] matches.
   */
  fun openChapter(context: Context, path: String): RefCountedSource? {
    var fastResult: RefCountedSource? = null
    var toReleaseOutside: RefCountedSource? = null
    synchronized(sourceLock) {
      val existing = activeSourceRef
      if (existing != null && existing.sourceId == path && existing.retain()) {
        fastResult = existing
      } else {
        val prewarmed = nextSourceRef
        if (prewarmed != null && prewarmed.sourceId == path && prewarmed.retain()) {
          nextSourceRef = null
          if (prewarmingNextPath == path) prewarmingNextPath = null
          activeSourceRef = prewarmed
          if (existing != null) {
            cancelPendingForSource(existing.sourceId, includePrewarm = false)
            toReleaseOutside = existing
          }
          clearRegionDecoders()
          fastResult = prewarmed
        }
      }
    }
    toReleaseOutside?.release()
    if (fastResult != null) return fastResult

    val openedRaw = PageSourceFactory.open(context, path) ?: return null
    val createdRef = RefCountedSource(openedRaw)
    var discardCreated = false
    var oldActive: RefCountedSource? = null
    var resultRef: RefCountedSource? = null

    synchronized(sourceLock) {
      val existing = activeSourceRef
      if (existing != null && existing.sourceId == path && existing.retain()) {
        discardCreated = true
        resultRef = existing
      } else {
        if (createdRef.retain()) {
          oldActive = activeSourceRef
          activeSourceRef = createdRef
          if (prewarmingNextPath == path) prewarmingNextPath = null
          oldActive?.let { cancelPendingForSource(it.sourceId, includePrewarm = false) }
          clearRegionDecoders()
          resultRef = createdRef
        } else {
          discardCreated = true
        }
      }
    }

    if (discardCreated) {
      createdRef.release()
    }
    oldActive?.release()
    return resultRef
  }

  fun currentSource(): MangaPageSource? = activeSourceRef?.source

  fun closeChapter() {
    var oldActive: RefCountedSource?
    var oldNext: RefCountedSource?
    synchronized(sourceLock) {
      oldActive = activeSourceRef
      activeSourceRef = null
      oldNext = nextSourceRef
      nextSourceRef = null
      prewarmingNextPath = null
      cancelAllPending()
      clearRegionDecoders()
    }
    oldActive?.release()
    oldNext?.release()
  }

  /**
   * Low-priority background prewarm of the next chapter: opens [nextPath] into [nextSourceRef]
   * and pre-decodes pages 0–1 so chapter transitions land in ~0ms.
   */
  fun prefetchNextChapter(context: Context, nextPath: String, reqWidth: Int, reqHeight: Int) {
    if (nextPath.isBlank()) return
    val appCtx = context.applicationContext ?: context
    synchronized(sourceLock) {
      if (activeSourceRef == null) return
      if (activeSourceRef?.sourceId == nextPath) return
      if (nextSourceRef?.sourceId == nextPath) return
      if (prewarmingNextPath == nextPath) return
      prewarmingNextPath = nextPath
    }

    val openTask = PrioritizedTask(
      priority = PRIORITY_PREWARM_OPEN,
      seq = taskSeq.incrementAndGet(),
    ) {
      val stillNeeded = synchronized(sourceLock) {
        activeSourceRef != null &&
          activeSourceRef?.sourceId != nextPath &&
          nextSourceRef?.sourceId != nextPath &&
          prewarmingNextPath == nextPath
      }
      if (!stillNeeded) return@PrioritizedTask

      val raw = try {
        PageSourceFactory.open(appCtx, nextPath)
      } catch (_: Exception) {
        null
      }
      if (raw == null) {
        synchronized(sourceLock) {
          if (prewarmingNextPath == nextPath) prewarmingNextPath = null
        }
        return@PrioritizedTask
      }

      val ref = RefCountedSource(raw)
      var oldNext: RefCountedSource? = null
      var keepRef = false
      var retainedForDecode = false

      synchronized(sourceLock) {
        if (activeSourceRef != null &&
          activeSourceRef?.sourceId != nextPath &&
          prewarmingNextPath == nextPath
        ) {
          oldNext = nextSourceRef
          nextSourceRef = ref
          prewarmingNextPath = null
          keepRef = true
          retainedForDecode = ref.retain()
        } else {
          if (prewarmingNextPath == nextPath) prewarmingNextPath = null
        }
      }

      oldNext?.release()
      if (!keepRef) {
        ref.release()
        return@PrioritizedTask
      }

      if (retainedForDecode) {
        try {
          val maxPages = minOf(2, ref.pageCount)
          for (p in 0 until maxPages) {
            val key = cacheKey(ref.sourceId, p)
            if (bitmapCache.get(key) != null) continue
            submitDecode(
              ref = ref,
              key = key,
              pageIndex = p,
              priority = PRIORITY_PREWARM_PAGE + p * 10,
              isPrewarm = true,
              onReady = null,
            ) { src ->
              src.decodePage(p, reqWidth, reqHeight)
            }
          }
        } finally {
          ref.release()
        }
      }
    }
    pool.execute(openTask)
  }

  fun cacheKey(sourceId: String, pageIndex: Int): String = "$sourceId#$pageIndex"

  fun tileCacheKey(sourceId: String, pageIndex: Int, tileIndex: Int): String =
    "$sourceId#$pageIndex#t$tileIndex"

  fun getCached(sourceId: String, pageIndex: Int): Bitmap? {
    val bmp = bitmapCache.get(cacheKey(sourceId, pageIndex))
    return if (bmp != null && !bmp.isRecycled) bmp else null
  }

  fun getCachedTile(sourceId: String, pageIndex: Int, tileIndex: Int): Bitmap? {
    val bmp = bitmapCache.get(tileCacheKey(sourceId, pageIndex, tileIndex))
    return if (bmp != null && !bmp.isRecycled) bmp else null
  }

  /**
   * Returns only the true unscaled raw image header dimensions `(rawW, rawH)` from [sizeCache].
   * Never falls back to downsampled bitmaps in [bitmapCache], because [WebtoonTileModel] builds
   * [android.graphics.BitmapRegionDecoder] crop rects in original pixel coordinates.
   */
  fun getPageSize(source: MangaPageSource, pageIndex: Int): Pair<Int, Int>? {
    return sizeCache[cacheKey(source.sourceId, pageIndex)]
  }

  fun getAspectRatio(source: MangaPageSource, pageIndex: Int): Float {
    val key = cacheKey(source.sourceId, pageIndex)
    aspectCache[key]?.let { return it }
    sizeCache[key]?.let { (w, h) ->
      if (w > 0 && h > 0) {
        val ratio = w.toFloat() / h.toFloat()
        aspectCache[key] = ratio
        return ratio
      }
    }
    val bmp = bitmapCache.get(key)
    if (bmp != null && !bmp.isRecycled && bmp.height > 0) {
      val ratio = bmp.width.toFloat() / bmp.height.toFloat()
      aspectCache[key] = ratio
      return ratio
    }
    return 0.707f
  }

  /**
   * Probes real image header dimensions `(rawW, rawH)` around [centerIndex] without decoding pixels.
   * Invokes [onUpdated] on a background thread for each discovered/cached page size.
   */
  fun probeAspectsAround(
    ref: RefCountedSource,
    centerIndex: Int,
    radius: Int = 15,
    onUpdated: ((Int, Int, Int) -> Unit)? = null,
  ) {
    val total = ref.pageCount
    if (total <= 0) return
    val clampedCenter = centerIndex.coerceIn(0, total - 1)
    val safeRadius = radius.coerceAtLeast(0)
    if (!ref.retain()) return

    val probeTask = PrioritizedTask(
      priority = PRIORITY_PROBE,
      seq = taskSeq.incrementAndGet(),
    ) {
      try {
        val indices = ArrayList<Int>(minOf(total, safeRadius * 2 + 1))
        indices.add(clampedCenter)
        for (d in 1..safeRadius) {
          val fwd = clampedCenter + d
          if (fwd < total) indices.add(fwd)
          val bwd = clampedCenter - d
          if (bwd >= 0) indices.add(bwd)
        }

        for (idx in indices) {
          if (ref.isClosed()) break
          val curActive = activeSourceRef?.sourceId
          val curNext = nextSourceRef?.sourceId
          if (curActive != null && curActive != ref.sourceId && curNext != ref.sourceId) break

          val key = cacheKey(ref.sourceId, idx)
          val cached = sizeCache[key]
          if (cached != null && cached.first > 0 && cached.second > 0) {
            onUpdated?.invoke(idx, cached.first, cached.second)
            continue
          }
          if (probeInFlight.putIfAbsent(key, true) != null) continue
          try {
            val probed = try {
              ref.source.probePageSize(idx)
            } catch (_: Exception) {
              null
            }
            if (probed != null && probed.first > 0 && probed.second > 0) {
              sizeCache[key] = probed
              aspectCache[key] = probed.first.toFloat() / probed.second.toFloat()
              onUpdated?.invoke(idx, probed.first, probed.second)
            }
          } finally {
            probeInFlight.remove(key)
          }
        }
      } finally {
        ref.release()
      }
    }

    try {
      pool.execute(probeTask)
    } catch (_: Exception) {
      ref.release()
    }
  }

  fun loadPageAsync(
    ref: RefCountedSource,
    pageIndex: Int,
    reqWidth: Int,
    reqHeight: Int,
    priority: Int = 0,
    onReady: (DecodedPage?) -> Unit,
  ) {
    if (pageIndex < 0 || pageIndex >= ref.pageCount) {
      onReady(null)
      return
    }
    val key = cacheKey(ref.sourceId, pageIndex)
    val cached = bitmapCache.get(key)
    if (cached != null && !cached.isRecycled) {
      onReady(DecodedPage(cached, cached.width, cached.height, cacheHit = true, decodeMs = 0L))
      return
    }

    submitDecode(
      ref = ref,
      key = key,
      pageIndex = pageIndex,
      priority = priority,
      isPrewarm = false,
      onReady = onReady,
    ) { src ->
      src.decodePage(pageIndex, reqWidth, reqHeight)
    }
  }

  fun loadTileAsync(
    ref: RefCountedSource,
    pageIndex: Int,
    tileRect: Rect,
    tileIndex: Int,
    reqWidth: Int,
    priority: Int = 0,
    onReady: (DecodedPage?) -> Unit,
  ) {
    if (pageIndex < 0 || pageIndex >= ref.pageCount) {
      onReady(null)
      return
    }
    val key = tileCacheKey(ref.sourceId, pageIndex, tileIndex)
    val cached = bitmapCache.get(key)
    if (cached != null && !cached.isRecycled) {
      onReady(DecodedPage(cached, cached.width, cached.height, cacheHit = true, decodeMs = 0L))
      return
    }

    val rectCopy = Rect(tileRect)
    submitDecode(
      ref = ref,
      key = key,
      pageIndex = pageIndex,
      priority = priority,
      isPrewarm = false,
      onReady = onReady,
    ) { src ->
      src.decodeTile(pageIndex, rectCopy, reqWidth)
    }
  }

  /**
   * Prefetches pages around [centerIndex] with priority `1000 + dist * 10 + (if backward 3 else 0)`
   * and cancels queued unstarted prefetch tasks outside `[centerIndex - 2, centerIndex + 6]`.
   */
  fun prefetchAround(ref: RefCountedSource, centerIndex: Int, reqWidth: Int, reqHeight: Int) {
    if (ref.pageCount <= 0 || ref.isClosed()) return
    cancelPrefetchOutsideWindow(ref.sourceId, centerIndex - 2, centerIndex + 6)

    val offsets = intArrayOf(1, 2, -1, 3, 4)
    for (delta in offsets) {
      val idx = centerIndex + delta
      if (idx < 0 || idx >= ref.pageCount) continue
      val key = cacheKey(ref.sourceId, idx)
      if (bitmapCache.get(key) != null) continue
      if (inFlight.containsKey(key)) continue

      val dist = abs(delta)
      val prio = 1000 + dist * 10 + (if (delta < 0) 3 else 0)
      submitDecode(
        ref = ref,
        key = key,
        pageIndex = idx,
        priority = prio,
        isPrewarm = false,
        onReady = null,
      ) { src ->
        src.decodePage(idx, reqWidth, reqHeight)
      }
    }
  }

  private fun submitDecode(
    ref: RefCountedSource,
    key: String,
    pageIndex: Int,
    priority: Int,
    isPrewarm: Boolean,
    onReady: ((DecodedPage?) -> Unit)?,
    decodeBlock: (MangaPageSource) -> Bitmap?,
  ) {
    // Unified inFlight deduplication loop: attach to existing in-flight entry if present
    while (true) {
      val existing = inFlight[key]
      if (existing != null) {
        var attached = false
        var completedResult: DecodedPage? = null
        var alreadyDone = false
        var taskToBoost: PrioritizedTask? = null

        synchronized(existing) {
          if (existing.completed) {
            alreadyDone = true
            completedResult = existing.result
          } else {
            if (onReady != null) existing.callbacks.add(onReady)
            attached = true
            val t = existing.task
            if (t != null && priority < t.priority && !t.started.get() && !t.cancelled.get()) {
              taskToBoost = t
            }
          }
        }

        if (attached) {
          taskToBoost?.let { boostTaskPriority(it, priority) }
          return
        }
        if (alreadyDone) {
          val res = completedResult
          if (res != null) {
            onReady?.invoke(res)
            return
          }
          // Existing entry was cancelled/failed; re-check cache or retry creating a fresh entry
          val cached = bitmapCache.get(key)
          if (cached != null && !cached.isRecycled) {
            onReady?.invoke(DecodedPage(cached, cached.width, cached.height, cacheHit = true, decodeMs = 0L))
            return
          }
          inFlight.remove(key, existing)
          continue
        }
      }

      if (!ref.retain()) {
        onReady?.invoke(null)
        return
      }

      val refReleased = AtomicBoolean(false)
      val releaseRefOnce = {
        if (refReleased.compareAndSet(false, true)) {
          ref.release()
        }
      }

      val entry = InFlightEntry(
        key = key,
        sourceId = ref.sourceId,
        pageIndex = pageIndex,
        isPrewarm = isPrewarm,
        releaseRefOnce = releaseRefOnce,
      )
      if (onReady != null) {
        entry.callbacks.add(onReady)
      }

      val task = PrioritizedTask(priority = priority, seq = taskSeq.incrementAndGet()) {
        var decoded: DecodedPage? = null
        try {
          val t0 = System.nanoTime()
          val again = bitmapCache.get(key)
          if (again != null && !again.isRecycled) {
            decoded = DecodedPage(again, again.width, again.height, cacheHit = true, decodeMs = 0L)
          } else {
            val bmp = try {
              decodeBlock(ref.source)
            } catch (_: Exception) {
              null
            }
            val ms = (System.nanoTime() - t0) / 1_000_000L
            if (bmp != null && !bmp.isRecycled) {
              bitmapCache.put(key, bmp)
              if (!key.contains("#t") && bmp.height > 0 && !aspectCache.containsKey(key)) {
                aspectCache[key] = bmp.width.toFloat() / bmp.height.toFloat()
              }
              decoded = DecodedPage(bmp, bmp.width, bmp.height, cacheHit = false, decodeMs = ms)
            }
          }
        } finally {
          val callbacksToNotify: List<(DecodedPage?) -> Unit>
          synchronized(entry) {
            entry.completed = true
            entry.result = decoded
            callbacksToNotify = ArrayList(entry.callbacks)
            entry.callbacks.clear()
          }
          inFlight.remove(key, entry)
          releaseRefOnce()
          for (cb in callbacksToNotify) {
            try {
              cb(decoded)
            } catch (_: Exception) {
            }
          }
        }
      }
      entry.task = task

      val raced = inFlight.putIfAbsent(key, entry)
      if (raced != null) {
        // Another thread registered an InFlightEntry first; release our ref and attach on next iteration
        releaseRefOnce()
        continue
      }

      try {
        pool.execute(task)
      } catch (_: Exception) {
        val cbs: List<(DecodedPage?) -> Unit>
        synchronized(entry) {
          entry.completed = true
          cbs = ArrayList(entry.callbacks)
          entry.callbacks.clear()
        }
        inFlight.remove(key, entry)
        releaseRefOnce()
        for (cb in cbs) {
          try { cb(null) } catch (_: Exception) {}
        }
      }
      return
    }
  }

  private fun boostTaskPriority(task: PrioritizedTask, newPriority: Int) {
    if (task.started.get() || task.cancelled.get()) return
    if (decodeQueue.remove(task)) {
      if (newPriority < task.priority) {
        task.priority = newPriority
      }
      if (!task.cancelled.get()) {
        decodeQueue.offer(task)
      }
    }
  }

  private fun cancelPrefetchOutsideWindow(sourceId: String, minPage: Int, maxPage: Int) {
    for ((key, entry) in inFlight) {
      if (entry.sourceId != sourceId || entry.isPrewarm) continue
      if (entry.pageIndex in minPage..maxPage) continue
      cancelEntryIfUnstarted(key, entry, onlyWithoutCallbacks = true)
    }
  }

  private fun cancelPendingForSource(sourceId: String?, includePrewarm: Boolean) {
    if (sourceId == null) return
    for ((key, entry) in inFlight) {
      if (entry.sourceId != sourceId) continue
      if (!includePrewarm && entry.isPrewarm) continue
      cancelEntryIfUnstarted(key, entry, onlyWithoutCallbacks = false)
    }
  }

  private fun cancelAllPending() {
    for ((key, entry) in inFlight) {
      cancelEntryIfUnstarted(key, entry, onlyWithoutCallbacks = false)
    }
  }

  private fun cancelEntryIfUnstarted(
    key: String,
    entry: InFlightEntry,
    onlyWithoutCallbacks: Boolean,
  ) {
    var callbacksToFail: List<(DecodedPage?) -> Unit> = emptyList()
    var didCancel = false
    synchronized(entry) {
      if (entry.completed) return
      if (onlyWithoutCallbacks && entry.callbacks.isNotEmpty()) return
      val task = entry.task ?: return
      if (task.started.get()) return
      if (task.cancelled.compareAndSet(false, true)) {
        decodeQueue.remove(task)
        entry.completed = true
        entry.result = null
        callbacksToFail = ArrayList(entry.callbacks)
        entry.callbacks.clear()
        didCancel = true
      }
    }
    if (didCancel) {
      inFlight.remove(key, entry)
      entry.releaseRefOnce()
      for (cb in callbacksToFail) {
        try {
          cb(null)
        } catch (_: Exception) {
        }
      }
    }
  }

  internal fun decodeTileWithRegionDecoder(
    sourceId: String,
    pageIndex: Int,
    tileRect: Rect,
    reqWidth: Int,
    decoderFactory: () -> BitmapRegionDecoder?,
    fallbackSize: () -> Pair<Int, Int>?,
    softwareFallbackFactory: () -> Bitmap?,
  ): Bitmap? {
    val decoderKey = cacheKey(sourceId, pageIndex)
    var safeDecoder = regionDecoderCache.get(decoderKey)
    if (safeDecoder == null) {
      val created = decoderFactory()
      if (created != null) {
        val candidate = SafeRegionDecoder(created)
        regionDecoderCache.put(decoderKey, candidate)
        safeDecoder = candidate
      }
    }

    if (safeDecoder != null) {
      val opts = BitmapFactory.Options().apply {
        inSampleSize = BitmapDecodeUtil.computeTileInSampleSize(tileRect.width(), tileRect.height(), reqWidth)
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
      val regionBmp = try {
        safeDecoder.decode(tileRect, opts)
      } catch (_: Exception) {
        null
      }
      if (regionBmp != null && !regionBmp.isRecycled) {
        return regionBmp
      }
      // Decoder may have been evicted/recycled concurrently; retry once with fresh decoder
      val retryRaw = decoderFactory()
      if (retryRaw != null) {
        val retrySafe = SafeRegionDecoder(retryRaw)
        regionDecoderCache.put(decoderKey, retrySafe)
        val retryBmp = try {
          retrySafe.decode(tileRect, opts)
        } catch (_: Exception) {
          null
        }
        if (retryBmp != null && !retryBmp.isRecycled) {
          return retryBmp
        }
      }
    }

    // Graceful fallback for formats BitmapRegionDecoder doesn't support (e.g. AVIF, BMP, GIF)
    val rawSize = sizeCache[decoderKey] ?: fallbackSize() ?: return null
    val fullBmp = softwareFallbackFactory() ?: return null
    return try {
      BitmapDecodeUtil.cropTileFallback(fullBmp, tileRect, rawSize.first, rawSize.second)
    } finally {
      if (!fullBmp.isRecycled) {
        fullBmp.recycle()
      }
    }
  }

  private fun clearRegionDecoders() {
    regionDecoderCache.evictAll()
  }

  /**
   * Responds to Android system memory pressure notifications (wired from `MainApplication.onTrimMemory`).
   * Note: `TRIM_MEMORY_UI_HIDDEN` (20) is numerically greater than `TRIM_MEMORY_RUNNING_LOW` (10),
   * so it must be matched explicitly first!
   */
  @Suppress("DEPRECATION")
  fun onTrimMemory(level: Int) {
    when {
      level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
        clearRegionDecoders()
        bitmapCache.trimToSize(maxCacheBytes * 3 / 10)
      }
      level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
        clearRegionDecoders()
        bitmapCache.evictAll()
      }
      level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
        clearRegionDecoders()
        bitmapCache.trimToSize(maxCacheBytes / 4)
      }
    }
  }

  fun clearMemoryCache() {
    clearRegionDecoders()
    bitmapCache.evictAll()
    aspectCache.clear()
    sizeCache.clear()
  }

  private const val PRIORITY_PROBE = 500
  private const val PRIORITY_PREWARM_OPEN = 5000
  private const val PRIORITY_PREWARM_PAGE = 5010
}
