package com.github.shirorikka.takanashi.data.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.source.HttpStatusException
import com.github.shirorikka.takanashi.data.source.ScriptedSourceApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SearchRepositoryRuleIdentityTest {

    private fun source(ruleId: String, api: String = "https://$ruleId.example.test/api.php/provide/vod") =
        PlaySource(ruleId = ruleId, name = ruleId, api = api)

    private fun searchUrl(api: String, keyword: String, page: Int = 1) =
        "$api?ac=videolist&wd=${com.github.shirorikka.takanashi.data.source.CmsUrls.encodeQueryValue(keyword)}&pg=$page"

    private fun legacyUrl(api: String, keyword: String) =
        "$api?wd=${com.github.shirorikka.takanashi.data.source.CmsUrls.encodeQueryValue(keyword)}"

    private val validResponse = """{"code":1,"pagecount":1,"list":[
        {"vod_id":"1","vod_name":"测试影片","vod_play_from":"fx","vod_play_url":"第1集${'$'}https://cdn.example.test/1.m3u8"}
    ]}"""

    @Test
    fun primaryContractUnparseableFallsBackToLegacyWithIndependentTimeout() = runTest {
        val api = "https://slow.example.test/api.php/provide/vod"
        val src = source("slow", api)
        val scripted = ScriptedSourceApi(
            responses = mapOf(
                searchUrl(api, "测试") to "<html>blocked</html>",
                legacyUrl(api, "测试") to validResponse,
            ),
            delaysMillis = mapOf(
                searchUrl(api, "测试") to 7_000L,
                legacyUrl(api, "测试") to 7_000L,
            ),
        )
        val repo = SearchRepository(scripted, timeoutMillis = 8_000L)
        val result = repo.querySource(src, "测试")
        assertFalse(result.failed)
        assertEquals(listOf("1"), result.movies.map { it.vodId })
        assertEquals(listOf(searchUrl(api, "测试"), legacyUrl(api, "测试")), scripted.fetchedUrls)
    }

    @Test
    fun primaryNetworkOrHttpFailureDoesNotFallBackToLegacy() = runTest {
        val api = "https://http.example.test/api.php/provide/vod"
        val src = source("http", api)
        val scripted = ScriptedSourceApi(
            responses = emptyMap(),
            failures = mapOf(searchUrl(api, "测试") to HttpStatusException(503, searchUrl(api, "测试"))),
        )
        val repo = SearchRepository(scripted, timeoutMillis = 1_000L)
        val result = repo.querySource(src, "测试")
        assertEquals(SourceFailureReason.HttpError, result.failureReason)
        assertEquals(listOf(searchUrl(api, "测试")), scripted.fetchedUrls)

        val timeoutApi = "https://timeout.example.test/api.php/provide/vod"
        val timeoutScripted = ScriptedSourceApi(
            mapOf(timeoutApi to "unused"),
            delaysMillis = mapOf(searchUrl(timeoutApi, "测试") to 2_000L),
        )
        val timeoutRepo = SearchRepository(timeoutScripted, timeoutMillis = 100L)
        val timeoutResult = timeoutRepo.querySource(source("timeout", timeoutApi), "测试")
        assertEquals(SourceFailureReason.Timeout, timeoutResult.failureReason)
        assertEquals(listOf(searchUrl(timeoutApi, "测试")), timeoutScripted.fetchedUrls)
    }

    @Test
    fun listNotArrayIsParseErrorAndMissingListFallsBack() = runTest {
        val api = "https://shape.example.test/api.php/provide/vod"
        val nonArray = ScriptedSourceApi(
            mapOf(
                searchUrl(api, "k") to """{"code":1,"list":"oops"}""",
                legacyUrl(api, "k") to validResponse,
            ),
        )
        val repo1 = SearchRepository(nonArray)
        val result1 = repo1.querySource(source("shape", api), "k")
        assertEquals(SourceFailureReason.ParseError, result1.failureReason)
        assertEquals(listOf(searchUrl(api, "k")), nonArray.fetchedUrls)

        val missing = ScriptedSourceApi(
            mapOf(
                searchUrl(api, "k") to """{"code":1}""",
                legacyUrl(api, "k") to """{"code":1,"list":[]}""",
            ),
        )
        val result2 = SearchRepository(missing).querySource(source("shape", api), "k")
        assertFalse(result2.failed)
        assertTrue(result2.movies.isEmpty())
        assertEquals(listOf(searchUrl(api, "k"), legacyUrl(api, "k")), missing.fetchedUrls)
    }

    @Test
    fun primaryNonEmptyListIsAdoptedEvenIfAllEntriesFilteredOut() = runTest {
        val api = "https://zero.example.test/api.php/provide/vod"
        val scripted = ScriptedSourceApi(
            mapOf(
                searchUrl(api, "k") to """{"list":[{"vod_id":"1","vod_name":"零集","vod_play_url":""}]}""",
                legacyUrl(api, "k") to validResponse,
            ),
        )
        val result = SearchRepository(scripted).querySource(source("zero", api), "k")
        assertFalse(result.failed)
        assertTrue(result.movies.isEmpty())
        assertEquals(listOf(searchUrl(api, "k")), scripted.fetchedUrls)
    }

    @Test
    fun cacheIsKeyedByRuleAndInvalidateRuleOnlyClearsThatRule() = runTest {
        val api = "https://cache.example.test/api.php/provide/vod"
        var now = 0L
        val scripted = ScriptedSourceApi(
            mapOf(
                searchUrl(api, "k") to validResponse,
            ),
        )
        val repo = SearchRepository(scripted, nowMillis = { now }, cacheTtlMillis = 600_000L)
        val a = source("rule-a", api)
        val b = source("rule-b", api)
        assertFalse(repo.querySource(a, "k").failed)
        assertFalse(repo.querySource(b, "k").failed)
        // 相同 API 不同规则标识：缓存互不共享，各请求一次
        assertEquals(2, scripted.fetchedUrls.size)

        // 规则 a 失效后只重发 a；b 仍走缓存
        repo.invalidateRule("rule-a")
        assertFalse(repo.querySource(a, "k").failed)
        assertEquals(3, scripted.fetchedUrls.size)
        assertFalse(repo.querySource(b, "k").failed)
        assertEquals(3, scripted.fetchedUrls.size)

        // TTL 过期后重发
        now = 600_001L
        assertFalse(repo.querySource(b, "k").failed)
        assertEquals(4, scripted.fetchedUrls.size)
    }

    @Test
    fun cacheCapacityEvictsOldestEntriesAndFailuresAreNotCached() = runTest {
        val api = "https://cap.example.test/api.php/provide/vod"
        var now = 0L
        val scripted = ScriptedSourceApi(
            mapOf(
                searchUrl(api, "k1") to validResponse,
                searchUrl(api, "k2") to validResponse,
                searchUrl(api, "k3") to validResponse,
            ),
        )
        val repo = SearchRepository(scripted, nowMillis = { now }, cacheCapacity = 2)
        val src = source("rule", api)
        repo.querySource(src, "k1"); now += 1
        repo.querySource(src, "k2"); now += 1
        repo.querySource(src, "k3"); now += 1
        repo.querySource(src, "k3")
        assertEquals(3, scripted.fetchedUrls.size) // k3 命中缓存
        repo.querySource(src, "k1") // k1 被淘汰
        assertEquals(4, scripted.fetchedUrls.size)

        val failing = ScriptedSourceApi(
            responses = emptyMap(),
            failures = mapOf(searchUrl(api, "bad") to IOException("network")),
        )
        val failingRepo = SearchRepository(failing)
        assertEquals(SourceFailureReason.NetworkError, failingRepo.querySource(src, "bad").failureReason)
        assertEquals(SourceFailureReason.NetworkError, failingRepo.querySource(src, "bad").failureReason)
        assertEquals(2, failing.fetchedUrls.size)
    }
}
