package com.github.shirorikka.freetv.data.source

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Seam test for [SourceApi]: the scripted fake is fed a sample response and the
 * caller must get the raw JSON text back, byte for byte.
 */
class SourceApiTest {

    @Test
    fun fetchReturnsScriptedRawJsonForKnownUrl() = runTest {
        val url = "https://example.com/api.php/provide/vod"
        val sample = """{"code":1,"list":[{"vod_name":"测试影片"}],"cache_time":3600}"""
        val sourceApi = ScriptedSourceApi(
            responses = mapOf(url to sample),
        )

        val raw = sourceApi.fetch(url)

        assertEquals(sample, raw)
    }

    @Test
    fun fetchFailsForUrlWithoutScriptedResponse() = runTest {
        val sourceApi = ScriptedSourceApi(responses = emptyMap())

        var thrown: Throwable? = null
        try {
            sourceApi.fetch("https://unknown.example/api.php/provide/vod")
        } catch (e: Throwable) {
            thrown = e
        }

        assertEquals(true, thrown is ScriptedSourceApi.UnknownUrlException)
    }
}