package com.github.shirorikka.freetv.data.config

import com.github.shirorikka.freetv.data.user.UserData

/**
 * 播放源启用状态与排序偏好（issue #27）的纯函数层：
 * 把 [UserData.enabledBySourceApi] / [UserData.sourceOrder] 应用到当前配置的播放源列表。
 *
 * 规则：
 * - 偏好中缺失的 api 视为启用（新源与旧数据默认启用）；
 * - 排序只保留当前配置中仍存在的源：先按 [UserData.sourceOrder] 中出现的 api 排列，
 *   未列出的配置源按配置顺序追加；偏好中已移除源的旧记录被忽略；
 * - 所有写操作都只接受当前配置中的源 api，未配置的 api 不改变偏好。
 */
object SourcePreferences {

    /** 该播放源是否启用：未记录时默认启用。 */
    fun isEnabled(api: String, data: UserData): Boolean =
        data.enabledBySourceApi[api] ?: true

    /** 当前配置的全部播放源（含禁用），按用户保存的顺序排列，未列出的按配置顺序追加。 */
    fun orderedSources(sources: List<PlaySource>, data: UserData): List<PlaySource> {
        val orderIndex = data.sourceOrder.withIndex().associate { (index, api) -> api to index }
        return sources.sortedBy { orderIndex[it.api] ?: Int.MAX_VALUE }
    }

    /** 参与搜索与过滤条的播放源：仅启用源，顺序同 [orderedSources]。 */
    fun orderedEnabledSources(sources: List<PlaySource>, data: UserData): List<PlaySource> =
        orderedSources(sources, data).filter { isEnabled(it.api, data) }

    /** 当前配置中已启用的播放源数量。 */
    fun enabledCount(sources: List<PlaySource>, data: UserData): Int =
        sources.count { isEnabled(it.api, data) }

    /**
     * 切换某播放源的启用状态，返回更新后的用户数据快照。
     * 未在当前配置中的 api 不改变快照；值未变化时原样返回。
     */
    fun withSourceEnabled(
        sources: List<PlaySource>,
        data: UserData,
        api: String,
        enabled: Boolean,
    ): UserData {
        if (sources.none { it.api == api }) return data
        if (isEnabled(api, data) == enabled) return data
        return data.copy(enabledBySourceApi = data.enabledBySourceApi + (api to enabled))
    }

    /**
     * 把当前配置中的 [api] 播放源上移/下移 [delta] 位（-1 上移，+1 下移），
     * 返回更新后的用户数据快照：先把当前配置源的完整顺序物化为 [UserData.sourceOrder]，
     * 再交换相邻位置；已在边界或未配置的 api 不改变展示顺序。
     */
    fun withSourceMoved(
        sources: List<PlaySource>,
        data: UserData,
        api: String,
        delta: Int,
    ): UserData {
        val currentOrder = orderedSources(sources, data).map { it.api }.distinct()
        val index = currentOrder.indexOf(api)
        if (index < 0) return data
        val target = (index + delta).coerceIn(0, currentOrder.lastIndex)
        if (target == index) {
            // 边界处移动：顺序不变，仅物化当前完整顺序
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
