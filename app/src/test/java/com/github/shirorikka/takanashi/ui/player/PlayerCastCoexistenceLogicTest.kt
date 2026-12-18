package com.github.shirorikka.takanashi.ui.player

import com.github.shirorikka.takanashi.data.detail.Episode
import com.github.shirorikka.takanashi.data.detail.PlayLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 投屏与本地播放共存（issue #35）的纯状态机测试：
 * - 投屏开始：本地暂停并记住投屏前本地是否正在播放；
 * - 停止投屏：投屏前在播则恢复播放；原本暂停/失败/结束则保持暂停并提示可继续；
 * - 重复的投屏状态通知幂等，不覆盖"投屏前是否在播"的记录；
 * - 投屏期间本地不因结束/失败而自动恢复播放。
 */
class PlayerCastCoexistenceLogicTest {

    private val lineA = PlayLine(
        name = "线路A",
        episodes = listOf(
            Episode("第01集", "https://a/1.m3u8"),
            Episode("第02集", "https://a/2.m3u8"),
        ),
    )
    private val lineB = PlayLine(
        name = "线路B",
        episodes = listOf(
            Episode("第01集", "https://b/1.m3u8"),
            Episode("第02集", "https://b/2.m3u8"),
        ),
    )

    private fun playing(episodeIndex: Int = 0): PlayerUiState =
        PlayerLogic.selectEpisode(PlayerUiState.from(listOf(lineA, lineB)), episodeIndex)
            .copy(isPlaying = true, buffering = false)

    @Test
    fun castStartPausesLocalPlaybackAndRemembersItWasPlaying() {
        val state = playing().copy(buffering = true)

        val outcome = PlayerLogic.onCastActiveChanged(state, castActive = true)

        assertTrue(outcome.state.castActive)
        assertTrue(outcome.state.wasPlayingBeforeCast)
        assertFalse(outcome.state.isPlaying)
        assertFalse(outcome.state.buffering)
        assertEquals(CastStopHint.None, outcome.state.castStopHint)
        assertEquals(CastLocalAction.Pause, outcome.localAction)
    }

    @Test
    fun castStopResumesPlaybackThatWasActiveBeforeCast() {
        val started = PlayerLogic.onCastActiveChanged(playing(), castActive = true).state

        val outcome = PlayerLogic.onCastActiveChanged(started, castActive = false)

        assertFalse(outcome.state.castActive)
        assertFalse(outcome.state.wasPlayingBeforeCast)
        assertTrue(outcome.state.isPlaying)
        assertEquals(CastStopHint.Resumed, outcome.state.castStopHint)
        assertEquals(CastLocalAction.Resume, outcome.localAction)
    }

    @Test
    fun castStopKeepsLocalPausedWhenItWasPausedBeforeAndHintsCanResume() {
        val paused = playing().copy(isPlaying = false)
        val started = PlayerLogic.onCastActiveChanged(paused, castActive = true)

        val stopped = PlayerLogic.onCastActiveChanged(started.state, castActive = false)

        assertEquals(CastLocalAction.Pause, started.localAction)
        assertFalse(started.state.wasPlayingBeforeCast)
        assertEquals(CastLocalAction.None, stopped.localAction)
        assertFalse(stopped.state.isPlaying)
        assertFalse(stopped.state.castActive)
        assertEquals(CastStopHint.CanResume, stopped.state.castStopHint)
    }

    @Test
    fun castStartWhileBufferingCountsAsPlayingIntentAndResumesOnStop() {
        val buffering = playing().copy(isPlaying = false, buffering = true)
        val started = PlayerLogic.onCastActiveChanged(buffering, castActive = true)

        val stopped = PlayerLogic.onCastActiveChanged(started.state, castActive = false)

        assertTrue(started.state.wasPlayingBeforeCast)
        assertFalse(started.state.buffering)
        assertEquals(CastLocalAction.Resume, stopped.localAction)
        assertTrue(stopped.state.isPlaying)
    }

    @Test
    fun repeatedCastActiveSignalIsIdempotentAndKeepsPlaybackMemory() {
        val started = PlayerLogic.onCastActiveChanged(playing(), castActive = true).state

        val again = PlayerLogic.onCastActiveChanged(started, castActive = true)

        assertEquals(started, again.state)
        assertEquals(CastLocalAction.None, again.localAction)
        assertTrue(again.state.wasPlayingBeforeCast)

        val stillIdle = PlayerLogic.onCastActiveChanged(playing().copy(castActive = false), castActive = false)
        assertEquals(playing().copy(castActive = false), stillIdle.state)
        assertEquals(CastLocalAction.None, stillIdle.localAction)
    }

    @Test
    fun castStopAfterFailureDoesNotAutoPlay() {
        val started = PlayerLogic.onCastActiveChanged(playing(), castActive = true).state
        val failed = PlayerLogic.markCurrentLineFailed(started)
        assertTrue(failed.showError)

        val stopped = PlayerLogic.onCastActiveChanged(failed, castActive = false)

        assertEquals(CastLocalAction.None, stopped.localAction)
        assertFalse(stopped.state.isPlaying)
        assertTrue(stopped.state.showError)
        assertEquals(CastStopHint.CanResume, stopped.state.castStopHint)
    }

    @Test
    fun castStopAfterAllLinesFailedDoesNotAutoPlay() {
        val started = PlayerLogic.onCastActiveChanged(playing(), castActive = true).state
        val failed = PlayerLogic.markCurrentLineFailed(started).copy(allLinesFailed = true, showError = false)

        val stopped = PlayerLogic.onCastActiveChanged(failed, castActive = false)

        assertEquals(CastLocalAction.None, stopped.localAction)
        assertFalse(stopped.state.isPlaying)
        assertTrue(stopped.state.allLinesFailed)
        assertEquals(CastStopHint.CanResume, stopped.state.castStopHint)
    }

    @Test
    fun castStopAfterPlaybackEndedDoesNotAutoPlay() {
        val started = PlayerLogic.onCastActiveChanged(playing(episodeIndex = 1), castActive = true).state
        val ended = PlayerLogic.onPlaybackEnded(started).state
        assertTrue(ended.playbackEnded)
        assertFalse(ended.isPlaying)

        val stopped = PlayerLogic.onCastActiveChanged(ended, castActive = false)

        assertEquals(CastLocalAction.None, stopped.localAction)
        assertFalse(stopped.state.isPlaying)
        assertTrue(stopped.state.playbackEnded)
        assertEquals(CastStopHint.CanResume, stopped.state.castStopHint)
    }

    @Test
    fun newCastStartClearsPreviousStopHint() {
        val started = PlayerLogic.onCastActiveChanged(playing(), castActive = true).state
        val stopped = PlayerLogic.onCastActiveChanged(started, castActive = false).state
        assertEquals(CastStopHint.Resumed, stopped.castStopHint)

        val restarted = PlayerLogic.onCastActiveChanged(stopped, castActive = true).state

        assertEquals(CastStopHint.None, restarted.castStopHint)
        assertTrue(restarted.castActive)
    }
}
