package com.github.shirorikka.takanashi.ui.player

import com.github.shirorikka.takanashi.data.detail.Episode
import com.github.shirorikka.takanashi.data.detail.PlayLine
import com.github.shirorikka.takanashi.data.user.UserData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放结束（STATE_ENDED）状态机（issue #33）：
 * - 自动下一集开启且当前线路还有下一集：切到下一集（不跨线路、不回绕）；
 * - 最后一集结束：不循环，进入可重播/返回的结束态；
 * - 自动下一集关闭：任何一集结束都只展示结束态，不自动切集；
 * - 同一集的重复结束事件被忽略，不会连跳多集；
 * - 新一集真正开始播放 / 重播 / 手动切集或换线后，结束态与去重标记都被清除，
 *   自动下一集按新位置继续生效。
 */
class PlayerPlaybackEndedLogicTest {

    private val lineA = PlayLine(
        name = "线路A",
        episodes = listOf(
            Episode("第01集", "https://a/1.m3u8"),
            Episode("第02集", "https://a/2.m3u8"),
            Episode("第03集", "https://a/3.m3u8"),
        ),
    )
    private val lineB = PlayLine(
        name = "线路B",
        episodes = listOf(
            Episode("第01集", "https://b/1.m3u8"),
            Episode("第02集", "https://b/2.m3u8"),
            Episode("第03集", "https://b/3.m3u8"),
        ),
    )
    private val shortLine = PlayLine(
        name = "线路C",
        episodes = listOf(Episode("第01集", "https://c/1.m3u8")),
    )

    /** 正在播放 [lines] 的第 [episodeIndex] 集，进度已到末尾。 */
    private fun playing(
        episodeIndex: Int,
        lines: List<PlayLine> = listOf(lineA),
    ): PlayerUiState = PlayerLogic.selectEpisode(PlayerUiState.from(lines), episodeIndex)
        .copy(
            isPlaying = true,
            durationMs = 120_000,
            positionMs = 120_000,
            buffering = false,
        )

    @Test
    fun autoNextAdvancesToNextEpisodeAndResetsProgress() {
        val state = playing(0).copy(panelVisible = true, controlsVisible = true)

        val outcome = PlayerLogic.onPlaybackEnded(state)

        assertTrue("outcome=$outcome", outcome is PlaybackEndOutcome.AutoAdvance)
        val next = outcome.state
        assertEquals(0, next.lineIndex)
        assertEquals(1, next.episodeIndex)
        assertEquals("https://a/2.m3u8", next.currentEpisode?.url)
        assertFalse(next.playbackEnded)
        assertTrue(next.endHandled) // 同一集的后续结束事件不再触发自动切换
        assertFalse(next.isPlaying)
        assertFalse(next.buffering)
        assertEquals(0L, next.positionMs)
        assertEquals(0L, next.durationMs)
        assertFalse(next.panelVisible)
    }

    @Test
    fun lastEpisodeEndShowsEndedWithoutLooping() {
        val state = playing(2)

        val outcome = PlayerLogic.onPlaybackEnded(state)

        assertTrue("outcome=$outcome", outcome is PlaybackEndOutcome.ShowEnded)
        val ended = outcome.state
        assertEquals(2, ended.episodeIndex) // 不回绕到第 0 集
        assertEquals("https://a/3.m3u8", ended.currentEpisode?.url)
        assertTrue(ended.playbackEnded)
        assertTrue(ended.endHandled)
        assertFalse(ended.isPlaying)
        assertEquals(120_000L, ended.positionMs) // 保留播完位置供界面展示
        assertEquals(120_000L, ended.durationMs)
        assertTrue(ended.isLastEpisode)
        assertFalse(ended.hasNextEpisode)
        assertTrue(ended.controlsVisible)
        assertFalse(ended.panelVisible)
    }

