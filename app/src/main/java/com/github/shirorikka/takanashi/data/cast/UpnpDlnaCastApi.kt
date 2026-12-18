package com.github.shirorikka.takanashi.data.cast

import android.content.Context
import com.yinnho.upnpcast.DLNACast

/**
 * [DlnaCastApi] 的生产实现：UPnPCast 控制点。
 *
 * 库实例在首次用到时才创建（[shutdown] 释放发现线程、组播锁与缓存）：库一
 * 初始化就持有组播锁，从不投屏的用户不该为此付代价。
 *
 * 这一层是唯一接触 DLNA 库的地方，也是 spec Testing Decisions 里明确不做
 * 自动化测试的部分：DLNA 收发只走手动验证（见 PR 说明里的验证清单）。
 *
 * 注意：直投把采集站地址原样交给电视，电视侧可能因防盗链 403 而拉不到流；
 * 这是 GLOSSARY.md「直投」定义的固有代价，不是本层可以修复的问题。
 */
class UpnpDlnaCastApi(private val context: Context) : DlnaCastApi {

    private var initialized = false

    /** 释放库内部引擎（发现线程、组播锁、缓存）；未初始化时无事可做。 */
    fun shutdown() {
        synchronized(this) {
            if (!initialized) return
            initialized = false
            DLNACast.cleanup()
        }
    }

    /** 发现与投屏可能并发进来，初始化必须只做一次。 */
    private fun ensureInitialized() {
        synchronized(this) {
            if (initialized) return
            DLNACast.init(context)
            initialized = true
        }
    }

    override suspend fun discover(timeoutMillis: Long): List<CastDevice> {
        ensureInitialized()
        return DLNACast.search(timeoutMillis).map { it.toDomain() }
    }

    /**
     * 直投 [url] 给 [device]。库用 UDN 在自己的缓存里解析目标设备，这里只需
     * 构造同 id 的 [DLNACast.Device]；找不到（电视刚离线）时库返回 false。
     */
    override suspend fun cast(device: CastDevice, url: String, title: String?): Boolean {
        ensureInitialized()
        val target = DLNACast.Device(
            id = device.id,
            name = device.name,
            address = device.address,
            isTV = device.isTv,
        )
        return DLNACast.castToDevice(device = target, url = url, title = title)
    }

    override suspend fun stop(): Boolean = DLNACast.stop()

    private fun DLNACast.Device.toDomain(): CastDevice = CastDevice(
        id = id,
        name = name,
        address = address,
        isTv = isTV,
    )
}
