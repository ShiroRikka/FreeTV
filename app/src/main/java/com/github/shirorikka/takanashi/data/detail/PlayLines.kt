package com.github.shirorikka.takanashi.data.detail

import com.github.shirorikka.takanashi.data.source.PlayUrlShape

/** 一集中的某一条可播放地址：集名（如"第01集"）绑定一个播放地址。 */
data class Episode(
    val name: String,
    val url: String,
)

/**
 * 一条播放线路（见 GLOSSARY.md「线路」）：线路名 + 该线路下的全部集。
 */
data class PlayLine(
    val name: String,
    val episodes: List<Episode>,
) {
    /** 按下标取集；越界返回 null。 */
    fun episodeAt(index: Int): Episode? = episodes.getOrNull(index)
}

/**
 * 解析 CMS 多线路播放地址为"线路 → 集"两级结构。
 *
 * 地址收紧为 http(s) 可播地址（忽略大小写、不含空白），不按扩展名过滤；
 * 集名 trim 并压缩内部连续空白，清洗后为空自动 `第N集`（该线路内已保留集序号）；
 * 线路名 trim，无名线路自动 `线路N`（单线路无名用「正片」）；无有效集的线路丢弃。
 */
fun parsePlayLines(playFrom: String, playUrl: String): List<PlayLine> {
    val trimmedUrl = playUrl.trim()
    if (trimmedUrl.isEmpty()) return emptyList()

    val names = playFrom.split(NAME_SEPARATOR)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.isSeparatorOnly() }

    // 整串没有任何 `$` 但含 scheme：整串是一条线路的裸地址分集。
    if (!trimmedUrl.contains('$') && trimmedUrl.contains("://")) {
        val bareUrls = trimmedUrl.split(EPISODE_SEPARATOR)
            .map { it.trim() }
            .filter { PlayUrlShape.isPlayableHttpUrl(it) }
        if (bareUrls.isEmpty()) return emptyList()
        val lineName = names.firstOrNull() ?: SINGLE_FEATURE_NAME
        val episodes = if (bareUrls.size == 1) {
            listOf(Episode(name = lineName, url = bareUrls.single()))
        } else {
            bareUrls.mapIndexed { index, url -> Episode(autoEpisodeName(index + 1), url) }
        }
        return listOf(PlayLine(name = lineName, episodes = episodes))
    }

    val bodies = splitLineBodies(trimmedUrl)

    // 形状 1：线路名在 playFrom，集数段在 playUrl，按位置配对
    if (names.isNotEmpty()) {
        return names.indices.mapNotNull { i ->
            val body = bodies.getOrNull(i) ?: return@mapNotNull null
            val episodes = parseLineEpisodes(body)
            if (episodes.isEmpty()) null else PlayLine(name = names[i], episodes = episodes)
        }
    }

    // 形状 2/3：线路名内嵌在每段地址串里（`线路名$…`）；没有内嵌线路名的段按位置命名
    val hasEmbeddedName = bodies.any { it.embeddedLineNameIndex() != null }
    return bodies.mapIndexedNotNull { index, body ->
        val embedded = body.embeddedLineNameIndex()
        if (embedded != null) {
            val name = body.substring(0, embedded).trim()
            val episodes = parseLineEpisodes(body.substring(embedded + 1))
            if (episodes.isEmpty() || name.isEmpty()) null else PlayLine(name = name, episodes = episodes)
        } else {
            val episodes = parseLineEpisodes(body)
            if (episodes.isEmpty()) {
                null
            } else {
                val name = if (!hasEmbeddedName && bodies.size == 1) {
                    SINGLE_FEATURE_NAME
                } else {
                    autoLineName(index + 1)
                }
                PlayLine(name = name, episodes = episodes)
            }
        }
    }
}

/**
 * 默认线路下标：从第 0 条起第一条「含至少一个非 `/share/` 可播地址的集」的线路；
 * 全部线路都只含 `/share/` 形态地址或没有线路时为 0。
 */
fun defaultLineIndex(lines: List<PlayLine>): Int {
    if (lines.isEmpty()) return 0
    val index = lines.indexOfFirst { line ->
        line.episodes.any { !PlayUrlShape.isSharePageUrl(it.url) }
    }
    return if (index >= 0) index else 0
}

private fun splitLineBodies(playUrl: String): List<String> =
    if (playUrl.contains(BODY_SEPARATOR_DOLLAR)) {
        playUrl.split(BODY_SEPARATOR_DOLLAR)
    } else {
        playUrl.split(BODY_SEPARATOR_HASH)
    }

private fun String.embeddedLineNameIndex(): Int? {
    val dollar = indexOf('$')
    if (dollar <= 0) return null
    val prefix = substring(0, dollar).trim()
    if (prefix.isEmpty() || prefix.isSeparatorOnly()) return null
    if (prefix.contains("://")) return null
    return dollar
}

/** 解析单条线路的集数段（`集名$url#集名$url#…`，也兼容 `#` 分隔的裸 URL 分集）。 */
private fun parseLineEpisodes(body: String): List<Episode> {
    val episodes = mutableListOf<Episode>()
    for (rawSegment in body.split(EPISODE_SEPARATOR)) {
        val segment = rawSegment.trim()
        if (segment.isEmpty()) continue
        val dollar = segment.indexOf('$')
        if (dollar < 0) {
            if (PlayUrlShape.isPlayableHttpUrl(segment)) {
                episodes += Episode(name = autoEpisodeName(episodes.size + 1), url = segment)
            }
            continue
        }
        val rawName = segment.substring(0, dollar)
        val url = segment.substring(dollar + 1).trim()
        if (rawName.contains("://")) {
            if (PlayUrlShape.isPlayableHttpUrl(segment)) {
                episodes += Episode(name = autoEpisodeName(episodes.size + 1), url = segment)
            }
            continue
        }
        if (!PlayUrlShape.isPlayableHttpUrl(url)) continue
        val cleanedName = cleanEpisodeName(rawName)
        val name = cleanedName.ifEmpty { autoEpisodeName(episodes.size + 1) }
        episodes += Episode(name = name, url = url)
    }
    return episodes
}

private val WHITESPACE_RUN = Regex("[\\s\\p{Z}]+")

/** 集名 trim 并把内部连续空白压缩为单个空格，其余文字保留原文。 */
private fun cleanEpisodeName(raw: String): String =
    raw.trim().replace(WHITESPACE_RUN, " ").trim()

private fun String.isSeparatorOnly(): Boolean = all { it == '$' || it == '#' }

private fun autoEpisodeName(ordinal: Int): String = "第${ordinal}集"

private fun autoLineName(ordinal: Int): String = "线路${ordinal}"

private const val SINGLE_FEATURE_NAME = "正片"

private const val NAME_SEPARATOR = "$$$"
private const val BODY_SEPARATOR_DOLLAR = "$$$"
private const val BODY_SEPARATOR_HASH = "###"
private const val EPISODE_SEPARATOR = "#"
