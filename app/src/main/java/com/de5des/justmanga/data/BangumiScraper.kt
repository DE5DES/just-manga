package com.de5des.justmanga.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Pure Kotlin two-stage Bangumi v0 metadata & cover scraper with zero third-party HTTP dependencies.
 * Preserves the exact `filesDir/bgm_covers/bgm_<id>.jpg` cache layout for 100% upgrade compatibility.
 */
object BangumiScraper {
    private const val BGM_SEARCH_API = "https://api.bgm.tv/v0/search/subjects?limit=8"
    private const val BGM_SUBJECT_API = "https://api.bgm.tv/v0/subjects"
    private const val BGM_USER_AGENT = "DE5DES/just-manga (https://github.com/DE5DES/just-manga)"

    private val NORMALIZE_REGEX = Regex("[\\s!！?？:：·\\-—_()（）\\[\\]【】《》「」『』.,。，、~～]")
    private val BRACKET_SQ = Regex("\\[[^\\]]*]")
    private val BRACKET_CN = Regex("【[^】]*】")
    private val PAREN_EN = Regex("\\([^)]*\\)")
    private val PAREN_CN = Regex("（[^）]*）")
    private val MULTI_SPACE = Regex("\\s+")
    private val AUTHOR_NOISE = Regex("[\\u20DD\\u20DE\\uFE0F]")
    private val LINE_LEAD_SPACE = Regex("(?m)^[ \\t\\u3000]+")
    private val MULTI_NEWLINE = Regex("\\n{3,}")
    private val FOUR_DIGITS = Regex("^\\d{4}$")
    private val VOLUME_SUFFIX_CN = Regex("\\(\\d+\\)|（\\d+）|第\\d+卷")
    private val VOLUME_SUFFIX_JP = Regex("\\(\\d+\\)")

    private val SKIP_TAGS = setOf(
        "漫画", "漫畫", "日本漫画", "日本漫畫", "漫画系列", "漫畫系列",
        "单行本", "單行本", "全一卷", "已完结", "连载中", "日本", "原创", "原創",
        "讲谈社", "講談社", "集英社", "小学馆", "小學館", "角川", "白泉社", "秋田书店",
        "一迅社", "双叶社", "芳文社", "竹书房", "月刊comic",
    )

    internal fun normalizeTitleKey(raw: String): String {
        return raw.lowercase().replace(NORMALIZE_REGEX, "")
    }

