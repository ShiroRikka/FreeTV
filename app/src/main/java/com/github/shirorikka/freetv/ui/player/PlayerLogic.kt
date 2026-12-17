package com.github.shirorikka.freetv.ui.player

import com.github.shirorikka.freetv.data.detail.Episode
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.data.user.UserData

/**
 * 播放页 UI 状态（纯数据，可在 JVM 上测）。
 *
 * @param lines 全部播放线路，顺序与详情页线路 Tab 一致。
 * @param lineIndex 当前线路下标；null 表示无可播放线路。
 * @param episodeIndex 当前集下标；null 表示该线路下无集可选。
 * @param failedLines 已确认播放失败的线路下标集合；全部线路都在其中即"全部失败"。
 * @param showError 当前有未处理的播放失败——UI 显示错误 + 一键"重试并切换线路"。
 * @param allLinesFailed 全部线路都已失败——UI 显示明确失败提示，不再显示"重试并切换线路"。
 * @param isPlaying 播放器当前是否正在播放（控制层播放/暂停按钮依据）。
 * @param buffering 播放器是否正在缓冲（控制层显示加载指示）。
 * @param playbackEnded 播放器是否播放结束（后续自动下一集依据）。
 * @param durationMs 当前媒体总时长（毫秒）；未知时为 0。
 * @param positionMs 当前播放位置（毫秒），范围收敛到 0..durationMs。
 * @param speed 当前播放倍速，只会是 [UserData.PLAYER_SPEED_OPTIONS] 中的值。
 * @param locked 控制层是否锁定：锁定时只保留解锁与必要返回。
 * @param controlsVisible 自定义控制层当前是否可见；锁定时固定为 true 以保证解锁入口可见。
 * @param panelVisible 选集/换源底部面板是否展开；展开时控制层保持可见、自动隐藏计时暂停。
 */
