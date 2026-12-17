package com.github.shirorikka.freetv.ui.history

import com.github.shirorikka.freetv.data.user.PlayRecord
import java.util.Locale

/**
 * 播放历史列表展示的纯函数（issue #36，无 Android 依赖，可在 JVM 上单测）：
 * 列表唯一键、线路/集名称回退、进度比例与时间文案格式化。
 */

/**
 * 播放记录的唯一键（列表 key 与续播加载态定位）：`sourceApi` 长度前缀 + `sourceApi` + `vodId`，
 * 即使键里含有分隔符也不会与另一组键拼出相同结果。
 */
fun PlayRecord.historyKey(): String = "${sourceApi.length}:$sourceApi$vodId"

/** 线路展示名：优先记录中的线路名（去首尾空白），为空时回退为“线路N”（N 从 1 起）。 */
fun historyLineLabel(record: PlayRecord): String =
    record.lineName.trim().ifEmpty { "线路${record.lineIndex + 1}" }

/** 集展示名：优先记录中的集名（去首尾空白），为空时回退为“第N集”（N 从 1 起）。 */
fun historyEpisodeLabel(record: PlayRecord): String =
    record.episodeName.trim().ifEmpty { "第${record.episodeIndex + 1}集" }

/**
 * 播放进度比例（0f..1f，供进度条使用）：
 * - 已看完（[PlayRecord.completed]）恒为 1；
 * - 时长未知（≤ 0）或位置非正 → 0（无法计算比例）；
 * - 其余为位置 / 时长并收敛到 0f..1f。
 */
fun playbackProgressFraction(record: PlayRecord): Float {
    if (record.completed) return 1f
    if (record.durationMs <= 0L || record.positionMs <= 0L) return 0f
    return (record.positionMs.toFloat() / record.durationMs.toFloat()).coerceIn(0f, 1f)
}

/**
 * 播放时间文案：不足 1 小时为 `mm:ss`，满 1 小时为 `h:mm:ss`（分钟/秒两位补零）；
 * 负值按 0 处理，毫秒向下取整到秒。
 */
fun formatPlaybackClock(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}
