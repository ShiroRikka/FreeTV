package com.github.shirorikka.freetv.data.detail

/** 一集中的某一条可播放地址：集名（如"第01集"）绑定一个播放地址。 */
data class Episode(
    val name: String,
    val url: String,
)

/**
 * 一条播放线路（见 GLOSSARY.md「线路」）：线路名 + 该线路下的全部集。
 * 集名在每条线路内各自编号，不同线路的同名集是同一内容的不同地址。
 */
data class PlayLine(
    val name: String,
    val episodes: List<Episode>,
) {
    /** 按下标取集；越界返回 null。 */
    fun episodeAt(index: Int): Episode? = episodes.getOrNull(index)
}

/**
 * 解析 CMS 多线路播放地址为"线路 → 集（名称→地址）"两级结构。
 *
 * 兼容两种数据形状：
 *
 * 1. **真实 CMS**：线路名在 `vod_play_from`（`$$$` 分隔），集数段在
 *    `vod_play_url`（`$$$` 或 `###` 分隔），两者按位置配对。
 *    `vod_play_from` 为空且 `vod_play_url` 是一条带 scheme 的裸地址时，
 *    视为单线路正片。
 * 2. **票面示例**：线路名内嵌在地址串中，形如
 *    `线路1$第01集$url#第02集$url###线路2$第01集$url#…`，
 *    线路间 `###` 分隔、线路名与集数段以第一个 `$` 为界。
 *
 * 两种形状都宽容处理脏数据（CMS 字段经常缺失/脏乱）：
 * - 不含 `$` 的段、集名或地址为空的段一律跳过，不拖垮整条线路；
 * - 线路名与集数段数量不一致时按位置配对，多余的一侧忽略；
 * - 线路名缺失/全空白、或线路下没有任何有效集的，整条线路丢弃。
 *
 * @param playFrom `vod_play_from` 原文；空串表示没有独立线路名。
 * @param playUrl `vod_play_url` 原文；空串表示无线路。
 */
fun parsePlayLines(playFrom: String, playUrl: String): List<PlayLine> {
    val trimmedUrl = playUrl.trim()
    if (trimmedUrl.isEmpty()) return emptyList()

    // 形状 1 的退化情况：只有一条裸地址（单集电影），无任何 `$` 分界。
    // 必须是真正的地址（带 scheme），否则"线路1$第01集"这类脏数据会被
    // 误当成可播放的正片。
    if (!trimmedUrl.contains('$') && trimmedUrl.contains("://")) {
        val name = playFrom.substringBefore(NAME_SEPARATOR).trim()
            .takeIf { it.isNotEmpty() && !it.isSeparatorOnly() }
            ?: SINGLE_FEATURE_NAME
        return listOf(PlayLine(name = name, episodes = listOf(Episode(name, trimmedUrl))))
    }

    val bodies = splitLineBodies(trimmedUrl)
    val names = playFrom.split(NAME_SEPARATOR)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.isSeparatorOnly() }

    // 形状 1：线路名在 playFrom，集数段在 playUrl，按位置配对
    if (names.isNotEmpty()) {
        return names.indices.mapNotNull { i ->
            val body = bodies.getOrNull(i) ?: return@mapNotNull null
            val episodes = parseLineEpisodes(body)
            if (episodes.isEmpty()) null else PlayLine(name = names[i], episodes = episodes)
        }
    }

    // 形状 2：线路名内嵌在每段地址串里
    return bodies.mapNotNull { body ->
        val dollar = body.indexOf('$')
        if (dollar < 0) return@mapNotNull null
        val name = body.substring(0, dollar).trim()
        if (name.isEmpty() || name.isSeparatorOnly()) return@mapNotNull null
        val episodes = parseLineEpisodes(body.substring(dollar + 1))
        if (episodes.isEmpty()) null else PlayLine(name = name, episodes = episodes)
    }
}

/**
 * 把 `vod_play_url` 切成每条线路的集数段。
 * 优先按 `$$$`（真实 CMS 的分线路符）；不存在时按 `###`（票面示例的分线路符）。
 */
private fun splitLineBodies(playUrl: String): List<String> =
    if (playUrl.contains(BODY_SEPARATOR_DOLLAR)) {
        playUrl.split(BODY_SEPARATOR_DOLLAR)
    } else {
        playUrl.split(BODY_SEPARATOR_HASH)
    }

/** 解析单条线路的集数段（`集名$url#集名$url#…`）。 */
private fun parseLineEpisodes(body: String): List<Episode> {
    val episodes = mutableListOf<Episode>()
    for (segment in body.split(EPISODE_SEPARATOR)) {
        val dollar = segment.indexOf('$')
        if (dollar < 0) continue // 无 `$`：畸形段，跳过
        val name = segment.substring(0, dollar).trim()
        val url = segment.substring(dollar + 1).trim()
        if (name.isEmpty() || url.isEmpty()) continue // 脏段跳过
        episodes += Episode(name = name, url = url)
    }
    return episodes
}

/** 只有分隔符字符（`$`/`#`）组成的"名字"不是有效名称。 */
private fun String.isSeparatorOnly(): Boolean = all { it == '$' || it == '#' }

/** 单条裸地址时的线路名：这是正片，不是分集。 */
private const val SINGLE_FEATURE_NAME = "正片"

private const val NAME_SEPARATOR = "$$$"
private const val BODY_SEPARATOR_DOLLAR = "$$$"
private const val BODY_SEPARATOR_HASH = "###"
private const val EPISODE_SEPARATOR = "#"