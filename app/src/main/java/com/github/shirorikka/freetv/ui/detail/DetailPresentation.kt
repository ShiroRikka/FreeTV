package com.github.shirorikka.freetv.ui.detail

/** 详情页选集网格每页集数：长剧集（100+ 集）按 50 集分段，避免一次构建整页网格。 */
const val EPISODE_PAGE_SIZE = 50

/**
 * 选集网格的一页：当前线路集列表的下标区间 `[start, end)`。
 * 页内集的全局下标仍是原列表下标，点选与高亮无需换算。
 */
data class EpisodeRange(val start: Int, val end: Int) {
    /** 本页集数。 */
    val count: Int get() = end - start
}

/**
 * 详情页元信息字段：仅保留存在且非空白的项，顺序固定为 年份、分类、备注。
 * 缺失字段直接省略，UI 不为它留空位或多余分隔符。
 */
fun detailMetadata(year: String?, category: String?, remarks: String?): List<String> =
    listOf(year, category, remarks)
        .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }

/**
 * 把 [total] 集按每页 [pageSize] 集切分为若干 [EpisodeRange]。
 *
 * 0 集返回空列表；恰好整页（如 50、100）不会产生空尾页；
 * 最后一页不满时 `end == total`。各区间连续且覆盖 `0 until total`。
 */
fun episodeRanges(total: Int, pageSize: Int = EPISODE_PAGE_SIZE): List<EpisodeRange> {
    require(pageSize > 0) { "pageSize must be positive" }
    if (total <= 0) return emptyList()
    return (0 until total step pageSize).map { start ->
        EpisodeRange(start = start, end = minOf(start + pageSize, total))
    }
}
