package com.github.shirorikka.takanashi.data.user

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 一条播放记录：记录某部影片最近一次观看的线路/集与播放位置。
 *
 * 唯一键为（[ruleId], [vodId]）。JSON 键沿用旧字段名 `ruleId`。
 */
@Serializable
data class PlayRecord(
    @SerialName("sourceApi")
    val ruleId: String = "",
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
    /** 唯一键是否有效：规则标识与影片 id 都不能为空白。 */
    val hasValidKey: Boolean get() = hasValidKey(ruleId, vodId)

    /** 是否属于唯一键（[ruleId], [vodId]）对应的影片。 */
    fun matches(ruleId: String, vodId: String): Boolean =
        this.ruleId == ruleId && this.vodId == vodId

    /** 去除非法字段值后的记录。 */
    fun sanitized(): PlayRecord {
        val safeDuration = durationMs.coerceAtLeast(0L)
        val safePosition = positionMs.coerceAtLeast(0L).let { position ->
            if (safeDuration > 0L) position.coerceAtMost(safeDuration) else position
        }
        return copy(
            ruleId = ruleId.trim(),
            vodId = vodId.trim(),
            lineIndex = lineIndex.coerceAtLeast(0),
            episodeIndex = episodeIndex.coerceAtLeast(0),
            positionMs = safePosition,
            durationMs = safeDuration,
            updatedAtMillis = updatedAtMillis.coerceAtLeast(0L),
        )
    }

    /** 内容是否一致（忽略更新时间）。 */
    fun sameContentAs(other: PlayRecord?): Boolean =
        other != null && copy(updatedAtMillis = 0L) == other.copy(updatedAtMillis = 0L)
}

/** 收藏 / 播放记录共用的唯一键有效性判定。 */
fun hasValidKey(ruleId: String, vodId: String): Boolean =
    ruleId.isNotBlank() && vodId.isNotBlank()

/** 播放记录最多保留的条数。 */
const val MAX_PLAY_RECORDS: Int = 500

/** 清洗播放记录列表。 */
fun sanitizePlayRecords(records: List<PlayRecord>): List<PlayRecord> {
    if (records.isEmpty()) return emptyList()
    val byKey = LinkedHashMap<Pair<String, String>, PlayRecord>()
    for (raw in records) {
        val record = raw.sanitized()
        if (!record.hasValidKey) continue
        val key = record.ruleId to record.vodId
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
