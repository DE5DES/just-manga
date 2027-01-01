package com.de5des.justmanga.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Calendar
import java.util.TimeZone

/**
 * Zero-rate-limit GitHub Releases checker.
 * Primary probe resolves `releases/latest` HTTP redirect to extract tag without touching API quota;
 * secondary API lookup enriches release notes & exact APK asset URL when available.
 */
object GitHubUpdateChecker {
    private const val GITHUB_REPO = "DE5DES/just-manga"
    private const val RELEASES_LATEST_WEB = "https://github.com/$GITHUB_REPO/releases/latest"
    private const val RELEASES_LATEST_API = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
    private const val USER_AGENT = "DE5DES/just-manga (https://github.com/DE5DES/just-manga)"

    private val CALVER_REGEX = Regex("^(\\d{4})\\.(\\d{2})\\.(\\d{2})-(\\d{2})(\\d{2})Z$", RegexOption.IGNORE_CASE)
    private val SEMVER_REGEX = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)")
    private val TAG_PATH_REGEX = Regex("/releases/tag/([^/?#]+)", RegexOption.IGNORE_CASE)
    private val ARM64_APK_REGEX = Regex("arm64-v8a\\.apk$", RegexOption.IGNORE_CASE)
    private val ANY_APK_REGEX = Regex("\\.apk$", RegexOption.IGNORE_CASE)

    data class ReleaseDescriptor(
        val versionCode: Long,
        val versionName: String,
        val notes: String,
        val releaseUrl: String,
        val apkUrl: String,
    )

    internal fun parseVersionNumber(raw: String): Long {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val cal = CALVER_REGEX.matchEntire(cleaned)
        if (cal != null) {
            val calUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(
                    cal.groupValues[1].toInt(),
                    cal.groupValues[2].toInt() - 1,
                    cal.groupValues[3].toInt(),
                    cal.groupValues[4].toInt(),
                    cal.groupValues[5].toInt(),
                    0,
                )
            }
            return calUtc.timeInMillis / 60_000L
        }
        val sem = SEMVER_REGEX.find(cleaned)
        if (sem != null) {
            return sem.groupValues[1].toLong() * 10_000L +
                sem.groupValues[2].toLong() * 100L +
                sem.groupValues[3].toLong()
        }
        return 0L
    }

    internal fun buildReleaseFromTag(rawTag: String): ReleaseDescriptor? {
        val tag = rawTag.trim()
        val versionName = tag.removePrefix("v").removePrefix("V")
        val versionCode = parseVersionNumber(versionName)
        if (tag.isEmpty() || versionName.isEmpty() || versionCode <= 0L) return null
        return ReleaseDescriptor(
            versionCode = versionCode,
            versionName = versionName,
            notes = "",
            releaseUrl = "https://github.com/$GITHUB_REPO/releases/tag/$tag",
            apkUrl = "https://github.com/$GITHUB_REPO/releases/download/$tag/JustManga-$versionName-arm64-v8a.apk",
        )
    }

    fun checkLatest(currentVersionCode: Long): UpdateCheckResult {
        var tagFromWeb = ""
        var networkOk = false

        // 1. Zero-rate-limit web redirect probe
        try {
            val conn = (URL(RELEASES_LATEST_WEB).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                val code = conn.responseCode
                val location = conn.getHeaderField("Location").orEmpty()
                val targetUrl = location.ifBlank { conn.url.toString() }
                if (code in 200..399) {
                    networkOk = true
                    val match = TAG_PATH_REGEX.find(targetUrl)
                    if (match != null) {
                        tagFromWeb = URLDecoder.decode(match.groupValues[1], "UTF-8")
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            // Fall through to GitHub API
        }

        // 2. GitHub Releases API enrichment
        try {
            val conn = (URL(RELEASES_LATEST_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                if (conn.responseCode in 200..299) {
                    networkOk = true
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val data = JSONObject(raw)
                    val base = buildReleaseFromTag(data.optString("tag_name", "").ifBlank { tagFromWeb })
                    if (base != null) {
                        val assets = data.optJSONArray("assets") ?: JSONArray()
                        var apkUrl = ""
                        for (i in 0 until assets.length()) {
                            val a = assets.optJSONObject(i) ?: continue
                            val name = a.optString("name", "")
                            val dl = a.optString("browser_download_url", "")
                            if (ARM64_APK_REGEX.containsMatchIn(name) && dl.isNotEmpty()) {
                                apkUrl = dl
                                break
                            }
                        }
                        if (apkUrl.isEmpty()) {
                            for (i in 0 until assets.length()) {
                                val a = assets.optJSONObject(i) ?: continue
                                val name = a.optString("name", "")
                                val dl = a.optString("browser_download_url", "")
                                if (ANY_APK_REGEX.containsMatchIn(name) && dl.isNotEmpty()) {
                                    apkUrl = dl
                                    break
                                }
                            }
                        }
                        val releaseUrl = data.optString("html_url", "").ifBlank { base.releaseUrl }
                        val notes = data.optString("body", "").trim().take(420)
                        return UpdateCheckResult(
                            ok = true,
                            found = true,
                            hasUpdate = base.versionCode > currentVersionCode,
                            versionCode = base.versionCode,
                            versionName = base.versionName,
                            notes = notes,
                            releaseUrl = releaseUrl,
                            apkUrl = apkUrl.ifBlank { base.apkUrl },
                        )
                    }
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            // Fall back to web redirect probe result
        }

        if (tagFromWeb.isNotEmpty()) {
            val base = buildReleaseFromTag(tagFromWeb)
            if (base != null) {
                return UpdateCheckResult(
                    ok = true,
                    found = true,
                    hasUpdate = base.versionCode > currentVersionCode,
                    versionCode = base.versionCode,
                    versionName = base.versionName,
                    notes = base.notes,
                    releaseUrl = base.releaseUrl,
                    apkUrl = base.apkUrl,
                )
            }
        }

        return UpdateCheckResult(ok = networkOk, found = false, hasUpdate = false)
    }
}
