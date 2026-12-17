package com.github.shirorikka.freetv.data.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [parsePlayLines] 的行为测试：CMS 多线路播放地址 → "线路 → 集（名称→地址）"
 * 两级结构（见 GLOSSARY.md「线路」「集」）。
 *
 * 票 #5 规格格式：`线路1${'$'}第01集${'$'}url#第02集${'$'}url###线路2${'$'}第01集${'$'}url#…`
 * —— 线路间以 `###` 分隔，线路名与集数据以第一个 `${'$'}` 为界，
 * 线路内集间以 `#` 分隔，每集形如 `集名${'$'}url`（以第一个 `${'$'}` 为界）。
 *
 * 词汇表约定：集名在每条线路内各自编号，不同线路的同名集是同一内容的不同地址。
 */
class PlayUrlParserTest {

    private fun parse(text: String): List<PlayLine> = parsePlayLines(text)

    @Test
    fun parsesMultipleLinesWithEpisodes() {
        // 规格中的标准格式
        val lines = parse(
            "线路1${'$'}第01集${'$'}https://a/1.m3u8#第02集${'$'}https://a/2.m3u8###" +
                "线路2${'$'}第01集${'$'}https://b/1.m3u8#第02集${'$'}https://b/2.m3u8",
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
    fun sameEpisodeNameOnDifferentLinesIsDifferentAddressForSameContent() {
        // 词汇表：不同线路的同名集是同一内容的不同地址
        val lines = parse(
            "线路1${'$'}第01集${'$'}https://a/1.m3u8###线路2${'$'}第01集${'$'}https://b/1.m3u8",
        )

        assertEquals(2, lines.size)
        assertEquals("第01集", lines[0].episodes.single().name)
        assertEquals("第01集", lines[1].episodes.single().name)
        assertEquals("https://a/1.m3u8", lines[0].episodes.single().url)
        assertEquals("https://b/1.m3u8", lines[1].episodes.single().url)
    }

    @Test
    fun malformedInputsNeverCrashAndProduceNoLines() {
        // 畸形输入：空串、纯分隔符、缺地址、线路名缺失——一律宽容跳过
        assertEquals(emptyList<PlayLine>(), parse(""))
        assertEquals(emptyList<PlayLine>(), parse("###"))
        // 空线路段（`###` 前后）被跳过，其余线路照常解析
        assertEquals(
            listOf("线路1"),
            parse("###线路1${'$'}第01集${'$'}https://a/1.m3u8###").map { it.name },
        )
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
        // 地址本身含 `${'$'}` 时，以第一个 `${'$'}` 为集名/地址分界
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
    fun namesAndUrlsAreTrimmed() {
        val lines = parse(" 线路1 ${'$'} 第01集 ${'$'} https://a/1.m3u8 ")

        assertEquals("线路1", lines[0].name)
        assertEquals(listOf(Episode("第01集", "https://a/1.m3u8")), lines[0].episodes)
    }

    @Test
    fun playLineLookupByEpisodeIndexReturnsEpisodeOrNull() {
        val lines = parse(
            "线路1${'$'}第01集${'$'}https://a/1.m3u8#第02集${'$'}https://a/2.m3u8###" +
                "线路2${'$'}第01集${'$'}https://b/1.m3u8",
        )

        assertEquals("https://a/2.m3u8", lines[0].episodeAt(1)?.url)
        assertNull(lines[0].episodeAt(2)) // 越界
        assertNull(lines[1].episodeAt(-1)) // 负索引
    }
}
