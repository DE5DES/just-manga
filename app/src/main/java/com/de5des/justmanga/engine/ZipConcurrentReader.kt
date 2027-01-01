package com.de5des.justmanga.engine

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Thrown when an individual ZIP entry requires falling back to [java.util.zip.ZipFile]
 * (for example, corrupted/non-standard Local File Header, encryption, or unsupported compression).
 */
class ZipFormatFallbackException(message: String) : IOException(message)

/**
 * Lightweight immutable entry metadata parsed directly from the ZIP Central Directory.
 */
data class ZipConcurrentEntry(
  val name: String,
  val localHeaderOffset: Long,
  val compressedSize: Long,
  val uncompressedSize: Long,
  val method: Int,
  val isDirectory: Boolean = name.endsWith("/"),
)

/**
 * Lock-free, multi-core concurrent ZIP/CBZ reader built on [FileChannel.read] (POSIX `pread`).
 *
 * Unlike [java.util.zip.ZipFile], concurrent threads can read and inflate different pages in
 * parallel with zero global lock contention, while reusing thread-local [Inflater] instances
 * and 64KB buffers.
 *
 * Automatically rejects Zip64, multi-disk, encrypted, or malformed archives during [open] so
 * callers can seamlessly fall back to [java.util.zip.ZipFile].
 */
