package com.github.shirorikka.freetv.ui.search

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.search.AggregatedMovie
import com.github.shirorikka.freetv.data.search.SearchAggregate
import com.github.shirorikka.freetv.data.search.SearchAggregation
import com.github.shirorikka.freetv.data.search.SearchRelevance
import com.github.shirorikka.freetv.data.search.SearchRepository
import com.github.shirorikka.freetv.data.search.SourceSearchResult
import com.github.shirorikka.freetv.data.user.InMemoryUserDataStore
import com.github.shirorikka.freetv.data.user.UserData
import com.github.shirorikka.freetv.data.user.UserDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Year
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
    /** 最近一次搜索的关键词（去首尾空白）；尚未搜索时为空串。用于相关性评分与精确匹配过滤。 */
    val keyword: String = "",
    /** 精确匹配开关（issue #23）：开启时 [visibleMovies] 只保留规整标题包含规整查询的卡片；默认开启。 */
    val exactMatchEnabled: Boolean = UserData.DEFAULT_EXACT_MATCH_ENABLED,
    /** 本次搜索用于“近 N 年”加分的基准年份。 */
    val currentYear: Int = Year.now().value,
) {
    /** 当前失败源（"失败 N"汇总与展开面板的数据源）。 */
    val failedSources: List<SourceSearchResult>
        get() = aggregate?.failedGroups.orEmpty()

    /**
     * 跨源聚合后的海报卡片网格数据（issue #22）：同片多源合并为一张；
     * 选中 [sourceFilter] 时只保留含该源结果的卡片（卡片内容仍为完整合并结果）。
     * 顺序为聚合首次出现顺序，不含相关性排序与精确匹配过滤（见 [visibleMovies]）。
     */
    val aggregatedMovies: List<AggregatedMovie>
        get() = SearchAggregation.aggregate(
            groups = aggregate?.groups.orEmpty(),
            sourceOrder = sources,
            sourceFilter = sourceFilter,
        )

    /**
     * 实际展示的卡片（issue #23）：在 [aggregatedMovies] 基础上按 [keyword] 与
     * [currentYear] 做相关性评分排序（分数降序 → 年份降序 → 规整标题升序，稳定排序），
     * 并在 [exactMatchEnabled] 开启时只保留规整标题包含规整查询的条目。
     */
    val visibleMovies: List<AggregatedMovie>
        get() = SearchRelevance.sortAndFilter(
            movies = aggregatedMovies,
            query = keyword,
            exactMatch = exactMatchEnabled,
            currentYear = currentYear,
        )
}

/**
 * 搜索页 UI 状态持有者：把用户动作（发起搜索、按源过滤、单源重试、切换精确匹配）翻译成
 * [SearchRepository] / [UserDataStore] 调用，并暴露可观察状态。播放源列表经 [sourcesProvider]
 * 从已加载的播放源配置实时读取。
 *
 * @param scope 控制器与应用同生命周期（进程级），无需取消；测试可注入确定性的调度器。
 * @param userDataStore 精确匹配开关的持久化存储（默认内存实现，仅测试/预览用）；
 *   生产由 MainActivity 注入全应用共享的 [UserDataStore]，并在启动时调用 [start]。
 * @param currentYearProvider 相关性评分“近 N 年”加分的基准年份，默认当前年份。
 */
class SearchController(
    private val repository: SearchRepository,
    private val sourcesProvider: () -> List<PlaySource>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val userDataStore: UserDataStore = InMemoryUserDataStore(),
    private val currentYearProvider: () -> Int = { Year.now().value },
) {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private val retryJobs = ConcurrentHashMap<PlaySource, Job>()
    private val persistMutex = Mutex()

    /** 当前搜索代次：新搜索使旧搜索/旧重试的结果全部失效。 */
    private val searchGeneration = AtomicLong(0)

    private var started = false
    private var userChoseExactMatch = false

    /**
     * 冷启动读取已保存的精确匹配开关；读取完成前按默认开启展示。
     * 重复调用无副作用；读取失败时保持默认。
     */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            val stored = try {
                userDataStore.read().exactMatchEnabled
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                UserData.DEFAULT_EXACT_MATCH_ENABLED
            }
            // 读取期间用户已手动切换：迟到的旧值不能覆盖新选择
            if (!userChoseExactMatch) {
                _state.update { it.copy(exactMatchEnabled = stored) }
            }
        }
    }

    /**
     * 切换精确匹配开关：立即生效并异步持久化到 [UserDataStore]。
     * 持久化按调用顺序串行执行且总是写回最新选择；写入失败不撤销本次会话已生效的选择。
     */
    fun setExactMatchEnabled(enabled: Boolean) {
        userChoseExactMatch = true
        _state.update { it.copy(exactMatchEnabled = enabled) }
        scope.launch {
            persistMutex.withLock {
                // 快速连续切换时只写回最新选择，避免较早的写入晚到覆盖新值
                val desired = _state.value.exactMatchEnabled
                try {
                    userDataStore.update { it.copy(exactMatchEnabled = desired) }
                } catch (cause: CancellationException) {
                    throw cause
                } catch (cause: Exception) {
                    // 持久化失败不撤销本次会话已生效的选择；下次启动回退到上次成功保存的值
                }
            }
        }
    }

    /**
     * 对当前配置的全部播放源并发搜索 [keyword]；重复搜索取消上一次。
     * 新搜索立即清空过滤与失败/重试状态，并展示"已返回 0/N 源"的进度快照；
     * 精确匹配开关沿用当前用户选择，关键词更新为新查询。
     */
    fun search(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        val sources = sourcesProvider()
        val token = searchGeneration.incrementAndGet()
        searchJob?.cancel()
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()
        val previous = _state.value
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
            keyword = trimmed,
            exactMatchEnabled = previous.exactMatchEnabled,
            currentYear = currentYearProvider(),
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
        val keyword = current.keyword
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
