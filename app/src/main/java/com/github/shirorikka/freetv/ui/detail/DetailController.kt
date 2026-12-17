package com.github.shirorikka.freetv.ui.detail

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.detail.DetailRepository
import com.github.shirorikka.freetv.data.detail.MovieDetail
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
 */
data class DetailUiState(
    val loading: Boolean = false,
    val detail: MovieDetail? = null,
    val error: Boolean = false,
    val selectedLineIndex: Int = 0,
    val selectedEpisodeIndex: Int? = null,
) {
    /** 当前线路；无可播放线路时为 null。 */
    val selectedLine: com.github.shirorikka.freetv.data.detail.PlayLine?
        get() = detail?.lines?.getOrNull(selectedLineIndex)
}

/**
 * 详情页状态持有者：把"打开某部影片"与"切换线路 Tab"翻译成
 * [DetailRepository] 调用与状态变化。
 *
 * 与进程同生命周期（控制器在应用级创建），无 DI 框架。
 */
class DetailController(
    private val repository: DetailRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    /**
     * 打开 [source] 上 `vodId` 为 [movieId] 的影片详情；重复调用取消上一次。
     * 失败时置 [DetailUiState.error]，由 UI 提供重试。
     */
    fun open(source: PlaySource, movieId: String) {
        loadJob?.cancel()
        _state.value = DetailUiState(loading = true)
        loadJob = scope.launch {
            try {
                val detail = repository.fetchDetail(source, movieId)
                _state.value = DetailUiState(detail = detail)
            } catch (cause: kotlinx.coroutines.CancellationException) {
                throw cause
            } catch (cause: Exception) {
                _state.update { it.copy(loading = false, error = true) }
            }
        }
    }

    /** 重试最近一次失败的拉取。 */
    fun retry(source: PlaySource, movieId: String) = open(source, movieId)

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

    /** 清空状态（离开详情页时调用，避免下次进入闪现旧影片）。 */
    fun clear() {
        loadJob?.cancel()
        _state.value = DetailUiState()
    }
}