    @Test
    fun autoNextDisabledShowsEndedOnNonLastEpisode() {
        val state = playing(0).copy(autoNextEpisode = false)

        val outcome = PlayerLogic.onPlaybackEnded(state)

        assertTrue("outcome=$outcome", outcome is PlaybackEndOutcome.ShowEnded)
        val ended = outcome.state
        assertEquals(0, ended.episodeIndex) // 不自动切集
        assertEquals("https://a/1.m3u8", ended.currentEpisode?.url)
        assertTrue(ended.playbackEnded)
        assertTrue(ended.endHandled)
        assertFalse(ended.isPlaying)
        assertFalse(ended.isLastEpisode)
        assertTrue(ended.hasNextEpisode)

        // 也可以显式传入开关（覆盖状态里的偏好值）
        val explicitOff = PlayerLogic.onPlaybackEnded(playing(0), autoNext = false)
        assertTrue("outcome=$explicitOff", explicitOff is PlaybackEndOutcome.ShowEnded)
        assertEquals(0, explicitOff.state.episodeIndex)
        assertTrue(explicitOff.state.playbackEnded)
    }

    @Test
    fun nonLastEpisodeIsNotLastAndNextEpisodeExists() {
        val state = PlayerUiState.from(listOf(lineA))
        assertTrue(state.hasNextEpisode)
        assertFalse(state.isLastEpisode)

        val last = PlayerLogic.selectEpisode(state, 2)
        assertFalse(last.hasNextEpisode)
        assertTrue(last.isLastEpisode)

        val single = PlayerUiState.from(listOf(shortLine))
        assertFalse(single.hasNextEpisode)
        assertTrue(single.isLastEpisode)
    }

    @Test
    fun repeatedEndedEventIsIgnoredAfterAutoAdvance() {
        val first = PlayerLogic.onPlaybackEnded(playing(0))
        assertTrue(first is PlaybackEndOutcome.AutoAdvance)
        assertEquals(1, first.state.episodeIndex)

        val second = PlayerLogic.onPlaybackEnded(first.state)

        assertTrue("second=$second", second is PlaybackEndOutcome.Ignore)
        assertEquals(first.state, second.state)
        assertEquals(1, second.state.episodeIndex)
    }

    @Test
    fun repeatedEndedEventIsIgnoredAfterShowEnded() {
        val first = PlayerLogic.onPlaybackEnded(playing(2))
        assertTrue(first is PlaybackEndOutcome.ShowEnded)

        val second = PlayerLogic.onPlaybackEnded(first.state)

        assertTrue("second=$second", second is PlaybackEndOutcome.Ignore)
        assertEquals(first.state, second.state)
        assertTrue(second.state.playbackEnded)
        assertEquals(2, second.state.episodeIndex)
    }

    @Test
    fun newEpisodePlayingReArmsAutoNextUntilLastEpisode() {
        val first = PlayerLogic.onPlaybackEnded(playing(0))
        assertTrue(first is PlaybackEndOutcome.AutoAdvance)
        assertEquals(1, first.state.episodeIndex)

        // 新一集真正开始播放：清除去重标记，之后播完可继续自动下一集
        val nextPlaying = PlayerLogic.setPlaying(first.state, true)
        assertFalse(nextPlaying.endHandled)
        assertFalse(nextPlaying.playbackEnded)
        assertTrue(nextPlaying.isPlaying)

        val second = PlayerLogic.onPlaybackEnded(nextPlaying)
        assertTrue("second=$second", second is PlaybackEndOutcome.AutoAdvance)
        assertEquals(2, second.state.episodeIndex)
        assertEquals("https://a/3.m3u8", second.state.currentEpisode?.url)

        // 最后一集播完：进入结束态，不循环
        val lastPlaying = PlayerLogic.setPlaying(second.state, true)
        val third = PlayerLogic.onPlaybackEnded(lastPlaying)
        assertTrue("third=$third", third is PlaybackEndOutcome.ShowEnded)
        assertEquals(2, third.state.episodeIndex)
        assertTrue(third.state.playbackEnded)
    }

    @Test
    fun replayResetsEndedStateAndAllowsPlaybackToEndAgain() {
        val first = PlayerLogic.onPlaybackEnded(playing(2))
        assertTrue(first is PlaybackEndOutcome.ShowEnded)
        val ended = first.state

        val replayed = PlayerLogic.replay(ended)

        assertFalse(replayed.playbackEnded)
        assertFalse(replayed.endHandled)
        assertFalse(replayed.isPlaying)
        assertEquals(0L, replayed.positionMs)
        assertEquals(2, replayed.episodeIndex)

        val again = PlayerLogic.onPlaybackEnded(replayed)
        assertTrue("again=$again", again is PlaybackEndOutcome.ShowEnded)
        assertTrue(again.state.playbackEnded)
    }

