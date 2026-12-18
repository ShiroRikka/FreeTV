package com.github.shirorikka.takanashi.ui.detail

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.detail.MovieDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情页首帧路由匹配与展示阶段解析测试（代码审查修复）：
 * 控制器状态尚未对应本路由主目标（新影片/初始态/上一部影片）时一律展示加载中，
 * 不闪现上一部影片详情或空态；详情内切到候选源后主源仍在，返回路由仍匹配并保持选中；
 * 路由源已不在配置中时展示错误；状态匹配后按 错误 > 内容 > 加载中 > 空态 展示。
 */
class DetailScreenStateTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")

    private fun detail(title: String = "影片") = MovieDetail(
        title = title,
        posterUrl = null,
        synopsis = null,
        lines = emptyList(),
    )

    private fun primary(source: PlaySource, vodId: String) =
        DetailSourceOption(source = source, vodId = vodId, isPrimary = true)

    private fun candidate(source: PlaySource, vodId: String) =
        DetailSourceOption(source = source, vodId = vodId, episodeCount = 12)

    @Test
    fun staleStateFromPreviousMovieShowsLoadingInsteadOfPreviousDetail() {
        val stale = DetailUiState(
            loading = false,
            detail = detail("上一部影片"),
            sources = listOf(primary(sourceB, "b1")),
            selectedSource = sourceB,
            selectedVodId = "b1",
        )

        assertFalse(stale.matchesRoute(sourceA.api, "a1"))
        assertEquals(
            DetailScreenPhase.Loading,
            detailScreenPhase(stale, sourceA.api, "a1", sourceAvailable = true),
        )
    }

    @Test
    fun initialEmptyStateUnmatchedShowsLoadingNotEmptyHint() {
        val initial = DetailUiState()

        assertEquals(
            DetailScreenPhase.Loading,
            detailScreenPhase(initial, sourceA.api, "a1", sourceAvailable = true),
        )
    }

    @Test
    fun matchedRouteShowsLoadingWhileFetchingThenContentOrErrorOrEmpty() {
        val loading = DetailUiState(
            loading = true,
            sources = listOf(primary(sourceA, "a1")),
            selectedSource = sourceA,
            selectedVodId = "a1",
        )
        assertTrue(loading.matchesRoute(sourceA.api, "a1"))
        assertEquals(
            DetailScreenPhase.Loading,
            detailScreenPhase(loading, sourceA.api, "a1", sourceAvailable = true),
        )

        val loaded = loading.copy(loading = false, detail = detail("影片A"))
        assertEquals(
            DetailScreenPhase.Content,
            detailScreenPhase(loaded, sourceA.api, "a1", sourceAvailable = true),
        )

        val failed = loading.copy(loading = false, error = true)
        assertEquals(
            DetailScreenPhase.Error,
            detailScreenPhase(failed, sourceA.api, "a1", sourceAvailable = true),
        )

        val empty = loading.copy(loading = false, detail = null, error = false)
        assertEquals(
            DetailScreenPhase.Empty,
            detailScreenPhase(empty, sourceA.api, "a1", sourceAvailable = true),
        )
    }

    @Test
    fun routeUnavailableShowsErrorRegardlessOfControllerState() {
        val staleLoaded = DetailUiState(
            loading = false,
            detail = detail("上一部影片"),
            sources = listOf(primary(sourceB, "b1")),
            selectedSource = sourceB,
            selectedVodId = "b1",
        )
        assertEquals(
            DetailScreenPhase.Error,
            detailScreenPhase(staleLoaded, sourceA.api, "a1", sourceAvailable = false),
        )
    }

    @Test
    fun switchingToCandidateSourceKeepsRouteMatchedAndPreservesSelectedState() {
        val switched = DetailUiState(
            loading = false,
            detail = detail("候选源影片"),
            sources = listOf(primary(sourceA, "a1"), candidate(sourceB, "b1")),
            selectedSource = sourceB,
            selectedVodId = "b1",
            selectedLineIndex = 1,
            selectedEpisodeIndex = 2,
        )

        assertTrue(switched.matchesRoute(sourceA.api, "a1"))
        assertEquals(
            DetailScreenPhase.Content,
            detailScreenPhase(switched, sourceA.api, "a1", sourceAvailable = true),
        )
        assertEquals(sourceB, switched.selectedSourceOption?.source)
        assertEquals(1, switched.selectedLineIndex)
        assertEquals(2, switched.selectedEpisodeIndex)
    }
}