    internal fun cleanKeyword(raw: String): String {
        return raw
            .replace(BRACKET_SQ, " ")
            .replace(BRACKET_CN, " ")
            .replace(PAREN_EN, " ")
            .replace(PAREN_CN, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
    }

    internal fun cleanAuthorText(raw: String): String {
        return raw.replace(AUTHOR_NOISE, "").replace(MULTI_SPACE, " ").trim()
    }

    internal fun cleanSummaryText(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace(LINE_LEAD_SPACE, "")
            .replace(MULTI_NEWLINE, "\n\n")
            .trim()
    }

    internal fun extractAuthorFromInfobox(infobox: JSONArray?): String {
        if (infobox == null) return ""
        val preferred = listOf("作者", "作画", "原作")
        for (key in preferred) {
            for (i in 0 until infobox.length()) {
                val row = infobox.optJSONObject(i) ?: continue
                if (row.optString("key") != key) continue
                val value = row.opt("value")
                if (value is String && value.isNotBlank()) {
                    return cleanAuthorText(value)
                }
                if (value is JSONArray) {
                    val names = ArrayList<String>()
                    for (k in 0 until value.length()) {
                        val entry = value.opt(k)
                        val text = when (entry) {
                            is String -> cleanAuthorText(entry)
                            is JSONObject -> cleanAuthorText(entry.optString("v", ""))
                            else -> ""
                        }
                        if (text.isNotEmpty()) names.add(text)
                    }
                    if (names.isNotEmpty()) return names.joinToString(" / ")
                }
            }
        }
        return ""
    }

    internal fun extractGenresFromTags(
        tags: JSONArray?,
        metaTags: JSONArray?,
        author: String,
        title: String,
        rawTitle: String,
    ): String {
        val authorLower = author.lowercase()
        val titleNorm = normalizeTitleKey(title)
        val rawNorm = normalizeTitleKey(rawTitle)
        val picked = ArrayList<String>(4)

        fun tryAdd(nameRaw: String) {
            val name = nameRaw.trim()
            if (name.isEmpty() || name.length > 10) return
            if (FOUR_DIGITS.matches(name)) return
            val nl = name.lowercase()
            if (name in SKIP_TAGS || nl in SKIP_TAGS) return
            if ("月刊" in nl || "周刊" in nl || "週刊" in nl || "comic" in nl) return
            if (authorLower.isNotEmpty() && (authorLower.contains(nl) || nl.contains(authorLower))) return
            val nn = normalizeTitleKey(name)
            if (nn.isNotEmpty() && (nn == titleNorm || nn == rawNorm)) return
            if (name !in picked) picked.add(name)
        }

        if (tags != null) {
            for (i in 0 until tags.length()) {
                val t = tags.optJSONObject(i) ?: continue
                tryAdd(t.optString("name", ""))
                if (picked.size >= 4) break
            }
        }
        if (picked.size < 3 && metaTags != null) {
            for (i in 0 until metaTags.length()) {
                tryAdd(metaTags.optString(i, ""))
                if (picked.size >= 4) break
            }
        }
        return picked.joinToString(", ")
    }

    internal fun scoreCandidate(item: JSONObject, rawQuery: String, cleanQuery: String): Int {
        var score = 0
        if (item.optBoolean("series", false)) score += 120
        val cn = item.optString("name_cn", "").trim()
        val jp = item.optString("name", "").trim()
        val qNorm = normalizeTitleKey(cleanQuery.ifBlank { rawQuery })
        val cnNorm = normalizeTitleKey(cn)
        val jpNorm = normalizeTitleKey(jp)
        if (qNorm.isNotEmpty() && (cnNorm == qNorm || jpNorm == qNorm)) {
            score += 100
        } else if (qNorm.isNotEmpty() && (cnNorm.contains(qNorm) || jpNorm.contains(qNorm))) {
            score += 40
        }
        if (VOLUME_SUFFIX_CN.containsMatchIn(cn) || VOLUME_SUFFIX_JP.containsMatchIn(jp)) {
            score -= 60
        }
        if (item.optString("summary", "").trim().length > 20) score += 15
        val images = item.optJSONObject("images")
        if (images != null && (images.optString("large").isNotEmpty() || images.optString("medium").isNotEmpty())) {
            score += 10
        }
        return score
    }

    fun scrape(seriesId: String, rawTitle: String, filesDir: File): ScrapeResult {
        val cleaned = cleanKeyword(rawTitle).ifBlank { rawTitle.trim() }
        if (cleaned.isEmpty()) {
            return ScrapeResult(ok = false, seriesId = seriesId)
        }
        return try {
            val reqBody = JSONObject().apply {
                put("keyword", cleaned)
                put("filter", JSONObject().put("type", JSONArray().put(1)))
            }.toString()

            val searchBody = httpPostJson(BGM_SEARCH_API, reqBody, timeoutMs = 9000)
                ?: return ScrapeResult(ok = false, seriesId = seriesId)
            val searchJson = JSONObject(searchBody)
            val list = searchJson.optJSONArray("data")
            if (list == null || list.length() == 0) {
                return ScrapeResult(ok = false, seriesId = seriesId)
            }

            var best = list.optJSONObject(0) ?: return ScrapeResult(ok = false, seriesId = seriesId)
            var bestScore = scoreCandidate(best, rawTitle, cleaned)
            for (i in 1 until list.length()) {
                val cand = list.optJSONObject(i) ?: continue
                val sc = scoreCandidate(cand, rawTitle, cleaned)
                if (sc > bestScore) {
                    best = cand
                    bestScore = sc
                }
            }

            val bgmId = best.optLong("id", 0L)
            var detail = best
            if (bgmId > 0L) {
                val detailBody = httpGetText("$BGM_SUBJECT_API/$bgmId", timeoutMs = 9000)
                if (!detailBody.isNullOrBlank()) {
                    try {
                        val parsed = JSONObject(detailBody)
                        if (parsed.optLong("id", 0L) > 0L) {
                            detail = parsed
                        }
                    } catch (_: Exception) {
                        // Fall back to search result
                    }
                }
            }

            val title = detail.optString("name_cn", "").trim()
                .ifEmpty { detail.optString("name", "").trim() }
                .ifEmpty { rawTitle.trim() }
            val author = extractAuthorFromInfobox(detail.optJSONArray("infobox"))
            val summary = cleanSummaryText(detail.optString("summary", ""))
            val genres = extractGenresFromTags(
                tags = detail.optJSONArray("tags"),
                metaTags = detail.optJSONArray("meta_tags"),
                author = author,
                title = title,
                rawTitle = rawTitle,
            )
            val images = detail.optJSONObject("images")
            val remoteCover = images?.optString("large", "")?.ifBlank { null }
                ?: images?.optString("medium", "")?.ifBlank { null }
                ?: images?.optString("common", "")?.ifBlank { null }
                ?: ""
            val coverUri = if (remoteCover.isNotEmpty()) {
                cacheBangumiCover(filesDir, if (bgmId > 0L) bgmId else System.currentTimeMillis(), remoteCover)
            } else {
                ""
            }

            ScrapeResult(
                ok = true,
                seriesId = seriesId,
                bangumiId = bgmId,
                title = title,
                author = author,
                summary = summary,
                genres = genres,
                coverUri = coverUri,
            )
        } catch (_: Exception) {
            ScrapeResult(ok = false, seriesId = seriesId)
        }
    }

    private fun cacheBangumiCover(filesDir: File, bangumiId: Long, coverUrl: String): String {
        return try {
            val dir = File(filesDir, "bgm_covers").apply { mkdirs() }
            val target = File(dir, "bgm_$bangumiId.jpg")
            if (target.exists() && target.length() > 0L) {
                return "file://${target.absolutePath}"
            }
            val bytes = httpGetBytes(coverUrl, timeoutMs = 10_000) ?: return coverUrl
            if (bytes.isEmpty()) return coverUrl
            val tmp = File(dir, "bgm_$bangumiId.${System.nanoTime()}.tmp")
            FileOutputStream(tmp).use { it.write(bytes) }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            "file://${target.absolutePath}"
        } catch (_: Exception) {
            coverUrl
        }
    }

    private fun httpPostJson(urlStr: String, body: String, timeoutMs: Int): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("User-Agent", BGM_USER_AGENT)
        }
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetText(urlStr: String, timeoutMs: Int): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", BGM_USER_AGENT)
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetBytes(urlStr: String, timeoutMs: Int): ByteArray? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", BGM_USER_AGENT)
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }
}
