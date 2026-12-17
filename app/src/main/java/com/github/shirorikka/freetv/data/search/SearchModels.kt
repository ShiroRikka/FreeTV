package com.github.shirorikka.freetv.data.search

import com.github.shirorikka.freetv.data.config.PlaySource

/**
 * 搜索结果中的一部影片（某播放源返回的一条可播放条目，见 GLOSSARY.md「影片」）。
 *
 * 所有条目都至少有一个可播放分集（0 集条目在解析阶段已过滤）。
 *
 * @param title 片名（`vod_name`，非空）。
 * @param posterUrl 规整后的封面绝对地址；缺失/非法时为 null（UI 显示占位图）。
 * @param vodId 采集站的影片 ID（CMS `vod_id`，数字/字符串统一为字符串）；缺失时为空串，此时无法进入详情页。
 * @param year 四位年份（`vod_year`，如 `"2026"`）；缺失或非法时为 null。
 * @param remarks 备注（`vod_remarks`，如 `"更新至204集"`）；缺失/空白时为 null。
 * @param episodeCount 可播集数：按共用分集解析得到的最多线路集数（至少 1）。
 */
data class SearchMovie(
    val title: String,
    val posterUrl: String?,
    val vodId: String = "",
    val year: String? = null,
    val remarks: String? = null,
    val episodeCount: Int = 0,
) {
    /** 有 `vod_id` 才能拉取详情。 */
    val hasDetail: Boolean get() = vodId.isNotBlank()
}

/** 单个播放源的搜索结果：成功时有影片列表；超时/失败/脏数据时 [failed] 为 true。 */
data class SourceSearchResult(
    val source: PlaySource,
    val movies: List<SearchMovie>,
    val failed: Boolean,
) {
    companion object {
        /** 该源超时/失败/脏数据：无影片且标记失败。 */
        fun failed(source: PlaySource) =
            SourceSearchResult(source = source, movies = emptyList(), failed = true)
    }
}

/**
 * 一次搜索的聚合快照（见 GLOSSARY.md「搜索结果」）：
 * 对全部播放源并发查询，随各源返回逐步更新。
 *
 * @param groups 已返回（成功或失败）的播放源结果，按返回先后排列。
 * @param completed 已返回的源数量。
 * @param total 本次查询的源总数。
 */
data class SearchAggregate(
    val groups: List<SourceSearchResult>,
    val completed: Int,
    val total: Int,
) {
    /** 全部源已返回（成功或失败）。 */
    val finished: Boolean get() = completed >= total
}
