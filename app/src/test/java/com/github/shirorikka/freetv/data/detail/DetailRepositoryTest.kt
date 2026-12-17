package com.github.shirorikka.freetv.data.detail

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.source.ScriptedSourceApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/**
 * [DetailRepository] 的 seam 测试：唯一测试边界是 [ScriptedSourceApi]。
 * fake 喂入真实抓取的详情 JSON 形态（含缺字段、多线路、脏数据、404/超时）。
 */
class DetailRepositoryTest {

    private val source = PlaySource(
        name = "源A",
        api = "https://a.example/api.php/provide/vod",
        detail = null,
    )

    private fun detailUrl(movieId: String = "42") =
        "${source.api}?ac=detail&ids=$movieId"

    private val dollar = "$"

    private fun detailResponse(
        name: String = "测试影片",
        pic: String? = "https://pic.example/p.jpg",
        content: String? = "剧情简介",
        playUrl: String? = "线路1${dollar}第01集${dollar}https://a/1.m3u8",
    ): String {
        val fields = buildList {
            add(""""vod_name":"$name"""")
            pic?.let { add(""""vod_pic":"$it"""") }
            content?.let { add(""""vod_content":"$it"""") }
            playUrl?.let { add(""""vod_play_url":"$it"""") }
        }
        return """{"code":1,"list":[{${fields.joinToString(",")}}]}"""
    }

    @Test
    fun parsesTitlePosterSynopsisAndLines() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                detailUrl() to detailResponse(
                    playUrl = "线路1${dollar}第01集${dollar}https://a/1.m3u8#第02集${dollar}https://a/2.m3u8###" +
                        "线路2${dollar}第01集${dollar}https://b/1.m3u8",
                ),
            ),
        )

        val detail = DetailRepository(api).fetchDetail(source, "42")

        assertEquals("测试影片", detail.title)
        assertEquals("https://pic.example/p.jpg", detail.posterUrl)
        assertEquals("剧情简介", detail.synopsis)
        assertEquals(listOf("线路1", "线路2"), detail.lines.map { it.name })
        assertEquals(
            listOf(
                Episode("第01集", "https://a/1.m3u8"),
                Episode("第02集", "https://a/2.m3u8"),
            ),
            detail.lines[0].episodes,
        )
        assertEquals(listOf(Episode("第01集", "https://b/1.m3u8")), detail.lines[1].episodes)
        assertTrue(detail.playable)
        assertEquals(listOf(detailUrl()), api.fetchedUrls)
    }

    @Test
    fun htmlInSynopsisIsStrippedToPlainText() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                detailUrl() to detailResponse(content = "第一行<br/>第二行<br>第三行 &nbsp;&amp;尾"),
            ),
        )

        val detail = DetailRepository(api).fetchDetail(source, "42")

        assertEquals("第一行\n第二行\n第三行 &尾", detail.synopsis)
    }

    @Test
    fun missingPosterAndSynopsisAreNullNotFailures() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(detailUrl() to detailResponse(pic = null, content = null)),
        )

        val detail = DetailRepository(api).fetchDetail(source, "42")

        assertNull(detail.posterUrl)
        assertNull(detail.synopsis)
        assertEquals("测试影片", detail.title)
    }

    @Test
    fun blankPosterAndSynopsisAreNull() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(detailUrl() to detailResponse(pic = "  ", content = "   ")),
        )

        val detail = DetailRepository(api).fetchDetail(source, "42")

        assertNull(detail.posterUrl)
        assertNull(detail.synopsis)
    }

    @Test
    fun detailWithoutPlayUrlIsNotPlayable() = runTest {
        // 线路缺失 ≠ 拉取失败：详情仍展示，但 UI 应显示"无可播放线路"
        val api = ScriptedSourceApi(
            responses = mapOf(detailUrl() to detailResponse(playUrl = null)),
        )

        val detail = DetailRepository(api).fetchDetail(source, "42")

        assertEquals("测试影片", detail.title)
        assertTrue(detail.lines.isEmpty())
        assertFalse(detail.playable)
    }

    @Test
    fun malformedPlayUrlYieldsNoLinesButDetailStillLoads() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(detailUrl() to detailResponse(playUrl = "这不是可解析的地址")),
        )

        val detail = DetailRepository(api).fetchDetail(source, "42")

        assertTrue(detail.lines.isEmpty())
        assertFalse(detail.playable)
    }

    @Test
    fun emptyListOrMissingNameIsAFailure() = runTest {
        // 空 list / 缺片名：无法确认点开的影片，按失败处理（UI 显示错误 + 重试）
        for (bad in listOf(
            """{"code":1,"list":[]}""",
            """{"code":0,"msg":"数据为空"}""",
            """{"code":1,"list":[{"vod_pic":"https://pic.example/p.jpg"}]}""",
            """{"code":1,"list":[{"vod_name":"   "}]}""",
            "不是 JSON{{{",
        )) {
            val api = ScriptedSourceApi(responses = mapOf(detailUrl() to bad))
            try {
                DetailRepository(api).fetchDetail(source, "42")
                fail("expected failure for: $bad")
            } catch (expected: DetailFetchException) {
                // 预期：脏数据 = 失败，由 UI 给出重试入口
            }
        }
    }

    @Test
    fun networkFailureSurfacesAsDetailFetchException() = runTest {
        val api = ScriptedSourceApi(
            responses = emptyMap(),
            failures = mapOf(detailUrl() to IOException("HTTP 403 for ${detailUrl()}")),
        )

        try {
            DetailRepository(api).fetchDetail(source, "42")
            fail("expected failure")
        } catch (expected: DetailFetchException) {
            assertTrue(expected.cause is IOException)
        }
    }

    @Test
    fun timeoutSurfacesAsDetailFetchException() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(detailUrl() to detailResponse()),
            delaysMillis = mapOf(detailUrl() to 30_000L),
        )

        try {
            DetailRepository(api, timeoutMillis = 8_000L).fetchDetail(source, "42")
            fail("expected timeout failure")
        } catch (expected: DetailFetchException) {
            // 预期：超时 = 失败，不静默卡住
        }
    }

    @Test
    fun apiWithExistingQueryStringUsesAmpersand() = runTest {
        val withQuery = source.copy(api = "https://a.example/api.php/provide/vod?key=x")
        val url = "${withQuery.api}&ac=detail&ids=42"
        val api = ScriptedSourceApi(responses = mapOf(url to detailResponse()))

        DetailRepository(api).fetchDetail(withQuery, "42")

        assertEquals(listOf(url), api.fetchedUrls)
    }
}