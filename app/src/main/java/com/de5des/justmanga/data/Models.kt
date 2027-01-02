package com.de5des.justmanga.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

enum class ReadMode(
    val wireName: String,
    val engineCode: String,
    val displayName: String,
) {
    Webtoon("Webtoon", "webtoon", "条漫"),
    Rtl("Rtl", "rtl", "日漫"),
    Ltr("Ltr", "ltr", "翻页");

    fun indexFloat(): Float = when (this) {
        Webtoon -> 0f
        Rtl -> 1f
        Ltr -> 2f
    }

    companion object {
        fun fromWire(raw: String?): ReadMode = when (raw?.trim()?.lowercase()) {
            "webtoon" -> Webtoon
            "ltr" -> Ltr
            else -> Rtl
        }
    }
}

enum class Screen {
    Library,
    Detail,
    Reader,
    Settings,
}

enum class LibraryFilter(val label: String) {
    All("全部"),
    Reading("在读"),
    Finished("已读"),
}

enum class LibraryViewMode {
    Grid,
    List,
}

@Immutable
data class ChapterItem(
    val id: String = "",
    val title: String = "",
    val path: String = "",
    val format: String = "",
    val sizeMb: Double = 0.0,
)

@Immutable
data class SeriesItem(
    val id: String = "",
    val title: String = "",
    val path: String = "",
    val coverUri: String = "",
    val author: String = "",
    val summary: String = "",
    val genres: String = "",
    val isManga: Boolean = true,
    val chapterCount: Int = 0,
    val chapters: List<ChapterItem> = emptyList(),
)

@Immutable
data class ScrapedMeta(
    val seriesId: String = "",
    val bangumiId: Long = 0L,
    val title: String = "",
    val author: String = "",
    val summary: String = "",
    val genres: String = "",
    val coverUri: String = "",
    val attempted: Boolean = true,
)

@Immutable
data class ProgressEntry(
    val seriesId: String = "",
    val seriesTitle: String = "",
    val chapterId: String = "",
    val chapterTitle: String = "",
    val chapterIndex: Int = 0,
    val page: Int = 0,
    val total: Int = 0,
    val updatedAt: Long = 0L,
)

@Immutable
data class PersistedData(
    val libraryDir: String = "",
    val defaultMode: ReadMode = ReadMode.Rtl,
    val volumeKeys: Boolean = true,
    val progress: List<ProgressEntry> = emptyList(),
    val readChapters: List<String> = emptyList(),
    val scraped: List<ScrapedMeta> = emptyList(),
    val lastUpdateCheckAt: Long = 0L,
    val latestVersionCode: Long = 0L,
    val latestVersionName: String = "",
    val latestNotes: String = "",
    val latestReleaseUrl: String = "",
    val latestApkUrl: String = "",
)

data class StorageStatus(
    val hasAllFilesAccess: Boolean,
    val defaultLibraryDir: String,
)

data class ScanResult(
    val changed: Boolean,
    val rootPath: String,
    val exists: Boolean,
    val scanMs: Long,
    val fromCache: Boolean,
    val series: List<SeriesItem>,
)

data class BootstrapPayload(
    val status: StorageStatus,
    val stateRaw: String,
    val cachedLibrary: ScanResult?,
)

data class ScrapeResult(
    val ok: Boolean,
    val seriesId: String,
    val bangumiId: Long = 0L,
    val title: String = "",
    val author: String = "",
    val summary: String = "",
    val genres: String = "",
    val coverUri: String = "",
)

data class UpdateCheckResult(
    val ok: Boolean,
    val found: Boolean = false,
    val hasUpdate: Boolean = false,
    val versionCode: Long = 0L,
    val versionName: String = "",
    val notes: String = "",
    val releaseUrl: String = "",
    val apkUrl: String = "",
)

object MangaModelHelpers {
    fun pad2(n: Int): String = if (n < 10) "0$n" else n.toString()

    fun formatGenresEditorial(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed
            .replace(", ", " · ")
            .replace(",", " · ")
    }

    fun shortenDirLabel(path: String): String {
        val prefix = "/storage/emulated/0/"
        return if (path.startsWith(prefix) && path.length > prefix.length) {
            path.substring(prefix.length)
        } else {
            path
        }
    }

