package com.github.shirorikka.takanashi.ui.favorites

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.detail.MovieDetail
import com.github.shirorikka.takanashi.data.search.AggregatedSource
import com.github.shirorikka.takanashi.data.user.Favorite

/**
 * 聚合搜索卡片当前打开条目对应的收藏草稿（issue #29）：键为该条目的播放源 api + vodId，
 * 与点击卡片进入详情时的主源一致（未过滤时为默认源，按源过滤时为过滤源条目）；
 * 保存时间由 [FavoritesController] 在真正收藏时写入。
 */
fun favoriteForOpenEntry(entry: AggregatedSource): Favorite = Favorite(
    ruleId = entry.source.ruleId,
    vodId = entry.movie.vodId,
    title = entry.movie.title.trim().ifEmpty { entry.movie.title },
    posterUrl = entry.movie.posterUrl,
    year = entry.movie.year,
    remarks = entry.movie.remarks,
)

/**
 * 详情页当前选中源对应的收藏草稿（issue #29）：键为当前选中源的 api + vodId，
 * 展示字段取当前已加载的详情快照；切换播放源后收藏键随之切换，同片多源各自独立。
 */
fun favoriteForDetail(source: PlaySource, vodId: String, detail: MovieDetail): Favorite = Favorite(
    ruleId = source.ruleId,
    vodId = vodId,
    title = detail.title,
    posterUrl = detail.posterUrl,
    year = detail.year,
    remarks = detail.remarks,
)

/**
 * 从当前播放源配置解析收藏的来源（按播放源 api 匹配）。
 * 来源已不在配置中（配置被替换/刷新）时返回 null，由 UI 温和提示而不崩溃。
 */
fun resolveFavoriteSource(sources: List<PlaySource>, favorite: Favorite): PlaySource? =
    sources.firstOrNull { it.ruleId == favorite.ruleId }
