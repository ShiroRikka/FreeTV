package com.github.shirorikka.takanashi.data.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索聚合模型测试：单源结果的成功/失败不变量，以及单源重试后
 * 用新结果原位替换聚合快照中的该源条目（其余源与进度字段不变）。
 */
class SearchAggregateTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")

    private fun movie(title: String) = SearchMovie(title = title, posterUrl = null, episodeCount = 1)

    @Test
    fun failedResultCarriesReasonAndNoMoviesWhileSuccessHasNoReason() {
        val failed = SourceSearchResult.failed(sourceA, SourceFailureReason.Timeout)
        assertTrue(failed.failed)
        assertEquals(SourceFailureReason.Timeout, failed.failureReason)
        assertTrue(failed.movies.isEmpty())

        val ok = SourceSearchResult(source = sourceA, movies = listOf(movie("影片")))
        assertFalse(ok.failed)
        assertNull(ok.failureReason)
    }

    @Test
    fun withSourceResultReplacesOnlyTheMatchingGroupInPlace() {
        val failedA = SourceSearchResult.failed(sourceA, SourceFailureReason.NetworkError)
        val okB = SourceSearchResult(source = sourceB, movies = listOf(movie("B影片")))
        val aggregate = SearchAggregate(groups = listOf(failedA, okB), completed = 2, total = 2)

        val recoveredA = SourceSearchResult(source = sourceA, movies = listOf(movie("A影片")))
        val updated = aggregate.withSourceResult(recoveredA)

        // 原位替换：顺序、其他源、进度字段都不变
        assertEquals(listOf(recoveredA, okB), updated.groups)
        assertEquals(2, updated.completed)
        assertEquals(2, updated.total)
        assertTrue(updated.finished)
        // 原快照不可变
        assertEquals(listOf(failedA, okB), aggregate.groups)
        assertEquals(listOf(failedA), aggregate.failedGroups)
        assertTrue(updated.failedGroups.isEmpty())
    }

    @Test
    fun withSourceResultKeepsUnknownSourceSnapshotUnchanged() {
        val okA = SourceSearchResult(source = sourceA, movies = listOf(movie("A影片")))
        val aggregate = SearchAggregate(groups = listOf(okA), completed = 1, total = 1)

        val unknown = SourceSearchResult(source = sourceB, movies = listOf(movie("B影片")))
        val updated = aggregate.withSourceResult(unknown)

        assertEquals(aggregate, updated)
    }
}
