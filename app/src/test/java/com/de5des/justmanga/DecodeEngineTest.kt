package com.de5des.justmanga.engine

import android.graphics.Bitmap
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class DecodeEngineTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun testRefCountedSourceConcurrentRetainReleaseNoUaf() {
    val pool = Executors.newFixedThreadPool(12)
    try {
      repeat(50) { round ->
        val closed = AtomicBoolean(false)
        val closeCount = AtomicInteger(0)
        val activeDecodes = AtomicInteger(0)
        val uafDetected = AtomicBoolean(false)

        val mockSource = object : MangaPageSource {
          override val sourceId: String = "mock://chapter/$round"
          override val pageCount: Int = 20

          override fun decodePage(index: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
            activeDecodes.incrementAndGet()
            try {
              if (closed.get()) {
                uafDetected.set(true)
              }
              Thread.yield()
              if (closed.get()) {
                uafDetected.set(true)
              }
              return null
            } finally {
              activeDecodes.decrementAndGet()
            }
          }

          override fun close() {
            if (activeDecodes.get() > 0) {
              uafDetected.set(true)
            }
            closed.set(true)
            closeCount.incrementAndGet()
          }
        }

        val ref = RefCountedSource(mockSource)
        val startGate = CountDownLatch(1)
        val workersDone = CountDownLatch(12)

        for (w in 0 until 12) {
          pool.execute {
            try {
              startGate.await()
              for (iter in 0 until 40) {
                if (ref.retain()) {
                  try {
                    ref.source.decodePage(iter % 20, 1080, 1920)
                  } finally {
                    ref.release()
                  }
                }
              }
            } finally {
              workersDone.countDown()
            }
          }
        }

        startGate.countDown()
        Thread.yield()
        // Drop main owner ref while workers are actively retaining & decoding
        ref.release()

        assertTrue("Workers did not finish in time", workersDone.await(10, TimeUnit.SECONDS))
        assertFalse("Use-after-free detected during concurrent close!", uafDetected.get())
        assertTrue("Source should be closed after all refs released", closed.get())
        assertEquals("Source must be closed exactly once", 1, closeCount.get())
        assertTrue(ref.isClosed())
        assertFalse("Must not retain after refCount reached zero", ref.retain())
        // Extra release must be a safe no-op
        ref.release()
        assertEquals("Extra release must not double-close", 1, closeCount.get())
      }
    } finally {
      pool.shutdownNow()
    }
  }

  @Test
  fun testZipConcurrentReaderStoredAndDeflatedParallel() {
    val zipFile = tempFolder.newFile("manga_concurrent.cbz")
    val expectedByName = LinkedHashMap<String, ByteArray>()

    ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
      zos.setComment("Just Manga concurrent pread test comment")
      val names = listOf(
        "第01话/10.jpg",
        "第01话/1.jpg",
        "第01话/2.jpg",
        "第01话/3.png",
        "sub/001_stored.jpg",
        "sub/002_deflated.png",
        "sub/empty.jpg",
        "sub/large_deflated.webp",
        "sub/large_stored.jpg",
      ) + (11..24).map { "vol1/page_$it.jpg" }

      for ((i, name) in names.withIndex()) {
        val payload = when (name) {
          "sub/empty.jpg" -> ByteArray(0)
          "sub/large_deflated.webp" -> ByteArray(256 * 1024) { idx -> ((idx * 31 + i) and 0xFF).toByte() }
          "sub/large_stored.jpg" -> ByteArray(192 * 1024) { idx -> ((idx * 17 + i * 7) and 0xFF).toByte() }
          else -> ByteArray(4096 + i * 513) { idx -> ((idx * 13 + i * 29) and 0xFF).toByte() }
        }
        expectedByName[name] = payload

        val entry = ZipEntry(name)
        // Include extra field bytes on even entries to verify dynamic LFH extraFieldLen skipping
        if (i % 2 == 0) {
          entry.extra = byteArrayOf(0x55, 0x54, 0x05, 0x00, 0x01, 0x11, 0x22, 0x33, 0x44)
        }
        if (i % 3 == 0 || name.contains("stored")) {
          entry.method = ZipEntry.STORED
          entry.size = payload.size.toLong()
          entry.compressedSize = payload.size.toLong()
          val crc = CRC32()
          crc.update(payload)
          entry.crc = crc.value
        } else {
          entry.method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(entry)
        zos.write(payload)
        zos.closeEntry()
      }
    }

    val reader = ZipConcurrentReader.open(zipFile)
    assertNotNull("Standard ZIP should open via ZipConcurrentReader", reader)
    reader!!.use { r ->
      assertEquals(expectedByName.size, r.entries.size)

      val pool = Executors.newFixedThreadPool(8)
      try {
        val tasks = (0 until 8).map { threadIdx ->
          Callable<Unit> {
            val entries = r.entries
            for (pass in 0 until 4) {
              for (k in entries.indices) {
                val e = entries[(k + threadIdx * 3 + pass) % entries.size]
                // Partial stream read + early close to stress ThreadLocal<Inflater> reset
                r.openEntryStream(e).use { stream ->
                  val head = ByteArray(16)
                  val n = stream.read(head)
                  val exp = expectedByName.getValue(e.name)
                  if (exp.isEmpty()) {
                    assertEquals(-1, n)
                  } else {
                    assertTrue(n > 0)
                    for (b in 0 until n) {
                      assertEquals(exp[b], head[b])
                    }
                  }
                }
                // Full concurrent read
                val actual = r.readEntryBytes(e)
                assertArrayEquals("Mismatch for ${e.name}", expectedByName.getValue(e.name), actual)
              }
            }
          }
        }
        val futures = pool.invokeAll(tasks)
        for (f in futures) {
          f.get(15, TimeUnit.SECONDS)
        }
      } finally {
        pool.shutdownNow()
      }

      // Cross-check against JDK ZipFile
      ZipFile(zipFile).use { zf ->
        for ((name, exp) in expectedByName) {
          val ze = zf.getEntry(name)
          assertNotNull(ze)
          val jdkBytes = zf.getInputStream(ze).use { it.readBytes() }
          assertArrayEquals(exp, jdkBytes)
        }
      }
    }
  }

  @Test
  fun testZipConcurrentReaderFallbackOnNonStandardAndCorruptHeaders() {
    // 1. Corrupt / non-ZIP file returns null cleanly
    val bogus = tempFolder.newFile("not_a_zip.cbz")
    bogus.writeBytes("not a zip archive at all".toByteArray())
    assertNull(ZipConcurrentReader.open(bogus))

    // 2. Corrupted Local File Header signature throws ZipFormatFallbackException on read
    val badLfhZip = tempFolder.newFile("bad_lfh.cbz")
    ZipOutputStream(FileOutputStream(badLfhZip)).use { zos ->
      zos.putNextEntry(ZipEntry("01.jpg"))
      zos.write(ByteArray(256) { it.toByte() })
      zos.closeEntry()
    }
    RandomAccessFile(badLfhZip, "rw").use { raf ->
      raf.seek(0L)
      // Corrupt LFH signature 0x04034b50 -> 0xdeadbeef
      raf.write(byteArrayOf(0xEF.toByte(), 0xBE.toByte(), 0xAD.toByte(), 0xDE.toByte()))
    }
    val reader = ZipConcurrentReader.open(badLfhZip)
    assertNotNull("Central directory is still valid before LFH read", reader)
    reader!!.use { r ->
      var threwFallback = false
      try {
        r.readEntryBytes(r.entries[0])
      } catch (_: ZipFormatFallbackException) {
        threwFallback = true
      }
      assertTrue("Must throw ZipFormatFallbackException on invalid LFH signature", threwFallback)
    }

    // 3. Encrypted flag bit set in Central Directory returns null from open() -> triggers ZipFile fallback
    val encZip = tempFolder.newFile("encrypted_flag.cbz")
    ZipOutputStream(FileOutputStream(encZip)).use { zos ->
      zos.putNextEntry(ZipEntry("01.jpg"))
      zos.write(byteArrayOf(1, 2, 3, 4))
      zos.closeEntry()
    }
    val allBytes = encZip.readBytes()
    val buf = ByteBuffer.wrap(allBytes).order(ByteOrder.LITTLE_ENDIAN)
    // Locate CDFH signature 0x02014b50 and set general purpose bit 0 (encrypted)
    var foundCdfh = false
    for (i in 0..allBytes.size - 46) {
      if (buf.getInt(i) == 0x02014b50) {
        val origFlag = buf.getShort(i + 8).toInt() and 0xFFFF
        buf.putShort(i + 8, (origFlag or 0x0001).toShort())
        foundCdfh = true
        break
      }
    }
    assertTrue(foundCdfh)
    encZip.writeBytes(allBytes)
    assertNull("Encrypted ZIP must return null to fall back to ZipFile", ZipConcurrentReader.open(encZip))
  }

  @Test
  fun testWebtoonTileModelSplittingAndBidirectionalMapping() {
    val recordedRects = ArrayList<IntArray>()
    val model = WebtoonTileModel(
      pageCount = 4,
      rectFactory = { l, t, r, b ->
        recordedRects.add(intArrayOf(l, t, r, b))
        null
      },
    )

    // Initial state: 1 slot per page
    assertEquals(4, model.slotCount())
    for (p in 0 until 4) {
      assertEquals(p, model.firstAdapterPosForPage(p))
      assertEquals(p, model.logicalPageAt(p))
      assertEquals(WebtoonTileModel.DEFAULT_ASPECT_RATIO, model.slotAt(p).aspectRatio, 1e-4f)
    }

    // Page 0: normal page 800x1200 -> remains 1 slot with exact aspect ratio
    assertTrue(model.updatePageDimensions(0, 800, 1200))
    assertFalse("Identical dimensions must not report change", model.updatePageDimensions(0, 800, 1200))
    assertEquals(4, model.slotCount())
    assertEquals(800f / 1200f, model.slotAt(0).aspectRatio, 1e-4f)
    assertEquals(1, model.slotAt(0).tileCount)

    // Page 1: ultra-tall webtoon strip 800x12000 -> 6 tiles of max 2048px
    assertTrue(model.updatePageDimensions(1, 800, 12000))
    assertFalse("Repeat identical dimensions must return false", model.updatePageDimensions(1, 800, 12000))
    assertEquals(9, model.slotCount())

    // Page 2: ratio > 3.5 strip 600x2500 -> 2 tiles [0, 2048) and [2048, 2500)
    assertTrue(model.updatePageDimensions(2, 600, 2500))
    assertEquals(10, model.slotCount())

    // Page 3: normal page 1000x1400 -> 1 slot
    assertTrue(model.updatePageDimensions(3, 1000, 1400))
    assertEquals(10, model.slotCount())

    // Verify firstAdapterPosForPage
    assertEquals(0, model.firstAdapterPosForPage(0))
    assertEquals(1, model.firstAdapterPosForPage(1))
    assertEquals(7, model.firstAdapterPosForPage(2))
    assertEquals(9, model.firstAdapterPosForPage(3))

    // Verify logicalPageAt across all 10 adapter slots
    val expectedLogical = intArrayOf(0, 1, 1, 1, 1, 1, 1, 2, 2, 3)
    for (pos in expectedLogical.indices) {
      assertEquals("Adapter pos $pos", expectedLogical[pos], model.logicalPageAt(pos))
    }

    // Verify contiguous non-overlapping tile bounds & exact aspect ratios for page 1 (800x12000)
    val snapshot = model.snapshotSlots()
    assertEquals(10, snapshot.size)
    var expectedTop = 0
    for (t in 0 until 6) {
      val slot = snapshot[1 + t]
      assertEquals(1, slot.logicalPage)
      assertEquals(t, slot.tileIndex)
      assertEquals(6, slot.tileCount)
      assertEquals(expectedTop, slot.srcTop)
      val expectedBottom = minOf(expectedTop + 2048, 12000)
      assertEquals(expectedBottom, slot.srcBottom)
      assertEquals(800f / (expectedBottom - expectedTop).toFloat(), slot.aspectRatio, 1e-4f)
      expectedTop = expectedBottom
    }
    assertEquals(12000, expectedTop)

    // Verify page 2 tiles (600x2500)
    assertEquals(0, snapshot[7].srcTop)
    assertEquals(2048, snapshot[7].srcBottom)
    assertEquals(600f / 2048f, snapshot[7].aspectRatio, 1e-4f)
    assertEquals(2048, snapshot[8].srcTop)
    assertEquals(2500, snapshot[8].srcBottom)
    assertEquals(600f / 452f, snapshot[8].aspectRatio, 1e-4f)

    // Verify rectFactory received exact 8 tile rects (6 for page 1 + 2 for page 2)
    assertEquals(8, recordedRects.size)
    assertArrayEquals(intArrayOf(0, 0, 800, 2048), recordedRects[0])
    assertArrayEquals(intArrayOf(0, 10240, 800, 12000), recordedRects[5])
    assertArrayEquals(intArrayOf(0, 2048, 600, 2500), recordedRects[7])

    // Verify updating from previously smaller dimensions to full 800x12000 replaces all tile rects cleanly
    val model2 = WebtoonTileModel(pageCount = 1, rectFactory = { l, t, r, b -> null })
    assertTrue(model2.updatePageDimensions(0, 800, 12000))
    val fullStripSlots = model2.snapshotSlots()
    assertEquals(6, fullStripSlots.size)
    for (slot in fullStripSlots) {
      assertEquals(800, slot.rawWidth)
      assertEquals(12000, slot.rawHeight)
    }
  }

  @Test
  fun testNaturalOrderAndSampleSizeCalculations() {
    val shuffled = listOf("10.jpg", "2.jpg", "1.jpg", "01.jpg", "20.jpg", "3.jpg", "11.jpg")
    val sorted = shuffled.sortedWith(NaturalOrder)
    assertEquals(listOf("1.jpg", "01.jpg", "2.jpg", "3.jpg", "10.jpg", "11.jpg", "20.jpg"), sorted)

    assertTrue(NaturalOrder.isImageName("ch1/001.jpg"))
    assertTrue(NaturalOrder.isImageName("page.avif"))
    assertTrue(NaturalOrder.isImageName("page.heic"))
    assertFalse(NaturalOrder.isImageName("__MACOSX/001.jpg"))
    assertFalse(NaturalOrder.isImageName("folder/._001.jpg"))
    assertFalse(NaturalOrder.isImageName("ComicInfo.xml"))

    // 800x2048 tile for 1702px screen target -> sampleSize = 1 (razor sharp, zero blur)
    assertEquals(1, BitmapDecodeUtil.computeTileInSampleSize(800, 2048, 1702))
    // 3600x2048 wide tile for 1702px screen target -> sampleSize = 2
    assertEquals(2, BitmapDecodeUtil.computeTileInSampleSize(3600, 2048, 1702))
    // Full-page fallback protects >4096 GPU texture cap
    assertTrue(12000 / BitmapDecodeUtil.computeInSampleSize(800, 12000, 1702, 3200) <= 4096)
  }

  @Test
  fun testZipPageSourceNaturalOrderWithOutOfOrderEntries() {
    val cbz = tempFolder.newFile("out_of_order.cbz")
    ZipOutputStream(FileOutputStream(cbz)).use { zos ->
      for (name in listOf("10.jpg", "ComicInfo.xml", "__MACOSX/1.jpg", "2.jpg", "1.jpg")) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(name.toByteArray())
        zos.closeEntry()
      }
    }
    ZipPageSource(cbz).use { src ->
      assertEquals(3, src.pageCount)
      assertEquals(cbz.absolutePath, src.sourceId)
    }
  }

  @Test
  fun testJumpToPageRequiresFabricMeasureSync() {
    // Non-smooth scrubber jumps must always schedule a controlled Fabric measure+layout pass
    assertTrue(MangaReaderView.requiresMeasureAfterJump("rtl", smooth = false, jumpDistance = 1, layoutRequested = false))
    assertTrue(MangaReaderView.requiresMeasureAfterJump("ltr", smooth = false, jumpDistance = 60, layoutRequested = false))
    assertTrue(MangaReaderView.requiresMeasureAfterJump("webtoon", smooth = false, jumpDistance = 0, layoutRequested = false))
    assertTrue(MangaReaderView.requiresMeasureAfterJump("webtoon", smooth = true, jumpDistance = 1, layoutRequested = false))

    // Long smooth jumps (>3 pages) in ViewPager2 internally call scrollToPosition -> require layout sync
    assertTrue(MangaReaderView.requiresMeasureAfterJump("rtl", smooth = true, jumpDistance = 4, layoutRequested = false))
    assertTrue(MangaReaderView.requiresMeasureAfterJump("ltr", smooth = true, jumpDistance = 1, layoutRequested = true))

    // Adjacent smooth page flips stay on the zero-relayout 120Hz hot path
    assertFalse(MangaReaderView.requiresMeasureAfterJump("rtl", smooth = true, jumpDistance = 1, layoutRequested = false))
    assertFalse(MangaReaderView.requiresMeasureAfterJump("ltr", smooth = true, jumpDistance = 3, layoutRequested = false))
  }
}
