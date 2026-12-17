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
 * 规格格式（票 #5）：
 * `线路1$第01集$url#第02集$url###线路2$第01集$url#…`
 * —— 线路间以 `###` 分隔；每条线路以第一个 `$` 为界，前半是线路名、
 * 后半是该线路的集数段；集间以 `#` 分隔，每集形如 `集名$url`
 * （以第一个 `$` 为界）。
 *
 * 解析必须宽容（CMS 数据经常脏乱）：
 * - 不含 `$` 的段、集名或地址为空的段一律跳过，不拖垮整条线路；
 * - 线路名缺失/全空白、或线路下没有任何有效集的，整条线路丢弃。
 *
 * @param playUrlText `vod_play_url` 原文；空串表示无线路。
 */
fun parsePlayLines(playUrlText: String): List<PlayLine> {
    if (playUrlText.isEmpty()) return emptyList()

    return playUrlText.split(LINE_SEPARATOR).mapNotNull { lineBody ->
        val dollar = lineBody.indexOf('$')
        if (dollar < 0) return@mapNotNull null // 无线路名分界：畸形线路，跳过
        val name = lineBody.substring(0, dollar).trim()
        if (name.isEmpty() || name.isSeparatorOnly()) return@mapNotNull null // 线路名缺失/畸形
        val episodes = parseLineEpisodes(lineBody.substring(dollar + 1))
        if (episodes.isEmpty()) null else PlayLine(name = name, episodes = episodes)
    }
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

/**
 * "重试并切换线路"的目标线路选择：从失败线路的下一条开始找未失败的
 * 线路（循环回绕）；全部线路已失败或线路数非法时返回 null，UI 据此
 * 显示"全部线路失败"的明确提示。
 *
 * @param lineCount 线路总数。
 * @param current 当前失败线路的下标。
 * @param failed 已失败的线路下标集合；越界下标被忽略。
 * @return 下一条应重试的线路下标，或 null（全部失败/无从重试）。
 */
fun nextLineIndex(lineCount: Int, current: Int, failed: Set<Int>): Int? {
    if (lineCount <= 0) return null
    val valid = failed.filter { it in 0 until lineCount }.toSet()
    if (valid.size >= lineCount) return null
    for (offset in 1 until lineCount) {
        val candidate = (current + offset).mod(lineCount)
        if (candidate !in valid) return candidate
    }
    return null
}

/** 只有分隔符字符（`$`/`#`）组成的"名字"不是有效名称。 */
private fun String.isSeparatorOnly(): Boolean =
    all { it == '$' || it == '#' }

private const val LINE_SEPARATOR = "###"
private const val EPISODE_SEPARATOR = "#"