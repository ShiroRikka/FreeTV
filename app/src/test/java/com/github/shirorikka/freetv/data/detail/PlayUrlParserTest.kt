package com.github.shirorikka.freetv.data.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [parsePlayLines] 的行为测试：CMS 多线路播放地址 → "线路 → 集（名称→地址）"
 * 两级结构（见 GLOSSARY.md「线路」「集」）。
 *
 * 必须同时支持两种数据形状：
 * 1. 真实 CMS：线路名在 `vod_play_from`，集数段在 `vod_play_url`；
 * 2. 票面示例：线路名内嵌在地址串里，形如 `线路1${'$'}第01集${'$'}url###线路2${'$'}…`。
 *
 * 词汇表约定：集名在每条线路内各自编号，不同线路的同名集是同一内容的不同地址。
 */
class PlayUrlParserTest {

    @Test
    fun parsesRealCmsFieldsWhereLineNamesComeFromPlayFrom() {
        // 真实 CMS 把线路名放在 vod_play_from（`$$$` 分隔），vod_play_url 只有集数段
        val lines = parse(
            playFrom = "线路1${'$'}${'$'}${'$'}线路2",
            playUrl = "第01集${'$'}https://a/1.m3u8#第02集${'$'}https://a/2.m3u8" +
                "${'$'}${'$'}${'$'}第01集${'$'}https://b/1.m3u8#第02集${'$'}https://b/2.m3u8",
        )

        assertEquals(listOf("线路1", "线路2"), lines.map { it.name })
        assertEquals(
            listOf(
                Episode("第01集", "https://a/1.m3u8"),
                Episode("第02集", "https://a/2.m3u8"),
            ),
            lines[0].episodes,
        )
        assertEquals(
            listOf(
                Episode("第01集", "https://b/1.m3u8"),
                Episode("第02集", "https://b/2.m3u8"),
            ),
            lines[1].episodes,
        )
    }

    @Test
    fun realCmsFieldsTolerateHashHashHashLineSeparator() {
        // 有些采集站的 vod_play_url 用 `###` 分隔线路体，而非 `$$$`
        val lines = parse(
            playFrom = "线路1${'$'}${'$'}${'$'}线路2",
            playUrl = "第01集${'$'}https://a/1.m3u8###第01集${'$'}https://b/1.m3u8",
        )

        assertEquals(listOf("线路1", "线路2"), lines.map { it.name })
        assertEquals("https://a/1.m3u8", lines[0].episodes.single().url)
        assertEquals("https://b/1.m3u8", lines[1].episodes.single().url)
    }

    @Test
    fun sameEpisodeNameOnDifferentLinesIsDifferentAddressForSameContent() {
        // 词汇表：不同线路的同名集是同一内容的不同地址
        val lines = parse(
            playFrom = "线路1${'$'}${'$'}${'$'}线路2",
            playUrl = "第01集${'$'}https://a/1.m3u8${'$'}${'$'}${'$'}第01集${'$'}https://b/1.m3u8",
        )

        assertEquals(2, lines.size)
        assertEquals("第01集", lines[0].episodes.single().name)
        assertEquals("第01集", lines[1].episodes.single().name)
        assertEquals("https://a/1.m3u8", lines[0].episodes.single().url)
        assertEquals("https://b/1.m3u8", lines[1].episodes.single().url)
    }

    @Test
    fun singleBareStreamWithNoLineNamesIsOneLine() {
        // 真实数据的"单集电影"：vod_play_from 为空，vod_play_url 只有一条地址。
        // 若不支持，可播放的影片会被误判为"没有可播放线路"。
        val lines = parse(playFrom = "", playUrl = "https://cdn.example/movie.m3u8")

        assertEquals(1, lines.size)
        assertEquals("正片", lines.single().name)
        assertEquals(
            listOf(Episode("正片", "https://cdn.example/movie.m3u8")),
            lines.single().episodes,
        )
    }

    @Test
    fun embeddedNamesFormatStillWorksAsTicketFallback() {
        // 票面示例形状（线路名内嵌在地址串里）继续支持
        val lines = parse(
            playUrl = "线路1${'$'}第01集${'$'}https://a/1.m3u8###线路2${'$'}第01集${'$'}https://b/1.m3u8",
        )

        assertEquals(listOf("线路1", "线路2"), lines.map { it.name })
        assertEquals("https://a/1.m3u8", lines[0].episodes.single().url)
        assertEquals("https://b/1.m3u8", lines[1].episodes.single().url)
    }

