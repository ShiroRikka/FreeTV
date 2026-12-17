package com.github.shirorikka.freetv.data.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放进度纯逻辑（issue #34）：
 * - 完成判定：距结尾 10 秒内或达到时长 95%，未知时长/零位置不判完成；
 * - 续播决策：同一集且未完成、位置 > 0 才续播，已完成为 0，换集为 0；
 * - 记录构造：续播/保存/重置时字段收敛、完成标记按阈值或结束事件更新。
 */
class PlayProgressTest {

    private fun position(
        sourceApi: String = "https://api.example.com",
        vodId: String = "vod-1",
        lineIndex: Int = 0,
        lineName: String = "线路1",
        episodeIndex: Int = 0,
        episodeName: String = "第01集",
    ) = PlaybackPosition(
        sourceApi = sourceApi,
        vodId = vodId,
        title = "测试影片",
        posterUrl = "https://img.example.com/1.jpg",
        year = "2024",
        remarks = "更新至10集",
        lineIndex = lineIndex,
        lineName = lineName,
        episodeIndex = episodeIndex,
        episodeName = episodeName,
    )

    private fun record(
        sourceApi: String = "https://api.example.com",
        vodId: String = "vod-1",
        lineIndex: Int = 0,
        lineName: String = "线路1",
        episodeIndex: Int = 0,
        episodeName: String = "第01集",
        positionMs: Long = 120_000L,
        durationMs: Long = 3_600_000L,
        completed: Boolean = false,
        updatedAtMillis: Long = 100L,
    ) = PlayRecord(
        sourceApi = sourceApi,
        vodId = vodId,
        title = "测试影片",
        posterUrl = "https://img.example.com/1.jpg",
        year = "2024",
        remarks = "更新至10集",
        lineIndex = lineIndex,
        lineName = lineName,
        episodeIndex = episodeIndex,
        episodeName = episodeName,
        positionMs = positionMs,
        durationMs = durationMs,
        completed = completed,
        updatedAtMillis = updatedAtMillis,
    )

    // ---- 完成判定 ----

    @Test
    fun positionAtNinetyFivePercentOfADurationIsCompleted() {
        val hour = 3_600_000L
        assertFalse(PlayProgress.isCompleted(3_419_999L, hour))
        assertTrue(PlayProgress.isCompleted(3_420_000L, hour))
    }

    @Test
    fun positionWithinTenSecondsOfEndIsCompletedEvenBeforeNinetyFivePercent() {
        // 150 秒视频：95% 阈值是 142.5 秒，距结尾 10 秒阈值是 140 秒（更早生效）
        val duration = 150_000L
        assertFalse(PlayProgress.isCompleted(139_999L, duration))
        // 距结尾正好 10 秒算完成，早 1 毫秒不算（且未到 95%）
        assertTrue(PlayProgress.isCompleted(140_000L, duration))
        assertTrue(PlayProgress.isCompleted(139_999L + 1L, duration))
        assertTrue(PlayProgress.isCompleted(142_499L, duration))
    }

    @Test
    fun shortVideoUsesTenSecondTailRuleOnlyAfterPlaybackStarts() {
        // 100 秒视频：90 秒起进入距结尾 10 秒内
        assertFalse(PlayProgress.isCompleted(89_999L, 100_000L))
        assertTrue(PlayProgress.isCompleted(90_000L, 100_000L))
        // 10 秒以内的短片停在起点不算完成，避免一进页面就标记播完
        assertFalse(PlayProgress.isCompleted(0L, 5_000L))
        assertFalse(PlayProgress.isCompleted(0L, 100_000L))
        assertTrue(PlayProgress.isCompleted(1L, 5_000L))
    }

    @Test
    fun positionAtOrBeyondDurationIsCompleted() {
        assertTrue(PlayProgress.isCompleted(100_000L, 100_000L))
        assertTrue(PlayProgress.isCompleted(150_000L, 100_000L))
    }