    fun clampScrubPage(
        startPage: Int,
        deltaX: Float,
        trackWidth: Float,
        total: Int,
        rtl: Boolean,
    ): Int {
        if (total <= 1 || trackWidth <= 1f) return 0
        val maxIdx = (total - 1).toFloat()
        val signedDx = if (rtl) -deltaX else deltaX
        val deltaPages = (signedDx / trackWidth) * maxIdx
        val raw = startPage.toFloat() + deltaPages + 0.5f
        return when {
            raw <= 0f -> 0
            raw >= maxIdx -> total - 1
            else -> raw.toInt()
        }
    }

    fun fractionToPage(fraction: Float, total: Int, rtl: Boolean): Int {
        if (total <= 1) return 0
        val clamped = fraction.coerceIn(0f, 1f)
        val effective = if (rtl) 1f - clamped else clamped
        return (effective * (total - 1) + 0.5f).toInt().coerceIn(0, total - 1)
    }

    fun findScraped(scraped: Map<String, ScrapedMeta>, seriesId: String): ScrapedMeta? = scraped[seriesId]

    fun effectiveTitle(ser: SeriesItem, scraped: Map<String, ScrapedMeta>): String {
        val m = scraped[ser.id]
        if (m != null && m.bangumiId > 0L && m.title.isNotEmpty()) return m.title
        return ser.title
    }

    fun effectiveAuthor(ser: SeriesItem, scraped: Map<String, ScrapedMeta>): String {
        val m = scraped[ser.id]
        if (m != null && m.bangumiId > 0L && m.author.isNotEmpty()) return m.author
        return ser.author
    }

    fun effectiveSummary(ser: SeriesItem, scraped: Map<String, ScrapedMeta>): String {
        val m = scraped[ser.id]
        if (m != null && m.bangumiId > 0L && m.summary.isNotEmpty()) return m.summary
        return ser.summary
    }

    fun effectiveGenres(ser: SeriesItem, scraped: Map<String, ScrapedMeta>): String {
        val m = scraped[ser.id]
        if (m != null && m.bangumiId > 0L && m.genres.isNotEmpty()) return m.genres
        return ser.genres
    }

    fun effectiveCover(ser: SeriesItem, scraped: Map<String, ScrapedMeta>): String {
        val m = scraped[ser.id]
        if (m != null && m.bangumiId > 0L && m.coverUri.isNotEmpty()) return m.coverUri
        return ser.coverUri
    }

    fun needsAutoScrape(ser: SeriesItem, scraped: Map<String, ScrapedMeta>): Boolean {
        if (scraped.containsKey(ser.id)) return false
        return ser.author.isEmpty() || ser.summary.isEmpty() || ser.coverUri.isEmpty()
    }

    fun matchesQuery(ser: SeriesItem, scraped: Map<String, ScrapedMeta>, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        if (ser.title.lowercase().contains(q)) return true
        if (effectiveTitle(ser, scraped).lowercase().contains(q)) return true
        if (effectiveAuthor(ser, scraped).lowercase().contains(q)) return true
        if (effectiveGenres(ser, scraped).lowercase().contains(q)) return true
        return false
    }

    fun upsertProgress(list: List<ProgressEntry>, entry: ProgressEntry): List<ProgressEntry> {
        val out = ArrayList<ProgressEntry>(list.size + 1)
        out.add(entry)
        for (item in list) {
            if (item.seriesId != entry.seriesId) {
                out.add(item)
            }
        }
        return out
    }

    fun upsertScraped(list: List<ScrapedMeta>, entry: ScrapedMeta): List<ScrapedMeta> {
        val out = ArrayList<ScrapedMeta>(list.size + 1)
        for (item in list) {
            if (item.seriesId != entry.seriesId) {
                out.add(item)
            }
        }
        out.add(entry)
        return out
    }

    fun countReadInSeries(ser: SeriesItem, readSet: Set<String>): Int {
        var cnt = 0
        for (ch in ser.chapters) {
            if (ch.id in readSet) cnt++
        }
        return cnt
    }

    fun isSeriesFinished(ser: SeriesItem, readSet: Set<String>): Boolean {
        return ser.chapterCount > 0 && countReadInSeries(ser, readSet) >= ser.chapterCount
    }

