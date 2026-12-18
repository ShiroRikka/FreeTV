package com.github.shirorikka.takanashi.data.config

import com.github.shirorikka.takanashi.data.user.UserData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放源启用状态与排序偏好（issue #27）的纯函数规则：
 * - 缺省（未记录）的源默认启用；
 * - 排序只按已保存的 api 顺序排列配置中仍存在的源，已移除源在偏好中的旧记录被忽略，
 *   新源（未在排序中）按配置顺序排在已排序源之后；
 * - 禁用源从可搜索列表与过滤条中剔除；
 * - 切换启用/上移下移产生更新后的偏好快照，移动时先把当前配置源顺序物化再交换。
 */
class SourcePreferencesTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")
    private val sourceC = PlaySource(ruleId = "https://c.example/api.php/provide/vod", name = "源C", api = "https://c.example/api.php/provide/vod")
    private val sources = listOf(sourceA, sourceB, sourceC)

    @Test
    fun sourcesAreEnabledAndKeepConfigOrderWithoutPreferences() {
        val data = UserData()

        assertTrue(SourcePreferences.isEnabled(sourceA.api, data))
        assertEquals(listOf(sourceA, sourceB, sourceC), SourcePreferences.orderedSources(sources, data))
        assertEquals(
            listOf(sourceA, sourceB, sourceC),
            SourcePreferences.orderedEnabledSources(sources, data),
        )
        assertEquals(3, SourcePreferences.enabledCount(sources, data))
    }

    @Test
    fun savedOrderDrivesOutputAndUnknownRemovedApisAreIgnored() {
        val data = UserData(
            sourceOrder = listOf(
                "https://removed.example/api.php/provide/vod",
                sourceC.api,
                sourceA.api,
            ),
        )

        assertEquals(listOf(sourceC, sourceA, sourceB), SourcePreferences.orderedSources(sources, data))
        assertEquals(
            listOf(sourceC, sourceA, sourceB),
            SourcePreferences.orderedEnabledSources(sources, data),
        )
    }

    @Test
    fun disabledSourcesAreExcludedFromEnabledListButKeepTheirPlaceInAllSources() {
        val data = UserData(
            sourceOrder = listOf(sourceC.api, sourceB.api, sourceA.api),
            enabledBySourceApi = mapOf(sourceB.api to false),
        )

        assertFalse(SourcePreferences.isEnabled(sourceB.api, data))
        assertTrue(SourcePreferences.isEnabled(sourceA.api, data))
        assertEquals(listOf(sourceC, sourceB, sourceA), SourcePreferences.orderedSources(sources, data))
        assertEquals(listOf(sourceC, sourceA), SourcePreferences.orderedEnabledSources(sources, data))
        assertEquals(2, SourcePreferences.enabledCount(sources, data))
    }

    @Test
    fun togglingPersistsExplicitBooleanAndIgnoresUnconfiguredApis() {
        val disabled = SourcePreferences.withSourceEnabled(sources, UserData(), sourceB.api, false)
        assertEquals(mapOf(sourceB.api to false), disabled.enabledBySourceApi)
        assertFalse(SourcePreferences.isEnabled(sourceB.api, disabled))

        val reEnabled = SourcePreferences.withSourceEnabled(sources, disabled, sourceB.api, true)
        assertTrue(SourcePreferences.isEnabled(sourceB.api, reEnabled))
        assertEquals(3, SourcePreferences.enabledCount(sources, reEnabled))

        val untouched = SourcePreferences.withSourceEnabled(sources, disabled, "https://unknown.example/api", false)
        assertEquals(disabled, untouched)
    }

    @Test
    fun movingSourceMaterializesCurrentConfigOrderThenSwapsAndClampsAtEdges() {
        val initial = UserData()
        val order = listOf(sourceA.api, sourceB.api, sourceC.api)

        val movedUp = SourcePreferences.withSourceMoved(sources, initial, sourceB.api, -1)
        assertEquals(listOf(sourceB.api, sourceA.api, sourceC.api), movedUp.sourceOrder)
        assertEquals(
            listOf(sourceB, sourceA, sourceC),
            SourcePreferences.orderedSources(sources, movedUp),
        )

        val movedDown = SourcePreferences.withSourceMoved(sources, movedUp, sourceB.api, +1)
        assertEquals(order, movedDown.sourceOrder)
        assertEquals(listOf(sourceA, sourceB, sourceC), SourcePreferences.orderedSources(sources, movedDown))

        // 已在顶部上移 / 已在底部下移：顺序不变
        val clampedTop = SourcePreferences.withSourceMoved(sources, initial, sourceA.api, -1)
        assertEquals(order, clampedTop.sourceOrder)
        val clampedBottom = SourcePreferences.withSourceMoved(sources, initial, sourceC.api, +1)
        assertEquals(order, clampedBottom.sourceOrder)

        // 未配置的源：偏好不变
        assertEquals(initial, SourcePreferences.withSourceMoved(sources, initial, "https://unknown.example/api", 1))
    }

    @Test
    fun moveRespectsSavedOrderAndAppendsNewSourcesAfterIt() {
        val sourceD = PlaySource(ruleId = "https://d.example/api.php/provide/vod", name = "源D", api = "https://d.example/api.php/provide/vod")
        val saved = UserData(sourceOrder = listOf(sourceC.api, sourceA.api))
        val currentSources = listOf(sourceA, sourceB, sourceC, sourceD)

        // 当前实际顺序应为 [C, A, B, D]；把新源 B 上移一位 → [C, B, A, D]
        val moved = SourcePreferences.withSourceMoved(currentSources, saved, sourceB.api, -1)

        assertEquals(listOf(sourceC.api, sourceB.api, sourceA.api, sourceD.api), moved.sourceOrder)
        assertEquals(
            listOf(sourceC, sourceB, sourceA, sourceD),
            SourcePreferences.orderedSources(currentSources, moved),
        )
    }
}