    @Test
    fun embeddedNamesFormatParsesMultipleEpisodesPerLine() {
        val lines = parse(
            playUrl = "线路1${'$'}第01集${'$'}https://a/1.m3u8#第02集${'$'}https://a/2.m3u8###" +
                "线路2${'$'}第01集${'$'}https://b/1.m3u8#第02集${'$'}https://b/2.m3u8",
        )

        assertEquals(
            listOf(
                Episode("第01集", "https://a/1.m3u8"),
                Episode("第02集", "https://a/2.m3u8"),
            ),
            lines[0].episodes,
        )
        assertEquals(
            listOf(
                Episode("第01集", "https://b/1.m3u8"),
                Episode("第02集", "https://b/2.m3u8"),
            ),
            lines[1].episodes,
        )
    }

    @Test
    fun malformedInputsNeverCrashAndProduceNoLines() {
        // 畸形输入：空串、纯分隔符、缺地址、线路名缺失——一律宽容跳过
        assertEquals(emptyList<PlayLine>(), parse(""))
        assertEquals(emptyList<PlayLine>(), parse("###"))
        assertEquals(emptyList<PlayLine>(), parse("线路1${'$'}第01集")) // 集缺地址
        assertEquals(emptyList<PlayLine>(), parse("线路1${'$'}第01集${'$'}")) // 地址为空
        assertEquals(emptyList<PlayLine>(), parse("${'$'}第01集${'$'}https://a/1.m3u8")) // 线路名缺失
        assertEquals(emptyList<PlayLine>(), parse("   ${'$'}第01集${'$'}https://a/1.m3u8")) // 线路名全空白
    }

    @Test
    fun dirtySegmentsAreSkippedWhileGoodOnesSurvive() {
        // 脏段跳过、好段保留：无地址段、空集名段、空段都不拖垮整条线路
        val lines = parse(
            "线路1${'$'}第01集${'$'}https://a/1.m3u8#坏段无分隔符#第02集${'$'}#第03集${'$'}https://a/3.m3u8#",
        )

        assertEquals(
            listOf(
                Episode("第01集", "https://a/1.m3u8"),
                Episode("第03集", "https://a/3.m3u8"),
            ),
            lines[0].episodes,
        )
    }

    @Test
    fun urlContainingDollarSignSplitsAtFirstDollar() {
        // 地址本身含 `$${'$'}` 时，以第一个 `$${'$'}` 为集名/地址分界
        val lines = parse("线路1${'$'}第01集${'$'}https://a/1.m3u8?token=a${'$'}b")

        assertEquals(
            listOf(Episode("第01集", "https://a/1.m3u8?token=a${'$'}b")),
            lines[0].episodes,
        )
    }

    @Test
    fun lineWithoutAnyValidEpisodeIsDropped() {
        // 线路下没有任何有效集 → 整条线路丢弃（UI 不显示空线路 Tab）
        assertEquals(emptyList<PlayLine>(), parse("线路1${'$'}坏段#也坏段"))
        assertEquals(
            listOf("线路2"),
            parse("线路1${'$'}坏段###线路2${'$'}第01集${'$'}https://b/1.m3u8").map { it.name },
        )
    }

    @Test
    fun moreNamesThanBodiesDropsTheUnmatchedLines() {
        val lines = parse(
            playFrom = "线路1${'$'}${'$'}${'$'}线路2${'$'}${'$'}${'$'}线路3",
            playUrl = "第01集${'$'}https://a/1.m3u8",
        )

        assertEquals(listOf("线路1"), lines.map { it.name })
    }

    @Test
    fun namesAndUrlsAreTrimmed() {
        val lines = parse(" 线路1 ${'$'} 第01集 ${'$'} https://a/1.m3u8 ")

        assertEquals("线路1", lines[0].name)
        assertEquals(listOf(Episode("第01集", "https://a/1.m3u8")), lines[0].episodes)
    }

    @Test
    fun playLineLookupByEpisodeIndexReturnsEpisodeOrNull() {
        val lines = parse(
            playUrl = "线路1${'$'}第01集${'$'}https://a/1.m3u8#第02集${'$'}https://a/2.m3u8###" +
                "线路2${'$'}第01集${'$'}https://b/1.m3u8",
        )

        assertEquals("https://a/2.m3u8", lines[0].episodeAt(1)?.url)
        assertNull(lines[0].episodeAt(2)) // 越界
        assertNull(lines[1].episodeAt(-1)) // 负索引
    }

    /** 票面示例形状（无独立线路名字段）。 */
    private fun parse(playUrl: String): List<PlayLine> =
        parsePlayLines(playFrom = "", playUrl = playUrl)

    private fun parse(playFrom: String, playUrl: String): List<PlayLine> =
        parsePlayLines(playFrom, playUrl)
}
