package com.github.shirorikka.freetv.data.search

import com.github.shirorikka.freetv.data.config.PlaySource

/**
 * 聚合卡片里的一个源条目：某播放源返回的那条影片（同一张卡片中每个源最多一条）。
 */
data class AggregatedSource(
    val source: PlaySource,
    val movie: SearchMovie,
) {
    /** 转成带到详情页/收藏用的源候选。 */
    fun toCandidate(): MovieSourceCandidate = MovieSourceCandidate(
        source = source,
        vodId = movie.vodId,
        episodeCount = movie.episodeCount,
        title = movie.title,
        posterUrl = movie.posterUrl,
        year = movie.year,
        remarks = movie.remarks,
    )
}

/**
 * 点击聚合卡片进入详情时交接的同片其他源候选（issue #26/#29）：
 * 携带源、vodId、集数与展示字段，详情页据此切换源，收藏据此记录来源。
 */
data class MovieSourceCandidate(
    val source: PlaySource,
    val vodId: String,
    val episodeCount: Int,
    val title: String,
    val posterUrl: String?,
    val year: String?,
    val remarks: String?,
)

/**
 * 点击聚合卡片要打开的详情目标：[entry] 是当前过滤下选中的主源条目，
 * [candidates] 是同片其余可用源（按播放源配置顺序，供详情页切换源）。
 */
data class MovieOpenTarget(
    val entry: AggregatedSource,
    val candidates: List<MovieSourceCandidate>,
)

/**
 * 跨源聚合后的一张影片卡片（issue #22）：同一部影片（规整片名 + 年份相同）
 * 的多个源结果合并为一张卡片。
 *
 * @param key 聚合键（见 [SearchAggregation.aggregationKey]）。
 * @param title 规整片名中首个非空条目的展示片名（去首尾空白）。
 * @param posterUrl 首个非空封面（按配置顺序）。
 * @param year 首个非空年份（按配置顺序）。
 * @param remarks 首个非空备注（按配置顺序）。
 * @param episodeCount 各源中的最大集数。
 * @param sources 参与聚合的源条目，按播放源配置顺序排列，每源最多一条。
 */
data class AggregatedMovie(
    val key: String,
    val title: String,
    val posterUrl: String?,
    val year: String?,
    val remarks: String?,
    val episodeCount: Int,
    val sources: List<AggregatedSource>,
) {
    init {
        require(sources.isNotEmpty()) { "聚合卡片至少包含一个源条目" }
    }

    /** 卡片角标“N 个源”：参与聚合的播放源数量。 */
    val sourceCount: Int get() = sources.size

    /** 默认源条目：集数最多的源；并列取配置顺序靠前者（[sources] 已按配置顺序排列）。 */
    val defaultEntry: AggregatedSource
        get() = sources.reduce { best, candidate ->
            if (candidate.movie.episodeCount > best.movie.episodeCount) candidate else best
        }

    /** 默认源的播放源。 */
    val defaultSource: PlaySource get() = defaultEntry.source

    /**
     * 当前过滤下点击卡片打开的条目：过滤到某源且本卡片含该源结果时用该源条目，
     * 否则（未过滤或该源无结果）用默认源条目。
     */
    fun openEntry(sourceFilter: PlaySource? = null): AggregatedSource {
        if (sourceFilter != null) {
            sources.firstOrNull { it.source == sourceFilter }?.let { return it }
        }
        return defaultEntry
    }

    /**
     * 点击卡片打开详情的交接目标：主源为 [openEntry]，候选为同片其余有 `vod_id`
     * 可进入详情的源（按配置顺序）。
     */
    fun openTarget(sourceFilter: PlaySource? = null): MovieOpenTarget {
        val entry = openEntry(sourceFilter)
        return MovieOpenTarget(
            entry = entry,
            candidates = sources
                .filter { it.source != entry.source && it.movie.hasDetail }
                .map { it.toCandidate() },
        )
    }
}

/**
 * 跨源聚合的纯函数层（issue #22）：把各播放源返回的影片按「规整片名 + 年份」
 * 合并成一张张聚合卡片（见 GLOSSARY.md「搜索结果」「影片」）。
 *
 * 规整规则：全角 ASCII 字符与全角空格转半角；去首尾空白并把连续空白合并为单个
 * 半角空格；ASCII 拉丁字母统一为小写（中文等非拉丁字符保持原样）。
 */
object SearchAggregation {

    private val WHITESPACE = Regex("\\s+")

