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
 * 兼容以下数据形状：
 *
 * 1. **真实 CMS**：线路名在 `vod_play_from`（`$$$` 分隔），集数段在
 *    `vod_play_url`（`$$$` 或 `###` 分隔），两者按位置配对。
 * 2. **票面示例**：线路名内嵌在地址串中，形如
 *    `线路1$第01集$url#第02集$url###线路2$第01集$url#…`，
 *    线路间 `###` 分隔、线路名与集数段以第一个 `$` 为界。
 * 3. **裸 URL 分集**：某些采集站的 `vod_play_url` 只有播放地址、没有
 *    `集名$` 前缀（行内 `#` 分隔，线路间 `$$$`/`###` 分隔，线路名仍可来自
 *    `vod_play_from` 或内嵌在首段）。裸 URL 分集自动命名为 `第1集`、`第2集`…；
 *    内嵌线路名后直接跟裸 URL（`线路名$url#url`）同样支持。
 *
 * 所有形状都宽容处理脏数据（CMS 字段经常缺失/脏乱）：
 * - 不含 `$` 的集段只在它是带 scheme 的可播放地址（`xxx://…`）时作为裸 URL 分集保留，
 *   其它元数据词/脏段一律跳过；
 * - 不按扩展名、域名或是否 `.m3u8` 判定可播：`/play/<id>`、`/share/<id>` 等
 *   非媒体扩展名地址按可播放 URL 原样保留；
 * - 集名或地址为空的段跳过，不拖垮整条线路；
 * - 线路名与集数段数量不一致时按位置配对，多余的一侧忽略；
 * - 线路名缺失/全空白、或线路下没有任何有效集的，整条线路丢弃。
 *
 * @param playFrom `vod_play_from` 原文；空串表示没有独立线路名。
 * @param playUrl `vod_play_url` 原文；空串表示无线路。
 */
fun parsePlayLines(playFrom: String, playUrl: String): List<PlayLine> {
    val trimmedUrl = playUrl.trim()
    if (trimmedUrl.isEmpty()) return emptyList()

    val names = playFrom.split(NAME_SEPARATOR)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.isSeparatorOnly() }

    // 整串没有任何 `$`（无线路名/集名分界）但含 scheme：整串是一条线路的裸地址分集。
    // 单集（正片）时集名与线路名同用"正片"；多集时自动编号 `第1集`、`第2集`…
    // 必须是真正的地址（带 scheme），否则"这不是可解析的地址"这类脏数据会被当成可播放。
    if (!trimmedUrl.contains('$') && trimmedUrl.contains("://")) {
        val bareUrls = trimmedUrl.split(EPISODE_SEPARATOR)
            .map { it.trim() }
            .filter { it.isPlayableUrl() }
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

    // 形状 2/3：线路名内嵌在每段地址串里（`线路名$…`）；没有任何内嵌线路名的
    // 段（如带 `$$$` 分隔的纯裸 URL 多段）按位置命名为 `线路1`、`线路2`…
    val hasEmbeddedName = bodies.any { it.embeddedLineNameIndex() != null }
    return bodies.mapIndexedNotNull { index, body ->
        val embedded = body.embeddedLineNameIndex()
        if (embedded != null) {
            val name = body.substring(0, embedded).trim()
            val episodes = parseLineEpisodes(body.substring(embedded + 1))
            if (episodes.isEmpty()) null else PlayLine(name = name, episodes = episodes)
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
 * 把 `vod_play_url` 切成每条线路的集数段。
 * 优先按 `$$$`（真实 CMS 的分线路符）；不存在时按 `###`（票面示例的分线路符）。
 */
private fun splitLineBodies(playUrl: String): List<String> =
    if (playUrl.contains(BODY_SEPARATOR_DOLLAR)) {
        playUrl.split(BODY_SEPARATOR_DOLLAR)
    } else {
        playUrl.split(BODY_SEPARATOR_HASH)
    }

/**
 * 找出内嵌线路名与集数段之间的 `$` 下标；该段没有内嵌线路名时返回 null。
 *
 * 第一个 `$` 之前的片段若是带 scheme 的地址片段（如裸 URL 查询串里的 `$`），
 * 说明它不是线路名分界，返回 null 由裸 URL 分集路径处理。
 */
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
            // 无 `$`：只接受带 scheme 的裸 URL 作为分集，自动编号；元数据词跳过
            if (segment.isPlayableUrl()) {
                episodes += Episode(name = autoEpisodeName(episodes.size + 1), url = segment)
            }
            continue
        }
        val name = segment.substring(0, dollar).trim()
        val url = segment.substring(dollar + 1).trim()
        if (name.contains("://")) {
            // `$` 是裸 URL 自身的一部分（如查询串 token），整段是地址而非 `集名$地址`
            if (segment.isPlayableUrl()) {
                episodes += Episode(name = autoEpisodeName(episodes.size + 1), url = segment)
            }
            continue
        }
        if (name.isEmpty() || url.isEmpty()) continue // 脏段跳过
        episodes += Episode(name = name, url = url)
    }
    return episodes
}

/** 带 scheme 的可播放地址（`http://`、`https://` 等）；不按扩展名判定可播。 */
private fun String.isPlayableUrl(): Boolean = PLAYABLE_URL.matches(this)

/** 只有分隔符字符（`$`/`#`）组成的"名字"不是有效名称。 */
private fun String.isSeparatorOnly(): Boolean = all { it == '$' || it == '#' }

private fun autoEpisodeName(ordinal: Int): String = "第${ordinal}集"

private fun autoLineName(ordinal: Int): String = "线路${ordinal}"

/** 单条裸地址时的线路名：这是正片，不是分集。 */
private const val SINGLE_FEATURE_NAME = "正片"

private val PLAYABLE_URL = Regex("^[A-Za-z][A-Za-z0-9+.-]*://\\S+$")

private const val NAME_SEPARATOR = "$$$"
private const val BODY_SEPARATOR_DOLLAR = "$$$"
private const val BODY_SEPARATOR_HASH = "###"
private const val EPISODE_SEPARATOR = "#"