    fun isSeriesReading(ser: SeriesItem, progress: List<ProgressEntry>, readSet: Set<String>): Boolean {
        if (isSeriesFinished(ser, readSet)) return false
        return progress.any { it.seriesId == ser.id } || countReadInSeries(ser, readSet) > 0
    }

    fun extractGenresList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",", "、", "·", "/")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun collectAllGenres(
        series: List<SeriesItem>,
        scraped: Map<String, ScrapedMeta>,
        limit: Int = 20,
    ): List<String> {
        val counts = LinkedHashMap<String, Int>()
        for (ser in series) {
            for (tag in extractGenresList(effectiveGenres(ser, scraped))) {
                counts[tag] = (counts[tag] ?: 0) + 1
            }
        }
        return counts.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    fun matchesGenre(ser: SeriesItem, scraped: Map<String, ScrapedMeta>, genre: String): Boolean {
        val target = genre.trim()
        if (target.isEmpty()) return true
        return extractGenresList(effectiveGenres(ser, scraped)).any { it.equals(target, ignoreCase = true) }
    }

    fun visibleSeries(
        series: List<SeriesItem>,
        scraped: Map<String, ScrapedMeta>,
        progress: List<ProgressEntry>,
        readSet: Set<String>,
        filter: LibraryFilter,
        genre: String,
        query: String,
    ): List<SeriesItem> {
        return series.filter { ser ->
            val statusOk = when (filter) {
                LibraryFilter.All -> true
                LibraryFilter.Reading -> isSeriesReading(ser, progress, readSet)
                LibraryFilter.Finished -> isSeriesFinished(ser, readSet)
            }
            statusOk &&
                matchesGenre(ser, scraped, genre) &&
                matchesQuery(ser, scraped, query)
        }
    }

    fun parseSeriesArray(arr: JSONArray?): List<SeriesItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<SeriesItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val chArr = obj.optJSONArray("chapters")
            val chapters = ArrayList<ChapterItem>(chArr?.length() ?: 0)
            if (chArr != null) {
                for (k in 0 until chArr.length()) {
                    val c = chArr.optJSONObject(k) ?: continue
                    chapters.add(
                        ChapterItem(
                            id = c.optString("id", ""),
                            title = c.optString("title", ""),
                            path = c.optString("path", ""),
                            format = c.optString("format", ""),
                            sizeMb = c.optDouble("sizeMb", 0.0),
                        )
                    )
                }
            }
            out.add(
                SeriesItem(
                    id = obj.optString("id", ""),
                    title = obj.optString("title", ""),
                    path = obj.optString("path", ""),
                    coverUri = obj.optString("coverUri", ""),
                    author = obj.optString("author", ""),
                    summary = obj.optString("summary", ""),
                    genres = obj.optString("genres", ""),
                    isManga = obj.optBoolean("isManga", true),
                    chapterCount = obj.optInt("chapterCount", chapters.size),
                    chapters = chapters,
                )
            )
        }
        return out
    }

    fun parseScanResult(obj: JSONObject, defaultChanged: Boolean = true): ScanResult {
        return ScanResult(
            changed = obj.optBoolean("changed", defaultChanged),
            rootPath = obj.optString("rootPath", ""),
            exists = obj.optBoolean("exists", false),
            scanMs = obj.optLong("scanMs", 0L),
            fromCache = obj.optBoolean("fromCache", false),
            series = parseSeriesArray(obj.optJSONArray("series")),
        )
    }

    /**
     * Parses PersistedData from NativeStateStore JSON.
     * Returns null on malformed JSON so callers refuse to overwrite valid disk data.
     */
    fun parsePersistedData(raw: String): PersistedData? {
        if (raw.isBlank()) return PersistedData()
        return try {
            val obj = JSONObject(raw)
            val progressArr = obj.optJSONArray("progress")
            val progress = ArrayList<ProgressEntry>(progressArr?.length() ?: 0)
            if (progressArr != null) {
                for (i in 0 until progressArr.length()) {
                    val p = progressArr.optJSONObject(i) ?: continue
                    val sid = p.optString("seriesId", "")
                    if (sid.isEmpty()) continue
                    progress.add(
                        ProgressEntry(
                            seriesId = sid,
                            seriesTitle = p.optString("seriesTitle", ""),
                            chapterId = p.optString("chapterId", ""),
                            chapterTitle = p.optString("chapterTitle", ""),
                            chapterIndex = p.optInt("chapterIndex", 0).coerceAtLeast(0),
                            page = p.optInt("page", 0).coerceAtLeast(0),
                            total = p.optInt("total", 0).coerceAtLeast(0),
                            updatedAt = p.optLong("updatedAt", 0L),
                        )
                    )
                }
            }

            val readArr = obj.optJSONArray("readChapters")
            val readChapters = ArrayList<String>(readArr?.length() ?: 0)
            if (readArr != null) {
                val seen = LinkedHashSet<String>()
                for (i in 0 until readArr.length()) {
                    val cid = readArr.optString(i, "")
                    if (cid.isNotEmpty() && seen.add(cid)) {
                        readChapters.add(cid)
                    }
                }
            }

            val scrapedArr = obj.optJSONArray("scraped")
            val scraped = ArrayList<ScrapedMeta>(scrapedArr?.length() ?: 0)
            if (scrapedArr != null) {
                for (i in 0 until scrapedArr.length()) {
                    val m = scrapedArr.optJSONObject(i) ?: continue
                    val sid = m.optString("seriesId", "")
                    if (sid.isEmpty()) continue
                    scraped.add(
                        ScrapedMeta(
                            seriesId = sid,
                            bangumiId = m.optLong("bangumiId", 0L),
                            title = m.optString("title", ""),
                            author = m.optString("author", ""),
                            summary = m.optString("summary", ""),
                            genres = m.optString("genres", ""),
                            coverUri = m.optString("coverUri", ""),
                            attempted = m.optBoolean("attempted", true),
                        )
                    )
                }
            }

            PersistedData(
                libraryDir = obj.optString("libraryDir", ""),
                defaultMode = ReadMode.fromWire(obj.optString("defaultMode", "Rtl")),
                volumeKeys = obj.optBoolean("volumeKeys", true),
                progress = progress,
                readChapters = readChapters,
                scraped = scraped,
                lastUpdateCheckAt = obj.optLong("lastUpdateCheckAt", 0L),
                latestVersionCode = obj.optLong("latestVersionCode", 0L),
                latestVersionName = obj.optString("latestVersionName", ""),
                latestNotes = obj.optString("latestNotes", ""),
                latestReleaseUrl = obj.optString("latestReleaseUrl", ""),
                latestApkUrl = obj.optString("latestApkUrl", ""),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encodePersistedData(data: PersistedData): String {
        val progressArr = JSONArray()
        for (p in data.progress) {
            progressArr.put(
                JSONObject().apply {
                    put("seriesId", p.seriesId)
                    put("seriesTitle", p.seriesTitle)
                    put("chapterId", p.chapterId)
                    put("chapterTitle", p.chapterTitle)
                    put("chapterIndex", p.chapterIndex)
                    put("page", p.page)
                    put("total", p.total)
                    put("updatedAt", p.updatedAt)
                }
            )
        }
        val readArr = JSONArray()
        for (cid in data.readChapters) {
            readArr.put(cid)
        }
        val scrapedArr = JSONArray()
        for (m in data.scraped) {
            scrapedArr.put(
                JSONObject().apply {
                    put("seriesId", m.seriesId)
                    put("bangumiId", m.bangumiId)
                    put("title", m.title)
                    put("author", m.author)
                    put("summary", m.summary)
                    put("genres", m.genres)
                    put("coverUri", m.coverUri)
                    put("attempted", m.attempted)
                }
            )
        }
        return JSONObject().apply {
            put("libraryDir", data.libraryDir)
            put("defaultMode", data.defaultMode.wireName)
            put("volumeKeys", data.volumeKeys)
            put("progress", progressArr)
            put("readChapters", readArr)
            put("scraped", scrapedArr)
            put("lastUpdateCheckAt", data.lastUpdateCheckAt)
            put("latestVersionCode", data.latestVersionCode)
            put("latestVersionName", data.latestVersionName)
            put("latestNotes", data.latestNotes)
            put("latestReleaseUrl", data.latestReleaseUrl)
            put("latestApkUrl", data.latestApkUrl)
        }.toString()
    }
}
