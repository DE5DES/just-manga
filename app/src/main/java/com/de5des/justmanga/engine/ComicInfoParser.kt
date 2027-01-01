package com.de5des.justmanga.engine

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

data class LocalComicMeta(
  val title: String = "",
  val author: String = "",
  val summary: String = "",
  val genres: String = "",
  val publisher: String = "",
  val isManga: Boolean = true,
)

object ComicInfoParser {
  fun parseFile(file: File): LocalComicMeta? {
    if (!file.exists() || !file.isFile) return null
    return try {
      file.inputStream().buffered().use { parseComicInfoStream(it) }
    } catch (_: Exception) {
      null
    }
  }

  fun parseFromZip(zipFile: File): LocalComicMeta? {
    return try {
      ZipFile(zipFile).use { zf ->
        val entries = zf.entries()
        while (entries.hasMoreElements()) {
          val e = entries.nextElement()
          if (!e.isDirectory && e.name.substringAfterLast('/').equals("ComicInfo.xml", ignoreCase = true)) {
            return zf.getInputStream(e).buffered().use { parseComicInfoStream(it) }
          }
        }
        null
      }
    } catch (_: Exception) {
      null
    }
  }

  fun parseFromEpub(epubFile: File): LocalComicMeta? {
    return try {
      ZipFile(epubFile).use { zf ->
        val opfPath = findEpubOpfPath(zf) ?: return null
        val entry = zf.getEntry(opfPath) ?: return null
        zf.getInputStream(entry).buffered().use { parseOpfStream(it) }
      }
    } catch (_: Exception) {
      null
    }
  }

  fun findEpubOpfPath(zf: ZipFile): String? {
    val container = zf.getEntry("META-INF/container.xml") ?: return null
    return try {
      zf.getInputStream(container).buffered().use { stream ->
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
          if (ev == XmlPullParser.START_TAG && parser.name.equals("rootfile", ignoreCase = true)) {
            val fullPath = parser.getAttributeValue(null, "full-path")
            if (!fullPath.isNullOrBlank()) return fullPath
          }
          ev = parser.next()
        }
        null
      }
    } catch (_: Exception) {
      null
    }
  }

  private fun parseComicInfoStream(stream: InputStream): LocalComicMeta {
    val parser = Xml.newPullParser()
    parser.setInput(stream, "UTF-8")
    var series = ""
    var title = ""
    var writer = ""
    var penciller = ""
    var summary = ""
    var genre = ""
    var publisher = ""
    var isManga = true

    var currentTag = ""
    var ev = parser.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
      when (ev) {
        XmlPullParser.START_TAG -> currentTag = parser.name.orEmpty()
        XmlPullParser.TEXT -> {
          val text = parser.text?.trim().orEmpty()
          if (text.isNotEmpty()) {
            when (currentTag.lowercase()) {
              "series" -> if (series.isEmpty()) series = text
              "title" -> if (title.isEmpty()) title = text
              "writer" -> if (writer.isEmpty()) writer = text
              "penciller" -> if (penciller.isEmpty()) penciller = text
              "summary" -> if (summary.isEmpty()) summary = text
              "genre" -> if (genre.isEmpty()) genre = text
              "publisher" -> if (publisher.isEmpty()) publisher = text
              "manga" -> isManga = !text.equals("no", ignoreCase = true)
            }
          }
        }
        XmlPullParser.END_TAG -> currentTag = ""
      }
      ev = parser.next()
    }
    return LocalComicMeta(
      title = series.ifEmpty { title },
      author = writer.ifEmpty { penciller },
      summary = summary,
      genres = genre,
      publisher = publisher,
      isManga = isManga,
    )
  }

  private fun parseOpfStream(stream: InputStream): LocalComicMeta {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(stream, "UTF-8")
    var title = ""
    var author = ""
    var summary = ""
    var publisher = ""
    val subjects = ArrayList<String>()
    var currentTag = ""
    var ev = parser.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
      when (ev) {
        XmlPullParser.START_TAG -> currentTag = parser.name.orEmpty().lowercase()
        XmlPullParser.TEXT -> {
          val text = parser.text?.trim().orEmpty()
          if (text.isNotEmpty()) {
            when (currentTag) {
              "title" -> if (title.isEmpty()) title = text
              "creator" -> if (author.isEmpty()) author = text
              "description" -> if (summary.isEmpty()) summary = text
              "publisher" -> if (publisher.isEmpty()) publisher = text
              "subject" -> subjects.add(text)
            }
          }
        }
        XmlPullParser.END_TAG -> currentTag = ""
      }
      ev = parser.next()
    }
    return LocalComicMeta(
      title = title,
      author = author,
      summary = summary,
      genres = subjects.joinToString(", "),
      publisher = publisher,
      isManga = true,
    )
  }
}
