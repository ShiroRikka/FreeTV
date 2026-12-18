package com.github.shirorikka.takanashi.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 封面失败回退状态机（ADR-0004）：按主封面 + 其他源封面去重保序；失败依次切换候选；
 * 全部候选失败后延迟 2 秒重试主封面一次；仍失败或没有候选时显示占位图。
 */
class PosterFallbackStateTest {

    @Test
    fun candidatesKeepPrimaryFirstDeduplicateAndDropBlanks() {
        val state = PosterFallbackState(
            posterUrl = " https://a.example/p.jpg ",
            fallbackPosterUrls = listOf(
                "",
                "https://a.example/p.jpg",
                "https://b.example/p.jpg",
                "   ",
                "https://b.example/p.jpg",
                "https://c.example/p.jpg",
            ),
        )

        assertEquals("https://a.example/p.jpg", state.currentUrl)
        assertEquals(PosterErrorDecision.SwitchTo("https://b.example/p.jpg"), state.onError())
        assertEquals("https://b.example/p.jpg", state.currentUrl)
        assertEquals(PosterErrorDecision.SwitchTo("https://c.example/p.jpg"), state.onError())
        assertEquals("https://c.example/p.jpg", state.currentUrl)
        assertEquals(
            PosterErrorDecision.RetryAfterDelay("https://a.example/p.jpg", 2_000L),
            state.onError(),
        )
        state.beginRetry()
        assertEquals("https://a.example/p.jpg", state.currentUrl)
        assertEquals(PosterErrorDecision.ShowPlaceholder, state.onError())
    }

    @Test
    fun noPosterShowsPlaceholderImmediately() {
        val state = PosterFallbackState(null, listOf("", "  "))

        assertNull(state.currentUrl)
        assertEquals(PosterErrorDecision.ShowPlaceholder, state.onError())
    }

    @Test
    fun singlePosterRetriesOnceAfterDelayThenGivesUp() {
        val state = PosterFallbackState("https://a.example/p.jpg")

        assertEquals(
            PosterErrorDecision.RetryAfterDelay("https://a.example/p.jpg", 2_000L),
            state.onError(),
        )
        assertTrue(state.currentUrl == "https://a.example/p.jpg")
        state.beginRetry()
        assertEquals("https://a.example/p.jpg", state.currentUrl)
        assertEquals(PosterErrorDecision.ShowPlaceholder, state.onError())
    }

    @Test
    fun retryDelayIsConfigurableForCallers() {
        val state = PosterFallbackState("https://a.example/p.jpg", retryDelayMillis = 500L)

        assertEquals(
            PosterErrorDecision.RetryAfterDelay("https://a.example/p.jpg", 500L),
            state.onError(),
        )
    }
}
