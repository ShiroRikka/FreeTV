package com.github.shirorikka.freetv.data.user

import kotlinx.serialization.Serializable

/**
 * 本地持久化的用户数据快照。
 *
 * 后续票在此追加收藏、播放记录、搜索历史、播放器与播放源偏好等字段：
 * 每个新字段都必须带默认值，保证旧数据与缺失字段可读；
 * 已有字段不要改名（会丢失已保存的用户偏好）。
 */
@Serializable
data class UserData(
    val themeMode: ThemeMode = ThemeMode.System,
)
