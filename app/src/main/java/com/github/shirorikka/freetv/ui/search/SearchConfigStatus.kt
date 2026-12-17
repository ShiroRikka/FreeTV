package com.github.shirorikka.freetv.ui.search

import com.github.shirorikka.freetv.ui.config.ConfigUiState

/**
 * 搜索首屏播放源配置状态（issue #28）：决定首屏给出哪种引导。
 */
enum class SearchConfigStatus {
    /** 配置尚未加载完成（或首次冷启动尚未开始），展示加载中引导。 */
    Loading,

    /** 配置已加载但没有可用的启用播放源（配置为空或全部被禁用），引导前往“我的”。 */
    NoSources,

    /** 播放源配置加载失败且没有可用源，展示错误引导、重试与前往“我的”入口。 */
    Error,

    /** 至少有一个已启用播放源，可以发起搜索。 */
    Ready,
}

/**
 * 计算搜索首屏的配置状态：有已启用源即可搜索；否则错误优先于“无启用源”，
 * 配置未就绪（config 与 error 均为空）视为加载中。
 */
fun resolveSearchConfigStatus(
    config: ConfigUiState,
    enabledSourceCount: Int,
): SearchConfigStatus = when {
    enabledSourceCount > 0 -> SearchConfigStatus.Ready
    config.error != null -> SearchConfigStatus.Error
    config.config != null -> SearchConfigStatus.NoSources
    else -> SearchConfigStatus.Loading
}