data class PlayerUiState(
    val lines: List<PlayLine> = emptyList(),
    val lineIndex: Int? = null,
    val episodeIndex: Int? = null,
    val failedLines: Set<Int> = emptySet(),
    val showError: Boolean = false,
    val allLinesFailed: Boolean = false,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val playbackEnded: Boolean = false,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val speed: Float = UserData.DEFAULT_PLAYER_SPEED,
    val locked: Boolean = false,
    val controlsVisible: Boolean = true,
    val panelVisible: Boolean = false,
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
 * 播放状态机：把"播放失败"与"重试并切换线路"两个用户可见事件翻译成状态变化，
 * 以及控制层所需的纯状态变换（倍速、锁定、控制层显隐、进度收敛）。
 *
 * 纯函数，无 Android 依赖——播放器（ExoPlayer）只负责提供事件与执行命令，
 * 状态如何变化统一在这里定义，可在 JVM 上测试。
 */
object PlayerLogic {

    /**
     * 当前线路播放失败：标记该线路失败并进入错误态，等待用户决定。
     * 只有全部线路都已失败时才置 [PlayerUiState.allLinesFailed]。
     */
    fun markCurrentLineFailed(state: PlayerUiState): PlayerUiState {
        val failedLine = state.lineIndex
            ?: return state.copy(
                showError = true,
                allLinesFailed = true,
                isPlaying = false,
                buffering = false,
                panelVisible = false,
            )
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
            isPlaying = false,
            buffering = false,
            panelVisible = false,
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
            isPlaying = false,
            buffering = false,
            panelVisible = false,
        )
        return state.copy(
            lineIndex = next,
            episodeIndex = episodeIndexIn(state.lines[next], state.currentEpisode?.name),
            failedLines = failed,
            showError = false,
            allLinesFailed = false,
            isPlaying = false,
            buffering = false,
            playbackEnded = false,
            durationMs = 0L,
            positionMs = 0L,
            panelVisible = false,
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
            isPlaying = false,
            buffering = false,
            playbackEnded = false,
            durationMs = 0L,
            positionMs = 0L,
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
            isPlaying = false,
            buffering = false,
            playbackEnded = false,
            durationMs = 0L,
            positionMs = 0L,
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

    // ---- 自定义控制层状态变换 ----

    /** 把任意倍速规范为菜单内倍速；非法值回退 1.0。 */
    fun normalizeSpeed(speed: Float): Float = UserData.normalizePlayerSpeed(speed)

    /**
     * 倍速菜单展示文案：整数倍速写作 "1X"，其余去掉多余尾零（如 "1.25X"、"0.5X"）。
     */
    fun speedLabel(speed: Float): String {
        val normalized = normalizeSpeed(speed)
        val text = if (normalized == normalized.toInt().toFloat()) {
            normalized.toInt().toString()
        } else {
            normalized.toString().trimEnd('0').trimEnd('.')
        }
        return "${text}X"
    }

    /**
     * 播放进度时间文案：不足 1 小时显示 mm:ss，超过 1 小时显示 h:mm:ss；
     * 负数/未知按 00:00 处理。
     */
    fun formatTime(ms: Long): String {
        val totalSeconds = ms.coerceAtLeast(0L) / 1000L
        val seconds = totalSeconds % 60L
        val minutes = (totalSeconds / 60L) % 60L
        val hours = totalSeconds / 3600L
        return if (hours > 0L) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** 更新播放倍速（规范化后写入状态）。 */
    fun setSpeed(state: PlayerUiState, speed: Float): PlayerUiState =
        state.copy(speed = normalizeSpeed(speed))

    /** 锁定/解锁控制层；锁定时收起选集面板并始终显示控制层，保证解锁入口可见。 */
    fun toggleLocked(state: PlayerUiState): PlayerUiState =
        if (state.locked) {
            state.copy(locked = false, controlsVisible = true)
        } else {
            state.copy(locked = true, controlsVisible = true, panelVisible = false)
        }

    /** 单击画面切换控制层显隐；锁定或选集面板展开时不隐藏。 */
    fun toggleControls(state: PlayerUiState): PlayerUiState =
        if (state.locked || state.panelVisible) state else state.copy(controlsVisible = !state.controlsVisible)

    /** 显示控制层。 */
    fun showControls(state: PlayerUiState): PlayerUiState =
        if (state.controlsVisible) state else state.copy(controlsVisible = true)

    /** 自动隐藏控制层；锁定或选集面板展开时保持可见（自动隐藏计时暂停）。 */
    fun hideControls(state: PlayerUiState): PlayerUiState =
        if (state.locked || state.panelVisible) state else state.copy(controlsVisible = false)

    // ---- 选集/换源底部面板 ----

    /** 打开选集/换源面板：控制层保持可见，自动隐藏计时暂停；锁定状态不可打开。 */
    fun openPanel(state: PlayerUiState): PlayerUiState =
        if (state.locked || state.panelVisible) state else state.copy(panelVisible = true, controlsVisible = true)

    /** 关闭选集/换源面板；控制层保持关闭前的可见状态，自动隐藏计时重新开始。 */
    fun closePanel(state: PlayerUiState): PlayerUiState =
        if (!state.panelVisible) state else state.copy(panelVisible = false)

    /** 切换选集/换源面板显隐；锁定时保持关闭。 */
    fun togglePanel(state: PlayerUiState): PlayerUiState =
        if (state.panelVisible) closePanel(state) else openPanel(state)

    /** 同步播放/暂停状态。 */
    fun setPlaying(state: PlayerUiState, playing: Boolean): PlayerUiState =
        state.copy(isPlaying = playing)

    /** 同步缓冲状态。 */
    fun setBuffering(state: PlayerUiState, buffering: Boolean): PlayerUiState =
        state.copy(buffering = buffering)

    /**
     * 更新播放进度：时长负数视为未知（0），位置收敛到 0..时长（时长未知时只保证非负）。
     */
    fun withProgress(
        state: PlayerUiState,
        positionMs: Long,
        durationMs: Long = state.durationMs,
    ): PlayerUiState {
        val safeDuration = durationMs.coerceAtLeast(0L)
        val clampedPosition = if (safeDuration > 0L) {
            positionMs.coerceIn(0L, safeDuration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        return state.copy(positionMs = clampedPosition, durationMs = safeDuration)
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
