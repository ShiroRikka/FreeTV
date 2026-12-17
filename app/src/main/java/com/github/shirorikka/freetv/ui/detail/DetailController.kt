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
 * 详情页 UI 状态。
 *
 * @param loading 正在拉取详情。
 * @param detail 已拉取到的详情；null 表示尚未成功拉取。
 * @param error 拉取失败；UI 显示错误引导与重试入口。
 * @param selectedLineIndex 当前线路 Tab 下标。
 * @param selectedEpisodeIndex 当前线路内已播放过的集下标；仅用于高亮，null 表示尚未播放。
 * @param candidates 从聚合搜索卡片带入的同片其他源候选（按播放源配置顺序，issue #22 交接给
 *   #26 做详情内切换源；从收藏/进程重建等入口打开时为空，仅主源可用）。
 */
data class DetailUiState(
    val loading: Boolean = false,
    val detail: MovieDetail? = null,
    val error: Boolean = false,
    val selectedLineIndex: Int = 0,
    val selectedEpisodeIndex: Int? = null,
    val candidates: List<MovieSourceCandidate> = emptyList(),
) {
    /** 当前线路；无可播放线路时为 null。 */
    val selectedLine: PlayLine? get() = detail?.lines?.getOrNull(selectedLineIndex)
}

/**
 * 详情页状态持有者：把"打开某部影片"与"切换线路 Tab"翻译成
 * [DetailRepository] 调用与状态变化。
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

    /**
     * 打开 [source] 上 `vodId` 为 [movieId] 的影片详情；重复调用取消上一次。
     * 失败时置 [DetailUiState.error]，由 UI 提供重试。
     *
     * @param candidates 同片其他源候选（来自聚合搜索卡片，按配置顺序）；既有调用点不传，
     *   仅主源可用。
     */
    fun open(source: PlaySource, movieId: String, candidates: List<MovieSourceCandidate> = emptyList()) {
        loadJob?.cancel()
        _state.value = DetailUiState(loading = true, candidates = candidates)
        loadJob = scope.launch {
            try {
                val detail = repository.fetchDetail(source, movieId)
                _state.update { it.copy(loading = false, detail = detail, candidates = candidates) }
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                _state.update { it.copy(loading = false, error = true, candidates = candidates) }
            }
        }
    }

    /**
     * 无法打开详情：导航带过来的播放源已不在当前配置中（配置被替换/刷新），
     * 或缺少 vod_id。直接置错误态，让用户看到明确提示而不是空白页。
     */
    fun failOpen() {
        loadJob?.cancel()
        _state.value = DetailUiState(error = true)
    }

    /** 切换线路 Tab；下标非法时保持不变。 */
    fun selectLine(index: Int) {
        _state.update { state ->
            val count = state.detail?.lines?.size ?: 0
            if (index in 0 until count) {
                state.copy(selectedLineIndex = index, selectedEpisodeIndex = null)
            } else {
                state
            }
        }
    }

    /** 记录用户点选并开始播放的集，用于详情页高亮。 */
    fun selectEpisode(index: Int) {
        _state.update { state ->
            val count = state.selectedLine?.episodes?.size ?: 0
            if (index in 0 until count) state.copy(selectedEpisodeIndex = index) else state
        }
    }

}