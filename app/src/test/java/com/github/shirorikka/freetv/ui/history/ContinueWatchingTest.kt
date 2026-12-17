package com.github.shirorikka.freetv.ui.history

import com.github.shirorikka.freetv.data.user.PlayRecord
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * “继续观看”筛选与排序纯函数测试（issue #37）：只保留唯一键有效、未看完且位置 > 0 的记录，
 * 按最近观看时间倒序（相同时间保持原有顺序）；已看完、未开始（位置为 0 或负）与脏记录都不出现。
 */
class ContinueWatchingTest {

    private fun record(
        sourceApi: String = "https://a.example/api.php/provide/vod",
        vodId: String = "1",
        title: String = "影片",
        positionMs: Long = 120_000L,
        completed: Boolean = false,
        updatedAtMillis: Long = 100L,
    ) = PlayRecord(
        sourceApi = sourceApi,
        vodId = vodId,
        title = title,
        lineIndex = 0,
        lineName = "线路1",
        episodeIndex = 1,
        episodeName = "第02集",
        positionMs = positionMs,
        durationMs = 1_000_000L,
        completed = completed,
        updatedAtMillis = updatedAtMillis,
    )

    @Test
    fun excludesCompletedZeroAndNegativePositionRecords() {
        val inProgress = record(vodId = "1", title = "看到一半", positionMs = 60_000L)
        val completed = record(vodId = "2", title = "已看完", completed = true)
        val notStarted = record(vodId = "3", title = "未开始", positionMs = 0L)
        val negative = record(vodId = "4", title = "负进度", positionMs = -1_000L)

        val result = continueWatching(listOf(completed, notStarted, inProgress, negative))

        assertEquals(listOf(inProgress), result)
    }

    @Test
    fun excludesRecordsWithBlankKeys() {
        val valid = record(sourceApi = " https://a ", vodId = " 1 ", title = "有效")
        val blankApi = record(sourceApi = " ", vodId = "2", title = "空源")
        val blankVod = record(sourceApi = "https://a", vodId = "", title = "空片")

        val result = continueWatching(listOf(blankApi, valid, blankVod))

        assertEquals(listOf(valid), result)
    }

    @Test
    fun sortsByUpdatedAtDescendingAndKeepsOriginalOrderForTies() {
        val oldest = record(vodId = "1", title = "最早", updatedAtMillis = 100L)
        val newerFirst = record(vodId = "2", title = "较新先", updatedAtMillis = 300L)
        val newerSecond = record(vodId = "3", title = "较新后", updatedAtMillis = 300L)
        val middle = record(vodId = "4", title = "中间", updatedAtMillis = 200L)

        val result = continueWatching(listOf(oldest, newerFirst, middle, newerSecond))

        assertEquals(listOf("较新先", "较新后", "中间", "最早"), result.map { it.title })
    }

    @Test
    fun returnsEmptyListWhenNothingIsContinuable() {
        val records = listOf(
            record(vodId = "1", completed = true),
            record(vodId = "2", positionMs = 0L),
        )

        assertEquals(emptyList<PlayRecord>(), continueWatching(records))
    }
}
