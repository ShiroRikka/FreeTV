package com.github.shirorikka.freetv.ui.cast

import com.github.shirorikka.freetv.data.cast.CastDevice
import com.github.shirorikka.freetv.data.cast.DlnaCastApi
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
 * 投屏状态持有者：持有 [CastUiState]，把"打开面板 / 选择设备 / 停止投屏"
 * 翻译成 [CastLogic] 的状态变化并调用 [DlnaCastApi]。
 *
 * 播放页通过 [onMediaChanged] 把当前线路的地址喂进来；本类不读播放器状态，
 * 与 [com.github.shirorikka.freetv.ui.player.PlayerController] 各管一件事。
 */
class CastController(
    private val castApi: DlnaCastApi,
    // 投屏请求不该随离开播放页而中断，因此与控制器同生命周期；测试可注入
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val discoveryTimeoutMillis: Long = DISCOVERY_TIMEOUT_MILLIS,
) {

    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()

    private var discoverJob: Job? = null
    private var castJob: Job? = null

    /**
     * 播放页切换线路/集后同步当前媒体。投出中的地址不受影响：电视上仍在放
     * 旧线路，UI 据 [CastUiState.needsRecast] 提示用户重新投屏。
     */
    fun onMediaChanged(mediaUrl: String?, title: String?) {
        _state.update { CastLogic.mediaChanged(it, mediaUrl, title) }
    }

    /** 点开投屏入口（也用于"重新投屏"/"重新搜索"）：展开面板并发现设备。 */
    fun open() {
        _state.update { CastLogic.open(it) }
        if (!_state.value.canCast) return
        discoverJob?.cancel()
        discoverJob = scope.launch {
            val devices = try {
                castApi.discover(discoveryTimeoutMillis)
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                // DLNA 搜索失败无法与"局域网里没有设备"区分（库以空结果表示），
                // 按未发现设备提示用户检查网络即可，不让异常冒到 UI
                emptyList()
            }
            _state.update { CastLogic.discovered(it, devices) }
        }
    }

    /** 收起面板：已投出的电视继续播放。 */
    fun close() {
        discoverJob?.cancel()
        _state.update { CastLogic.close(it) }
    }

    /** 选择一台设备投出当前集的地址。 */
    fun castTo(device: CastDevice) {
        val url = _state.value.mediaUrl ?: return
        val title = _state.value.title
        castJob?.cancel()
        _state.update { CastLogic.castStarted(it, device) }
        castJob = scope.launch {
            val accepted = try {
                castApi.cast(device, url, title)
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                false // 网络异常按"设备没接受"处理，不崩到 UI
            }
            _state.update { state ->
                if (accepted) CastLogic.castSucceeded(state, device, url) else CastLogic.castFailed(state)
            }
        }
    }

    /** 停止投屏：清空设备与地址，并通知电视停止。 */
    fun stop() {
        castJob?.cancel()
        _state.update { CastLogic.stop(it) }
        scope.launch {
            try {
                castApi.stop()
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                // 停止投屏失败不影响本地状态：电视可能已离线
            }
        }
    }

    private companion object {
        /** 设备发现等待时长：局域网 SSDP 通常 1-2 秒就有回应，给足 5 秒余量。 */
        const val DISCOVERY_TIMEOUT_MILLIS = 5_000L
    }
}
