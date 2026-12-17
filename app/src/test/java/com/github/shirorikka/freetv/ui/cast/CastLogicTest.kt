package com.github.shirorikka.freetv.ui.cast

import com.github.shirorikka.freetv.data.cast.CastDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CastLogic] 的行为测试：投屏面板的设备发现、选择设备投出、未发现设备提示，
 * 以及"切换线路后重新投屏新线路地址"的完整状态机。
 *
 * 票 #6 验收标准的 JVM 覆盖点。真实 DLNA 收发不在自动化测试范围内（见 spec
 * Testing Decisions），这里只断言用户可见的状态变化。
 */
class CastLogicTest {

    private val tv = CastDevice(
        id = "uuid:tv-1",
        name = "客厅电视",
        address = "192.168.1.10",
        isTv = true,
    )
    private val speaker = CastDevice(
        id = "uuid:box-1",
        name = "书房音箱",
        address = "192.168.1.20",
        isTv = false,
    )
    private val line1Url = "https://a.example/1.m3u8"
    private val line2Url = "https://b.example/1.m3u8"

    /** 打开面板：开始发现设备，未发现设备前不显示"没有设备"提示。 */
    @Test
    fun openingPanelStartsDiscovery() {
        val state = CastLogic.open(CastUiState(), mediaUrl = line1Url, title = "第01集")

        assertTrue(state.sheetVisible)
        assertTrue(state.discovering)
        assertEquals(emptyList<CastDevice>(), state.devices)
        assertFalse(state.noDevicesFound)
        assertTrue(state.canCast)
        assertEquals("第01集", state.title)
    }

    /** 没有可播地址（未选集）时不该发起发现，也不该显示"没有设备"。 */
    @Test
    fun openingPanelWithoutMediaDoesNotDiscover() {
        val state = CastLogic.open(CastUiState(), mediaUrl = null, title = null)

        assertTrue(state.sheetVisible)
        assertFalse(state.discovering)
        assertFalse(state.canCast)
        assertFalse(state.noDevicesFound)
    }

    /** 发现结果按"电视优先"排序，同名时按名称。 */
    @Test
    fun discoveredDevicesPutTvsFirst() {
        val state = CastLogic.discovered(
            CastLogic.open(CastUiState(), mediaUrl = line1Url, title = null),
            listOf(speaker, tv),
        )

        assertFalse(state.discovering)
        assertEquals(listOf(tv, speaker), state.devices)
        assertFalse(state.noDevicesFound)
        assertFalse(state.discoveryFailed)
    }

    /** 未发现设备：显示明确提示（而非空白），且不是"发现出错"。 */
    @Test
    fun emptyDiscoveryShowsNoDevicesHint() {
        val state = CastLogic.discovered(
            CastLogic.open(CastUiState(), mediaUrl = line1Url, title = null),
            emptyList(),
        )

        assertTrue(state.noDevicesFound)
        assertFalse(state.discoveryFailed)
        assertFalse(state.discovering)
    }

    /** 发现过程本身出错（如组播被系统拒绝）与"没有设备"区分开。 */
    @Test
    fun discoveryErrorIsNotReportedAsNoDevices() {
        val state = CastLogic.discoveryFailed(
            CastLogic.open(CastUiState(), mediaUrl = line1Url, title = null),
        )

        assertTrue(state.discoveryFailed)
        assertFalse(state.noDevicesFound)
        assertFalse(state.discovering)
    }

    /** 关闭面板：收起并停止发现，已投出的设备与地址保留。 */
    @Test
    fun closingPanelKeepsCast() {
        val casting = CastLogic.castSucceeded(
            CastLogic.castStarted(CastLogic.open(CastUiState(), line1Url, "第01集"), tv),
            tv,
        )

        val state = CastLogic.close(casting.copy(sheetVisible = true, discovering = true))

        assertFalse(state.sheetVisible)
        assertFalse(state.discovering)
        assertEquals(tv, state.device)
        assertEquals(line1Url, state.castUrl)
    }

    /** 选择设备后投出：面板收起，记录设备与地址，不再提示重新投屏。 */
    @Test
    fun castingToDeviceRecordsUrl() {
        val started = CastLogic.castStarted(
            CastLogic.discovered(
                CastLogic.open(CastUiState(), line1Url, "第01集"),
                listOf(tv),
            ),
            tv,
        )
        assertTrue(started.casting)
        assertEquals(tv, started.castingTo)
        assertNull(started.device)
        assertFalse(started.castConnected)

        val state = CastLogic.castSucceeded(started, tv)

        assertFalse(state.casting)
        assertFalse(state.sheetVisible)
        assertFalse(state.castFailed)
        assertNull(state.castingTo)
        assertEquals(tv, state.device)
        assertEquals(line1Url, state.castUrl)
        assertTrue(state.castConnected)
        assertFalse(state.needsRecast)
    }

    /** 设备拒绝投屏：面板保留并提示失败，不假装投出成功。 */
    @Test
    fun castFailureIsReported() {
        val state = CastLogic.castFailed(
            CastLogic.castStarted(CastLogic.open(CastUiState(), line1Url, null), tv),
        )

        assertFalse(state.casting)
        assertTrue(state.castFailed)
        assertTrue(state.sheetVisible)
        assertNull(state.castingTo)
        assertNull(state.device)
        assertNull(state.castUrl)
        assertFalse(state.castConnected)
    }

    /** 切换线路：已投出的地址变旧，提示需要重新投屏。 */
    @Test
    fun switchingLineMarksCastStale() {
        val casting = CastLogic.castSucceeded(
            CastLogic.castStarted(CastLogic.open(CastUiState(), line1Url, "第01集"), tv),
            tv,
        )

        val state = CastLogic.mediaChanged(casting, line2Url, "第01集")

        assertTrue(state.needsRecast)
        assertEquals(tv, state.device)
        assertEquals(line1Url, state.castUrl)
        assertEquals(line2Url, state.mediaUrl)
    }

    /** 重新投屏使用当前（新）线路地址，之后不再提示重新投屏。 */
    @Test
    fun recastUsesNewLineUrl() {
        val stale = CastLogic.mediaChanged(
            CastLogic.castSucceeded(
                CastLogic.castStarted(CastLogic.open(CastUiState(), line1Url, "第01集"), tv),
                tv,
            ),
            line2Url,
            "第01集",
        )

        val state = CastLogic.castSucceeded(
            CastLogic.castStarted(CastLogic.open(stale, stale.mediaUrl, stale.title), tv),
            tv,
        )

        assertEquals(line2Url, state.castUrl)
        assertFalse(state.needsRecast)
        assertEquals(tv, state.device)
    }

    /** 换集但不换地址（同一集重新加载）不算线路切换。 */
    @Test
    fun sameUrlDoesNotMarkCastStale() {
        val casting = CastLogic.castSucceeded(
            CastLogic.castStarted(CastLogic.open(CastUiState(), line1Url, "第01集"), tv),
            tv,
        )

        val state = CastLogic.mediaChanged(casting, line1Url, "第01集")

        assertFalse(state.needsRecast)
        assertEquals(line1Url, state.castUrl)
    }

    /** 停止投屏：设备与地址清空，播放页回到"未投屏"状态。 */
    @Test
    fun stopClearsCast() {
        val state = CastLogic.stop(
            CastLogic.castSucceeded(
                CastLogic.castStarted(CastLogic.open(CastUiState(), line1Url, null), tv),
                tv,
            ),
        )

        assertNull(state.device)
        assertNull(state.castUrl)
        assertFalse(state.castConnected)
        assertFalse(state.needsRecast)
    }
}
