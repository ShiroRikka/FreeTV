package com.github.shirorikka.takanashi.ui.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.search.SearchControllerTestSupport
import com.github.shirorikka.takanashi.data.search.SearchRepository
import com.github.shirorikka.takanashi.data.source.HttpStatusException
import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import com.github.shirorikka.takanashi.data.user.UserDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SearchController.clearSearch] 测试：清空当前搜索结果回到搜索首页（聚合快照、关键词、
 * 源过滤、重试/搜索中状态全部清除），保留搜索历史、精确匹配偏好与播放源列表；
 * 取消在途搜索与单源重试，迟到的旧结果因代次失效被忽略。
 */
class SearchControllerClearTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")

    private fun TestScope.controller(
        api: SearchControllerTestSupport.SwitchableSourceApi,
        sources: List<PlaySource> = listOf(sourceA, sourceB),
        store: UserDataStore = InMemoryUserDataStore(),
    ): SearchController = SearchController(
        repository = SearchRepository(api),
        sourcesProvider = { sources },
        scope = CoroutineScope(
            backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
        ),
        userDataStore = store,
        currentYearProvider = { 2026 },
        nowMillisProvider = { 1_000L },
    )

    @Test
    fun clearSearchReturnsToHomeAndPreservesHistoryExactMatchAndSources() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.respond(sourceA, "A影片")
        api.respond(sourceB, "B影片")
        val store = InMemoryUserDataStore()
        val controller = controller(api, store = store)
        controller.setExactMatchEnabled(false)
        controller.search("x")
        controller.setSourceFilter(sourceB)
        assertNotNull(controller.state.value.aggregate)
        assertEquals("x", controller.state.value.keyword)
        assertEquals(sourceB, controller.state.value.sourceFilter)

        controller.clearSearch()

        val state = controller.state.value
        assertNull(state.aggregate)
        assertFalse(state.searching)
        assertEquals("", state.keyword)
        assertNull(state.sourceFilter)
        assertTrue(state.retryingSources.isEmpty())
        assertTrue(state.failedSources.isEmpty())
        // 保留播放源列表、精确匹配偏好与搜索历史（内存与持久化都不变）
        assertEquals(listOf(sourceA, sourceB), state.sources)
        assertFalse(state.exactMatchEnabled)
        assertEquals(listOf("x"), state.searchHistory.map { it.keyword })
        assertEquals(listOf("x"), store.read().searchHistory.map { it.keyword })
        assertFalse(store.read().exactMatchEnabled)
    }

    @Test
    fun clearDuringInFlightSearchCancelsJobAndIgnoresLateResult() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceB, HttpStatusException(500, sourceB.api))
        val gate = CompletableDeferred<String>()
        var searchCancelled = false
        api.handle(sourceA) {
            try {
                gate.await()
            } catch (cause: CancellationException) {
                // 模拟取消瞬间请求已完成：迟到响应仍可能交回调用方
                searchCancelled = true
                SearchControllerTestSupport.searchJson("迟到的旧结果")
            }
        }
        val controller = controller(api)
        controller.search("x")
        assertTrue(controller.state.value.searching)
        assertNotNull(controller.state.value.aggregate)

        controller.clearSearch()

        val cleared = controller.state.value
        assertFalse(cleared.searching)
        assertNull(cleared.aggregate)
        assertEquals("", cleared.keyword)
        assertEquals(listOf("x"), cleared.searchHistory.map { it.keyword })
        assertEquals(listOf(sourceA, sourceB), cleared.sources)

        gate.complete(SearchControllerTestSupport.searchJson("迟到的旧结果"))
        runCurrent()

        val after = controller.state.value
        assertTrue(searchCancelled)
        assertNull(after.aggregate)
        assertFalse(after.searching)
        assertEquals("", after.keyword)
        assertEquals(listOf("x"), after.searchHistory.map { it.keyword })
    }

    @Test
    fun clearDuringInFlightRetryCancelsRetryAndIgnoresLateResult() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, HttpStatusException(503, sourceA.api))
        api.respond(sourceB, "B影片")
        val controller = controller(api)
        controller.search("x")
        assertNotNull(controller.state.value.aggregate)

        val gate = CompletableDeferred<String>()
        var retryCancelled = false
        api.handle(sourceA) {
            try {
                gate.await()
            } catch (cause: CancellationException) {
                retryCancelled = true
                throw cause
            }
        }
        controller.retrySource(sourceA)
        assertTrue(controller.state.value.retryingSources.contains(sourceA))

        controller.clearSearch()

        val cleared = controller.state.value
        assertNull(cleared.aggregate)
        assertTrue(cleared.retryingSources.isEmpty())
        assertFalse(cleared.searching)

        gate.complete(SearchControllerTestSupport.searchJson("恢复影片"))
        runCurrent()

        val after = controller.state.value
        assertTrue(retryCancelled)
        assertNull(after.aggregate)
        assertTrue(after.retryingSources.isEmpty())
    }
}