    @Test
    fun unknownOrNegativeDurationIsNeverCompletedByThreshold() {
        assertFalse(PlayProgress.isCompleted(500_000L, 0L))
        assertFalse(PlayProgress.isCompleted(500_000L, -1L))
        assertFalse(PlayProgress.isCompleted(0L, 0L))
        assertFalse(PlayProgress.isCompleted(-5L, 100_000L))
    }

    // ---- 续播决策 ----

    @Test
    fun sameEpisodeUnfinishedRecordResumesFromSavedPosition() {
        val saved = record(positionMs = 120_000L)

        assertEquals(120_000L, PlayProgress.resumePositionMs(saved, 0, "第01集"))
    }

    @Test
    fun completedRecordNeverResumes() {
        val saved = record(positionMs = 120_000L, completed = true)

        assertEquals(0L, PlayProgress.resumePositionMs(saved, 0, "第01集"))
    }

    @Test
    fun differentEpisodeIndexOrNameStartsFromZero() {
        val saved = record(episodeIndex = 0, episodeName = "第01集", positionMs = 120_000L)

        assertEquals(0L, PlayProgress.resumePositionMs(saved, 1, "第01集"))
        assertEquals(0L, PlayProgress.resumePositionMs(saved, 1, "第02集"))
        // 同下标但集名不同也算不同集（例如详情换了源或线路的集命名）
        assertEquals(0L, PlayProgress.resumePositionMs(saved, 0, "正片"))
        // 集下标未知视为无法确认同一集
        assertEquals(0L, PlayProgress.resumePositionMs(saved, null, "第01集"))
    }

    @Test
    fun sameNamedEpisodeOnAnotherLineStillCountsAsSameEpisode() {
        val saved = record(lineIndex = 1, lineName = "线路2", positionMs = 120_000L)

        assertEquals(120_000L, PlayProgress.resumePositionMs(saved, 0, "第01集"))
    }

    @Test
    fun blankSavedEpisodeNameFallsBackToEpisodeIndex() {
        val blankName = record(episodeName = "", positionMs = 120_000L)
        assertEquals(120_000L, PlayProgress.resumePositionMs(blankName, 0, "第01集"))
        assertEquals(0L, PlayProgress.resumePositionMs(blankName, 1, "第02集"))

        // 当前集名缺失（旧/脏数据）时同样以下标判断
        val named = record(positionMs = 120_000L)
        assertEquals(120_000L, PlayProgress.resumePositionMs(named, 0, null))
    }

    @Test
    fun zeroOrNegativePositionAndMissingRecordDoNotResume() {
        assertEquals(0L, PlayProgress.resumePositionMs(null, 0, "第01集"))
        assertEquals(0L, PlayProgress.resumePositionMs(record(positionMs = 0L), 0, "第01集"))
        assertEquals(0L, PlayProgress.resumePositionMs(record(positionMs = -10L), 0, "第01集"))
        // 记录键为空也无法匹配
        assertEquals(0L, PlayProgress.resumePositionMs(record(sourceApi = " "), 0, "第01集"))
    }

    @Test
    fun resumePositionIsClampedToKnownDurationAndDropsIfAlreadyInCompletionRange() {
        // 已知时长 100 秒：位置 120 秒收敛到 100 秒，已属于完成范围 → 从头播放
        assertEquals(0L, PlayProgress.resumePositionMs(record(positionMs = 120_000L, durationMs = 100_000L), 0, "第01集"))

        // 位置 50 秒、已知时长 100 秒：保留 50 秒
        assertEquals(
            50_000L,
            PlayProgress.resumePositionMs(record(positionMs = 50_000L, durationMs = 100_000L), 0, "第01集"),
        )

        // 记录没有时长但外部已知时长：超出时长的旧位置收敛后若落在完成范围则从头
        assertEquals(0L, PlayProgress.resumePositionMs(record(positionMs = 500_000L, durationMs = 0L), 0, "第01集", 100_000L))
        assertEquals(50_000L, PlayProgress.resumePositionMs(record(positionMs = 50_000L, durationMs = 0L), 0, "第01集", 100_000L))

        // 旧记录未标完成但位置已达阈值：防御性从头播放
        assertEquals(0L, PlayProgress.resumePositionMs(record(positionMs = 3_500_000L), 0, "第01集"))
    }

