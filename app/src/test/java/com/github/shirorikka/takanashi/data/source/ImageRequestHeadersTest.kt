package com.github.shirorikka.takanashi.data.source

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Coil 图片请求头规格（issue #20）：所有图片请求带浏览器 UA；豆瓣图床
 * （img1/2/3/9.doubanio.com 等 `*.doubanio.com`）额外带 Referer，否则返回 418。
 */
class ImageRequestHeadersTest {

    private val doubanHosts = listOf(
        "https://img1.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg",
        "https://img2.doubanio.com/view/photo/s_ratio_poster/public/p2.jpg",
        "https://img3.doubanio.com/view/photo/s_ratio_poster/public/p3.jpg",
        "https://img9.doubanio.com/view/photo/s_ratio_poster/public/p4.webp",
    )

    @Test
    fun regularImageHostGetsBrowserUserAgentButNoReferer() {
        val decorated = ImageRequestHeaders.apply(
            Request.Builder().url("https://pic.example.com/upload/a.jpg").build(),
        )

        assertEquals(CmsUrls.BROWSER_USER_AGENT, decorated.header("User-Agent"))
        assertEquals(ImageRequestHeaders.IMAGE_ACCEPT, decorated.header("Accept"))
        assertNull(decorated.header("Referer"))
    }

    @Test
    fun doubanImageHostsGetRefererAndBrowserUserAgent() {
        for (url in doubanHosts) {
            val decorated = ImageRequestHeaders.apply(Request.Builder().url(url).build())

            assertEquals(url, "https://movie.douban.com/", decorated.header("Referer"))
            assertEquals(CmsUrls.BROWSER_USER_AGENT, decorated.header("User-Agent"))
            assertEquals(ImageRequestHeaders.IMAGE_ACCEPT, decorated.header("Accept"))
        }
    }

    @Test
    fun lookalikeHostsAreNotTreatedAsDouban() {
        val lookalikes = listOf(
            "https://notdoubanio.com/a.jpg",
            "https://doubanio.com.evil.example/a.jpg",
            "https://evil-doubanio.com/a.jpg",
        )
        for (url in lookalikes) {
            val decorated = ImageRequestHeaders.apply(Request.Builder().url(url).build())
            assertNull(url, decorated.header("Referer"))
        }
    }

    @Test
    fun interceptorAddsHeadersWhenExecutedInOkHttpChain() {
        val captured = mutableListOf<Request>()
        val client = OkHttpClient.Builder()
            .addInterceptor(ImageHeadersInterceptor())
            .addInterceptor { chain ->
                captured += chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("x".toResponseBody())
                    .build()
            }
            .build()

        for (url in listOf(doubanHosts.first(), "https://img.ukuapi88.com/a.jpg")) {
            client.newCall(Request.Builder().url(url).build()).execute().close()
        }

        assertEquals(2, captured.size)
        assertEquals("https://movie.douban.com/", captured[0].header("Referer"))
        assertEquals(CmsUrls.BROWSER_USER_AGENT, captured[0].header("User-Agent"))
        assertEquals(ImageRequestHeaders.IMAGE_ACCEPT, captured[0].header("Accept"))
        assertNull(captured[1].header("Referer"))
        assertEquals(CmsUrls.BROWSER_USER_AGENT, captured[1].header("User-Agent"))
        assertEquals(ImageRequestHeaders.IMAGE_ACCEPT, captured[1].header("Accept"))
    }
}
