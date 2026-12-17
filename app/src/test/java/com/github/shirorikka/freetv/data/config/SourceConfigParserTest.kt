package com.github.shirorikka.freetv.data.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavior tests for [SourceConfigParser]: given raw config JSON text, the parser
 * must produce a lenient [SourceConfig] — missing fields never crash, entries
 * without a usable `api` are dropped.
 */
class SourceConfigParserTest {

    private val parser = SourceConfigParser()

    @Test
    fun parsesWellFormedConfigWithCacheTimeAndSources() {
        val raw = """
            {
              "cache_time": 7200,
              "api_site": {
                "iqiyizyapi.com": {
                  "name": "爱奇艺",
                  "api": "https://iqiyizyapi.com/api.php/provide/vod",
                  "detail": "https://iqiyizyapi.com"
                },
                "dbzy.tv": {
                  "name": "豆瓣资源",
                  "api": "https://caiji.dbzy5.com/api.php/provide/vod",
                  "detail": "https://dbzy.tv"
                }
              }
            }
        """.trimIndent()

        val config = parser.parse(raw)

        assertEquals(7200L, config.cacheTimeSeconds)
        assertEquals(2, config.sources.size)
        assertEquals("爱奇艺", config.sources[0].name)
        assertEquals("https://iqiyizyapi.com/api.php/provide/vod", config.sources[0].api)
        assertEquals("https://iqiyizyapi.com", config.sources[0].detail)
        assertEquals("豆瓣资源", config.sources[1].name)
    }

    @Test
    fun missingOptionalFieldsDoNotCrash() {
        val raw = """
            {
              "api_site": {
                "no-name.example": { "api": "https://no-name.example/api.php/provide/vod" },
                "no-detail.example": { "name": "无detail", "api": "https://x.example/api.php/provide/vod" }
              }
            }
        """.trimIndent()

        val config = parser.parse(raw)

        assertEquals(0L, config.cacheTimeSeconds)
        assertEquals(2, config.sources.size)
        // name missing → falls back to the api_site key
        assertEquals("no-name.example", config.sources[0].name)
        assertNull(config.sources[0].detail)
        assertEquals("无detail", config.sources[1].name)
        assertNull(config.sources[1].detail)
    }

    @Test
    fun entriesWithoutUsableApiAreSkipped() {
        val raw = """
            {
              "cache_time": "600",
              "api_site": {
                "good.example": { "name": "好源", "api": "https://good.example/api.php/provide/vod" },
                "no-api.example": { "name": "缺api" },
                "blank-api.example": { "name": "空api", "api": "  " },
                "not-an-object": 42
              }
            }
        """.trimIndent()

        val config = parser.parse(raw)

        // cache_time given as a string is still accepted
        assertEquals(600L, config.cacheTimeSeconds)
        assertEquals(listOf("好源"), config.sources.map { it.name })
    }

    @Test
    fun missingOrMalformedApiSiteYieldsEmptySourceList() {
        assertTrue(parser.parse("""{"cache_time": 60}""").sources.isEmpty())
        assertTrue(parser.parse("""{"api_site": "not-an-object"}""").sources.isEmpty())
    }

    @Test
    fun nonObjectJsonRootIsRejected() {
        assertThrows(SourceConfigException::class.java) { parser.parse("[]") }
        assertThrows(SourceConfigException::class.java) { parser.parse("not json at all") }
    }
}