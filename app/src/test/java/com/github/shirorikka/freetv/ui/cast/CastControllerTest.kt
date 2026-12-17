package com.github.shirorikka.freetv.ui.cast

import com.github.shirorikka.freetv.data.cast.CastDevice
import com.github.shirorikka.freetv.data.cast.DlnaCastApi
import com.github.shirorikka.freetv.data.detail.Episode
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.ui.player.PlayerController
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
 * [CastController] 的接线测试：状态机本身由 [CastLogicTest] 覆盖，这里断言
 * 控制器把用户动作与 DLNA 结果正确翻译成投屏状态，并且**在切换线路之后**
 * 推给电视的是新线路的地址（直投验收标准）。
 */
class CastControllerTest {

    private val tv = CastDevice(
        id = "uuid:tv-1",
        name = "客厅电视",
        address = "192.168.1.10",
        isTv = true,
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

    /** 投屏协程跑在测试调度器上，runTest 才能等到它们完成。 */
    private fun TestScope.controller(api: DlnaCastApi): CastController = CastController(
        castApi = api,
        scope = CoroutineScope(
            backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
        ),
    )

    private suspend fun CastController.discoveredState() = state.first { !it.discovering }

    @Test
    fun openDiscoversAndListsDevices() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.onMediaChanged("https://a/1.m3u8", "第01集 · 线路1")

        controller.open()
        val state = controller.discoveredState()

        assertTrue(state.sheetVisible)
        assertEquals(listOf(tv), state.devices)
        assertFalse(state.noDevicesFound)
    }

    @Test
    fun noDevicesShowsHintInsteadOfBlankList() = runTest {
        val controller = controller(ScriptedDlnaCastApi())
        controller.onMediaChanged("https://a/1.m3u8", "第01集 · 线路1")

        controller.open()
        val state = controller.discoveredState()

        assertTrue(state.noDevicesFound)
        assertTrue(state.devices.isEmpty())
    }

    /** 搜索本身失败（组播被拒）时同样落到"未发现设备"，而不是崩到 UI。 */
    @Test
    fun discoveryFailureFallsBackToNoDevicesHint() = runTest {
        val controller = controller(ScriptedDlnaCastApi(failDiscovery = true))
        controller.onMediaChanged("https://a/1.m3u8", "第01集 · 线路1")

        controller.open()
        val state = controller.discoveredState()

        assertTrue(state.noDevicesFound)
        assertFalse(state.discovering)
    }

    @Test
    fun castingPushesCurrentEpisodeUrl() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.onMediaChanged("https://a/1.m3u8", "第01集 · 线路1")

        controller.open()
        controller.discoveredState()
        controller.castTo(tv)
        val state = controller.state.first { !it.casting }

        assertTrue(state.castConnected)
        assertEquals(tv, state.active?.device)
        assertEquals("https://a/1.m3u8", state.active?.url)
        assertEquals("https://a/1.m3u8", api.castCalls.single().second)
        assertEquals("第01集 · 线路1", api.castCalls.single().third)
        assertFalse(state.needsRecast)
    }

    @Test
    fun rejectedCastKeepsPanelWithFailure() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv), acceptCast = false)
        val controller = controller(api)
        controller.onMediaChanged("https://a/1.m3u8", "第01集 · 线路1")

        controller.open()
        controller.discoveredState()
        controller.castTo(tv)
        val state = controller.state.first { !it.casting }

        assertTrue(state.castFailed)
        assertTrue(state.sheetVisible)
        assertNull(state.active)
    }

    /** 切换线路后重新投屏，推给电视的必须是新线路地址。 */
    @Test
    fun switchingLineRecastsNewLineUrl() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.onMediaChanged("https://a/1.m3u8", "第01集 · 线路1")

        controller.open()
        controller.discoveredState()
        controller.castTo(tv)
        controller.state.first { !it.casting }

        // 播放失败后一键切换线路：投屏状态标记为过期
        val player = PlayerController(controller)
        player.start(listOf(line1, line2), 0, 0)
        player.retryAndSwitchLine()
        assertTrue(controller.state.value.needsRecast)
        assertEquals("https://a/1.m3u8", controller.state.value.active?.url)

        controller.open()
        controller.discoveredState()
        controller.castTo(tv)
        val state = controller.state.first { !it.casting }

        assertEquals("https://b/1.m3u8", api.castCalls.last().second)
        assertEquals("https://b/1.m3u8", state.active?.url)
        assertFalse(state.needsRecast)
    }

    @Test
    fun stopClearsActiveCastAndTellsDlna() = runTest {
        val api = ScriptedDlnaCastApi(devices = listOf(tv))
        val controller = controller(api)
        controller.onMediaChanged("https://a/1.m3u8", "第01集 · 线路1")
        controller.open()
        controller.discoveredState()
        controller.castTo(tv)
        controller.state.first { !it.casting }

        controller.stop()
        val state = controller.state.value

        assertNull(state.active)
        assertFalse(state.castConnected)
        assertTrue(api.stopCalls >= 1)
    }
}
