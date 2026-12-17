package com.github.shirorikka.freetv.ui.player

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.github.shirorikka.freetv.data.cast.CastDevice
import com.github.shirorikka.freetv.data.cast.DlnaCastApi
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.ui.cast.CastLogic
import com.github.shirorikka.freetv.ui.cast.CastUiState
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
 * 播放页状态持有者：持有 [PlayerUiState]，把"播放失败"与"重试并切换线路"
 * 两个事件翻译成 [PlayerLogic] 的状态变化，并驱动 ExoPlayer 换源。
 *
 * 同时持有播放页的 **投屏** 状态 [cast]：把"打开投屏面板 / 选择设备 / 停止投屏"
 * 翻译成 [CastLogic] 的状态变化并调用 [DlnaCastApi]。
 *
 * ExoPlayer 的具体实例由 UI 层创建（需要 Context），本类只通过 [attach]/
 * [release] 观察其错误事件，因此可以在 JVM 上单测状态机本身。
 */
class PlayerController(
    private val castApi: DlnaCastApi,
    private val castDiscoveryTimeoutMillis: Long = DEFAULT_CAST_DISCOVERY_TIMEOUT_MILLIS,
    // 投屏请求不该随离开播放页而中断：默认与进程同生命周期，测试可注入
    private val castScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _cast = MutableStateFlow(CastUiState())
    val cast: StateFlow<CastUiState> = _cast.asStateFlow()

    private var discoverJob: Job? = null
    private var castJob: Job? = null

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
        syncCastMedia()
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
        syncCastMedia()
        loadCurrent(reload = true)
    }

    /** 用户点开投屏入口：展开面板并发现局域网设备。 */
    fun openCast() {
        _cast.update { CastLogic.open(it, _state.value.currentEpisode?.url, castTitle()) }
        discoverDevices()
    }

    /** 关闭投屏面板：已投出的电视继续播放。 */
    fun closeCast() {
        discoverJob?.cancel()
        _cast.update { CastLogic.close(it) }
    }

    /** 面板里的"重新搜索"：重新发现设备。 */
    fun rediscoverCastDevices() {
        _cast.update { CastLogic.open(it, _state.value.currentEpisode?.url, castTitle()) }
        discoverDevices()
    }

    /** 选择一台设备投出当前集的地址。 */
    fun castTo(device: CastDevice) {
        val url = _cast.value.mediaUrl ?: return
        val title = _cast.value.title
        castJob?.cancel()
        _cast.update { CastLogic.castStarted(it, device) }
        castJob = castScope.launch {
            val accepted = try {
                castApi.cast(device, url, title)
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                false // 网络异常按"设备没接受"处理，不崩到 UI
            }
            _cast.update { state ->
                if (accepted) CastLogic.castSucceeded(state, device) else CastLogic.castFailed(state)
            }
        }
    }

    /** 停止投屏：清空设备与地址。 */
    fun stopCast() {
        castJob?.cancel()
        _cast.update { CastLogic.stop(it) }
        castScope.launch {
            try {
                castApi.stop()
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                // 停止投屏失败不影响本地状态：电视可能已离线
            }
        }
    }

    private fun discoverDevices() {
        if (!_cast.value.canCast) return
        discoverJob?.cancel()
        discoverJob = castScope.launch {
            val devices = try {
                castApi.discover(castDiscoveryTimeoutMillis)
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                _cast.update { CastLogic.discoveryFailed(it) }
                return@launch
            }
            _cast.update { CastLogic.discovered(it, devices) }
        }
    }

    /**
     * 线路/集变化后同步投屏面板的媒体信息：电视上放的是旧线路地址时，
     * [CastUiState.needsRecast] 置真，提示用户重新投屏（见 GLOSSARY.md「直投」）。
     */
    private fun syncCastMedia() {
        _cast.update {
            CastLogic.mediaChanged(it, _state.value.currentEpisode?.url, castTitle())
        }
    }

    /** 电视上显示的媒体名：集名 + 线路名，便于在电视端区分线路。 */
    private fun castTitle(): String? {
        val episode = _state.value.currentEpisode?.name ?: return null
        val line = _state.value.currentLineName ?: return episode
        return "$episode · $line"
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

    private companion object {
        /** 设备发现等待时长：局域网 SSDP 通常 1-2 秒就有回应，给足 5 秒余量。 */
        const val DEFAULT_CAST_DISCOVERY_TIMEOUT_MILLIS = 5_000L
    }
}
