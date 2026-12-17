package com.github.shirorikka.freetv.ui.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.github.shirorikka.freetv.data.detail.PlayLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 播放页状态持有者：持有 [PlayerUiState]，把"播放失败"与"重试并切换线路"
 * 两个事件翻译成 [PlayerLogic] 的状态变化，并驱动 ExoPlayer 换源。
 *
 * ExoPlayer 的具体实例由 UI 层创建（需要 Context），本类只通过 [attach]/
 * [release] 观察其错误事件，因此可以在 JVM 上单测状态机本身。
 */
class PlayerController {

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var player: Player? = null
    private var lastMediaUrl: String? = null

    private val errorListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            onPlaybackFailed()
        }
    }

    /**
     * 进入播放页：用详情页的线路列表与用户点选的线路/集初始化状态。
     * 集下标越界时退回该线路第 0 集。
     */
    fun start(lines: List<PlayLine>, lineIndex: Int, episodeIndex: Int) {
        val initial = PlayerUiState.from(lines)
        val onLine = PlayerLogic.selectLine(initial, lineIndex)
        // 先清掉初始选中的第 0 集，再按用户点选的下标选集（越界时 selectEpisode 忽略）
        _state.value = PlayerLogic.selectEpisode(
            onLine.copy(episodeIndex = null),
            episodeIndex,
        )
        loadCurrent()
    }

    /** 绑定播放器实例并加载当前集；重复调用会换绑。 */
    fun attach(player: Player) {
        if (this.player === player) return
        this.player?.removeListener(errorListener)
        this.player = player
        player.addListener(errorListener)
        loadCurrent()
    }

    /** 解绑并释放播放器。 */
    fun release() {
        player?.removeListener(errorListener)
        player = null
    }

    /**
     * 播放失败（403/超时/解码错误）：标记当前线路失败并进入错误态，
     * 等待用户决定是否切换线路。全部线路失败时置 allLinesFailed。
     */
    fun onPlaybackFailed() {
        _state.value = PlayerLogic.markCurrentLineFailed(_state.value)
        if (_state.value.allLinesFailed) player?.stop()
    }

    /** 用户点击"重试并切换线路"：切到下一条未失败线路并重新加载。 */
    fun retryAndSwitchLine() {
        _state.value = PlayerLogic.retryAndSwitchLine(_state.value)
        if (_state.value.allLinesFailed) {
            // 全部线路失败：没有可重试的地址，停播并保留明确失败提示
            player?.stop()
            lastMediaUrl = null
            return
        }
        // 切换线路后地址必然变化；若目标地址与上次相同则强制重建（重试语义）
        loadCurrent(reload = true)
    }

    /** 用户在集数网格中点选某集。 */
    fun selectEpisode(episodeIndex: Int) {
        _state.value = PlayerLogic.selectEpisode(_state.value, episodeIndex)
        loadCurrent()
    }

    /** 用户在线路 Tab 中点选某条线路。 */
    fun selectLine(lineIndex: Int) {
        _state.value = PlayerLogic.selectLine(_state.value, lineIndex)
        loadCurrent()
    }

    /** 停止并清空状态（离开播放页时调用）。 */
    fun stop() {
        player?.stop()
        release()
        _state.value = PlayerUiState()
        lastMediaUrl = null
    }

    /**
     * 把当前集的地址交给播放器。
     *
     * @param reload true 表示同一地址也要重建媒体源（用于重试失败的地址）。
     *   地址未变化且不强制重建时只恢复播放，避免无谓重连。
     */
    private fun loadCurrent(reload: Boolean = false) {
        val target = player ?: return
        val url = _state.value.currentEpisode?.url
        if (url == null) {
            target.stop()
            lastMediaUrl = null
            return
        }
        if (!reload && url == lastMediaUrl) {
            target.playWhenReady = true
            return
        }
        lastMediaUrl = url
        target.setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
        target.prepare()
        target.playWhenReady = true
    }
}