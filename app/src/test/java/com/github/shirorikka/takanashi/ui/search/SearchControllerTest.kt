package com.github.shirorikka.takanashi.ui.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.search.SearchControllerTestSupport
import com.github.shirorikka.takanashi.data.search.SearchRepository
import com.github.shirorikka.takanashi.data.search.SourceFailureReason
import com.github.shirorikka.takanashi.data.source.HttpStatusException
import com.github.shirorikka.takanashi.data.source.SourceApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SearchController] 行为测试：失败源汇总/原因分类反映到状态、单源重试只请求
 * 目标源第 1 页且只替换该源结果（其余源与进度不变）、重试仍失败保留失败、
 * 新搜索取消在途重试并清空过滤与失败状态、无源/全部失败等状态。
 */
class SearchControllerTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")

    private fun primaryUrl(source: PlaySource, keyword: String) =
        "${source.api}?ac=videolist&wd=$keyword&pg=1"

    private fun legacyUrl(source: PlaySource, keyword: String) = "${source.api}?wd=$keyword"

    private fun TestScope.controller(
        api: SourceApi,
        sources: () -> List<PlaySource>,
    ): SearchController = SearchController(
        repository = SearchRepository(api),
        sourcesProvider = sources,
        scope = CoroutineScope(
            backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
        ),
    )

    @Test
    fun partialFailureIsVisibleAndRetryRestoresOnlyTheFailedSource() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, HttpStatusException(503, sourceA.api))
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }

        controller.search("x")
        val afterSearch = controller.state.value
        assertFalse(afterSearch.searching)
        val aggregate = afterSearch.aggregate!!
        assertTrue(aggregate.finished)
        assertEquals(2, aggregate.completed)
        assertEquals(2, aggregate.total)
        assertEquals(listOf(sourceA), aggregate.failedGroups.map { it.source })
        assertEquals(SourceFailureReason.HttpError, aggregate.failedGroups.single().failureReason)
        assertEquals(
            listOf("B影片"),
            aggregate.groups.first { it.source == sourceB }.movies.map { it.title },
        )
        assertTrue(afterSearch.retryingSources.isEmpty())

        api.respond(sourceA, "A恢复影片")
        val requestsBeforeRetry = api.fetchedUrls.size

        controller.retrySource(sourceA)

        val afterRetry = controller.state.value
        // 只重新请求该源第 1 页一次
        assertEquals(
            listOf(primaryUrl(sourceA, "x")),
            api.fetchedUrls.drop(requestsBeforeRetry),
        )
        assertTrue(afterRetry.retryingSources.isEmpty())
        assertFalse(afterRetry.searching)
        val retried = afterRetry.aggregate!!
        assertTrue(retried.finished)
        assertEquals(2, retried.completed)
        assertEquals(2, retried.total)
        assertTrue(retried.failedGroups.isEmpty())
        val bySource = retried.groups.associateBy { it.source }
        assertFalse(bySource.getValue(sourceA).failed)
        assertNull(bySource.getValue(sourceA).failureReason)
        assertEquals(listOf("A恢复影片"), bySource.getValue(sourceA).movies.map { it.title })
        assertEquals(listOf("B影片"), bySource.getValue(sourceB).movies.map { it.title })
        // 旧快照未被改写：失败源汇总随新结果刷新
        assertEquals(listOf(sourceA), aggregate.failedGroups.map { it.source })
    }

    @Test
    fun retryStillFailingKeepsSourceMarkedAndLeavesOtherSourcesUntouched() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, HttpStatusException(503, sourceA.api))
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }
        controller.search("x")
        val before = controller.state.value.aggregate!!
        val bBefore = before.groups.first { it.source == sourceB }

        // 重试仍失败，但原因变成了响应无法解析
        api.respondRaw(sourceA, "这不是 JSON{{{")
        val requestsBeforeRetry = api.fetchedUrls.size

        controller.retrySource(sourceA)

        val state = controller.state.value
        val aggregate = state.aggregate!!
        val aAfter = aggregate.groups.first { it.source == sourceA }
        assertTrue(aAfter.failed)
        assertEquals(SourceFailureReason.ParseError, aAfter.failureReason)
        assertTrue(aAfter.movies.isEmpty())
        assertEquals(bBefore, aggregate.groups.first { it.source == sourceB })
        assertEquals(2, aggregate.completed)
        assertEquals(2, aggregate.total)
        assertEquals(1, aggregate.failedGroups.size)
        assertTrue(state.retryingSources.isEmpty())
        // 只触碰目标源（主契约不可解析时按既有契约回退旧契约），不请求其他源
        assertEquals(
            listOf(primaryUrl(sourceA, "x"), legacyUrl(sourceA, "x")),
            api.fetchedUrls.drop(requestsBeforeRetry),
        )
        assertEquals(
            SourceFailureReason.HttpError,
            before.groups.first { it.source == sourceA }.failureReason,
        )
    }

    @Test
    fun retryInFlightOnlyMarksThatSourceAndDoesNotChangeProgress() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, java.io.IOException("connection reset"))
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }
        controller.search("x")
        val before = controller.state.value.aggregate!!

        val gate = CompletableDeferred<String>()
        api.handle(sourceA) { gate.await() }
        val requestsBeforeRetry = api.fetchedUrls.size

        controller.retrySource(sourceA)

        val inFlight = controller.state.value
        assertEquals(setOf(sourceA), inFlight.retryingSources)
        assertFalse(inFlight.searching)
        // 重试在途：聚合快照、其他源结果与进度都不变
        assertEquals(before, inFlight.aggregate)

        // 同一源重复触发被忽略，不会并发第二个请求
        controller.retrySource(sourceA)
        assertEquals(requestsBeforeRetry + 1, api.fetchedUrls.size)

        gate.complete(SearchControllerTestSupport.searchJson("A恢复影片"))
        runCurrent()

        val after = controller.state.value
        assertTrue(after.retryingSources.isEmpty())
        assertTrue(after.aggregate!!.failedGroups.isEmpty())
        assertEquals(
            listOf("A恢复影片"),
            after.aggregate!!.groups.first { it.source == sourceA }.movies.map { it.title },
        )
        assertEquals(
            before.groups.first { it.source == sourceB },
            after.aggregate!!.groups.first { it.source == sourceB },
        )
        assertEquals(2, after.aggregate!!.completed)
        assertEquals(2, after.aggregate!!.total)
    }

    @Test
    fun newSearchCancelsInFlightRetryAndResetsFilterAndFailures() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, HttpStatusException(500, sourceA.api))
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }
        controller.search("x")
        controller.setSourceFilter(sourceB)
        assertEquals(sourceB, controller.state.value.sourceFilter)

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

        api.respond(sourceA, "新A影片")
        api.respond(sourceB, "新B影片")
        controller.search("y")
        runCurrent()

        assertTrue(retryCancelled)
        val state = controller.state.value
        assertFalse(state.searching)
        assertNull(state.sourceFilter)
        assertTrue(state.retryingSources.isEmpty())
        val aggregate = state.aggregate!!
        assertTrue(aggregate.failedGroups.isEmpty())
        val bySource = aggregate.groups.associateBy { it.source }
        assertEquals(listOf("新A影片"), bySource.getValue(sourceA).movies.map { it.title })
        assertEquals(listOf("新B影片"), bySource.getValue(sourceB).movies.map { it.title })
    }

    @Test
    fun staleRetryResponseArrivingAfterANewerSearchDoesNotOverwriteIt() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, HttpStatusException(500, sourceA.api))
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }
        controller.search("x")

        val gate = CompletableDeferred<String>()
        api.handle(sourceA) {
            try {
                gate.await()
            } catch (_: CancellationException) {
                // 模拟取消瞬间请求已经完成：旧响应仍可能交回调用方
                SearchControllerTestSupport.searchJson("旧重试影片")
            }
        }
        controller.retrySource(sourceA)

        api.respond(sourceA, "新A影片")
        api.respond(sourceB, "新B影片")
        controller.search("y")
        gate.complete(SearchControllerTestSupport.searchJson("旧重试影片"))
        runCurrent()

        val state = controller.state.value
        assertFalse(state.searching)
        val bySource = state.aggregate!!.groups.associateBy { it.source }
        assertEquals(listOf("新A影片"), bySource.getValue(sourceA).movies.map { it.title })
        assertEquals(listOf("新B影片"), bySource.getValue(sourceB).movies.map { it.title })
        assertTrue(state.retryingSources.isEmpty())
        assertTrue(state.aggregate!!.failedGroups.isEmpty())
    }

    @Test
    fun searchingShowsProgressAndNewSearchResetsFilter() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.respond(sourceA, "A影片")
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }
        controller.search("x")
        controller.setSourceFilter(sourceB)
        assertEquals(sourceB, controller.state.value.sourceFilter)

        val gate = CompletableDeferred<String>()
        api.handle(sourceB) { gate.await() }
        controller.search("y")

        val searching = controller.state.value
        assertTrue(searching.searching)
        assertNull(searching.sourceFilter)
        assertTrue(searching.retryingSources.isEmpty())
        val progress = searching.aggregate!!
        assertEquals(2, progress.total)
        assertEquals(1, progress.completed)
        assertFalse(progress.finished)
        assertEquals(listOf("A影片"), progress.groups.single().movies.map { it.title })

        gate.complete(SearchControllerTestSupport.searchJson("B慢影片"))
        runCurrent()

        val done = controller.state.value
        assertFalse(done.searching)
        val aggregate = done.aggregate!!
        assertTrue(aggregate.finished)
        assertEquals(2, aggregate.completed)
        assertEquals(2, aggregate.total)
        assertEquals(
            listOf("A影片"),
            aggregate.groups.first { it.source == sourceA }.movies.map { it.title },
        )
        assertEquals(
            listOf("B慢影片"),
            aggregate.groups.first { it.source == sourceB }.movies.map { it.title },
        )
    }

    @Test
    fun failedSourceIsNotSelectableForFilterUntilItRecovers() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, java.io.IOException("reset"))
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }
        controller.search("x")

        controller.setSourceFilter(sourceA)
        assertNull(controller.state.value.sourceFilter)

        controller.setSourceFilter(sourceB)
        assertEquals(sourceB, controller.state.value.sourceFilter)

        api.respond(sourceA, "A影片")
        controller.retrySource(sourceA)
        assertEquals(sourceB, controller.state.value.sourceFilter)

        // 该源恢复后，过滤条重新接受它
        controller.setSourceFilter(sourceA)
        assertEquals(sourceA, controller.state.value.sourceFilter)
    }

    @Test
    fun searchWithoutConfiguredSourcesFinishesWithEmptyAggregate() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(emptyList())
        val controller = controller(api) { emptyList() }

        controller.search("x")

        val state = controller.state.value
        assertFalse(state.searching)
        val aggregate = state.aggregate!!
        assertTrue(aggregate.finished)
        assertTrue(aggregate.groups.isEmpty())
        assertEquals(0, aggregate.total)
        assertTrue(api.fetchedUrls.isEmpty())
    }

    @Test
    fun allSourcesFailingFinishesSearchWithEveryFailureReasonVisible() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, HttpStatusException(500, sourceA.api))
        api.respondRaw(sourceB, "不是 JSON{{{")
        val controller = controller(api) { listOf(sourceA, sourceB) }

        controller.search("x")

        val state = controller.state.value
        assertFalse(state.searching)
        val aggregate = state.aggregate!!
        assertTrue(aggregate.finished)
        assertEquals(2, aggregate.completed)
        assertEquals(2, aggregate.failedGroups.size)
        assertEquals(
            setOf(SourceFailureReason.HttpError, SourceFailureReason.ParseError),
            aggregate.failedGroups.map { it.failureReason }.toSet(),
        )
        assertTrue(aggregate.groups.all { it.failed && it.movies.isEmpty() })
    }

    @Test
    fun retryIsIgnoredWhenNothingFailedOrBeforeAnySearch() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.respond(sourceA, "A影片")
        api.respond(sourceB, "B影片")
        val controller = controller(api) { listOf(sourceA, sourceB) }

        controller.retrySource(sourceA) // 尚未搜索
        assertNull(controller.state.value.aggregate)
        assertTrue(api.fetchedUrls.isEmpty())

        controller.search("x")
        val requestsAfterSearch = api.fetchedUrls.size
        controller.retrySource(sourceA) // 该源已成功，无需重试
        assertEquals(requestsAfterSearch, api.fetchedUrls.size)
        assertTrue(controller.state.value.retryingSources.isEmpty())
    }
}