class ZipConcurrentReader private constructor(
  private val raf: RandomAccessFile,
  private val channel: FileChannel,
  private val fileSize: Long,
  val entries: List<ZipConcurrentEntry>,
  private val entryByName: Map<String, ZipConcurrentEntry>,
) : Closeable {

  @Volatile
  private var closed = false

  fun getEntry(name: String): ZipConcurrentEntry? = entryByName[name]

  /**
   * Opens a lock-free [InputStream] for [entry] using POSIX pread.
   * Validates the Local File Header signature (`0x04034b50`) and dynamically skips
   * `fileNameLen + extraFieldLen`.
   */
  @Throws(IOException::class)
  fun openEntryStream(entry: ZipConcurrentEntry): InputStream {
    if (closed) throw IOException("ZipConcurrentReader is closed")
    if (entry.localHeaderOffset < 0L || entry.localHeaderOffset + LFH_FIXED_SIZE > fileSize) {
      throw ZipFormatFallbackException("Local header offset out of bounds: ${entry.localHeaderOffset}")
    }

    val lfhBytes = ByteArray(LFH_FIXED_SIZE)
    readFullyAt(channel, entry.localHeaderOffset, lfhBytes, 0, LFH_FIXED_SIZE)
    val lfh = ByteBuffer.wrap(lfhBytes).order(ByteOrder.LITTLE_ENDIAN)

    val sig = lfh.getInt(0)
    if (sig != LFH_SIGNATURE) {
      throw ZipFormatFallbackException("Invalid local header signature: 0x${sig.toUInt().toString(16)}")
    }
    val flags = lfh.getShort(6).toInt() and 0xFFFF
    if ((flags and FLAG_ENCRYPTED) != 0) {
      throw ZipFormatFallbackException("Encrypted entry not supported on lock-free path")
    }
    val fileNameLen = lfh.getShort(26).toInt() and 0xFFFF
    val extraFieldLen = lfh.getShort(28).toInt() and 0xFFFF
    val dataOffset = entry.localHeaderOffset + LFH_FIXED_SIZE.toLong() + fileNameLen.toLong() + extraFieldLen.toLong()

    if (dataOffset < 0L || entry.compressedSize < 0L || dataOffset + entry.compressedSize > fileSize) {
      throw ZipFormatFallbackException("Entry data slice out of bounds: offset=$dataOffset len=${entry.compressedSize}")
    }

    val sliceStream = PreadSliceInputStream(channel, dataOffset, entry.compressedSize)
    return when (entry.method) {
      METHOD_STORED -> sliceStream
      METHOD_DEFLATED -> PooledInflaterInputStream(sliceStream)
      else -> throw ZipFormatFallbackException("Unsupported compression method: ${entry.method}")
    }
  }

  /**
   * Reads the full uncompressed bytes of [entry] without global locks.
   * Pre-allocates the exact target [ByteArray] when [ZipConcurrentEntry.uncompressedSize] is valid
   * to avoid repeated buffer resizing copies.
   */
  @Throws(IOException::class)
  fun readEntryBytes(entry: ZipConcurrentEntry): ByteArray {
    if (entry.uncompressedSize == 0L && entry.compressedSize == 0L) {
      return ByteArray(0)
    }
    openEntryStream(entry).use { input ->
      val expected = entry.uncompressedSize
      if (expected in 1L..MAX_PREALLOC_BYTES) {
        val target = ByteArray(expected.toInt())
        var offset = 0
        while (offset < target.size) {
          val n = input.read(target, offset, target.size - offset)
          if (n <= 0) break
          offset += n
        }
        val extraByte = if (offset == target.size) input.read() else -1
        if (offset == target.size && extraByte == -1) {
          return target
        }
        // Size header was imprecise or trailing bytes remain; collect remainder safely
        val baos = ByteArrayOutputStream(maxOf(offset + 1, 4096))
        baos.write(target, 0, offset)
        if (extraByte != -1) {
          baos.write(extraByte)
        }
        val scratch = borrowCopyBuffer()
        try {
          while (true) {
            val n = input.read(scratch, 0, scratch.size)
            if (n <= 0) break
            baos.write(scratch, 0, n)
          }
        } finally {
          releaseCopyBuffer(scratch)
        }
        return baos.toByteArray()
      }

      val baos = ByteArrayOutputStream(65536)
      val scratch = borrowCopyBuffer()
      try {
        while (true) {
          val n = input.read(scratch, 0, scratch.size)
          if (n <= 0) break
          baos.write(scratch, 0, n)
        }
      } finally {
        releaseCopyBuffer(scratch)
      }
      return baos.toByteArray()
    }
  }

  override fun close() {
    if (closed) return
    closed = true
    try { channel.close() } catch (_: Exception) {}
    try { raf.close() } catch (_: Exception) {}
  }

  /**
   * Reads a bounded slice `[startOffset, startOffset + length)` from a shared [FileChannel]
   * using positional `read(ByteBuffer, pos)` (POSIX `pread`), capped at 64KB per syscall so NIO
   * never allocates huge temporary direct buffers per thread.
   */
  private class PreadSliceInputStream(
    private val channel: FileChannel,
    startOffset: Long,
    length: Long,
  ) : InputStream() {
    private var position: Long = startOffset
    private var remaining: Long = length
    private val singleByte = ByteArray(1)

    override fun read(): Int {
      val n = read(singleByte, 0, 1)
      return if (n <= 0) -1 else (singleByte[0].toInt() and 0xFF)
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
      if (len == 0) return 0
      if (remaining <= 0L) return -1
      val toRead = minOf(len.toLong(), remaining, IO_CHUNK_BYTES.toLong()).toInt()
      val buf = ByteBuffer.wrap(b, off, toRead)
      val n = channel.read(buf, position)
      if (n <= 0) {
        remaining = 0L
        return -1
      }
      position += n.toLong()
      remaining -= n.toLong()
      return n
    }

    override fun available(): Int = remaining.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
  }

  /**
   * [InflaterInputStream] backed by a [ThreadLocal] raw [Inflater] (`nowrap = true`) and reusable
   * 64KB input buffer, matching JDK's `ZipFileInflaterInputStream` dummy-byte EOF handling.
   */
  private class PooledInflaterInputStream private constructor(
    source: InputStream,
    private val pooledSlot: InflaterSlot?,
    private val ownedInflater: Inflater,
    buffer: ByteArray,
  ) : InflaterInputStream(source, ownedInflater, 1) {

    private var eofReached = false
    private var streamClosed = false

    init {
      // Replace InflaterInputStream's freshly allocated internal buf with our reusable 64KB buffer
      this.buf = buffer
    }

    override fun fill() {
      if (eofReached) {
        throw EOFException("Unexpected end of ZLIB input stream")
      }
      len = `in`.read(buf, 0, buf.size)
      if (len == -1) {
        // Raw DEFLATE (nowrap=true) requires one dummy byte at EOF for java.util.zip.Inflater
        buf[0] = 0
        len = 1
        eofReached = true
      }
      inf.setInput(buf, 0, len)
    }

    override fun close() {
      if (streamClosed) return
      streamClosed = true
      try {
        `in`.close()
      } finally {
        if (pooledSlot != null) {
          ownedInflater.reset()
          pooledSlot.inUse = false
        } else {
          ownedInflater.end()
        }
      }
    }

    companion object {
      operator fun invoke(source: InputStream): PooledInflaterInputStream {
        val slot = threadLocalInflater.get()
        return if (slot != null && !slot.inUse) {
          slot.inUse = true
          slot.inflater.reset()
          PooledInflaterInputStream(source, slot, slot.inflater, slot.buffer)
        } else {
          PooledInflaterInputStream(source, null, Inflater(true), ByteArray(IO_CHUNK_BYTES))
        }
      }
    }
  }

  private class InflaterSlot {
    val inflater = Inflater(true)
    val buffer = ByteArray(IO_CHUNK_BYTES)
    var inUse = false
  }

  private class CopyBufferSlot {
    val buffer = ByteArray(IO_CHUNK_BYTES)
    var inUse = false
  }

  companion object {
    const val METHOD_STORED = 0
    const val METHOD_DEFLATED = 8

    private const val EOCD_SIGNATURE = 0x06054b50
    private const val CDFH_SIGNATURE = 0x02014b50
    private const val LFH_SIGNATURE = 0x04034b50
    private const val EOCD_MIN_SIZE = 22
    private const val MAX_COMMENT_SIZE = 65535
    private const val CDFH_FIXED_SIZE = 46
    private const val LFH_FIXED_SIZE = 30
    private const val FLAG_ENCRYPTED = 0x0001
    private const val IO_CHUNK_BYTES = 65536
    private const val MAX_PREALLOC_BYTES = 64L * 1024L * 1024L
    private const val MAX_CD_SIZE = 32L * 1024L * 1024L

    private val threadLocalInflater = ThreadLocal.withInitial { InflaterSlot() }
    private val threadLocalCopyBuf = ThreadLocal.withInitial { CopyBufferSlot() }

    private fun borrowCopyBuffer(): ByteArray {
      val slot = threadLocalCopyBuf.get()
      if (slot != null && !slot.inUse) {
        slot.inUse = true
        return slot.buffer
      }
      return ByteArray(IO_CHUNK_BYTES)
    }

    private fun releaseCopyBuffer(buf: ByteArray) {
      val slot = threadLocalCopyBuf.get()
      if (slot != null && slot.buffer === buf) {
        slot.inUse = false
      }
    }

    /**
     * Parses the ZIP Central Directory and returns a ready-to-use [ZipConcurrentReader],
     * or `null` if the archive uses Zip64, multi-disk spanning, encryption, or invalid headers
     * so the caller can fall back cleanly to [java.util.zip.ZipFile].
     */
    fun open(file: File): ZipConcurrentReader? {
      if (!file.exists() || !file.isFile) return null
      var raf: RandomAccessFile? = null
      try {
        raf = RandomAccessFile(file, "r")
        val channel = raf.channel
        val fileSize = channel.size()
        if (fileSize < EOCD_MIN_SIZE) {
          raf.close()
          return null
        }

        val searchLen = minOf(fileSize, (EOCD_MIN_SIZE + MAX_COMMENT_SIZE).toLong()).toInt()
        val searchStart = fileSize - searchLen
        val tailBytes = ByteArray(searchLen)
        readFullyAt(channel, searchStart, tailBytes, 0, searchLen)
        val tailBuf = ByteBuffer.wrap(tailBytes).order(ByteOrder.LITTLE_ENDIAN)

        var eocdOffsetInTail = -1
        for (pos in searchLen - EOCD_MIN_SIZE downTo 0) {
          if (tailBuf.getInt(pos) == EOCD_SIGNATURE) {
            val commentLen = tailBuf.getShort(pos + 20).toInt() and 0xFFFF
            if (pos + EOCD_MIN_SIZE + commentLen == searchLen) {
              eocdOffsetInTail = pos
              break
            }
          }
        }
        if (eocdOffsetInTail < 0) {
          raf.close()
          return null
        }

        val diskNumber = tailBuf.getShort(eocdOffsetInTail + 4).toInt() and 0xFFFF
        val cdDiskNumber = tailBuf.getShort(eocdOffsetInTail + 6).toInt() and 0xFFFF
        val entriesOnDisk = tailBuf.getShort(eocdOffsetInTail + 8).toInt() and 0xFFFF
        val totalEntries = tailBuf.getShort(eocdOffsetInTail + 10).toInt() and 0xFFFF
        val cdSize = tailBuf.getInt(eocdOffsetInTail + 12).toLong() and 0xFFFFFFFFL
        val cdOffset = tailBuf.getInt(eocdOffsetInTail + 16).toLong() and 0xFFFFFFFFL

        // Reject multi-disk or Zip64 sentinel values -> seamless ZipFile fallback
        if (
          diskNumber != 0 ||
          cdDiskNumber != 0 ||
          entriesOnDisk == 0xFFFF ||
          totalEntries == 0xFFFF ||
          cdSize == 0xFFFFFFFFL ||
          cdOffset == 0xFFFFFFFFL ||
          cdSize > MAX_CD_SIZE ||
          cdOffset + cdSize > fileSize
        ) {
          raf.close()
          return null
        }

        val cdBytes = ByteArray(cdSize.toInt())
        readFullyAt(channel, cdOffset, cdBytes, 0, cdBytes.size)
        val cdBuf = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)

        val list = ArrayList<ZipConcurrentEntry>(totalEntries)
        val byName = HashMap<String, ZipConcurrentEntry>(maxOf(16, (totalEntries * 4) / 3 + 1))

        var cursor = 0
        while (cursor + CDFH_FIXED_SIZE <= cdBytes.size) {
          if (cdBuf.getInt(cursor) != CDFH_SIGNATURE) {
            raf.close()
            return null
          }
          val flags = cdBuf.getShort(cursor + 8).toInt() and 0xFFFF
          if ((flags and FLAG_ENCRYPTED) != 0) {
            raf.close()
            return null
          }
          val method = cdBuf.getShort(cursor + 10).toInt() and 0xFFFF
          val compressedSize = cdBuf.getInt(cursor + 20).toLong() and 0xFFFFFFFFL
          val uncompressedSize = cdBuf.getInt(cursor + 24).toLong() and 0xFFFFFFFFL
          val fileNameLen = cdBuf.getShort(cursor + 28).toInt() and 0xFFFF
          val extraFieldLen = cdBuf.getShort(cursor + 30).toInt() and 0xFFFF
          val fileCommentLen = cdBuf.getShort(cursor + 32).toInt() and 0xFFFF
          val localHeaderOffset = cdBuf.getInt(cursor + 42).toLong() and 0xFFFFFFFFL

          // Zip64 per-entry sentinel check -> fallback to ZipFile
          if (
            compressedSize == 0xFFFFFFFFL ||
            uncompressedSize == 0xFFFFFFFFL ||
            localHeaderOffset == 0xFFFFFFFFL
          ) {
            raf.close()
            return null
          }
          // Unsupported compression method -> fallback to ZipFile
          if (method != METHOD_STORED && method != METHOD_DEFLATED) {
            raf.close()
            return null
          }

          val nameStart = cursor + CDFH_FIXED_SIZE
          val nextCursor = nameStart + fileNameLen + extraFieldLen + fileCommentLen
          if (nextCursor > cdBytes.size) {
            raf.close()
            return null
          }

          val name = String(cdBytes, nameStart, fileNameLen, Charsets.UTF_8)
          val entry = ZipConcurrentEntry(
            name = name,
            localHeaderOffset = localHeaderOffset,
            compressedSize = compressedSize,
            uncompressedSize = uncompressedSize,
            method = method,
            isDirectory = name.endsWith("/"),
          )
          list.add(entry)
          byName[name] = entry
          cursor = nextCursor
        }

        if (list.size != totalEntries) {
          raf.close()
          return null
        }

        return ZipConcurrentReader(raf, channel, fileSize, list, byName)
      } catch (_: Exception) {
        try { raf?.close() } catch (_: Exception) {}
        return null
      }
    }

    @Throws(IOException::class)
    private fun readFullyAt(
      channel: FileChannel,
      startPos: Long,
      dst: ByteArray,
      offset: Int,
      length: Int,
    ) {
      var pos = startPos
      var written = 0
      while (written < length) {
        val chunk = minOf(length - written, IO_CHUNK_BYTES)
        val buf = ByteBuffer.wrap(dst, offset + written, chunk)
        val n = channel.read(buf, pos)
        if (n <= 0) {
          throw EOFException("Unexpected EOF reading ZIP at position $pos")
        }
        pos += n.toLong()
        written += n
      }
    }
  }
}
