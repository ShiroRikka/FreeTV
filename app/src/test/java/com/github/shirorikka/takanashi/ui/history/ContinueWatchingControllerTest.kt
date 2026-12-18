package com.github.shirorikka.takanashi.ui.history

import com.github.shirorikka.takanashi.R
import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.detail.Episode
import com.github.shirorikka.takanashi.data.detail.MovieDetail
import com.github.shirorikka.takanashi.data.detail.PlayLine
import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import com.github.shirorikka.takanashi.data.user.PlayRecord
import com.github.shirorikka.takanashi.data.user.UserData
import com.github.shirorikka.takanashi.ui.player.PlaybackMovieInfo
import com.github.shirorikka.takanashi.ui.player.PlaybackResumeController
import com.github.shirorikka.takanashi.ui.player.ResumeResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ContinueWatchingController] 行为测试（issue #37）：搜索首屏“继续观看”列表随播放历史
 * 筛选排序（只含未看完且位置 > 0 的记录）并可通过刷新拿到最新进度；点击续播按记录的
 * 源/线路/集/位置启动播放，源已移除/被禁用、详情拉取失败、线路或集失效时返回明确提示
 * 与“去详情”降级标记且不启动播放、不崩溃；协程取消原样传播。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ContinueWatchingControllerTest {

    private val apiA = "https://a.example/api.php/provide/vod"
    private val apiB = "https://b.example/api.php/provide/vod"
    private val sourceA = PlaySource(ruleId = apiA, name = "源A", api = apiA)
    private val sourceB = PlaySource(ruleId = apiB, name = "源B", api = apiB)

    private val line1 = PlayLine(
        "线路1",
        listOf(Episode("第01集", "https://a/1.m3u8"), Episode("第02集", "https://a/2.m3u8")),
    )
    private val line2 = PlayLine("线路2", listOf(Episode("第01集", "https://b/1.m3u8")))
    private val detail = MovieDetail(
        title = "详情片名",
        posterUrl = "https://img.example/detail.jpg",
        synopsis = null,
        lines = listOf(line1, line2),
        year = "2025",
        remarks = "更新至2集",
    )

    private data class Started(
        val lines: List<PlayLine>,
        val lineIndex: Int,
        val episodeIndex: Int,
        val movie: PlaybackMovieInfo,
    )

    private fun record(
        ruleId: String = apiA,
        vodId: String = "vod-1",
        title: String = "记录片名",
        lineIndex: Int = 0,
        episodeIndex: Int = 1,
        positionMs: Long = 120_000L,
        durationMs: Long = 1_000_000L,
        completed: Boolean = false,
        updatedAtMillis: Long = 100L,
    ) = PlayRecord(
        ruleId = ruleId,
        vodId = vodId,
        title = title,
        posterUrl = "https://img.example/record.jpg",
        year = "2024",
        remarks = "旧备注",
        lineIndex = lineIndex,
        lineName = "线路1",
        episodeIndex = episodeIndex,
        episodeName = "第02集",
        positionMs = positionMs,
        durationMs = durationMs,
        completed = completed,
        updatedAtMillis = updatedAtMillis,
    )

    private fun TestScope.historyController(store: InMemoryUserDataStore) = PlayHistoryController(
        userDataStore = store,
        scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
    )

    private fun TestScope.continueController(
        history: PlayHistoryController,
        fetchDetail: suspend (PlaySource, String) -> MovieDetail = { _, _ -> detail },
    ) = ContinueWatchingController(
        playHistoryController = history,
        playbackResumeController = PlaybackResumeController(fetchDetail),
        scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
    )

    @Test
    fun itemsFollowHistoryFilteringAndSortingAndHideWhenNothingIsContinuable() = runTest {
        val older = record(vodId = "1", title = "较早", positionMs = 60_000L, updatedAtMillis = 100L)
        val completed = record(vodId = "2", title = "已看完", completed = true, updatedAtMillis = 400L)
        val newer = record(ruleId = apiB, vodId = "3", title = "最新", positionMs = 90_000L, updatedAtMillis = 300L)
        val notStarted = record(vodId = "4", title = "未开始", positionMs = 0L, updatedAtMillis = 350L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(older, completed, newer, notStarted)))
        val history = historyController(store)
        val controller = continueController(history)

        history.start()
        advanceUntilIdle()

        assertEquals(listOf("最新", "较早"), controller.items.value.map { it.title })

        // 播放器直接写入最新进度：已完成/未开始被过滤，最新进度排在最前
        store.update { data ->
            data.copy(
                playRecords = data.playRecords.map { rec ->
                    when (rec.vodId) {
                        "1" -> rec.copy(completed = true, updatedAtMillis = 500L)
                        "4" -> rec.copy(positionMs = 30_000L, updatedAtMillis = 600L)
                        else -> rec
                    }
                },
            )
        }
        controller.refresh()
        advanceUntilIdle()

        assertEquals(listOf("未开始", "最新"), controller.items.value.map { it.title })

        // 全部看完/清空后 items 为空：搜索首屏据此隐藏“继续观看”区
        history.clearHistory()
        advanceUntilIdle()
        assertTrue(controller.items.value.isEmpty())
    }

    @Test
    fun resumeSuccessStartsPlaybackAtRecordedLineAndEpisodeWithDetailMetadata() = runTest {
        val requests = mutableListOf<Pair<PlaySource, String>>()
        val history = historyController(InMemoryUserDataStore())
        val controller = continueController(history) { source, vodId ->
            requests += source to vodId
            detail
        }
        var started: Started? = null

        val outcome = controller.resume(
            record = record(lineIndex = 1, episodeIndex = 0),
            sources = listOf(sourceA, sourceB),
            enabledSourceApis = setOf(apiA, apiB),
        ) { lines, lineIndex, episodeIndex, movie ->
            started = Started(lines, lineIndex, episodeIndex, movie)
        }

        assertTrue(outcome.started)
        assertEquals(ResumeResult.Success, outcome.result)
        assertNull(outcome.messageRes)
        assertFalse(outcome.canOpenDetail)
        assertEquals(listOf(sourceA to "vod-1"), requests)
        val actual = started!!
        assertEquals(detail.lines, actual.lines)
        assertEquals(1, actual.lineIndex)
        assertEquals(0, actual.episodeIndex)
        assertEquals(
            PlaybackMovieInfo(
                ruleId = apiA,
                vodId = "vod-1",
                title = "详情片名",
                posterUrl = "https://img.example/detail.jpg",
                year = "2025",
                remarks = "更新至2集",
            ),
            actual.movie,
        )
    }

    @Test
    fun sourceMissingFromConfigGivesHintWithoutDetailFallbackOrStarting() = runTest {
        var fetched = 0
        val history = historyController(InMemoryUserDataStore())
        val controller = continueController(history) { _, _ ->
            fetched++
            detail
        }
        var started: Started? = null

        val removed = controller.resume(record(ruleId = apiB), listOf(sourceA), setOf(apiA)) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }
        val emptyConfig = controller.resume(record(), emptyList(), emptySet()) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }

        assertEquals(ResumeResult.SourceMissing, removed.result)
        assertEquals(R.string.resume_source_missing, removed.messageRes)
        assertFalse(removed.started)
        assertFalse(removed.canOpenDetail)

        assertEquals(ResumeResult.SourceMissing, emptyConfig.result)
        assertEquals(R.string.resume_source_missing, emptyConfig.messageRes)
        assertFalse(emptyConfig.canOpenDetail)

        assertEquals(0, fetched)
        assertNull(started)
    }

    @Test
    fun disabledSourceGivesHintWithDetailFallbackWithoutFetchingOrStarting() = runTest {
        var fetched = 0
        val history = historyController(InMemoryUserDataStore())
        val controller = continueController(history) { _, _ ->
            fetched++
            detail
        }
        var started: Started? = null

        val outcome = controller.resume(record(), listOf(sourceA, sourceB), setOf(apiB)) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }

        assertEquals(ResumeResult.SourceDisabled, outcome.result)
        assertEquals(R.string.resume_source_disabled, outcome.messageRes)
        assertFalse(outcome.started)
        // 源仍在配置中（只是被禁用）：详情页可按该源重新选择
        assertTrue(outcome.canOpenDetail)
        assertEquals(0, fetched)
        assertNull(started)
    }

    @Test
    fun detailFetchFailureGivesHintWithDetailFallbackWithoutStarting() = runTest {
        val history = historyController(InMemoryUserDataStore())
        val controller = continueController(history) { _, _ -> throw IllegalStateException("network down") }
        var started: Started? = null

        val outcome = controller.resume(record(), listOf(sourceA), setOf(apiA)) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }

        assertEquals(ResumeResult.DetailFailed, outcome.result)
        assertEquals(R.string.resume_detail_failed, outcome.messageRes)
        assertFalse(outcome.started)
        assertTrue(outcome.canOpenDetail)
        assertNull(started)
    }

    @Test
    fun outOfRangeLineOrEpisodeGivesHintWithDetailFallbackWithoutStarting() = runTest {
        val history = historyController(InMemoryUserDataStore())
        val controller = continueController(history)
        var started: Started? = null

        val badLine = controller.resume(record(lineIndex = 5), listOf(sourceA), setOf(apiA)) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }
        val badEpisode = controller.resume(record(lineIndex = 0, episodeIndex = 5), listOf(sourceA), setOf(apiA)) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }

        assertEquals(ResumeResult.RecordInvalid, badLine.result)
        assertEquals(R.string.resume_record_invalid, badLine.messageRes)
        assertFalse(badLine.started)
        assertTrue(badLine.canOpenDetail)

        assertEquals(ResumeResult.RecordInvalid, badEpisode.result)
        assertEquals(R.string.resume_record_invalid, badEpisode.messageRes)
        assertFalse(badEpisode.started)
        assertTrue(badEpisode.canOpenDetail)
        assertNull(started)
    }

    @Test
    fun blankRecordKeyOrNegativeIndexGivesHintWithoutDetailFallbackOrFetching() = runTest {
        var fetched = 0
        val history = historyController(InMemoryUserDataStore())
        val controller = continueController(history) { _, _ ->
            fetched++
            detail
        }
        var started: Started? = null

        val blankKey = controller.resume(record(vodId = " "), listOf(sourceA), setOf(apiA)) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }
        val negativeLine = controller.resume(record(lineIndex = -1), listOf(sourceA), setOf(apiA)) { l, li, ei, m ->
            started = Started(l, li, ei, m)
        }

        assertEquals(ResumeResult.RecordInvalid, blankKey.result)
        assertEquals(R.string.resume_record_invalid, blankKey.messageRes)
        assertFalse(blankKey.canOpenDetail)

        assertEquals(ResumeResult.RecordInvalid, negativeLine.result)
        assertFalse(negativeLine.canOpenDetail)

        assertEquals(0, fetched)
        assertNull(started)
    }

    @Test
    fun cancellationDuringDetailFetchPropagatesAndDoesNotStartPlayback() = runTest {
        val history = historyController(InMemoryUserDataStore())
        val controller = continueController(history) { _, _ -> throw CancellationException("cancelled") }
        var started: Started? = null

        var thrown: CancellationException? = null
        try {
            controller.resume(record(), listOf(sourceA), setOf(apiA)) { l, li, ei, m ->
                started = Started(l, li, ei, m)
            }
        } catch (cause: CancellationException) {
            thrown = cause
        }

        assertTrue(thrown != null)
        assertNull(started)
    }
}
