package com.github.shirorikka.freetv.data.user

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * 本地持久化的用户数据快照。
 *
 * 后续票在此追加收藏、播放记录、搜索历史、播放器与播放源偏好等字段：
 * 每个新字段都必须带默认值，保证旧数据与缺失字段可读；
 * 已有字段不要改名（会丢失已保存的用户偏好）。
 *
 * @param themeMode 主题偏好，默认跟随系统。
 * @param playerSpeed 播放倍速偏好（见 [PLAYER_SPEED_OPTIONS]），默认 1.0 倍速。
 *   默认值不写入 JSON（保持与旧版本存储格式兼容）；读取到非法值时由
 *   [sanitized] 回退为 [DEFAULT_PLAYER_SPEED]。
 * @param exactMatchEnabled 搜索“精确匹配”开关（issue #23），默认开启：
 *   开启时搜索结果只保留规整标题包含规整查询的条目。默认值不写入 JSON
 *   （保持与旧版本存储格式兼容，旧数据缺该字段时读为开启）。
 * @param autoNextEpisode 播放器“自动下一集”开关（issue #33），默认开启：
 *   一集播完后自动切到当前线路的下一集；关闭时播完只展示结束状态（重播/返回）。
 *   默认值不写入 JSON（保持与旧版本存储格式兼容，旧数据缺该字段时读为开启）。
 */
@Serializable
data class UserData(
    val themeMode: ThemeMode = ThemeMode.System,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val playerSpeed: Float = DEFAULT_PLAYER_SPEED,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val exactMatchEnabled: Boolean = DEFAULT_EXACT_MATCH_ENABLED,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val autoNextEpisode: Boolean = DEFAULT_AUTO_NEXT_EPISODE,
) {
    /**
     * 规范化后的播放倍速：只承认菜单中提供的倍速值；其余（<=0、非有限值、
     * 未知档位）一律回退到 1.0 倍速。
     */
    val normalizedPlayerSpeed: Float
        get() = normalizePlayerSpeed(playerSpeed)

    /** 去除非法字段值后的快照；写入存储前与从存储读出后都调用。 */
    fun sanitized(): UserData =
        if (playerSpeed == normalizedPlayerSpeed) this
        else copy(playerSpeed = normalizedPlayerSpeed)

    companion object {
        const val DEFAULT_PLAYER_SPEED = 1.0f

        /** 搜索“精确匹配”开关默认值：开启。 */
        const val DEFAULT_EXACT_MATCH_ENABLED = true

        /** 播放器“自动下一集”开关默认值：开启。 */
        const val DEFAULT_AUTO_NEXT_EPISODE = true

        /** 倍速菜单的可选值，按从小到大排列。 */
        val PLAYER_SPEED_OPTIONS: List<Float> =
            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

        /** 把任意输入规范为菜单内的倍速；非法值回退 [DEFAULT_PLAYER_SPEED]。 */
        fun normalizePlayerSpeed(speed: Float): Float =
            if (speed in PLAYER_SPEED_OPTIONS) speed else DEFAULT_PLAYER_SPEED
    }
}
