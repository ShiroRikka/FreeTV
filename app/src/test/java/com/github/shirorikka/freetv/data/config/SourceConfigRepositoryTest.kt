package com.github.shirorikka.freetv.data.config

import com.github.shirorikka.freetv.data.source.ScriptedSourceApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavior tests for [SourceConfigRepository] through the agreed `SourceApi` seam:
 * the scripted fake is fed raw config JSON samples (and script failures by omitting
 * URLs), and the repository's cache/refresh/fallback decisions are asserted.
 */
class SourceConfigRepositoryTest {

    private val now = 1_000_000_000_000L

    private val recommendedJson = """
        {"cache_time": 7200,
         "api_site": {"a.example": {"name": "源A", "api": "https://a.example/api.php/provide/vod"}}}
    """.trimIndent()

    private val updatedJson = """
        {"cache_time": 600,
         "api_site": {"b.example": {"name": "源B", "api": "https://b.example/api.php/provide/vod"},
                      "c.example": {"name": "源C", "api": "https://c.example/api.php/provide/vod"}}}
    """.trimIndent()

    @Test
    fun coldStartWithNoCacheFetchesRecommendedUrlAndCachesResult() = runTest {
        val store = InMemoryConfigStore()
        val api = ScriptedSourceApi(mapOf(RecommendedConfig.DEFAULT_URL to recommendedJson))
        val repository = SourceConfigRepository(api, store, now = { now })

        val result = repository.load()

        val success = result as ConfigLoadResult.Success
        assertTrue(success.fromCache.not())
        assertEquals(listOf("源A"), success.config.sources.map { it.name })
        assertEquals(listOf(RecommendedConfig.DEFAULT_URL), api.fetchedUrls)
        val cached = store.loadCachedConfig()
        assertEquals(RecommendedConfig.DEFAULT_URL, cached?.url)
        assertEquals(recommendedJson, cached?.rawJson)
        assertEquals(now, cached?.fetchedAtEpochMs)
    }

    @Test
    fun cacheWithinCacheTimeIsUsedWithoutRefetching() = runTest {
        val store = InMemoryConfigStore()
        store.saveCachedConfig(
            CachedConfig(
                url = RecommendedConfig.DEFAULT_URL,
                rawJson = recommendedJson,
                fetchedAtEpochMs = now - 60 * 60 * 1000L, // 1h old, cache_time is 2h
            ),
        )
        val api = ScriptedSourceApi(emptyMap()) // any fetch would blow up
        val repository = SourceConfigRepository(api, store, now = { now })

        val result = repository.load()

        val success = result as ConfigLoadResult.Success
        assertTrue(success.fromCache)
        assertEquals(listOf("源A"), success.config.sources.map { it.name })
        assertTrue(api.fetchedUrls.isEmpty())
    }

    @Test
    fun expiredCacheIsRefetchedAndNewConfigTakesEffect() = runTest {
        val store = InMemoryConfigStore()
        store.saveCachedConfig(
            CachedConfig(
                url = RecommendedConfig.DEFAULT_URL,
                rawJson = recommendedJson,
                fetchedAtEpochMs = now - 3 * 60 * 60 * 1000L, // 3h old, cache_time is 2h
            ),
        )
        val api = ScriptedSourceApi(mapOf(RecommendedConfig.DEFAULT_URL to updatedJson))
        val repository = SourceConfigRepository(api, store, now = { now })

        val result = repository.load()

        val success = result as ConfigLoadResult.Success
        assertTrue(success.fromCache.not())
        assertEquals(listOf("源B", "源C"), success.config.sources.map { it.name })
        assertEquals(listOf(RecommendedConfig.DEFAULT_URL), api.fetchedUrls)
        assertEquals(updatedJson, store.loadCachedConfig()?.rawJson)
    }

    @Test
    fun fetchFailureFallsBackToCachedConfigSilently() = runTest {
        val store = InMemoryConfigStore()
        store.saveCachedConfig(
            CachedConfig(
                url = RecommendedConfig.DEFAULT_URL,
                rawJson = recommendedJson,
                fetchedAtEpochMs = now - 3 * 60 * 60 * 1000L, // expired, but still usable
            ),
        )
        val api = ScriptedSourceApi(emptyMap()) // fetch fails: URL not scripted
        val repository = SourceConfigRepository(api, store, now = { now })

        val result = repository.load()

        val success = result as ConfigLoadResult.Success
        assertTrue(success.fromCache)
        assertEquals(listOf("源A"), success.config.sources.map { it.name })
    }

    @Test
    fun fetchFailureWithoutAnyCacheReportsError() = runTest {
        val api = ScriptedSourceApi(emptyMap()) // fetch fails
        val repository = SourceConfigRepository(api, InMemoryConfigStore(), now = { now })

        val result = repository.load()

        val failure = result as ConfigLoadResult.Failure
        assertTrue(failure.cause != null)
    }

    @Test
    fun manualRefreshForcesFetchEvenWhenCacheIsFresh() = runTest {
        val store = InMemoryConfigStore()
        store.saveCachedConfig(
            CachedConfig(
                url = RecommendedConfig.DEFAULT_URL,
                rawJson = recommendedJson,
                fetchedAtEpochMs = now, // brand new
            ),
        )
        val api = ScriptedSourceApi(mapOf(RecommendedConfig.DEFAULT_URL to updatedJson))
        val repository = SourceConfigRepository(api, store, now = { now })

        val result = repository.refresh()

        val success = result as ConfigLoadResult.Success
        assertTrue(success.fromCache.not())
        assertEquals(listOf("源B", "源C"), success.config.sources.map { it.name })
        assertEquals(listOf(RecommendedConfig.DEFAULT_URL), api.fetchedUrls)
    }

    @Test
    fun customUrlOverridesRecommendedUrlOnNextLoad() = runTest {
        val customUrl = "https://my.example/custom-config.json"
        val store = InMemoryConfigStore()
        val api = ScriptedSourceApi(mapOf(customUrl to updatedJson))
        val repository = SourceConfigRepository(api, store, now = { now })

        repository.setUrl(customUrl)
        val result = repository.load()

        val success = result as ConfigLoadResult.Success
        assertEquals(listOf("源B", "源C"), success.config.sources.map { it.name })
        assertEquals(listOf(customUrl), api.fetchedUrls)
        assertEquals(customUrl, repository.currentUrl())
        assertEquals(customUrl, store.loadCachedConfig()?.url)
    }
}