package com.github.shirorikka.freetv.ui.history

import com.github.shirorikka.freetv.data.user.PlayRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** [PlayHistoryFormatting] 纯函数测试（issue #36）：时间文案、进度比例、名称回退与唯一键。 */
class PlayHistoryFormattingTest {

    private fun record(
        sourceApi: String = "https://a.example/api.php/provide/vod",
        vodId: String = "100",
        lineIndex: Int = 0,
        lineName: String = "线路1",
        episodeIndex: Int = 0,
        episodeName: String = "第01集",
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        completed: Boolean = false,
    ) = PlayRecord(
        sourceApi = sourceApi,
        vodId = vodId,
        lineIndex = lineIndex,
        lineName = lineName,
        episodeIndex = episodeIndex,
        episodeName = episodeName,
        positionMs = positionMs,
        durationMs = durationMs,
        completed = completed,
    )

    @Test
    fun playbackClockFormatsMinutesSecondsAndHours() {
        assertEquals("00:00", formatPlaybackClock(0L))
        assertEquals("00:00", formatPlaybackClock(-5_000L))
        assertEquals("00:00", formatPlaybackClock(999L))
        assertEquals("00:01", formatPlaybackClock(1_000L))
        assertEquals("00:59", formatPlaybackClock(59_999L))
        assertEquals("01:00", formatPlaybackClock(60_000L))
        assertEquals("59:59", formatPlaybackClock(3_599_000L))
        assertEquals("1:00:00", formatPlaybackClock(3_600_000L))
        assertEquals("1:01:01", formatPlaybackClock(3_661_000L))
        assertEquals("10:00:00", formatPlaybackClock(36_000_000L))
    }

    @Test
    fun progressFractionIsOneWhenCompletedAndZeroWhenNotStartedOrDurationUnknown() {
        assertEquals(1f, playbackProgressFraction(record(completed = true, positionMs = 0L, durationMs = 0L)))
        assertEquals(1f, playbackProgressFraction(record(completed = true, positionMs = 10L, durationMs = 100L)))
        assertEquals(0f, playbackProgressFraction(record(positionMs = 0L, durationMs = 1_000L)))
        assertEquals(0f, playbackProgressFraction(record(positionMs = 30_000L, durationMs = 0L)))
        assertEquals(0f, playbackProgressFraction(record(positionMs = 0L, durationMs = 0L)))
    }

    @Test
    fun progressFractionIsPositionOverDurationClampedToUnitRange() {
        assertEquals(0.25f, playbackProgressFraction(record(positionMs = 250L, durationMs = 1_000L)), 0.0001f)
        assertEquals(0.5f, playbackProgressFraction(record(positionMs = 120_000L, durationMs = 240_000L)), 0.0001f)
        assertEquals(1f, playbackProgressFraction(record(positionMs = 5_000L, durationMs = 1_000L)))
    }

    @Test
    fun lineAndEpisodeLabelsPreferRecordedNamesAndFallBackToIndices() {
        val named = record(lineIndex = 2, lineName = " 线路蓝光 ", episodeIndex = 4, episodeName = " 第05集 ")
        assertEquals("线路蓝光", historyLineLabel(named))
        assertEquals("第05集", historyEpisodeLabel(named))

        val unnamed = record(lineIndex = 0, lineName = "  ", episodeIndex = 12, episodeName = "")
        assertEquals("线路1", historyLineLabel(unnamed))
        assertEquals("第13集", historyEpisodeLabel(unnamed))
    }

    @Test
    fun historyKeyDistinguishesSourceAndVodIdAndDoesNotCollideOnSeparators() {
        val first = record(sourceApi = "a", vodId = "b\u0000c")
        val second = record(sourceApi = "a\u0000b", vodId = "c")
        assertEquals("1:ab\u0000c", first.historyKey())
        assertEquals("3:a\u0000bc", second.historyKey())
        assertNotEquals(first.historyKey(), second.historyKey())
        assertNotEquals(
            record(sourceApi = "a", vodId = "1").historyKey(),
            record(sourceApi = "b", vodId = "1").historyKey(),
        )
    }
}
