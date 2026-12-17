package com.github.shirorikka.freetv.ui.detail

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.detail.DetailRepository
import com.github.shirorikka.freetv.data.detail.MovieDetail
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.data.search.MovieSourceCandidate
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

/**
 * 详情页可切换的一个播放源：主源（[isPrimary] 为 true）或聚合搜索交接的同片候选。
 *
 * @param source 播放源。
 * @param vodId 该源上的影片 id。
 * @param episodeCount 候选卡片携带的集数（仅展示用）；主源未知时为 null。
 */
data class DetailSourceOption(
    val source: PlaySource,
    val vodId: String,
    val episodeCount: Int? = null,
    val isPrimary: Boolean = false,
)

/**
 * 详情页 UI 状态。
 *
 * @param loading 正在拉取当前选中源的详情。
 * @param detail 当前选中源已拉取到的详情（含切换回已加载源时的缓存）；null 表示当前源尚未成功拉取。
 * @param error 当前选中源拉取失败；UI 显示错误引导与重试入口，其他已加载源不受影响。
 * @param selectedLineIndex 当前线路 Tab 下标。
 * @param selectedEpisodeIndex 当前线路内高亮的集下标；详情加载/切换源成功后重置为第 0 集，
 *   切换线路时按同名集保持（找不到同名集退回新线路第 0 集），无可播放线路时为 null。
 * @param candidates 从聚合搜索卡片带入的同片其他源候选（按播放源配置顺序；从收藏/进程重建等
 *   无候选入口打开时为空，仅主源可用）。
 * @param sources 详情页可切换的全部源：主源在首位，其后为去重后的候选（按 `source.api + vodId`）。
 * @param selectedSource 当前选中的播放源。
 * @param selectedVodId 当前选中源上的影片 id。
 */
data class DetailUiState(
    val loading: Boolean = false,
    val detail: MovieDetail? = null,
    val error: Boolean = false,
    val selectedLineIndex: Int = 0,
    val selectedEpisodeIndex: Int? = null,
    val candidates: List<MovieSourceCandidate> = emptyList(),
    val sources: List<DetailSourceOption> = emptyList(),
    val selectedSource: PlaySource? = null,
    val selectedVodId: String? = null,
) {
    /** 当前线路；无可播放线路时为 null。 */
    val selectedLine: PlayLine? get() = detail?.lines?.getOrNull(selectedLineIndex)

    /** 当前选中的源条目；[DetailController.failOpen] 进入错误态后为 null。 */
    val selectedSourceOption: DetailSourceOption?
        get() = sources.firstOrNull { it.matches(selectedSource, selectedVodId) }

    /** 是否存在可切换的其他源（有候选时为 true；无候选仅主源时为 false）。 */
    val canSwitchSource: Boolean get() = sources.size > 1

    /** 当前状态是否正选中 [source] 上 [vodId] 的影片。 */
    fun isShowing(source: PlaySource, vodId: String): Boolean =
        selectedSource?.api == source.api && selectedVodId == vodId

    /**
     * 当前状态是否对应路由主目标（[sourceApi], [vodId]）：按 [sources] 中的主源判定。
     * 详情内切到候选源后主源仍在 [sources] 首位，因此返回原路由仍匹配（不重复 open）。
     */
    fun matchesRoute(sourceApi: String, vodId: String): Boolean {
        val primary = sources.firstOrNull { it.isPrimary } ?: return false
        return primary.source.api == sourceApi && primary.vodId == vodId
    }
}

/** 源条目是否匹配给定播放源与影片 id（按 `source.api + vodId` 判定）。 */
fun DetailSourceOption.matches(source: PlaySource?, vodId: String?): Boolean =
    source != null && this.source.api == source.api && this.vodId == vodId

/**
 * 详情页状态持有者：把"打开某部影片""切换/重试播放源""切换线路 Tab"翻译成
 * [DetailRepository] 调用与状态变化。切换源时取消上一请求并重新拉取该源详情，
 * 成功后重置到第 0 条线路第 0 集；失败只置当前源错误，其他已加载源保留在缓存中可切回。
 *
 * 与进程同生命周期（控制器在应用级创建），无 DI 框架。
 */