    @Test
    fun findRecordMatchesUniqueKeyOnly() {
        val a = record(sourceApi = "api-a", vodId = "1", updatedAtMillis = 10L)
        val b = record(sourceApi = "api-b", vodId = "1", updatedAtMillis = 20L)
        val c = record(sourceApi = "api-a", vodId = "2", updatedAtMillis = 30L)
        val records = listOf(a, b, c)

        assertEquals(a, PlayProgress.findRecord(records, "api-a", "1"))
        assertEquals(b, PlayProgress.findRecord(records, "api-b", "1"))
        assertEquals(c, PlayProgress.findRecord(records, "api-a", "2"))
        assertNull(PlayProgress.findRecord(records, "api-c", "1"))
    }

    // ---- 记录构造 ----

    @Test
    fun progressBelowThresholdKeepsRecordUnfinishedAndCopiesMetadata() {
        val saved = PlayProgress.progressRecord(
            existing = null,
            position = position(lineIndex = 1, lineName = "线路2", episodeIndex = 2, episodeName = "第03集"),
            positionMs = 60_000L,
            durationMs = 100_000L,
            ended = false,
            nowMillis = 5_000L,
        )

        assertEquals("https://api.example.com", saved.sourceApi)
        assertEquals("vod-1", saved.vodId)
        assertEquals("测试影片", saved.title)
        assertEquals("https://img.example.com/1.jpg", saved.posterUrl)
        assertEquals("2024", saved.year)
        assertEquals("更新至10集", saved.remarks)
        assertEquals(1, saved.lineIndex)
        assertEquals("线路2", saved.lineName)
        assertEquals(2, saved.episodeIndex)
        assertEquals("第03集", saved.episodeName)
        assertEquals(60_000L, saved.positionMs)
        assertEquals(100_000L, saved.durationMs)
        assertFalse(saved.completed)
        assertEquals(5_000L, saved.updatedAtMillis)
    }

    @Test
    fun progressReachingThresholdMarksRecordCompleted() {
        val atTail = PlayProgress.progressRecord(null, position(), 90_000L, 100_000L, ended = false, nowMillis = 1L)
        val atRatio = PlayProgress.progressRecord(null, position(), 3_420_000L, 3_600_000L, ended = false, nowMillis = 1L)
        val below = PlayProgress.progressRecord(null, position(), 89_999L, 100_000L, ended = false, nowMillis = 1L)

        assertTrue(atTail.completed)
        assertTrue(atRatio.completed)
        assertFalse(below.completed)
    }

    @Test
    fun endedEventMarksCompletedEvenWhenDurationUnknown() {
        val saved = PlayProgress.progressRecord(
            existing = null,
            position = position(),
            positionMs = 42_000L,
            durationMs = 0L,
            ended = true,
            nowMillis = 1L,
        )

        assertTrue(saved.completed)
        assertEquals(42_000L, saved.positionMs)
        assertEquals(0L, saved.durationMs)
    }

    @Test
    fun endedEventSnapsPositionToKnownDuration() {
        val saved = PlayProgress.progressRecord(null, position(), 88_000L, 100_000L, ended = true, nowMillis = 1L)

        assertTrue(saved.completed)
        assertEquals(100_000L, saved.positionMs)
        assertEquals(100_000L, saved.durationMs)
    }

