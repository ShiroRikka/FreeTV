package com.github.shirorikka.freetv.data.source

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * [OkHttpSourceApi] 的请求头规格测试：采集站要求显式桌面浏览器 UA 与
 * `Accept: application/json`（issue #9 实测，缺 UA 会被部分源 403）。
 */
class OkHttpSourceApiTest {

    @Test
    fun fetchSendsBrowserUserAgentAndAcceptJsonHeaders() = runBlocking {
        var captured: Request? = null
        val body = """{"code":1,"list":[]}"""
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                captured = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val url =
            "https://api.ffzyapi.com/api.php/provide/vod?ac=videolist&wd=%E5%87%A1%E4%BA%BA&pg=1"

        val raw = OkHttpSourceApi(client).fetch(url)

        assertEquals(body, raw)
        val request = captured!!
        assertEquals("GET", request.method)
        assertEquals(url, request.url.toString())
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
            request.header("User-Agent"),
        )
        assertEquals("application/json", request.header("Accept"))
    }

    /** 非 2xx 抛出带状态码的 [HttpStatusException]（继承 IOException），供搜索层归类为 HTTP 错误。 */
    @Test
    fun non2xxResponseThrowsHttpStatusExceptionWithCodeAndUrl() {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val url = "https://api.example.com/api.php/provide/vod?ac=videolist&wd=x&pg=1"

        val failure = assertThrows(HttpStatusException::class.java) {
            runBlocking { OkHttpSourceApi(client).fetch(url) }
        }

        assertEquals(403, failure.code)
        assertEquals(url, failure.url)
    }
}
