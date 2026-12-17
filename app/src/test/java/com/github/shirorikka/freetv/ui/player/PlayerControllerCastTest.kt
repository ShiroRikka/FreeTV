package com.github.shirorikka.freetv.ui.player

import com.github.shirorikka.freetv.data.cast.CastDevice
import com.github.shirorikka.freetv.data.cast.DlnaCastApi
import com.github.shirorikka.freetv.data.detail.Episode
import com.github.shirorikka.freetv.data.detail.PlayLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerController] 的投屏接线测试：状态机本身由 [CastLogicTest] 覆盖，
 * 这里只断言控制器把用户动作与 DLNA 结果正确翻译成投屏状态、且把**当前**线路
 * 的地址交给电视（票 #6 验收标准）。
 */
class PlayerControllerCastTest {

    private val tv = CastDevice(
        id = "uuid:tv-1",
        name = "客厅电视",
        address = "192.168.1.10",
        isTv = true,
    )

    /** 投屏协程跑在测试调度器上，runTest 才能等到它们完成。 */
    private fun TestScope.controller(api: DlnaCastApi): PlayerController = PlayerController(
        castApi = api,
        castScope = CoroutineScope(
            backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
        ),
    )
    private val line1 = PlayLine(
        name = "线路1",
        episodes = listOf(Episode("第01集", "https://a/1.m3u8")),
    )
    private val line2 = PlayLine(
        name = "线路2",
        episodes = listOf(Episode("第01集", "https://b/1.m3u8")),
    )

    /** 脚本化的 DLNA 实现：按脚本返回设备列表与投屏结果，并记录收到的地址。 */
    private class ScriptedDlnaCastApi(
        var devices: List<CastDevice> = emptyList(),
        var acceptCast: Boolean = true,
        var failDiscovery: Boolean = false,
    ) : DlnaCastApi {
        val castCalls = mutableListOf<Triple<CastDevice, String, String?>>()
        var stopCalls = 0

        override suspend fun discover(timeoutMillis: Long): List<CastDevice> {
            if (failDiscovery) throw IllegalStateException("multicast denied")
            return devices
        }

        override suspend fun cast(device: CastDevice, url: String, title: String?): Boolean {
            castCalls += Triple(device, url, title)
            return acceptCast
        }

        override suspend fun stop(): Boolean {
            stopCalls++
            return true
        }
    }

    @Test
    fun openCastDiscoversAndListsDevices() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.start(listOf(line1, line2), 0, 0)

        controller.openCast()
        val state = controller.cast.first { !it.discovering }

        assertTrue(state.sheetVisible)
        assertEquals(listOf(tv), state.devices)
        assertFalse(state.noDevicesFound)
    }

    @Test
    fun noDevicesShowsHintInsteadOfBlankList() = runTest {
        val controller = controller(ScriptedDlnaCastApi())
        controller.start(listOf(line1), 0, 0)

        controller.openCast()
        val state = controller.cast.first { !it.discovering }

        assertTrue(state.noDevicesFound)
        assertTrue(state.devices.isEmpty())
    }

    @Test
    fun discoveryErrorIsReportedSeparately() = runTest {
        val controller = controller(ScriptedDlnaCastApi(failDiscovery = true))
        controller.start(listOf(line1), 0, 0)

        controller.openCast()
        val state = controller.cast.first { !it.discovering }

        assertTrue(state.discoveryFailed)
        assertFalse(state.noDevicesFound)
    }

    @Test
    fun castingPushesCurrentEpisodeUrl() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.start(listOf(line1), 0, 0)

        controller.openCast()
        controller.cast.first { !it.discovering }
        controller.castTo(tv)
        val state = controller.cast.first { !it.casting }

        assertTrue(state.castConnected)
        assertEquals(tv, state.device)
        assertEquals("https://a/1.m3u8", state.castUrl)
        assertEquals("https://a/1.m3u8", api.castCalls.single().second)
        assertEquals("第01集 · 线路1", api.castCalls.single().third)
        assertFalse(state.needsRecast)
    }

    @Test
    fun rejectedCastKeepsPanelWithFailure() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv), acceptCast = false)
        val controller = controller(api)
        controller.start(listOf(line1), 0, 0)

        controller.openCast()
        controller.cast.first { !it.discovering }
        controller.castTo(tv)
        val state = controller.cast.first { !it.casting }

        assertTrue(state.castFailed)
        assertTrue(state.sheetVisible)
        assertNull(state.device)
    }

    @Test
    fun switchingLineRecastsNewLineUrl() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.start(listOf(line1, line2), 0, 0)

        controller.openCast()
        controller.cast.first { !it.discovering }
        controller.castTo(tv)
        controller.cast.first { !it.casting }

        // 播放失败后一键切换线路：投出的是线路2 的地址
        controller.retryAndSwitchLine()
        val stale = controller.cast.value
        assertTrue(stale.needsRecast)

        controller.openCast()
        controller.cast.first { !it.discovering }
        controller.castTo(tv)
        val state = controller.cast.first { !it.casting }

        assertEquals("https://b/1.m3u8", api.castCalls.last().second)
        assertEquals("https://b/1.m3u8", state.castUrl)
        assertFalse(state.needsRecast)
    }

    @Test
    fun stopCastClearsDeviceAndTellsDlna() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.start(listOf(line1), 0, 0)
        controller.openCast()
        controller.cast.first { !it.discovering }
        controller.castTo(tv)
        controller.cast.first { !it.casting }

        controller.stopCast()
        val state = controller.cast.value

        assertNull(state.device)
        assertNull(state.castUrl)
        assertFalse(state.castConnected)
        assertTrue(api.stopCalls >= 1)
    }
}
