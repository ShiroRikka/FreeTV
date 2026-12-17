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
 * @param enabledBySourceApi 每个播放源的启用状态（issue #27），键为播放源 `api`：
 *   缺失的键视为启用（新源与旧数据默认启用）；显式保存 `false` 表示禁用。
 *   默认空表不写入 JSON（保持与旧版本存储格式兼容）。
 * @param sourceOrder 播放源的展示与搜索顺序（issue #27），元素为播放源 `api`：
 *   按保存顺序排在前，未列出的配置源按配置顺序追加；已不在配置中的 api 被忽略。
 *   默认空表不写入 JSON（保持与旧版本存储格式兼容）。
 * @param autoNextEpisode 播放器“自动下一集”开关（issue #33），默认开启：
 *   一集播完后自动切到当前线路的下一集；关闭时播完只展示结束状态（重播/返回）。
 *   默认值不写入 JSON（保持与旧版本存储格式兼容，旧数据缺该字段时读为开启）。
 * @param playRecords 播放记录（issue #34），唯一键为（[PlayRecord.sourceApi],
 *   [PlayRecord.vodId]）：同一部影片只保留最近观看的线路/集/位置/完成标记。
 *   默认空表不写入 JSON（保持与旧版本存储格式兼容，旧数据缺该字段时读为空）。
 *   读取后与写入前经 [sanitizePlayRecords] 清洗（空键丢弃、重复键保留最新、负值收敛、
 *   限制总条数）。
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
    val enabledBySourceApi: Map<String, Boolean> = emptyMap(),
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val sourceOrder: List<String> = emptyList(),
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val autoNextEpisode: Boolean = DEFAULT_AUTO_NEXT_EPISODE,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val playRecords: List<PlayRecord> = emptyList(),
) {
    /**
     * 规范化后的播放倍速：只承认菜单中提供的倍速值；其余（<=0、非有限值、
     * 未知档位）一律回退到 1.0 倍速。
     */
    val normalizedPlayerSpeed: Float
        get() = normalizePlayerSpeed(playerSpeed)

    /** 去除非法字段值后的快照；写入存储前与从存储读出后都调用。 */
    fun sanitized(): UserData = copy(
        playerSpeed = normalizedPlayerSpeed,
        enabledBySourceApi = enabledBySourceApi.filterKeys { it.isNotBlank() },
        sourceOrder = sourceOrder.filter { it.isNotBlank() }.distinct(),
        playRecords = sanitizePlayRecords(playRecords),
    )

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
