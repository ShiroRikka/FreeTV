package com.github.shirorikka.freetv.ui.cast

import com.github.shirorikka.freetv.data.cast.CastDevice

/**
 * 已投出的 **投屏**：目标设备与推给它的地址。两者总是同生同灭（投出时一起
 * 确定，停止投屏时一起清空），所以捆成一个类型，而不是在状态里放两个可空字段。
 */
data class ActiveCast(
    val device: CastDevice,
    val url: String,
)

/**
 * 播放页投屏状态（纯数据，可在 JVM 上测）。
 *
 * @param sheetVisible 投屏面板是否展开（设备选择列表）。
 * @param discovering 正在搜索局域网内的投屏设备。
 * @param devices 已发现的投屏设备，电视优先。
 * @param noDevicesFound 搜索已完成但一台设备都没发现——UI 显示明确提示而非空白。
 * @param casting 正在把地址推给某台设备。
 * @param castingTo 正在投屏的目标设备；仅在 [casting] 期间有值。
 * @param castFailed 设备拒绝投屏或请求失败；面板保留供用户改选设备。
 * @param mediaUrl 当前集的可播地址；null 表示没有可投的内容。
 * @param title 电视上显示的媒体名（集名 + 线路名）。
 * @param active 当前正在投屏的设备与地址；null 表示未投屏。
 */
data class CastUiState(
    val sheetVisible: Boolean = false,
    val discovering: Boolean = false,
    val devices: List<CastDevice> = emptyList(),
    val noDevicesFound: Boolean = false,
    val casting: Boolean = false,
    val castingTo: CastDevice? = null,
    val castFailed: Boolean = false,
    val mediaUrl: String? = null,
    val title: String? = null,
    val active: ActiveCast? = null,
) {
    /** 有可投的地址（已选集）才能发起投屏。 */
    val canCast: Boolean get() = mediaUrl != null

    /** 已投出。 */
    val castConnected: Boolean get() = active != null

    /** 播放页该显示投屏 UI（设备面板或已投出状态条）。 */
    val visible: Boolean get() = sheetVisible || castConnected

    /**
     * 线路/集已切换但还没重新投屏：电视上放的是旧线路的地址。
     * 见 GLOSSARY.md「直投」——重新投屏的是新线路地址。
     */
    val needsRecast: Boolean get() = active != null && mediaUrl != null && mediaUrl != active.url
}

/**
 * 投屏状态机：把"打开面板""发现设备""选择设备""切换线路"翻译成 [CastUiState]。
 *
 * 纯函数、无 Android 依赖——DLNA 收发（[com.github.shirorikka.freetv.data.cast.DlnaCastApi]）
 * 只负责把发现结果与投屏结果喂给这里，并观察状态变化驱动面板。
 */
object CastLogic {

    /** 用户点开投屏入口：展开面板；有可投地址时立即开始发现设备。 */
    fun open(state: CastUiState): CastUiState = state.copy(
        sheetVisible = true,
        discovering = state.canCast,
        devices = emptyList(),
        noDevicesFound = false,
        casting = false,
        castingTo = null,
        castFailed = false,
    )

    /**
     * 发现完成：电视优先；有电视时只列电视——路由器、媒体服务器等非渲染器
     * 设备也会被 SSDP 搜出来，列出来只会让用户点到必然失败的条目。
     * 一台电视都没有时退回全部设备，避免误判"未发现设备"。
     */
    fun discovered(state: CastUiState, devices: List<CastDevice>): CastUiState {
        val ordered = devices.sortedWith(DEVICE_ORDER)
        val renderers = ordered.filter { it.isTv }
        val shown = renderers.ifEmpty { ordered }
        return state.copy(
            discovering = false,
            devices = shown,
            noDevicesFound = shown.isEmpty(),
        )
    }

    /** 用户点了某台设备：进入投屏中，记下目标设备供 UI 展示。 */
    fun castStarted(state: CastUiState, device: CastDevice): CastUiState = state.copy(
        casting = true,
        castingTo = device,
        castFailed = false,
    )

    /**
     * 设备接受投屏：面板收起，记住设备与**实际推送的** [url]。
     *
     * 不能读 [CastUiState.mediaUrl]：投屏请求期间用户可能已切换线路，那时
     * mediaUrl 已是新线路，记下来会让"已投屏"骗过 needsRecast。
     */
    fun castSucceeded(state: CastUiState, device: CastDevice, url: String): CastUiState =
        state.copy(
            casting = false,
            castingTo = null,
            sheetVisible = false,
            castFailed = false,
            active = ActiveCast(device = device, url = url),
        )

    /** 设备拒绝或请求失败：保留面板并提示，不假装投出成功。 */
    fun castFailed(state: CastUiState): CastUiState = state.copy(
        casting = false,
        castingTo = null,
        sheetVisible = true,
        castFailed = true,
    )

    /** 线路/集切换：只更新当前媒体，投出状态留给用户决定是否重新投屏。 */
    fun mediaChanged(state: CastUiState, mediaUrl: String?, title: String?): CastUiState =
        state.copy(mediaUrl = mediaUrl, title = title)

    /** 收起面板：停止发现，但已投出的电视继续播放。 */
    fun close(state: CastUiState): CastUiState = state.copy(
        sheetVisible = false,
        discovering = false,
    )

    /** 停止投屏：清空已投出状态，播放页回到未投屏。 */
    fun stop(state: CastUiState): CastUiState = state.copy(
        active = null,
        casting = false,
        castingTo = null,
        castFailed = false,
    )

    /** 电视优先，其次按设备名；避免每次发现顺序抖动导致列表跳动。 */
    private val DEVICE_ORDER: Comparator<CastDevice> =
        compareByDescending<CastDevice> { it.isTv }.thenBy { it.name }
}