    @Test
    fun manualEpisodeSwitchClearsEndedAndAutoNextUsesNewPosition() {
        val first = PlayerLogic.onPlaybackEnded(playing(2))
        assertTrue(first is PlaybackEndOutcome.ShowEnded)
        assertTrue(first.state.playbackEnded)

        val switched = PlayerLogic.selectEpisode(first.state, 0)

        assertFalse(switched.playbackEnded)
        assertFalse(switched.endHandled)
        assertEquals(0, switched.episodeIndex)

        val next = PlayerLogic.onPlaybackEnded(switched)
        assertTrue("next=$next", next is PlaybackEndOutcome.AutoAdvance)
        assertEquals(1, next.state.episodeIndex)
        assertEquals("https://a/2.m3u8", next.state.currentEpisode?.url)
    }

    @Test
    fun manualLineSwitchClearsEndedAndAutoNextUsesNewLinePosition() {
        val lines = listOf(shortLine, lineB)
        val first = PlayerLogic.onPlaybackEnded(playing(0, lines))
        assertTrue(first is PlaybackEndOutcome.ShowEnded) // 线路C只有一集
        assertTrue(first.state.playbackEnded)
        assertEquals(0, first.state.lineIndex)

        val switched = PlayerLogic.selectLine(first.state, 1)

        assertEquals(1, switched.lineIndex)
        assertEquals(0, switched.episodeIndex) // 保持同名"第01集"
        assertFalse(switched.playbackEnded)
        assertFalse(switched.endHandled)

        val next = PlayerLogic.onPlaybackEnded(switched)
        assertTrue("next=$next", next is PlaybackEndOutcome.AutoAdvance)
        assertEquals(1, next.state.lineIndex)
        assertEquals(1, next.state.episodeIndex)
        assertEquals("https://b/2.m3u8", next.state.currentEpisode?.url)
    }

    @Test
    fun retryAndSwitchLineClearsEndedMarker() {
        val first = PlayerLogic.onPlaybackEnded(playing(2, listOf(lineA, lineB)))
        assertTrue(first is PlaybackEndOutcome.ShowEnded)
        assertTrue(first.state.playbackEnded)

        val retried = PlayerLogic.retryAndSwitchLine(first.state)

        assertEquals(1, retried.lineIndex)
        assertEquals(2, retried.episodeIndex) // 同名集保持
        assertFalse(retried.playbackEnded)
        assertFalse(retried.endHandled)
    }

    @Test
    fun setAutoNextUpdatesPreferenceFlagInState() {
        assertTrue(UserData.DEFAULT_AUTO_NEXT_EPISODE)
        assertTrue(PlayerUiState().autoNextEpisode)

        val off = PlayerLogic.setAutoNext(PlayerUiState(), false)
        assertFalse(off.autoNextEpisode)

        val on = PlayerLogic.setAutoNext(off, true)
        assertTrue(on.autoNextEpisode)
    }

    @Test
    fun endedWithoutCurrentEpisodeShowsEnded() {
        val outcome = PlayerLogic.onPlaybackEnded(PlayerUiState())

        assertTrue("outcome=$outcome", outcome is PlaybackEndOutcome.ShowEnded)
        assertTrue(outcome.state.playbackEnded)
        assertTrue(outcome.state.endHandled)
    }

    @Test
    fun endedEventDuringPlaybackErrorOrAllFailedIsIgnored() {
        val failed = PlayerLogic.markCurrentLineFailed(playing(0, listOf(lineA, lineB)))
        assertTrue(failed.showError)

        val outcome = PlayerLogic.onPlaybackEnded(failed)

        assertTrue("outcome=$outcome", outcome is PlaybackEndOutcome.Ignore)
        assertEquals(failed, outcome.state)
        assertFalse(outcome.state.playbackEnded)
        assertEquals(0, outcome.state.episodeIndex)

        val allFailed = playing(0).copy(allLinesFailed = true, showError = false)
        val allFailedOutcome = PlayerLogic.onPlaybackEnded(allFailed)

        assertTrue("outcome=$allFailedOutcome", allFailedOutcome is PlaybackEndOutcome.Ignore)
        assertEquals(allFailed, allFailedOutcome.state)
    }
}
