package com.github.shirorikka.freetv.ui.search

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.search.SearchAggregate
import com.github.shirorikka.freetv.data.search.SearchRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 搜索页 UI 状态。 */
data class SearchUiState(
    val keyword: String = "",
    val searching: Boolean = false,
    /** 最近一次搜索的聚合快照；null 表示尚未搜索过。 */
    val aggregate: SearchAggregate? = null,
    /** 按播放源过滤：选中的源名；null 表示全部源。 */
    val sourceFilter: String? = null,
)

/**
 * 搜索页 UI 状态持有者：把用户动作（发起搜索、按源过滤）翻译成
 * [SearchRepository] 调用，并暴露可观察状态。播放源列表经 [sourcesProvider]
 * 从已加载的播放源配置实时读取。
 */
class SearchController(
    private val repository: SearchRepository,
    private val sourcesProvider: () -> List<PlaySource>,
) {
    // 控制器与应用同生命周期（进程级），无需取消。
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    /** 对当前配置的全部播放源并发搜索 [keyword]；重复搜索取消上一次。 */
    fun search(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        searchJob?.cancel()
        _state.update { it.copy(keyword = trimmed, searching = true, sourceFilter = null) }
        searchJob = scope.launch {
            val aggregate = repository.search(sourcesProvider(), trimmed)
            // collect 到最后一个快照；中间快照用于进度展示
            aggregate.collect { snapshot ->
                _state.update { it.copy(aggregate = snapshot) }
            }
            _state.update { it.copy(searching = false) }
        }
    }

    /** 按播放源过滤结果；传 null 恢复全部源。源不在当前结果中时自动恢复全部。 */
    fun setSourceFilter(sourceName: String?) {
        _state.update { state ->
            val valid = sourceName != null &&
                state.aggregate?.groups?.any { it.source.name == sourceName } == true
            state.copy(sourceFilter = if (valid) sourceName else null)
        }
    }
}