class DetailController(
    private val repository: DetailRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    /** 每次发起新加载（open/切换/重试/failOpen）自增：旧请求即使迟到返回也不得覆盖新选择。 */
    private var loadGeneration = 0L

    /**
     * 已加载过的详情缓存，键为 `source.api + vodId`：切换回已加载源直接复用，
     * 新源失败不影响其他已加载源。每次 [open] 新影片时清空。
     */
    private val detailsBySource = mutableMapOf<String, MovieDetail>()

    /**
     * 打开 [source] 上 `vodId` 为 [movieId] 的影片详情；重复调用取消上一次并重置缓存与选中源。
     * 失败时置 [DetailUiState.error]，由 UI 提供重试。
     *
     * @param candidates 同片其他源候选（来自聚合搜索卡片，按配置顺序）；既有调用点不传，
     *   仅主源可用。
     */
    fun open(source: PlaySource, movieId: String, candidates: List<MovieSourceCandidate> = emptyList()) {
        loadJob?.cancel()
        val generation = ++loadGeneration
        detailsBySource.clear()
        val options = buildList {
            add(DetailSourceOption(source = source, vodId = movieId, isPrimary = true))
            candidates.forEach { candidate ->
                val alreadyListed = any { it.matches(candidate.source, candidate.vodId) }
                if (!alreadyListed) {
                    add(
                        DetailSourceOption(
                            source = candidate.source,
                            vodId = candidate.vodId,
                            episodeCount = candidate.episodeCount,
                        ),
                    )
                }
            }
        }
        _state.value = DetailUiState(
            loading = true,
            candidates = candidates,
            sources = options,
            selectedSource = source,
            selectedVodId = movieId,
        )
        startLoad(source, movieId, generation)
    }

    /**
     * 无法打开详情：导航带过来的播放源已不在当前配置中（配置被替换/刷新），
     * 或缺少 vod_id。直接置错误态，让用户看到明确提示而不是空白页。
     */
    fun failOpen() {
        loadJob?.cancel()
        ++loadGeneration
        detailsBySource.clear()
        _state.value = DetailUiState(error = true)
    }

    /** 切换详情页展示的源（[DetailSourceOption] 重载）。 */
    fun selectSource(option: DetailSourceOption) = selectSource(option.source, option.vodId)

    /**
     * 切换到 [source] 上 `vodId` 对应的可用源：取消当前加载并重新拉取该源详情；
     * 已加载过的源直接用缓存展示，不重复请求。不在 [DetailUiState.sources] 中或已是
     * 当前源时忽略。切换成功后由加载逻辑重置到第 0 条线路第 0 集。
     */
    fun selectSource(source: PlaySource, vodId: String) {
        val current = _state.value
        val option = current.sources.firstOrNull { it.matches(source, vodId) } ?: return
        if (current.isShowing(source, vodId)) return

        loadJob?.cancel()
        val generation = ++loadGeneration
        val key = sourceKey(source.api, vodId)
        val cached = detailsBySource[key]
        if (cached != null) {
            _state.update { state ->
                state.copy(
                    loading = false,
                    error = false,
                    detail = cached,
                    selectedSource = option.source,
                    selectedVodId = option.vodId,
                    selectedLineIndex = 0,
                    selectedEpisodeIndex = firstEpisodeIndex(cached),
                )
            }
            return
        }
        _state.update { state ->
            state.copy(
                loading = true,
                error = false,
                detail = null,
                selectedSource = option.source,
                selectedVodId = option.vodId,
                selectedLineIndex = 0,
                selectedEpisodeIndex = null,
            )
        }
        startLoad(option.source, option.vodId, generation)
    }

    /**
     * 重试当前选中的源（失败后重试或刷新）；保留已带入的候选源列表与选中状态。
     * 尚无选中源（初始态或 [failOpen] 后）时忽略。
     */
    fun retry() {
        val current = _state.value
        val source = current.selectedSource ?: return
        val vodId = current.selectedVodId ?: return
        loadJob?.cancel()
        val generation = ++loadGeneration
        val cached = detailsBySource[sourceKey(source.api, vodId)]
        _state.update { state ->
            state.copy(loading = true, error = false, detail = cached)
        }
        startLoad(source, vodId, generation)
    }

    /**
     * 切换线路 Tab；下标非法时保持不变。新线路若有同名集则保持该集高亮，
     * 找不到同名集时退回新线路第 0 集（线路无集时为 null）。
     */
    fun selectLine(index: Int) {
        _state.update { state ->
            val targetLine = state.detail?.lines?.getOrNull(index) ?: return@update state
            val previousEpisodeName = state.selectedLine
                ?.episodes
                ?.getOrNull(state.selectedEpisodeIndex ?: -1)
                ?.name
            val episodeIndex = when {
                targetLine.episodes.isEmpty() -> null
                previousEpisodeName == null -> 0
                else -> targetLine.episodes
                    .indexOfFirst { it.name == previousEpisodeName }
                    .takeIf { it >= 0 } ?: 0
            }
            state.copy(selectedLineIndex = index, selectedEpisodeIndex = episodeIndex)
        }
    }

    /** 记录用户点选并开始播放的集，用于详情页高亮。 */
    fun selectEpisode(index: Int) {
        _state.update { state ->
            val count = state.selectedLine?.episodes?.size ?: 0
            if (index in 0 until count) state.copy(selectedEpisodeIndex = index) else state
        }
    }

    /** 发起一次详情请求；仅当 [generation] 仍为最新且请求仍是当前选中源时才写入状态。 */
    private fun startLoad(source: PlaySource, vodId: String, generation: Long) {
        val key = sourceKey(source.api, vodId)
        loadJob = scope.launch {
            try {
                val detail = repository.fetchDetail(source, vodId)
                if (generation != loadGeneration) return@launch
                detailsBySource[key] = detail
                _state.update { state ->
                    if (generation != loadGeneration || !state.isShowing(source, vodId)) {
                        state
                    } else {
                        state.copy(
                            loading = false,
                            error = false,
                            detail = detail,
                            selectedLineIndex = 0,
                            selectedEpisodeIndex = firstEpisodeIndex(detail),
                        )
                    }
                }
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                if (generation != loadGeneration) return@launch
                _state.update { state ->
                    if (generation != loadGeneration || !state.isShowing(source, vodId)) {
                        state
                    } else {
                        state.copy(loading = false, error = true, detail = detailsBySource[key])
                    }
                }
            }
        }
    }
}


/** 缓存键：播放源 api + 影片 id；用不会出现在 URL/id 中的 NUL 分隔避免拼接歧义。 */
private fun sourceKey(api: String, vodId: String): String = "$api\u0000$vodId"

/** 加载/切换成功后重置到第 0 条线路第 0 集；第 0 条线路没有任何集时为 null。 */
private fun firstEpisodeIndex(detail: MovieDetail): Int? =
    if (detail.lines.firstOrNull()?.episodes?.isNotEmpty() == true) 0 else null
