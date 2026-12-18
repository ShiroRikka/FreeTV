package com.github.shirorikka.takanashi.data.rule

import com.github.shirorikka.takanashi.data.source.ScriptedSourceApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleRepositoryClientTest {

    private val base = RuleRepositoryClient.DEFAULT_BASE_URL
    private val indexUrl = base + "index.json"
    private val ghostProxyUrl = "https://gh-proxy.org/$indexUrl"
    private val ghfastUrl = "https://ghfast.top/$indexUrl"

    private val indexJson = """
        {
          "schemaVersion": 1,
          "rules": [
            {"id":"b-rule","name":"乙","api":"https://b.example.test/api","version":2,"author":"作者","lastUpdate":"2026-12-19"},
            {"id":"a-rule","name":"甲","api":"https://a.example.test/api","version":1,"author":"","lastUpdate":"2026-12-18"},
            {"id":"BAD","name":"坏","api":"https://x.example.test/api","version":1,"author":"","lastUpdate":"2026-12-18"}
          ],
          "deprecated": [
            {"id":"old-rule","name":"旧","since":"2026-12-19","reason":"失效"}
          ]
        }
    """.trimIndent()

    @Test
    fun defaultRepositoryTriesMirrorChainInOrderAndCachesInMemory() = runTest {
        val api = ScriptedSourceApi(mapOf(ghostProxyUrl to indexJson))
        val client = RuleRepositoryClient(
            sourceApi = api,
            ruleStore = InMemoryRuleStore(),
            nowMillis = { 1_000L },
        )
        val first = client.loadIndex() as RuleIndexLoadResult.Success
        assertEquals(listOf(ghostProxyUrl), api.fetchedUrls)
        assertEquals("gh-proxy", first.usedMirror)
        assertEquals(2, first.index.rules.size)
        assertEquals(1, first.skippedInvalid)
        assertEquals("old-rule", first.index.deprecated.single().id)

        val cached = client.loadIndex() as RuleIndexLoadResult.Success
        assertTrue(cached.fromCache)
        assertEquals(1, api.fetchedUrls.size)

        val forced = client.loadIndex(force = true) as RuleIndexLoadResult.Success
        assertTrue(!forced.fromCache)
        assertEquals(2, api.fetchedUrls.size)
    }

    @Test
    fun mirrorsFallBackToGhfastThenDirectAndSessionRemembersWorkingMirror() = runTest {
        var now = 0L
        val api = ScriptedSourceApi(
            responses = mapOf(ghfastUrl to indexJson),
            failures = mapOf(ghostProxyUrl to IllegalStateException("proxy down")),
        )
        val client = RuleRepositoryClient(api, InMemoryRuleStore(), nowMillis = { now })
        val result = client.loadIndex() as RuleIndexLoadResult.Success
        assertEquals("ghfast", result.usedMirror)
        assertEquals(listOf(ghostProxyUrl, ghfastUrl), api.fetchedUrls)

        // 缓存过期后同一会话优先记住可用的 ghfast
        now = 10 * 60 * 1000L
        val second = client.loadIndex() as RuleIndexLoadResult.Success
        assertEquals("ghfast", second.usedMirror)
        assertEquals(ghfastUrl, api.fetchedUrls[2])
    }

    @Test
    fun wholeMirrorChainFailureReportsFailureAfterTryingAllThree() = runTest {
        val api = ScriptedSourceApi(
            responses = emptyMap(),
            failures = mapOf(
                ghostProxyUrl to IllegalStateException("a"),
                ghfastUrl to IllegalStateException("b"),
                indexUrl to IllegalStateException("c"),
            ),
        )
        val client = RuleRepositoryClient(api, InMemoryRuleStore())
        val result = client.loadIndex()
        assertTrue(result is RuleIndexLoadResult.Failure)
        assertEquals(listOf(ghostProxyUrl, ghfastUrl, indexUrl), api.fetchedUrls)
    }

    @Test
    fun customRepositoryIsDirectOnlyAndInvalidSchemaIsIncompatible() = runTest {
        val custom = "https://custom.example.test/rules/"
        val api = ScriptedSourceApi(
            mapOf("${custom}index.json" to """{"schemaVersion":2,"rules":[],"deprecated":[]}"""),
        )
        val store = InMemoryRuleStore(initialCustomRepositoryUrl = custom)
        val client = RuleRepositoryClient(api, store)
        val result = client.loadIndex()
        assertTrue(result is RuleIndexLoadResult.Incompatible)
        assertEquals(listOf("${custom}index.json"), api.fetchedUrls)

        val corruptApi = ScriptedSourceApi(mapOf("${custom}index.json" to "not json"))
        val corrupt = RuleRepositoryClient(corruptApi, store).loadIndex()
        assertTrue(corrupt is RuleIndexLoadResult.Incompatible)
    }

    @Test
    fun customRepositoryFailureIsLabelledCustomAndDoesNotTryMirrors() = runTest {
        val custom = "https://custom.example.test/repo/"
        val api = ScriptedSourceApi(emptyMap(), mapOf("${custom}index.json" to IllegalStateException("down")))
        val client = RuleRepositoryClient(api, InMemoryRuleStore(initialCustomRepositoryUrl = custom))
        val result = client.loadIndex() as RuleIndexLoadResult.Failure
        assertTrue(result.customRepository)
        assertEquals(listOf("${custom}index.json"), api.fetchedUrls)
    }

    @Test
    fun fetchRuleFileUsesMirrorChainForDefaultAndDirectForCustom() = runTest {
        val ruleId = "example-zy"
        val defaultFile = base + "$ruleId.json"
        val proxiedFile = "https://gh-proxy.org/$defaultFile"
        val api = ScriptedSourceApi(mapOf(proxiedFile to """{"id":"$ruleId"}"""))
        val client = RuleRepositoryClient(api, InMemoryRuleStore())
        assertEquals("""{"id":"$ruleId"}""", client.fetchRuleFile(ruleId))
        assertEquals(listOf(proxiedFile), api.fetchedUrls)

        val custom = "https://custom.example.test/rules/"
        val customApi = ScriptedSourceApi(mapOf("${custom}$ruleId.json" to """{"id":"$ruleId"}"""))
        val customClient = RuleRepositoryClient(customApi, InMemoryRuleStore(initialCustomRepositoryUrl = custom))
        assertEquals("""{"id":"$ruleId"}""", customClient.fetchRuleFile(ruleId))
        assertEquals(listOf("${custom}$ruleId.json"), customApi.fetchedUrls)
    }
}
