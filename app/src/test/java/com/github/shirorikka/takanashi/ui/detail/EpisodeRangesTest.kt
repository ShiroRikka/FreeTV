package com.github.shirorikka.takanashi.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [episodeRanges] 的行为测试：详情页选集网格按每 50 集分段，
 * 覆盖 0 集、不足一页、恰好整页/整两页、100+ 集与最后一页不满的情况。
 */
class EpisodeRangesTest {

    @Test
    fun noEpisodesHasNoRanges() {
        assertTrue(episodeRanges(0).isEmpty())
    }

    @Test
    fun episodesWithinSinglePageFormOneRange() {
        assertEquals(listOf(EpisodeRange(0, 1)), episodeRanges(1))
        assertEquals(listOf(EpisodeRange(0, 12)), episodeRanges(12))
        assertEquals(listOf(EpisodeRange(0, 50)), episodeRanges(50))
    }

    @Test
    fun exactPageBoundariesDoNotCreateEmptyTrailingRange() {
        assertEquals(
            listOf(EpisodeRange(0, 50), EpisodeRange(50, 100)),
            episodeRanges(100),
        )
        assertEquals(
            listOf(EpisodeRange(0, 50), EpisodeRange(50, 100), EpisodeRange(100, 150)),
            episodeRanges(150),
        )
    }

    @Test
    fun oneEpisodeOverPageSizeStartsSecondRange() {
        assertEquals(
            listOf(EpisodeRange(0, 50), EpisodeRange(50, 51)),
            episodeRanges(51),
        )
    }

    @Test
    fun longSeriesOfHundredPlusEpisodesSplitsIntoPartialLastRange() {
        // 204 集常见于连载动漫：前 4 页各 50 集，最后一页 4 集
        assertEquals(
            listOf(
                EpisodeRange(0, 50),
                EpisodeRange(50, 100),
                EpisodeRange(100, 150),
                EpisodeRange(150, 200),
                EpisodeRange(200, 204),
            ),
            episodeRanges(204),
        )
        assertEquals(
            listOf(EpisodeRange(0, 50), EpisodeRange(50, 100), EpisodeRange(100, 120)),
            episodeRanges(120),
        )
    }

    @Test
    fun rangesCoverEveryEpisodeExactlyOnceInOrder() {
        val total = 137
        val ranges = episodeRanges(total)
        assertEquals(total, ranges.sumOf { it.end - it.start })
        assertEquals(0, ranges.first().start)
        assertEquals(total, ranges.last().end)
        ranges.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
    }

    @Test
    fun customPageSizeIsHonored() {
        assertEquals(
            listOf(EpisodeRange(0, 30), EpisodeRange(30, 60), EpisodeRange(60, 65)),
            episodeRanges(65, pageSize = 30),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun nonPositivePageSizeIsRejected() {
        episodeRanges(10, pageSize = 0)
    }
}
