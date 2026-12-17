package com.github.shirorikka.freetv.data.cast

import com.yinnho.upnpcast.DLNACast

/**
 * [DlnaCastApi] 的生产实现：UPnPCast 控制点。
 *
 * 库的生命周期与进程对齐（[init] 幂等，[shutdown] 释放发现线程与缓存）：
 * 应用启动时 [init] 一次即可，投屏会话本身由 UI 观察 [DlnaCastApi] 结果驱动。
 *
 * 这一层是唯一接触 DLNA 库的地方，也是 spec Testing Decisions 里明确不做
 * 自动化测试的部分——手动验证清单见票 #6 的 PR 说明。
 *
 * 注意：直投把采集站地址原样交给电视，电视侧可能因防盗链 403 而拉不到流；
 * 这是 GLOSSARY.md「直投」定义的固有代价，不是本层可以修复的问题。
 */
class UpnpDlnaCastApi : DlnaCastApi {

    /** 创建/重建库内部引擎（协程作用域、SSDP 发现、缓存）；可安全重复调用。 */
    fun init(context: android.content.Context) {
        DLNACast.init(context)
    }

    /** 释放库内部引擎。 */
    fun shutdown() {
        DLNACast.cleanup()
    }

    override suspend fun discover(timeoutMillis: Long): List<CastDevice> =
        DLNACast.search(timeoutMillis).map { it.toDomain() }

    override suspend fun cast(device: CastDevice, url: String, title: String?): Boolean {
        // 目标设备必须由 id 重新解析成库的 Device：库用 UDN 标识设备
        val target = DLNACast.search(DISCOVERY_TIMEOUT_MILLIS)
            .firstOrNull { it.id == device.id }
            ?: return false
        return DLNACast.castToDevice(device = target, url = url, title = title)
    }

    override suspend fun stop(): Boolean = DLNACast.stop()

    /** 库的 `isTV` 实际名为 `isTV()`；domain 侧字段名沿用 `isTv`。 */
    private fun DLNACast.Device.toDomain(): CastDevice = CastDevice(
        id = id,
        name = name,
        address = address,
        isTv = isTV,
    )

    private companion object {
        /** 投屏前重新定位目标设备的等待时间。 */
        const val DISCOVERY_TIMEOUT_MILLIS = 5_000L
    }
}
