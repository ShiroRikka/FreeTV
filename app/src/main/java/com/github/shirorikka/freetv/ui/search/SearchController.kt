package com.github.shirorikka.freetv.ui.search

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.search.AggregatedMovie
import com.github.shirorikka.freetv.data.search.SearchAggregate
import com.github.shirorikka.freetv.data.search.SearchAggregation
import com.github.shirorikka.freetv.data.search.SearchRepository
import com.github.shirorikka.freetv.data.search.SourceSearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** 搜索页 UI 状态。 */
data class SearchUiState(
    val searching: Boolean = false,
    /** 最近一次搜索的聚合快照；null 表示尚未搜索过。 */
    val aggregate: SearchAggregate? = null,
    /** 按播放源过滤：选中的播放源；null 表示全部源。 */
    val sourceFilter: PlaySource? = null,
    /** 正在单源重试中的失败源（不影响其他源结果与进度）。 */
    val retryingSources: Set<PlaySource> = emptySet(),
    /** 本次搜索的播放源配置顺序（决定聚合卡片字段合并优先级与默认源并列取舍）。 */
    val sources: List<PlaySource> = emptyList(),
) {
    /** 当前失败源（"失败 N"汇总与展开面板的数据源）。 */
    val failedSources: List<SourceSearchResult>
        get() = aggregate?.failedGroups.orEmpty()

    /**
     * 跨源聚合后的海报卡片网格数据（issue #22）：同片多源合并为一张；
     * 选中 [sourceFilter] 时只保留含该源结果的卡片（卡片内容仍为完整合并结果）。
     */
    val aggregatedMovies: List<AggregatedMovie>
        get() = SearchAggregation.aggregate(
            groups = aggregate?.groups.orEmpty(),
            sourceOrder = sources,
            sourceFilter = sourceFilter,
        )
}

/**
 * 搜索页 UI 状态持有者：把用户动作（发起搜索、按源过滤、单源重试）翻译成
 * [SearchRepository] 调用，并暴露可观察状态。播放源列表经 [sourcesProvider]
 * 从已加载的播放源配置实时读取。
 *
 * @param scope 控制器与应用同生命周期（进程级），无需取消；测试可注入确定性的调度器。
 */
class SearchController(
    private val repository: SearchRepository,
    private val sourcesProvider: () -> List<PlaySource>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private val retryJobs = ConcurrentHashMap<PlaySource, Job>()

    /** 最近一次搜索的关键词（单源重试沿用）与当前搜索代次：新搜索使旧搜索/旧重试的结果全部失效。 */
    @Volatile
    private var lastKeyword: String = ""
    private val searchGeneration = AtomicLong(0)

    /**
     * 对当前配置的全部播放源并发搜索 [keyword]；重复搜索取消上一次。
     * 新搜索立即清空过滤与失败/重试状态，并展示"已返回 0/N 源"的进度快照。
     */
    fun search(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        val sources = sourcesProvider()
        lastKeyword = trimmed
        val token = searchGeneration.incrementAndGet()
        searchJob?.cancel()
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()
        _state.value = SearchUiState(
            searching = true,
            aggregate = SearchAggregate(
                groups = emptyList(),
                completed = 0,
                total = sources.size,
            ),
            sourceFilter = null,
            retryingSources = emptySet(),
            sources = sources,
        )
        searchJob = scope.launch {
            val aggregate = repository.search(sources, trimmed)
            // 收集到最后一个快照；中间快照用于进度展示
            aggregate.collect { snapshot ->
                _state.update { state ->
                    if (token != searchGeneration.get()) state
                    else state.copy(aggregate = snapshot)
                }
            }
            _state.update { state ->
                if (token != searchGeneration.get()) state
                else state.copy(searching = false)
            }
        }
    }

    /**
     * 单源重试：只重新请求该失败源的第 1 页（关键词沿用本次搜索），不触碰其他源的
     * 结果与进度。成功后用该源新结果原位替换聚合快照中的条目并刷新过滤有效性；
     * 仍失败则保留失败标记（可能更新原因）；重试在途时该源进入 [SearchUiState.retryingSources]。
     *
     * 忽略：尚未搜索、搜索进行中、该源不在当前失败列表、或该源已在重试中。
     * 新搜索会取消所有在途重试并使其迟到结果失效。
     */
    fun retrySource(source: PlaySource) {
        val current = _state.value
        if (current.searching) return
        val aggregate = current.aggregate ?: return
        if (aggregate.groups.none { it.source == source && it.failed }) return
        if (source in current.retryingSources) return
        val keyword = lastKeyword
        if (keyword.isBlank()) return
        val token = searchGeneration.get()
        _state.update { it.copy(retryingSources = it.retryingSources + source) }
        val job = scope.launch {
            val result = repository.querySource(source, keyword)
            applyRetryResult(source, result, token)
        }
        retryJobs[source] = job
        job.invokeOnCompletion { retryJobs.remove(source, job) }
    }

    /** 按播放源过滤结果；传 null 恢复全部源。失败或无结果的源不可选，源不在当前可过滤结果中时自动恢复全部。 */
    fun setSourceFilter(source: PlaySource?) {
        _state.update { state ->
            val valid = source != null &&
                state.aggregate?.groups?.any {
                    !it.failed && it.movies.isNotEmpty() && it.source == source
                } == true
            state.copy(sourceFilter = if (valid) source else null)
        }
    }

    /** 把单源重试结果合并进当前快照；代次已过期（期间发起过新搜索）时直接忽略。 */
    private fun applyRetryResult(source: PlaySource, result: SourceSearchResult, token: Long) {
        _state.update { state ->
            if (token != searchGeneration.get()) return@update state
            val aggregate = state.aggregate ?: return@update state.copy(
                retryingSources = state.retryingSources - source,
            )
            val updated = aggregate.withSourceResult(result)
            val filter = state.sourceFilter?.takeIf { selected ->
                updated.groups.any { !it.failed && it.movies.isNotEmpty() && it.source == selected }
            }
            state.copy(
                aggregate = updated,
                sourceFilter = filter,
                retryingSources = state.retryingSources - source,
            )
        }
    }
}