    /**
     * 规整片名：全角转半角 → 去首尾空白/合并空白 → 拉丁字母小写。
     * 例：`"  ＡＢＣ　１２３  "` → `"abc 123"`。
     */
    fun normalizeTitle(title: String): String {
        val halfWidth = buildString(title.length) {
            title.forEach { ch -> append(toHalfWidth(ch)) }
        }
        val collapsed = halfWidth.trim().replace(WHITESPACE, " ")
        return buildString(collapsed.length) {
            collapsed.forEach { ch -> append(if (ch in 'A'..'Z') ch + ('a' - 'A') else ch) }
        }
    }

    /** 规整年份：全角转半角并去空白；空白视为缺失（null）。 */
    fun normalizeYear(year: String?): String? {
        val halfWidth = year?.let { raw ->
            buildString(raw.length) { raw.forEach { ch -> append(toHalfWidth(ch)) } }
        }
        return halfWidth?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * 聚合键：规整片名 + 规整年份；年份缺失时只按规整片名。
     * 用不会出现在片名规整结果中的 `\u0000` 分隔，避免片名与年份拼接歧义。
     */
    fun aggregationKey(title: String, year: String?): String {
        val normalizedTitle = normalizeTitle(title)
        val normalizedYear = normalizeYear(year) ?: return normalizedTitle
        return "$normalizedTitle\u0000$normalizedYear"
    }

    /**
     * 把各源结果聚合成卡片列表：
     * - 失败源不参与聚合；
     * - 按 [sourceOrder]（播放源配置顺序）排列源，保证字段合并优先级与默认源并列
     *   判定不受各源返回先后影响；不在 [sourceOrder] 中的源排在最后并保持原顺序；
     * - 同片多源合并为一张卡片，同一源对同一聚合键的重复条目只保留集数较多的一条；
     * - 卡片按聚合键首次出现的顺序输出；
     * - [sourceFilter] 非 null 时只保留包含该源结果的卡片（卡片内容仍为完整合并结果）。
     */
    fun aggregate(
        groups: List<SourceSearchResult>,
        sourceOrder: List<PlaySource> = emptyList(),
        sourceFilter: PlaySource? = null,
    ): List<AggregatedMovie> {
        val orderIndex = sourceOrder.withIndex().associate { (index, source) -> source to index }
        val orderedGroups = groups
            .filter { !it.failed }
            .sortedBy { orderIndex[it.source] ?: Int.MAX_VALUE }

        val entriesByKey = LinkedHashMap<String, MutableList<AggregatedSource>>()
        orderedGroups.forEach { group ->
            group.movies.forEach { movie ->
                if (normalizeTitle(movie.title).isEmpty()) return@forEach
                val key = aggregationKey(movie.title, movie.year)
                val entries = entriesByKey.getOrPut(key) { mutableListOf() }
                val existingIndex = entries.indexOfFirst { it.source == group.source }
                when {
                    existingIndex < 0 -> entries += AggregatedSource(group.source, movie)
                    movie.episodeCount > entries[existingIndex].movie.episodeCount ->
                        entries[existingIndex] = AggregatedSource(group.source, movie)
                }
            }
        }

        return entriesByKey
            .map { (key, entries) -> merge(key, entries) }
            .filter { card -> sourceFilter == null || card.sources.any { it.source == sourceFilter } }
    }

    /** 合并同一聚合键下的各源条目：每个字段取配置顺序中首个非空值，集数取最大。 */
    private fun merge(key: String, entries: List<AggregatedSource>): AggregatedMovie {
        val sources = entries.toList()
        val title = sources.firstNotNullOfOrNull { it.movie.title.trim().takeIf(String::isNotEmpty) }
            ?: sources.first().movie.title
        return AggregatedMovie(
            key = key,
            title = title,
            posterUrl = sources.firstNotNullOfOrNull { it.movie.posterUrl?.takeIf(String::isNotBlank) },
            year = sources.firstNotNullOfOrNull { it.movie.year?.trim()?.takeIf(String::isNotEmpty) },
            remarks = sources.firstNotNullOfOrNull { it.movie.remarks?.trim()?.takeIf(String::isNotEmpty) },
            episodeCount = sources.maxOf { it.movie.episodeCount },
            sources = sources,
        )
    }

    /** 全角 ASCII（U+FF01..U+FF5E）与全角空格（U+3000）转对应半角字符。 */
    private fun toHalfWidth(ch: Char): Char = when {
        ch == '\u3000' -> ' '
        ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
        else -> ch
    }
}
