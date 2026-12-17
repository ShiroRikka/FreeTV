package com.github.shirorikka.freetv.data.search

import com.github.shirorikka.freetv.data.config.PlaySource

/** 搜索结果中的一部影片（某播放源返回的一条可播放条目，见 GLOSSARY.md「影片」）。 */
data class SearchMovie(
    val title: String,
    val posterUrl: String?,
)

/** 单个播放源的搜索结果：成功时有影片列表；超时/失败/脏数据时 [failed] 为 true。 */
data class SourceSearchResult(
    val source: PlaySource,
    val movies: List<SearchMovie>,
    val failed: Boolean,
)

/**
 * 一次搜索的聚合快照（见 GLOSSARY.md「搜索结果」）：
 * 对全部播放源并发查询，随各源返回逐步更新。
 *
 * @param groups 已返回（成功或失败）的播放源结果，按返回先后排列。
 * @param completed 已返回的源数量。
 * @param total 本次查询的源总数。
 * @param finished [completed] 是否已等于 [total]。
 */
data class SearchAggregate(
    val groups: List<SourceSearchResult>,
    val completed: Int,
    val total: Int,
    val finished: Boolean,
)