package com.github.shirorikka.freetv.data.user

/**
 * 保存一次播放进度所对应的"影片 + 线路 + 集"定位信息（issue #34）。
 *
 * @param sourceApi 播放源 `api`。
 * @param vodId 该播放源上的影片 id。
 * @param title 片名。
 * @param posterUrl 封面地址；无封面为 null。
 * @param year 上映年份；缺失为 null。
 * @param remarks 备注；缺失为 null。
 * @param lineIndex 当前线路下标。
 * @param lineName 当前线路名。
 * @param episodeIndex 当前集下标。
 * @param episodeName 当前集名。
 */
data class PlaybackPosition(
    val sourceApi: String,
    val vodId: String,
    val title: String,
    val posterUrl: String?,
    val year: String?,
    val remarks: String?,
    val lineIndex: Int,
    val lineName: String,
    val episodeIndex: Int,
    val episodeName: String,
)

/**
 * 断点续播的纯逻辑（issue #34）：完成阈值判定、续播位置决策与播放记录构造。
 * 无 Android 依赖，可在 JVM 上单测。
 *
 * 完成阈值：时长已知且位置 > 0 时，位置达到时长的 95% **或** 距结尾不超过
 * [COMPLETION_TAIL_MS]（10 秒）即视为完成；未知/非正时长无法按阈值判断，只在
 * 播放器报告结束事件时标记完成。
 *
 * 同一集：以"集下标相同，且集名相同"判定（任一侧集名为空白时退化为仅比较下标）。
 * 集名是分集的身份（线路切换时同名集保持选中），因此同一集在不同线路上仍算
 * 同一集，可以续播；线路本身不参与"同一集"判定。
 */
object PlayProgress {

    /** 完成阈值：播放位置达到总时长的 95%。 */
    const val COMPLETION_RATIO = 0.95

    /** 完成阈值：距结尾不足/等于 10 秒。 */
    const val COMPLETION_TAIL_MS = 10_000L

    /** 播放中周期保存的节流间隔：约每 5 秒落盘一次。 */
    const val SAVE_INTERVAL_MS = 5_000L

