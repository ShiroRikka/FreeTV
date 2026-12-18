package com.github.shirorikka.takanashi.ui.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.search.SearchControllerTestSupport
import com.github.shirorikka.takanashi.data.search.SearchRepository
import com.github.shirorikka.takanashi.data.source.HttpStatusException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [SearchController] 跨源聚合测试（issue #22）：按播放源配置顺序聚合为卡片、
 * 按源过滤只保留含该源结果的卡片、过滤后点击目标改用该源条目、单源重试恢复后
 * 卡片重新合并。
 */
class SearchControllerAggregationTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")
    private val sourceC = PlaySource(ruleId = "https://c.example/api.php/provide/vod", name = "源C", api = "https://c.example/api.php/provide/vod")

    private fun movieJson(
        title: String,
        id: String,
        episodes: Int,
        year: String? = null,
        remarks: String? = null,
        pic: String? = null,
    ): String {
        val playUrl = (1..episodes).joinToString("#") { i ->
            "第${i.toString().padStart(2, '0')}集\$https://cdn.example/$id/$i.m3u8"
        }
        return buildJsonObject {
            put("vod_name", title)
            put("vod_id", id)
            year?.let { put("vod_year", it) }
            remarks?.let { put("vod_remarks", it) }
            pic?.let { put("vod_pic", it) }
            put("vod_play_from", "m3u8")
            put("vod_play_url", playUrl)
        }.toString()
    }

    private fun page(vararg items: String): String =
        """{"code":1,"list":[${items.joinToString(",")}]}"""

    private fun TestScope.controller(
        api: SearchControllerTestSupport.SwitchableSourceApi,
        sources: List<PlaySource>,
    ): SearchController = SearchController(
        repository = SearchRepository(api),
        sourcesProvider = { sources },
        scope = CoroutineScope(
            backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
        ),
    )

    @Test
    fun searchExposesAggregatedCardsInConfiguredOrderAndFilterSelectsFilteredSourceOnOpen() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB, sourceC))
        api.respondRaw(
            sourceA,
            page(
                movieJson("共同片", "a-shared", episodes = 10, year = "2024", remarks = "更新至10集", pic = "https://a.example/p.jpg"),
                movieJson("A独有", "a-only", episodes = 5, year = "2023"),
            ),
        )
        api.respondRaw(
            sourceB,
            page(
                movieJson("共同片", "b-shared", episodes = 30, year = "2024", remarks = "更新至30集", pic = "https://b.example/p.jpg"),
                movieJson("B独有", "b-only", episodes = 7, year = "2022"),
            ),
        )
        api.respondRaw(sourceC, """{"code":1,"list":[]}""")
        val controller = controller(api, listOf(sourceA, sourceB, sourceC))

        controller.search("x")

        val state = controller.state.value
        assertEquals(listOf(sourceA, sourceB, sourceC), state.sources)
        val cards = state.aggregatedMovies
        assertEquals(listOf("共同片", "A独有", "B独有"), cards.map { it.title })
        val shared = cards.first()
        assertEquals(2, shared.sourceCount)
        assertEquals(30, shared.episodeCount)
        assertEquals("https://a.example/p.jpg", shared.posterUrl)
        assertEquals("更新至10集", shared.remarks)
        // 未过滤：默认最大集数源 B
        assertEquals(sourceB, shared.defaultSource)
        assertEquals("b-shared", shared.openTarget().entry.movie.vodId)
        assertEquals(listOf("a-shared"), shared.openTarget().candidates.map { it.vodId })

        // 过滤到 A：只保留含 A 结果的卡片，点击共同片改用 A 的条目
        controller.setSourceFilter(sourceA)
        val filteredToA = controller.state.value
        assertEquals(sourceA, filteredToA.sourceFilter)
        assertEquals(listOf("共同片", "A独有"), filteredToA.aggregatedMovies.map { it.title })
        val targetFromA = filteredToA.aggregatedMovies.first().openTarget(filteredToA.sourceFilter)
        assertEquals(sourceA, targetFromA.entry.source)
        assertEquals("a-shared", targetFromA.entry.movie.vodId)
        assertEquals(listOf("b-shared"), targetFromA.candidates.map { it.vodId })

        // 恢复全部
        controller.setSourceFilter(null)
        assertNull(controller.state.value.sourceFilter)
        assertEquals(3, controller.state.value.aggregatedMovies.size)
    }

    @Test
    fun retryRecoveringASourceRebuildsAggregatedCardsAndCandidates() = runTest {
        val api = SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA, sourceB))
        api.fail(sourceA, HttpStatusException(503, sourceA.api))
        api.respondRaw(
            sourceB,
            page(movieJson("共同片", "b-shared", episodes = 30, year = "2024", remarks = "更新至30集")),
        )
        val controller = controller(api, listOf(sourceA, sourceB))
        controller.search("x")

        val beforeRetry = controller.state.value.aggregatedMovies.single()
        assertEquals(1, beforeRetry.sourceCount)
        assertEquals(sourceB, beforeRetry.defaultSource)

        api.respondRaw(
            sourceA,
            page(
                movieJson("共同片", "a-shared", episodes = 10, year = "2024", remarks = "更新至10集"),
                movieJson("A独有", "a-only", episodes = 8, year = "2021"),
            ),
        )
        controller.retrySource(sourceA)

        val cards = controller.state.value.aggregatedMovies
        assertEquals(listOf("共同片", "A独有"), cards.map { it.title })
        val shared = cards.first()
        // 重试恢复的源与已有源重新合并为同一张卡片
        assertEquals(2, shared.sourceCount)
        assertEquals(30, shared.episodeCount)
        assertEquals("更新至10集", shared.remarks)
        assertEquals(sourceB, shared.defaultSource)
        assertEquals(listOf("a-shared"), shared.openTarget().candidates.map { it.vodId })
    }
}
