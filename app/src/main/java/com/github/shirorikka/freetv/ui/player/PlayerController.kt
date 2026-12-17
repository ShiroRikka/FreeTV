package com.github.shirorikka.freetv.ui.player

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.ui.cast.CastController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 播放页状态持有者：持有 [PlayerUiState]，把"播放失败"与"重试并切换线路"
 * 两个事件翻译成 [PlayerLogic] 的状态变化，并驱动 ExoPlayer 换源。
 *
 * 线路/集变化时把当前地址喂给 [castController]：播放页的投屏状态由它持有，
 * 本类只负责在正确时机通知"播的内容换了"。
 *
 * ExoPlayer 的具体实例由 UI 层创建（需要 Context），本类只通过 [attach]/
 * [release] 观察其错误事件，因此可以在 JVM 上单测状态机本身。
 */
class PlayerController(
    private val castController: CastController,
) {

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
        notifyCastMedia()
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

    /**
     * 解绑播放器。同时清掉 [lastMediaUrl]：UI 层每次进入播放页都会新建一个
     * ExoPlayer，若保留上次的地址，[loadCurrent] 会误判"地址未变"而跳过
     * setMediaItem，导致新播放器没有媒体源（黑屏且不报错）。
     */
    fun release() {
        player?.removeListener(errorListener)
        player = null
        lastMediaUrl = null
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
        notifyCastMedia()
        loadCurrent(reload = true)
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
        target.setMediaItem(MediaItem.fromUri(url))
        target.prepare()
        target.playWhenReady = true
    }

    /**
     * 告诉投屏控制器"播的内容换了"。投屏控制器据此判断已投出的地址是否过期
     * （[com.github.shirorikka.freetv.ui.cast.CastUiState.needsRecast]）。
     */
    private fun notifyCastMedia() {
        castController.onMediaChanged(_state.value.currentEpisode?.url, castTitle())
    }

    /** 电视上显示的媒体名：集名 + 线路名，便于在电视端区分线路。 */
    private fun castTitle(): String? {
        val episode = _state.value.currentEpisode?.name ?: return null
        val line = _state.value.currentLineName ?: return episode
        return "$episode · $line"
    }
}