    /**
     * 按阈值判断 [positionMs] 是否已播完：
     * - 时长未知（≤ 0）或位置为 0（还没开始看，短片也不能一进来就判完成）→ false；
     * - 位置收敛到不超过时长后，≥ 时长 95% 或时长 − 位置 ≤ 10 秒 → true。
     */
    fun isCompleted(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || positionMs <= 0L) return false
        val position = positionMs.coerceAtMost(durationMs)
        return position >= durationMs * COMPLETION_RATIO || durationMs - position <= COMPLETION_TAIL_MS
    }

    /** 记录与当前集是否为同一集：下标相同且集名一致；任一侧集名为空时只比较下标。 */
    fun isSameEpisode(record: PlayRecord, episodeIndex: Int?, episodeName: String?): Boolean {
        if (episodeIndex == null || record.episodeIndex != episodeIndex) return false
        val savedName = record.episodeName.trim()
        val currentName = episodeName?.trim().orEmpty()
        if (savedName.isEmpty() || currentName.isEmpty()) return true
        return savedName == currentName
    }

    /**
     * 重新进入播放页时的续播位置（毫秒）：
     * - 无记录、键无效、记录已完成、位置 ≤ 0 → 0（从头播放）；
     * - 与当前集不是同一集 → 0（换集从头播放）；
     * - 同一集：位置收敛到不超过已知时长（记录自身时长优先，其次 [knownDurationMs]）；
     *   若收敛后的位置已达完成阈值（旧记录未标完成）→ 0；否则返回该位置。
     */
    fun resumePositionMs(
        record: PlayRecord?,
        episodeIndex: Int?,
        episodeName: String?,
        knownDurationMs: Long = 0L,
    ): Long {
        val saved = record ?: return 0L
        if (saved.completed || !saved.hasValidKey) return 0L
        if (!isSameEpisode(saved, episodeIndex, episodeName)) return 0L
        val position = saved.positionMs
        if (position <= 0L) return 0L
        val duration = when {
            saved.durationMs > 0L -> saved.durationMs
            knownDurationMs > 0L -> knownDurationMs
            else -> 0L
        }
        if (duration <= 0L) return position
        val clamped = position.coerceAtMost(duration)
        if (isCompleted(clamped, duration)) return 0L
        return clamped
    }

    /** 在记录列表中按唯一键（[sourceApi], [vodId]）查找；脏数据有重复时取更新时间最新者。 */
    fun findRecord(records: List<PlayRecord>, sourceApi: String, vodId: String): PlayRecord? =
        records.filter { it.matches(sourceApi, vodId) }.maxByOrNull { it.updatedAtMillis }

    /**
     * 根据当前播放状态构造一条新的播放记录快照：
     * - 字段来自 [position]，位置收敛到 0..时长，`ended` 且时长已知时位置取时长；
     * - 完成标记：`ended` 为 true，或位置达到完成阈值；
     * - 特殊情况：同一集已标记完成、本次仍停在位置 0 且时长未知（重新进入播完的集
     *   但还没开始看/刚退出）→ 保留完成标记，让它继续"已播完、从头播放"；
     * - 一旦真正推进（位置 > 0 且低于阈值）→ 完成标记清除，可按新位置续播。
     *
     * @param existing 存储中同一影片的旧记录（用于"同一集且已完成"判定），没有则 null。
     */
    fun progressRecord(
        existing: PlayRecord?,
        position: PlaybackPosition,
        positionMs: Long,
        durationMs: Long,
        ended: Boolean,
        nowMillis: Long,
    ): PlayRecord {
        val safeDuration = durationMs.coerceAtLeast(0L)
        val rawPosition = positionMs.coerceAtLeast(0L)
        val safePosition = if (safeDuration > 0L) rawPosition.coerceAtMost(safeDuration) else rawPosition
        val sameEpisode = existing != null &&
            existing.matches(position.sourceApi, position.vodId) &&
            isSameEpisode(existing, position.episodeIndex, position.episodeName)
        val completed = ended ||
            isCompleted(safePosition, safeDuration) ||
            (safePosition == 0L && sameEpisode && existing?.completed == true)
        return PlayRecord(
            sourceApi = position.sourceApi,
            vodId = position.vodId,
            title = position.title,
            posterUrl = position.posterUrl,
            year = position.year,
            remarks = position.remarks,
            lineIndex = position.lineIndex.coerceAtLeast(0),
            lineName = position.lineName,
            episodeIndex = position.episodeIndex.coerceAtLeast(0),
            episodeName = position.episodeName,
            positionMs = if (ended && safeDuration > 0L) safeDuration else safePosition,
            durationMs = safeDuration,
            completed = completed,
            updatedAtMillis = nowMillis.coerceAtLeast(0L),
        )
    }

    /**
     * 切换到新的线路/集（或重播）时的新记录：定位到 [position] 指定的线路/集，
     * 位置与时长归零、完成标记清除，等待后续播放进度写入。
     */
    fun resetRecord(position: PlaybackPosition, nowMillis: Long): PlayRecord = PlayRecord(
        sourceApi = position.sourceApi,
        vodId = position.vodId,
        title = position.title,
        posterUrl = position.posterUrl,
        year = position.year,
        remarks = position.remarks,
        lineIndex = position.lineIndex.coerceAtLeast(0),
        lineName = position.lineName,
        episodeIndex = position.episodeIndex.coerceAtLeast(0),
        episodeName = position.episodeName,
        positionMs = 0L,
        durationMs = 0L,
        completed = false,
        updatedAtMillis = nowMillis.coerceAtLeast(0L),
    )

    /**
     * 把 [record] 放进记录列表：同一（sourceApi, vodId）的旧记录被替换，其他影片保持
     * 原有顺序；新记录放在最前（最近更新在前）。写入存储时 [UserData.sanitized] 仍会
     * 做空键丢弃、去重与数量限制。
     */
    fun withRecord(records: List<PlayRecord>, record: PlayRecord): List<PlayRecord> =
        listOf(record) + records.filterNot { it.matches(record.sourceApi, record.vodId) }
}
