package com.de5des.justmanga.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BangumiAndUpdateTest {

    @Test
    fun bangumiKeywordCleaningAndTitleNormalization() {
        assertEquals("亲吻姐姐", BangumiScraper.cleanKeyword("[汉化组] 亲吻姐姐 (全18卷) 【完结】"))
        assertEquals("生而為狗 我很幸福", BangumiScraper.cleanKeyword("生而為狗 我很幸福（精校）"))
        assertEquals("wagabond12vol", BangumiScraper.normalizeTitleKey("Wagabond!! · 12 (Vol.)"))
        assertEquals("古川五势", BangumiScraper.cleanAuthorText("  古川五势\uFE0F  "))
        assertEquals("第一段\n\n第二段", BangumiScraper.cleanSummaryText("　　第一段\r\n\r\n\r\n  第二段  "))
    }

    @Test
    fun bangumiCandidateScoringPrefersSeriesOverSingleVolumes() {
        val singleVol = JSONObject().apply {
            put("series", false)
            put("name_cn", "浪客行 (1)")
            put("name", "バガボンド (1)")
            put("summary", "单卷简介很长很长很长很长很长很长很长")
            put("images", JSONObject().put("large", "https://example.com/1.jpg"))
        }
        val mainSeries = JSONObject().apply {
            put("series", true)
            put("name_cn", "浪客行")
            put("name", "バガボンド")
            put("summary", "井上雄彦代表作，改编自吉川英治小说宫本武藏。")
            put("images", JSONObject().put("large", "https://example.com/series.jpg"))
        }
        val scoreVol = BangumiScraper.scoreCandidate(singleVol, "浪客行", "浪客行")
        val scoreSeries = BangumiScraper.scoreCandidate(mainSeries, "浪客行", "浪客行")
        assertTrue("Main series ($scoreSeries) must outscore single volume ($scoreVol)", scoreSeries > scoreVol + 150)
    }

    @Test
    fun bangumiInfoboxAuthorAndEditorialTagFiltering() {
        val infobox = JSONArray().apply {
            put(JSONObject().put("key", "出版社").put("value", "讲谈社"))
            put(
                JSONObject().put("key", "作者").put(
                    "value",
                    JSONArray()
                        .put(JSONObject().put("v", "井上雄彦"))
                        .put(JSONObject().put("v", "吉川英治")),
                )
            )
        }
        assertEquals("井上雄彦 / 吉川英治", BangumiScraper.extractAuthorFromInfobox(infobox))

        val tags = JSONArray().apply {
            put(JSONObject().put("name", "漫画"))
            put(JSONObject().put("name", "讲谈社"))
            put(JSONObject().put("name", "1998"))
            put(JSONObject().put("name", "井上雄彦"))
            put(JSONObject().put("name", "浪客行"))
            put(JSONObject().put("name", "历史"))
            put(JSONObject().put("name", "剑戟"))
            put(JSONObject().put("name", "青年漫画"))
            put(JSONObject().put("name", "成长"))
            put(JSONObject().put("name", "多余第五个"))
        }
        val genres = BangumiScraper.extractGenresFromTags(
            tags = tags,
            metaTags = null,
            author = "井上雄彦",
            title = "浪客行",
            rawTitle = "浪客行",
        )
        assertEquals("历史, 剑戟, 青年漫画, 成长", genres)
        assertEquals("历史 · 剑戟 · 青年漫画 · 成长", MangaModelHelpers.formatGenresEditorial(genres))
    }

    @Test
    fun githubCalVerAndSemVerVersionParsingAndReleaseUrls() {
        // UTC CalVer: 2027.01.01-1153Z -> exact epoch minutes 29980073
        assertEquals(29980073L, GitHubUpdateChecker.parseVersionNumber("2027.01.01-1153Z"))
        assertEquals(29980073L, GitHubUpdateChecker.parseVersionNumber("v2027.01.01-1153Z"))
        assertEquals(29980454L, GitHubUpdateChecker.parseVersionNumber("v2027.01.01-1814Z"))
        assertTrue(GitHubUpdateChecker.parseVersionNumber("2027.01.01-1814Z") > 29980073L)

        // SemVer fallback
        assertEquals(10203L, GitHubUpdateChecker.parseVersionNumber("v1.2.3"))
        assertEquals(0L, GitHubUpdateChecker.parseVersionNumber("invalid-tag"))

        val rel = GitHubUpdateChecker.buildReleaseFromTag("v2027.01.02-0000Z")
        assertNotNull(rel)
        assertEquals("2027.01.02-0000Z", rel!!.versionName)
        assertEquals(
            "https://github.com/DE5DES/just-manga/releases/download/v2027.01.02-0000Z/JustManga-2027.01.02-0000Z-arm64-v8a.apk",
            rel.apkUrl,
        )
        assertNull(GitHubUpdateChecker.buildReleaseFromTag(""))
    }

    @Test
    fun scrubberAndHelpersBoundaryMath() {
        // RTL mirrors direction: dragging left (negative dx) advances page
        assertEquals(111, MangaModelHelpers.clampScrubPage(24, -100f, 200f, 175, rtl = true))
        assertTrue(MangaModelHelpers.clampScrubPage(24, 20f, 200f, 175, rtl = true) < 24)
        assertEquals(111, MangaModelHelpers.clampScrubPage(24, 100f, 200f, 175, rtl = false))

        // Edge clamps
        assertEquals(0, MangaModelHelpers.clampScrubPage(0, 0f, 200f, 0, rtl = false))
        assertEquals(0, MangaModelHelpers.clampScrubPage(0, 50f, 200f, 1, rtl = false))
        assertEquals(0, MangaModelHelpers.clampScrubPage(5, 50f, 0f, 100, rtl = false))
        assertEquals(0, MangaModelHelpers.clampScrubPage(5, -999f, 200f, 100, rtl = false))
        assertEquals(99, MangaModelHelpers.clampScrubPage(5, 999f, 200f, 100, rtl = false))
        assertEquals(99, MangaModelHelpers.clampScrubPage(5, -999f, 200f, 100, rtl = true))
        assertEquals(0, MangaModelHelpers.clampScrubPage(5, 999f, 200f, 100, rtl = true))

        // Direct tap/drag fraction conversion (LTR vs RTL)
        assertEquals(0, MangaModelHelpers.fractionToPage(0f, 100, rtl = false))
        assertEquals(99, MangaModelHelpers.fractionToPage(1f, 100, rtl = false))
        assertEquals(99, MangaModelHelpers.fractionToPage(0f, 100, rtl = true))
        assertEquals(0, MangaModelHelpers.fractionToPage(1f, 100, rtl = true))

        assertEquals("Just Manga", MangaModelHelpers.shortenDirLabel("/storage/emulated/0/Just Manga"))
        assertEquals("/custom/path", MangaModelHelpers.shortenDirLabel("/custom/path"))
    }
}
