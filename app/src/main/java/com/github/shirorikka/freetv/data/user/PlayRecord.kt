package com.github.shirorikka.freetv.data.user

import kotlinx.serialization.Serializable

/**
 * 一条播放记录（issue #34）：记录某部影片最近一次观看的线路/集与播放位置。
 *
 * 唯一键为（[sourceApi], [vodId]）——同一部影片只保留一条记录，跟踪最近观看的
 * 线路与集；切换线路/集或续播后由控制器用新记录替换旧记录。
 *
 * 所有字段带默认值：旧数据缺字段或未来新增字段时宽容读取。写入存储前与读出后
 * 都会经 [sanitized]（负值收敛、位置不超过时长），整表再经 [sanitizePlayRecords]
 * （丢弃空键、按唯一键去重保留更新时间较新者、限制总条数）。
 *
 * @param sourceApi 播放源 `api`（唯一键之一）。
 * @param vodId 该播放源上的影片 id（唯一键之一）。
 * @param title 片名（保存时的影片标题，用于后续播放记录列表展示）。
 * @param posterUrl 封面地址；无封面时为 null。
 * @param year 上映年份；缺失为 null。
 * @param remarks 备注（如"更新至204集"）；缺失为 null。
 * @param lineIndex 最近观看的线路下标（≥ 0）。
 * @param lineName 最近观看的线路名。
 * @param episodeIndex 最近观看的集下标（≥ 0）。
 * @param episodeName 最近观看的集名（如"第01集"）。
 * @param positionMs 播放位置（毫秒，0..durationMs，时长未知时只保证 ≥ 0）。
 * @param durationMs 媒体总时长（毫秒）；未知为 0。
 * @param completed 是否已播完（达到完成阈值或收到播放结束事件）；已完成的记录
 *   下次从头播放，不参与续播。
 * @param updatedAtMillis 最近一次更新时间（毫秒时间戳）。
 */
@Serializable
data class PlayRecord(
    val sourceApi: String = "",
    val vodId: String = "",
    val title: String = "",
    val posterUrl: String? = null,
    val year: String? = null,
    val remarks: String? = null,
    val lineIndex: Int = 0,
    val lineName: String = "",
    val episodeIndex: Int = 0,
    val episodeName: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val updatedAtMillis: Long = 0L,
) {
    /** 唯一键是否有效：播放源 api 与影片 id 都不能为空白。 */
    val hasValidKey: Boolean get() = hasValidKey(sourceApi, vodId)

    /** 是否属于唯一键（[sourceApi], [vodId]）对应的影片。 */
    fun matches(sourceApi: String, vodId: String): Boolean =
        this.sourceApi == sourceApi && this.vodId == vodId

    /** 去除非法字段值后的记录：负值归零、位置收敛到 0..时长，键去首尾空白。 */
    fun sanitized(): PlayRecord {
        val safeDuration = durationMs.coerceAtLeast(0L)
        val safePosition = positionMs.coerceAtLeast(0L).let { position ->
            if (safeDuration > 0L) position.coerceAtMost(safeDuration) else position
        }
        return copy(
            sourceApi = sourceApi.trim(),
            vodId = vodId.trim(),
            lineIndex = lineIndex.coerceAtLeast(0),
            episodeIndex = episodeIndex.coerceAtLeast(0),
            positionMs = safePosition,
            durationMs = safeDuration,
            updatedAtMillis = updatedAtMillis.coerceAtLeast(0L),
        )
    }

    /** 内容是否一致（忽略更新时间），用于避免相同进度重复写盘。 */
    fun sameContentAs(other: PlayRecord?): Boolean =
        other != null && copy(updatedAtMillis = 0L) == other.copy(updatedAtMillis = 0L)
}

/** 收藏 / 播放记录共用的唯一键有效性判定：播放源 api 与影片 id 都不能为空白。 */
fun hasValidKey(sourceApi: String, vodId: String): Boolean =
    sourceApi.isNotBlank() && vodId.isNotBlank()

/** 播放记录最多保留的条数：超出时只保留最近更新的记录，避免偏好文件无限增长。 */
const val MAX_PLAY_RECORDS: Int = 500

/**
 * 清洗播放记录列表：
 * - 丢弃唯一键为空白的记录；
 * - 同一（sourceApi, vodId）只保留 [PlayRecord.updatedAtMillis] 最新的一条
 *   （时间相同保留列表中靠后的，符合"后写覆盖先写"的直觉），保持首次出现顺序；
 * - 单条记录经 [PlayRecord.sanitized] 收敛负值与越界位置；
 * - 超过 [MAX_PLAY_RECORDS] 时按更新时间倒序保留最近的若干条。
 */
fun sanitizePlayRecords(records: List<PlayRecord>): List<PlayRecord> {
    if (records.isEmpty()) return emptyList()
    val byKey = LinkedHashMap<Pair<String, String>, PlayRecord>()
    for (raw in records) {
        val record = raw.sanitized()
        if (!record.hasValidKey) continue
        val key = record.sourceApi to record.vodId
        val existing = byKey[key]
        if (existing == null || record.updatedAtMillis >= existing.updatedAtMillis) {
            byKey[key] = record
        }
    }
    if (byKey.size <= MAX_PLAY_RECORDS) return byKey.values.toList()
    return byKey.values
        .sortedByDescending { it.updatedAtMillis }
        .take(MAX_PLAY_RECORDS)
}
