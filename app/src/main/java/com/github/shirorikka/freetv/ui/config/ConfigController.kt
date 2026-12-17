package com.github.shirorikka.freetv.ui.config

import com.github.shirorikka.freetv.data.config.ConfigLoadResult
import com.github.shirorikka.freetv.data.config.SourceConfig
import com.github.shirorikka.freetv.data.config.SourceConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 配置页与全局错误提示共用的 UI 状态。 */
data class ConfigUiState(
    val url: String = "",
    val loading: Boolean = false,
    val config: SourceConfig? = null,
    val fromCache: Boolean = false,
    val error: Throwable? = null,
)

/**
 * 播放源配置的 UI 状态持有者：把用户动作（冷启动加载、手动刷新、改 URL）
 * 翻译成 [SourceConfigRepository] 调用，并暴露可观察状态。
 */
class ConfigController(
    private val repository: SourceConfigRepository,
    // 控制器与应用同生命周期（进程级），无需取消；测试可注入确定性调度器。
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _state = MutableStateFlow(ConfigUiState())
    val state: StateFlow<ConfigUiState> = _state.asStateFlow()

    private var started = false

    /** 冷启动：按 cache_time 决定拉取或用缓存。重复调用无副作用。 */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            _state.update { it.copy(url = repository.currentUrl()) }
            perform { repository.load() }
        }
    }

    /** 设置页手动刷新：无视缓存强制拉取。 */
    fun refresh() {
        scope.launch { perform { repository.refresh() } }
    }

    /** 修改配置 URL 并立即生效（保存后强制刷新）。 */
    fun updateUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            repository.setUrl(trimmed)
            perform { repository.refresh() }
        }
    }

    private suspend fun perform(block: suspend () -> ConfigLoadResult) {
        _state.update { it.copy(loading = true, error = null) }
        when (val result = block()) {
            is ConfigLoadResult.Success -> _state.update {
                it.copy(
                    loading = false,
                    config = result.config,
                    fromCache = result.fromCache,
                    error = null,
                    url = repository.currentUrl(),
                )
            }
            is ConfigLoadResult.Failure -> _state.update {
                it.copy(loading = false, config = null, fromCache = false, error = result.cause)
            }
        }
    }
}