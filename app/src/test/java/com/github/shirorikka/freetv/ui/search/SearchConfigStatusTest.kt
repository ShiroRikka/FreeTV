package com.github.shirorikka.freetv.ui.search

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.config.SourceConfig
import com.github.shirorikka.freetv.ui.config.ConfigUiState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 搜索首屏播放源配置状态映射（issue #28）：
 * 有已启用源即可搜索；否则按 错误 > 有配置但无启用源 > 加载中 给出对应引导。
 */
class SearchConfigStatusTest {

    private val config = SourceConfig(
        sources = listOf(
            PlaySource(
                name = "源A",
                api = "https://a.example/api.php/provide/vod",
                detail = null,
            ),
        ),
        cacheTimeSeconds = 0L,
    )

    @Test
    fun enabledSourcesMeanSearchIsReady() {
        assertEquals(
            SearchConfigStatus.Ready,
            resolveSearchConfigStatus(ConfigUiState(config = config), enabledSourceCount = 1),
        )
        // 刷新期间（loading 且保留旧配置）只要仍有启用源也可搜索
        assertEquals(
            SearchConfigStatus.Ready,
            resolveSearchConfigStatus(ConfigUiState(config = config, loading = true), enabledSourceCount = 1),
        )
    }

    @Test
    fun initialOrLoadingWithoutConfigShowsLoadingGuidance() {
        assertEquals(
            SearchConfigStatus.Loading,
            resolveSearchConfigStatus(ConfigUiState(), enabledSourceCount = 0),
        )
        assertEquals(
            SearchConfigStatus.Loading,
            resolveSearchConfigStatus(ConfigUiState(loading = true), enabledSourceCount = 0),
        )
    }

    @Test
    fun configErrorWithoutEnabledSourcesShowsErrorGuidance() {
        assertEquals(
            SearchConfigStatus.Error,
            resolveSearchConfigStatus(
                ConfigUiState(error = IllegalStateException("boom")),
                enabledSourceCount = 0,
            ),
        )
    }

    @Test
    fun loadedConfigWithoutEnabledSourcesShowsNoSourcesGuidance() {
        assertEquals(
            SearchConfigStatus.NoSources,
            resolveSearchConfigStatus(ConfigUiState(config = config), enabledSourceCount = 0),
        )
    }

    @Test
    fun errorTakesPrecedenceWhenNoSourcesAreEnabled() {
        assertEquals(
            SearchConfigStatus.Error,
            resolveSearchConfigStatus(
                ConfigUiState(config = config, error = IllegalStateException("boom")),
                enabledSourceCount = 0,
            ),
        )
    }
}
