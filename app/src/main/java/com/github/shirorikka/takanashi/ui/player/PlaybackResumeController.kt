package com.github.shirorikka.takanashi.ui.player

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.detail.MovieDetail
import com.github.shirorikka.takanashi.data.detail.PlayLine
import com.github.shirorikka.takanashi.data.user.PlayRecord
import kotlinx.coroutines.CancellationException

/** 从一条播放记录/播放历史发起续播的结果（issue #36，issue #37 复用）。 */
enum class ResumeResult {
    /** 校验通过并已调用启动回调进入播放；续播位置由播放器按记录位置自行恢复。 */
    Success,

    /** 记录对应的播放源已不在当前配置中。 */
    SourceMissing,

    /** 记录对应的播放源在当前配置中但已被用户禁用。 */
    SourceDisabled,

    /** 影片详情拉取失败（网络/超时/响应异常）。 */
    DetailFailed,

    /** 记录本身失效：缺少唯一键，或记录的线路/集下标在最新详情中已不存在。 */
    RecordInvalid,
}

/**
 * 播放记录续播控制器（issue #36 播放历史点击续播；issue #37“继续观看”复用）：
 * 把一条 [PlayRecord] 校验并还原为一次播放启动。
 *
 * 校验顺序（任一不满足即返回对应 [ResumeResult]，不启动播放、不抛异常）：
 * 1. 记录唯一键有效（[PlayRecord.hasValidKey]）——否则 [ResumeResult.RecordInvalid]；
 * 2. 记录对应的播放源存在于当前配置源列表——否则 [ResumeResult.SourceMissing]；
 * 3. 传入 [enabledSourceApis] 时该源必须已启用——否则 [ResumeResult.SourceDisabled]；
 * 4. 拉取最新影片详情（调用 [fetchDetail]）——失败（异常）返回 [ResumeResult.DetailFailed]；
 *    协程取消不是失败，原样向上传播；
 * 5. 记录的线路下标与集下标在最新详情中必须存在——否则 [ResumeResult.RecordInvalid]；
 * 6. 全部通过：以最新详情的线路列表、记录中的线路/集下标与影片元信息调用 [onStart]。
 *
 * 续播位置由 [PlayerController.start] 按传入的 [PlaybackMovieInfo] 读取同一记录的
 * 收藏进度自行恢复（已完成或位置为 0 的记录从头播放），本类不直接操作播放器。
 *
 * @param fetchDetail 拉取影片详情（生产传入 `DetailRepository::fetchDetail`，测试可注入假实现）。
 */
class PlaybackResumeController(
    private val fetchDetail: suspend (PlaySource, String) -> MovieDetail,
) {
    /**
     * 从 [record] 续播。
     *
     * @param record 待续播的播放记录。
     * @param sources 当前配置的全部播放源（含禁用源）。
     * @param enabledSourceApis 当前已启用的播放源 api 集合；为 null 时不校验启用状态
     *   （视为全部启用），#37 等调用方应传入以在源被禁用时温和降级。
     * @param onStart 校验通过后的启动回调：最新详情的线路列表、线路下标、集下标与影片元信息。
     */
    suspend fun resume(
        record: PlayRecord,
        sources: List<PlaySource>,
        enabledSourceApis: Set<String>? = null,
        onStart: (lines: List<PlayLine>, lineIndex: Int, episodeIndex: Int, movie: PlaybackMovieInfo) -> Unit,
    ): ResumeResult {
        // 负下标是损坏记录（[PlayRecord.sanitized] 会把它收敛成 0），必须在规范化前拒绝
        if (!record.hasValidKey || record.lineIndex < 0 || record.episodeIndex < 0) {
            return ResumeResult.RecordInvalid
        }
        val saved = record.sanitized()
        val source = sources.firstOrNull { it.ruleId == saved.ruleId } ?: return ResumeResult.SourceMissing
        if (enabledSourceApis != null && saved.ruleId !in enabledSourceApis) {
            return ResumeResult.SourceDisabled
        }
        val detail = try {
            fetchDetail(source, saved.vodId)
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: Exception) {
            return ResumeResult.DetailFailed
        }
        val line = detail.lines.getOrNull(saved.lineIndex) ?: return ResumeResult.RecordInvalid
        if (line.episodes.isEmpty() || line.episodeAt(saved.episodeIndex) == null) {
            return ResumeResult.RecordInvalid
        }
        val movie = PlaybackMovieInfo(
            ruleId = saved.ruleId,
            vodId = saved.vodId,
            // 元信息优先用最新详情（片名/封面/年份/备注可能已更新），详情缺失的字段回退记录快照
            title = detail.title.trim().ifEmpty { saved.title },
            posterUrl = detail.posterUrl ?: saved.posterUrl,
            year = detail.year ?: saved.year,
            remarks = detail.remarks ?: saved.remarks,
        )
        onStart(detail.lines, saved.lineIndex, saved.episodeIndex, movie)
        return ResumeResult.Success
    }
}
