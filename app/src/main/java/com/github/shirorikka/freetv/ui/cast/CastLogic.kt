package com.github.shirorikka.freetv.ui.cast

import com.github.shirorikka.freetv.data.cast.CastDevice

/**
 * 播放页投屏状态（纯数据，可在 JVM 上测）。
 *
 * @param sheetVisible 投屏面板是否展开（设备选择列表）。
 * @param discovering 正在搜索局域网内的投屏设备。
 * @param devices 已发现的投屏设备，电视优先。
 * @param noDevicesFound 搜索已完成但一台设备都没发现——UI 显示明确提示而非空白。
 * @param discoveryFailed 搜索过程本身出错（如组播被系统拒绝），与"没有设备"区分开。
 * @param casting 正在把地址推给某台设备。
 * @param castingTo 正在投屏的目标设备；仅在 [casting] 期间有值。
 * @param castFailed 设备拒绝投屏或请求失败；面板保留供用户改选设备。
 * @param mediaUrl 当前集的可播地址；null 表示没有可投的内容。
 * @param title 电视上显示的媒体名（当前集名）。
 * @param device 当前正在投屏的设备；null 表示未投屏。
 * @param castUrl 已推给 [device] 的地址；线路切换后与 [mediaUrl] 不一致。
 */
data class CastUiState(
    val sheetVisible: Boolean = false,
    val discovering: Boolean = false,
    val devices: List<CastDevice> = emptyList(),
    val noDevicesFound: Boolean = false,
    val discoveryFailed: Boolean = false,
    val casting: Boolean = false,
    val castingTo: CastDevice? = null,
    val castFailed: Boolean = false,
    val mediaUrl: String? = null,
    val title: String? = null,
    val device: CastDevice? = null,
    val castUrl: String? = null,
) {
    /** 有可投的地址（已选集）才能发起投屏。 */
    val canCast: Boolean get() = mediaUrl != null

    /** 已投出：设备与地址都已确定。 */
    val castConnected: Boolean get() = device != null && castUrl != null

    /**
     * 线路/集已切换但还没重新投屏：电视上放的是旧线路的地址。
     * 见 GLOSSARY.md「直投」——重新投屏的是新线路地址。
     */
    val needsRecast: Boolean
        get() = castConnected && mediaUrl != null && mediaUrl != castUrl
}

/**
 * 投屏状态机：把"打开面板""发现设备""选择设备""切换线路"翻译成 [CastUiState]。
 *
 * 纯函数、无 Android 依赖——DLNA 收发（[com.github.shirorikka.freetv.data.cast.DlnaCastApi]）
 * 只负责把发现结果与投屏结果喂给这里，并观察状态变化驱动面板。
 */
object CastLogic {

    /**
     * 用户点开投屏入口：展开面板；有可投地址时立即开始发现设备。
     * 无地址（尚未选集）不发起发现，也不显示"没有设备"。
     */
    fun open(state: CastUiState, mediaUrl: String?, title: String?): CastUiState = state.copy(
        sheetVisible = true,
        discovering = mediaUrl != null,
        devices = emptyList(),
        noDevicesFound = false,
        discoveryFailed = false,
        casting = false,
        castingTo = null,
        castFailed = false,
        mediaUrl = mediaUrl,
        title = title,
    )

    /** 发现完成：按"电视优先、再按名称"排序；空列表即"未发现设备"。 */
    fun discovered(state: CastUiState, devices: List<CastDevice>): CastUiState = state.copy(
        discovering = false,
        devices = devices.sortedWith(DEVICE_ORDER),
        noDevicesFound = devices.isEmpty(),
        discoveryFailed = false,
    )

    /** 发现过程出错：区别于"没有设备"，提示用户检查网络或重试。 */
    fun discoveryFailed(state: CastUiState): CastUiState = state.copy(
        discovering = false,
        devices = emptyList(),
        noDevicesFound = false,
        discoveryFailed = true,
    )

    /** 用户点了某台设备：进入投屏中，记下目标设备供 UI 展示。 */
    fun castStarted(state: CastUiState, device: CastDevice): CastUiState = state.copy(
        casting = true,
        castingTo = device,
        castFailed = false,
    )

    /** 设备接受投屏：面板收起，记住设备与已推送的地址。 */
    fun castSucceeded(state: CastUiState, device: CastDevice): CastUiState = state.copy(
        casting = false,
        castingTo = null,
        sheetVisible = false,
        castFailed = false,
        device = device,
        castUrl = state.mediaUrl,
    )

    /** 设备拒绝或请求失败：保留面板并提示，不假装投出成功。 */
    fun castFailed(state: CastUiState): CastUiState = state.copy(
        casting = false,
        castingTo = null,
        sheetVisible = true,
        castFailed = true,
        device = null,
        castUrl = null,
    )

    /** 线路/集切换：只更新当前媒体，投出状态留给用户决定是否重新投屏。 */
    fun mediaChanged(state: CastUiState, mediaUrl: String?, title: String?): CastUiState =
        state.copy(mediaUrl = mediaUrl, title = title)

    /** 收起面板：停止发现，但已投出的设备与地址保留（电视还在放）。 */
    fun close(state: CastUiState): CastUiState = state.copy(
        sheetVisible = false,
        discovering = false,
    )

    /** 停止投屏：清空设备与地址，播放页回到未投屏状态。 */
    fun stop(state: CastUiState): CastUiState = state.copy(
        device = null,
        castUrl = null,
        casting = false,
        castingTo = null,
        castFailed = false,
    )

    /** 电视优先，其次按设备名；避免每次发现顺序抖动导致列表跳动。 */
    private val DEVICE_ORDER: Comparator<CastDevice> =
        compareByDescending<CastDevice> { it.isTv }.thenBy { it.name }
}