    @Test
    fun negativeValuesAreClampedAndPositionNeverExceedsDuration() {
        val saved = PlayProgress.progressRecord(
            existing = null,
            position = position(lineIndex = -1, episodeIndex = -2),
            positionMs = -300L,
            durationMs = -10L,
            ended = false,
            nowMillis = -5L,
        )

        assertEquals(0L, saved.positionMs)
        assertEquals(0L, saved.durationMs)
        assertEquals(0, saved.lineIndex)
        assertEquals(0, saved.episodeIndex)
        assertEquals(0L, saved.updatedAtMillis)

        val overflow = PlayProgress.progressRecord(null, position(), 150_000L, 100_000L, ended = false, nowMillis = 1L)
        assertEquals(100_000L, overflow.positionMs)
        assertTrue(overflow.completed)
    }

    @Test
    fun completedSameEpisodeAtZeroKeepsCompletedMarker() {
        val completed = record(positionMs = 100_000L, durationMs = 100_000L, completed = true)

        // 重新进入已播完的集但还没开始播放（位置 0、时长未知）：保留完成标记
        val kept = PlayProgress.progressRecord(completed, position(), 0L, 0L, ended = false, nowMillis = 2L)
        assertTrue(kept.completed)
        assertEquals(0L, kept.positionMs)

        // 一旦真正看了几秒（低于完成阈值）：清除完成标记，下次从该位置续播
        val resumed = PlayProgress.progressRecord(completed, position(), 5_000L, 100_000L, ended = false, nowMillis = 3L)
        assertFalse(resumed.completed)
        assertEquals(5_000L, resumed.positionMs)
    }

    @Test
    fun completedRecordForAnotherEpisodeDoesNotLeakCompletedToNewEpisode() {
        val completed = record(episodeIndex = 0, episodeName = "第01集", completed = true)

        val next = PlayProgress.progressRecord(
            existing = completed,
            position = position(episodeIndex = 1, episodeName = "第02集"),
            positionMs = 0L,
            durationMs = 0L,
            ended = false,
            nowMillis = 4L,
        )

        assertFalse(next.completed)
        assertEquals(1, next.episodeIndex)
        assertEquals("第02集", next.episodeName)
    }

    @Test
    fun resetRecordStartsNewEpisodeFromZeroWithoutCompletedMarker() {
        val reset = PlayProgress.resetRecord(
            position(lineIndex = 1, lineName = "线路2", episodeIndex = 2, episodeName = "第03集"),
            nowMillis = 9_000L,
        )

        assertEquals(1, reset.lineIndex)
        assertEquals("线路2", reset.lineName)
        assertEquals(2, reset.episodeIndex)
        assertEquals("第03集", reset.episodeName)
        assertEquals(0L, reset.positionMs)
        assertEquals(0L, reset.durationMs)
        assertFalse(reset.completed)
        assertEquals(9_000L, reset.updatedAtMillis)
    }

    // ---- 单影片单记录 ----

    @Test
    fun withRecordReplacesSameKeyAndKeepsOtherMovies() {
        val aOld = record(sourceApi = "api-a", vodId = "1", updatedAtMillis = 1L)
        val b = record(sourceApi = "api-b", vodId = "1", updatedAtMillis = 2L)
        val aNew = record(sourceApi = "api-a", vodId = "1", positionMs = 77_000L, updatedAtMillis = 3L)

        val updated = PlayProgress.withRecord(listOf(aOld, b), aNew)

        assertEquals(listOf(aNew, b), updated)
        assertEquals(2, updated.size)
        assertEquals(1, updated.count { it.sourceApi == "api-a" && it.vodId == "1" })
    }

    @Test
    fun sameContentComparisonIgnoresUpdatedAt() {
        val first = record(updatedAtMillis = 1L)
        val second = record(updatedAtMillis = 2L)
        val moved = record(positionMs = 120_001L, updatedAtMillis = 2L)

        assertTrue(second.sameContentAs(first))
        assertFalse(moved.sameContentAs(first))
        assertFalse(second.sameContentAs(null))
    }
}
