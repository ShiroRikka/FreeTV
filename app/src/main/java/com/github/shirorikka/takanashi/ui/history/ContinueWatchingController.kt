package com.github.shirorikka.takanashi.ui.history

import com.github.shirorikka.takanashi.R
import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.detail.PlayLine
import com.github.shirorikka.takanashi.data.user.PlayRecord
import com.github.shirorikka.takanashi.ui.player.PlaybackMovieInfo
import com.github.shirorikka.takanashi.ui.player.PlaybackResumeController
import com.github.shirorikka.takanashi.ui.player.ResumeResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * “继续观看”的筛选与排序（issue #37，纯函数）：只保留唯一键有效、未看完
 * （[PlayRecord.completed] 为 false）且播放位置 > 0 的记录，按最近观看时间
 * [PlayRecord.updatedAtMillis] 倒序；时间相同保持原有顺序（稳定排序）。
 */
fun continueWatching(records: List<PlayRecord>): List<PlayRecord> =
    records.filter { it.hasValidKey && !it.completed && it.positionMs > 0L }
        .sortedByDescending { it.updatedAtMillis }

/**
 * 搜索首屏“继续观看”点击续播的结果（issue #37）。
 *
 * - 成功：已校验通过并调用启动回调进入播放，[messageRes] 为 null；
 * - 失败：不启动播放、不崩溃，由 UI 按 [messageRes] 给出明确提示；[canOpenDetail] 为 true
 *   时额外提供“去详情”降级入口，让用户在该播放源的详情页重新选择线路/集。
 *
 * @property result 底层 [PlaybackResumeController.resume] 的校验结果。
 * @property messageRes 失败时给用户的提示文案资源 id；成功为 null。
 * @property canOpenDetail 失败时是否可前往详情页重新选择：仅当记录唯一键与线路/集下标有效、
 *   且记录对应的播放源仍在当前配置中（即使已被禁用，详情页仍可按该源重新拉取详情）时为 true。
 */
data class ResumeOutcome(
    val result: ResumeResult,
    val messageRes: Int?,
    val canOpenDetail: Boolean,
) {
    /** 是否已校验通过并调用启动回调进入播放。 */
    val started: Boolean get() = result == ResumeResult.Success

    companion object {
        /**
         * 把续播校验结果映射为带提示文案与"去详情"降级标记的 [ResumeOutcome]：
         * 收藏页历史续播与搜索首屏"继续观看"共用同一映射。
         *
         * @param result 底层续播校验结果。
         * @param record 本次续播使用的播放记录（用于判定能否降级去详情）。
         * @param sources 当前配置的全部播放源（含禁用源）。
         */
        fun from(
            result: ResumeResult,
            record: PlayRecord,
            sources: List<PlaySource>,
        ): ResumeOutcome {
            val canOpenDetail = record.hasValidKey &&
                record.lineIndex >= 0 &&
                record.episodeIndex >= 0 &&
                sources.any { it.ruleId == record.ruleId.trim() }
            return when (result) {
                ResumeResult.Success -> ResumeOutcome(result, messageRes = null, canOpenDetail = false)
                ResumeResult.SourceMissing -> ResumeOutcome(
                    result = result,
                    messageRes = R.string.resume_source_missing,
                    canOpenDetail = false,
                )
                ResumeResult.SourceDisabled -> ResumeOutcome(
                    result = result,
                    messageRes = R.string.resume_source_disabled,
                    canOpenDetail = canOpenDetail,
                )
                ResumeResult.DetailFailed -> ResumeOutcome(
                    result = result,
                    messageRes = R.string.resume_detail_failed,
                    canOpenDetail = canOpenDetail,
                )
                ResumeResult.RecordInvalid -> ResumeOutcome(
                    result = result,
                    messageRes = R.string.resume_record_invalid,
                    canOpenDetail = canOpenDetail,
                )
            }
        }
    }
}

/**
 * 搜索首屏“继续观看”控制器（issue #37）：把 [PlayHistoryController] 中的播放记录筛选为
 * 可续看列表，并复用 [PlaybackResumeController] 把点击续播的每种校验结果映射为带提示文案
 * 与“去详情”降级标记的 [ResumeOutcome]。
 *
 * - [items] 随 [PlayHistoryController.records] 实时派生（过滤已看完/未开始/脏记录，按更新时间
 *   倒序）；为空时搜索首屏不展示“继续观看”区；
 * - [refresh] 重新从存储读取播放记录，拿到播放器在播放页直接写入的最新进度与完成状态；
 * - [resume] 按记录的播放源/线路/集校验并启动播放，续播位置由
 *   [com.github.shirorikka.takanashi.ui.player.PlayerController.start] 按记录自行恢复；
 *   源已移除/被禁用、详情拉取失败、线路或集失效时返回对应提示且不崩溃；协程取消原样传播。
 *
 * @param playHistoryController 播放历史控制器（与收藏页历史分段共享）。
 * @param playbackResumeController 续播校验控制器（与收藏页历史分段共享）。
 * @param scope [items] 派生流的协程作用域（默认与应用同生命周期的后台作用域，测试可注入调度器）。
 */
class ContinueWatchingController(
    private val playHistoryController: PlayHistoryController,
    private val playbackResumeController: PlaybackResumeController,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    /** 可续看的播放记录（筛选与排序见 [continueWatching]）；空列表表示没有可续看条目。 */
    val items: StateFlow<List<PlayRecord>> = playHistoryController.records
        .map(::continueWatching)
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = continueWatching(playHistoryController.records.value),
        )

    /** 重新从存储读取播放记录（进入搜索首屏/从播放页返回时调用），拿到最新进度与完成状态。 */
    suspend fun refresh() {
        playHistoryController.refresh()
    }

    /**
     * 点击“继续观看”卡片续播：按 [record] 的播放源/线路/集/位置校验并启动播放。
     *
     * @param record 待续播的播放记录。
     * @param sources 当前配置的全部播放源（含禁用源）。
     * @param enabledSourceApis 当前已启用的播放源 api 集合；为 null 时不校验启用状态。
     * @param onStart 校验通过后的启动回调（最新详情的线路列表、线路下标、集下标与影片元信息）。
     */
    suspend fun resume(
        record: PlayRecord,
        sources: List<PlaySource>,
        enabledSourceApis: Set<String>? = null,
        onStart: (lines: List<PlayLine>, lineIndex: Int, episodeIndex: Int, movie: PlaybackMovieInfo) -> Unit,
    ): ResumeOutcome {
        val result = playbackResumeController.resume(
            record = record,
            sources = sources,
            enabledSourceApis = enabledSourceApis,
            onStart = onStart,
        )
        return ResumeOutcome.from(result = result, record = record, sources = sources)
    }
}
