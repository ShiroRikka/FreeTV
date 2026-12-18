package com.github.shirorikka.takanashi.data.config

import com.github.shirorikka.takanashi.data.user.UserData

/**
 * 播放源启用状态与排序偏好（以规则标识为键）的纯函数层：
 * 把 [UserData.enabledBySourceApi] / [UserData.sourceOrder] 应用到播放源列表。
 * 持久化字段名沿用 `enabledBySourceApi` / `sourceOrder`，值改为规则标识。
 */
object SourcePreferences {

    /** 该播放源是否启用：未记录时默认启用。 */
    fun isEnabled(ruleId: String, data: UserData): Boolean =
        data.enabledBySourceApi[ruleId] ?: true

    /** 全部播放源（含禁用），按用户保存的顺序排列，未列出的按原顺序追加。 */
    fun orderedSources(sources: List<PlaySource>, data: UserData): List<PlaySource> {
        val orderIndex = data.sourceOrder.withIndex().associate { (index, ruleId) -> ruleId to index }
        return sources.sortedBy { orderIndex[it.ruleId] ?: Int.MAX_VALUE }
    }

    /** 参与搜索与过滤条的播放源：仅启用源，顺序同 [orderedSources]。 */
    fun orderedEnabledSources(sources: List<PlaySource>, data: UserData): List<PlaySource> =
        orderedSources(sources, data).filter { isEnabled(it.ruleId, data) }

    /** 当前播放源中已启用的数量。 */
    fun enabledCount(sources: List<PlaySource>, data: UserData): Int =
        sources.count { isEnabled(it.ruleId, data) }

    /** 切换某播放源的启用状态，返回更新后的用户数据快照。 */
    fun withSourceEnabled(
        sources: List<PlaySource>,
        data: UserData,
        ruleId: String,
        enabled: Boolean,
    ): UserData {
        if (sources.none { it.ruleId == ruleId }) return data
        if (isEnabled(ruleId, data) == enabled) return data
        return data.copy(enabledBySourceApi = data.enabledBySourceApi + (ruleId to enabled))
    }

    /** 把当前播放源中的 [ruleId] 上移/下移 [delta] 位。 */
    fun withSourceMoved(
        sources: List<PlaySource>,
        data: UserData,
        ruleId: String,
        delta: Int,
    ): UserData {
        val currentOrder = orderedSources(sources, data).map { it.ruleId }.distinct()
        val index = currentOrder.indexOf(ruleId)
        if (index < 0) return data
        val target = (index + delta).coerceIn(0, currentOrder.lastIndex)
        if (target == index) {
            val materialized = data.copy(sourceOrder = currentOrder)
            return if (materialized == data) data else materialized
        }
        val swapped = currentOrder.toMutableList().apply {
            val moved = removeAt(index)
            add(target, moved)
        }
        return data.copy(sourceOrder = swapped)
    }
}
