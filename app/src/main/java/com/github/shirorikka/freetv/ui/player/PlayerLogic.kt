package com.github.shirorikka.freetv.ui.player

import com.github.shirorikka.freetv.data.detail.Episode
import com.github.shirorikka.freetv.data.detail.PlayLine

/**
 * 播放页 UI 状态（纯数据，可在 JVM 上测）。
 *
 * @param lines 全部播放线路，顺序与详情页线路 Tab 一致。
 * @param lineIndex 当前线路下标；null 表示无可播放线路。
 * @param episodeIndex 当前集下标；null 表示该线路下无集可选。
 * @param failedLines 已确认播放失败的线路下标集合；全部线路都在其中即"全部失败"。
 * @param showError 当前有未处理的播放失败——UI 显示错误 + 一键"重试并切换线路"。
 * @param allLinesFailed 全部线路都已失败——UI 显示明确失败提示，不再显示"重试并切换线路"。
 */
data class PlayerUiState(
    val lines: List<PlayLine> = emptyList(),
    val lineIndex: Int? = null,
    val episodeIndex: Int? = null,
    val failedLines: Set<Int> = emptySet(),
    val showError: Boolean = false,
    val allLinesFailed: Boolean = false,
) {
    val currentLine: PlayLine? get() = lineIndex?.let { lines.getOrNull(it) }

    val currentEpisode: Episode? get() = currentLine?.episodeAt(episodeIndex ?: -1)

    /** 当前线路名，用于 UI 展示。 */
    val currentLineName: String? get() = currentLine?.name

    val canPlay: Boolean get() = currentEpisode != null

    companion object {
        /** 从详情页线路列表进入播放：默认从第 0 条线路的第 0 集开始。 */
        fun from(lines: List<PlayLine>): PlayerUiState {
            val firstPlayable = lines.indexOfFirst { it.episodes.isNotEmpty() }
            return if (firstPlayable < 0) {
                PlayerUiState(lines = lines, allLinesFailed = lines.isEmpty())
            } else {
                PlayerUiState(
                    lines = lines,
                    lineIndex = firstPlayable,
                    episodeIndex = 0,
                )
            }
        }
    }
}

/**
 * 播放状态机：把"播放失败"与"重试并切换线路"两个用户可见事件翻译成状态变化。
 *
 * 纯函数，无 Android 依赖——播放器（ExoPlayer）只负责把"播放失败"事件
 * 喂给 [markCurrentLineFailed]，并观察状态切换播放源。
 */
object PlayerLogic {

    /**
     * 当前线路播放失败：标记该线路失败并进入错误态，等待用户决定。
     * 只有全部线路都已失败时才置 [PlayerUiState.allLinesFailed]。
     */
    fun markCurrentLineFailed(state: PlayerUiState): PlayerUiState {
        val failedLine = state.lineIndex
            ?: return state.copy(showError = true, allLinesFailed = true)
        val failed = state.failedLines + failedLine
        val noOtherLineLeft = nextLineIndex(
            lineCount = state.lines.size,
            current = failedLine,
            failed = failed,
        ) == null
        // 全部线路失败时不再显示"重试并切换线路"（没有线路可切），
        // 直接进入明确失败提示，用户不会困在错误页
        return state.copy(
            failedLines = failed,
            showError = !noOtherLineLeft,
            allLinesFailed = noOtherLineLeft,
        )
    }

    /**
     * 用户点击"重试并切换线路"：当前线路仍标记为失败，切到下一条未失败线路
     * 的同名集并清除错误态。全部线路失败时保持 [PlayerUiState.allLinesFailed]。
     */
    fun retryAndSwitchLine(state: PlayerUiState): PlayerUiState {
        val failedLine = state.lineIndex
            ?: return state.copy(showError = false, allLinesFailed = true)
        val failed = state.failedLines + failedLine
        val next = nextLineIndex(
            lineCount = state.lines.size,
            current = failedLine,
            failed = failed,
        ) ?: return state.copy(
            failedLines = failed,
            showError = false,
            allLinesFailed = true,
        )
        return state.copy(
            lineIndex = next,
            episodeIndex = episodeIndexIn(state.lines[next], state.currentEpisode?.name),
            failedLines = failed,
            showError = false,
            allLinesFailed = false,
        )
    }

    /** 用户手动点选某集：仅换集，同时清除错误态（重新尝试）。 */
    fun selectEpisode(state: PlayerUiState, episodeIndex: Int): PlayerUiState {
        val line = state.currentLine ?: return state
        if (line.episodeAt(episodeIndex) == null) return state
        return state.copy(
            episodeIndex = episodeIndex,
            showError = false,
            allLinesFailed = false,
        )
    }

    /** 用户手动点选某条线路：切到该线路，集名相同的集保持选中；清除错误态。 */
    fun selectLine(state: PlayerUiState, lineIndex: Int): PlayerUiState {
        val line = state.lines.getOrNull(lineIndex) ?: return state
        return state.copy(
            lineIndex = lineIndex,
            episodeIndex = episodeIndexIn(line, state.currentEpisode?.name),
            showError = false,
            allLinesFailed = false,
        )
    }

    /**
     * "重试并切换线路"的目标线路选择：从失败线路的下一条开始找未失败的
     * 线路（循环回绕）；全部线路已失败或线路数非法时返回 null，UI 据此
     * 显示"全部线路失败"的明确提示。
     *
     * @param lineCount 线路总数。
     * @param current 当前失败线路的下标。
     * @param failed 已失败的线路下标集合；越界下标被忽略。
     * @return 下一条应重试的线路下标，或 null（全部失败/无从重试）。
     */
    fun nextLineIndex(lineCount: Int, current: Int, failed: Set<Int>): Int? {
        if (lineCount <= 0) return null
        val valid = failed.filter { it in 0 until lineCount }.toSet()
        if (valid.size >= lineCount) return null
        for (offset in 1 until lineCount) {
            val candidate = (current + offset).mod(lineCount)
            if (candidate !in valid) return candidate
        }
        return null
    }

    /** 同名集优先；找不到时退回第 0 集；线路无集时 null。 */
    private fun episodeIndexIn(line: PlayLine, episodeName: String?): Int? {
        if (line.episodes.isEmpty()) return null
        val sameName = episodeName?.let { name ->
            line.episodes.indexOfFirst { it.name == name }
        }
        return if (sameName != null && sameName >= 0) sameName else 0
    }
}