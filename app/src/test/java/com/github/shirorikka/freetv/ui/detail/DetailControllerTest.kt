package com.github.shirorikka.freetv.ui.detail

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.detail.DetailRepository
import com.github.shirorikka.freetv.data.search.MovieSourceCandidate
import com.github.shirorikka.freetv.data.source.ScriptedSourceApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [DetailController] 源候选交接测试（issue #22 为 #26 预留）：从聚合卡片打开详情时
 * 同片其他源候选随状态保存；从收藏/进程重建等无候选入口打开时仅主源；
 * 加载失败保留候选供重试沿用，[DetailController.failOpen] 清空候选并进入错误态。
 */
class DetailControllerTest {

    private val sourceA = PlaySource(
        name = "源A",
        api = "https://a.example/api.php/provide/vod",
        detail = null,
    )
    private val sourceB = PlaySource(
        name = "源B",
        api = "https://b.example/api.php/provide/vod",
        detail = null,
    )

    private fun detailJson(vodId: String = "a1") =
        """{"code":1,"list":[{"vod_id":"$vodId","vod_name":"测试影片","vod_play_from":"m3u8","vod_play_url":"第01集${'$'}https://cdn.example/1.m3u8"}]}"""

    private fun candidates() = listOf(
        MovieSourceCandidate(
            source = sourceB,
            vodId = "b1",
            episodeCount = 30,
            title = "测试影片",
            posterUrl = "https://b.example/p.jpg",
            year = "2024",
            remarks = "更新至30集",
        ),
    )

    @Test
    fun openStoresSearchCandidatesAlongsidePrimarySource() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf("${sourceA.api}?ac=videolist&ids=a1" to detailJson()),
        )
        val controller = DetailController(
            repository = DetailRepository(api),
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )

        controller.open(sourceA, "a1", candidates())

        val state = controller.state.value
        assertFalse(state.loading)
        assertFalse(state.error)
        assertEquals("测试影片", state.detail?.title)
        assertEquals(candidates(), state.candidates)
    }

    @Test
    fun openWithoutCandidatesLeavesOnlyPrimarySource() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf("${sourceA.api}?ac=videolist&ids=a1" to detailJson()),
        )
        val controller = DetailController(
            repository = DetailRepository(api),
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )

        // 既有调用点（收藏、进程重建、重试）不带候选：只展示主源
        controller.open(sourceA, "a1")

        val state = controller.state.value
        assertEquals("测试影片", state.detail?.title)
        assertTrue(state.candidates.isEmpty())
    }

    @Test
    fun failedOpenKeepsCandidatesForRetryAndFailOpenClearsThem() = runTest {
        val api = ScriptedSourceApi(responses = emptyMap())
        val controller = DetailController(
            repository = DetailRepository(api),
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )

        controller.open(sourceA, "a1", candidates())

        val failed = controller.state.value
        assertFalse(failed.loading)
        assertTrue(failed.error)
        assertNull(failed.detail)
        assertEquals(candidates(), failed.candidates)

        controller.failOpen()

        val invalid = controller.state.value
        assertTrue(invalid.error)
        assertTrue(invalid.candidates.isEmpty())
    }
}
