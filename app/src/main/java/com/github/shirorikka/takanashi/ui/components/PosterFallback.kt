package com.github.shirorikka.takanashi.ui.components

/**
 * 封面加载失败的候选回退与延迟重试策略（ADR-0004，参考 MoonTVPlus 的图片失败重试）：
 * - 候选地址 = 主封面 [posterUrl] + [fallbackPosterUrls]（去空白、去重，保持顺序）；
 * - 当前地址加载失败时依次切换到下一个候选地址；
 * - 全部候选都失败后，延迟 [RETRY_DELAY_MILLIS] 毫秒重试主封面一次；
 * - 主封面重试仍失败则放弃，由 UI 显示占位图。
 *
 * 纯状态机，不依赖 Compose/Coil，便于单测。
 */
class PosterFallbackState(
    posterUrl: String?,
    fallbackPosterUrls: List<String> = emptyList(),
    private val retryDelayMillis: Long = RETRY_DELAY_MILLIS,
) {
    private val candidates: List<String> =
        (listOfNotNull(posterUrl) + fallbackPosterUrls)
            .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
            .distinct()

    /** 当前候选下标。 */
    var currentIndex: Int = 0
        private set

    private var retryScheduled: Boolean = false
    private var retryingPrimary: Boolean = false

    /** 当前应加载的封面地址；没有任何候选时为 null。 */
    val currentUrl: String? get() = candidates.getOrNull(currentIndex)

    /**
     * 当前地址加载失败后的下一步决策：
     * - [PosterErrorDecision.SwitchTo] 立即改加载下一候选；
     * - [PosterErrorDecision.RetryAfterDelay] 等待后调用 [beginRetry] 重试主封面；
     * - [PosterErrorDecision.ShowPlaceholder] 放弃并显示占位图。
     */
    fun onError(): PosterErrorDecision {
        if (candidates.isEmpty() || retryingPrimary) {
            return PosterErrorDecision.ShowPlaceholder
        }
        if (currentIndex + 1 < candidates.size) {
            currentIndex++
            return PosterErrorDecision.SwitchTo(candidates[currentIndex])
        }
        if (!retryScheduled) {
            retryScheduled = true
            return PosterErrorDecision.RetryAfterDelay(
                url = candidates.first(),
                delayMillis = retryDelayMillis,
            )
        }
        return PosterErrorDecision.ShowPlaceholder
    }

    /** 延迟到期后开始最后一次主封面重试（下标回到 0）。 */
    fun beginRetry() {
        if (candidates.isEmpty()) return
        retryingPrimary = true
        currentIndex = 0
    }

    companion object {
        /** 全部候选失败后的主封面重试延迟（毫秒）。 */
        const val RETRY_DELAY_MILLIS = 2_000L
    }
}

/** [PosterFallbackState.onError] 的决策结果。 */
sealed interface PosterErrorDecision {
    /** 改加载下一个封面候选。 */
    data class SwitchTo(val url: String) : PosterErrorDecision

    /** 延迟 [delayMillis] 后重试主封面（调用方到期后调用 [PosterFallbackState.beginRetry]）。 */
    data class RetryAfterDelay(val url: String, val delayMillis: Long) : PosterErrorDecision

    /** 放弃加载，显示占位图。 */
    data object ShowPlaceholder : PosterErrorDecision
}
