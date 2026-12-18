package com.github.shirorikka.takanashi.data.source

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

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

    /**
     * 阻塞式 OkHttp execute 不响应协程取消，会让单源 8 秒超时失效、慢源拖住整轮搜索。
     * 取消 fetch 必须同步取消底层 Call，使 withTimeout 在超时点立即向上抛超时。
     */
    @Test
    fun timeoutCancelsInFlightRequestPromptly() = runBlocking {
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                started.countDown()
                try {
                    while (!chain.call().isCanceled()) {
                        Thread.sleep(10)
                    }
                    throw IOException("Canceled")
                } finally {
                    finished.countDown()
                }
            }
            .build()
        val url = "https://api.example.com/api.php/provide/vod?ac=videolist&wd=x&pg=1"
        val elapsed = measureTimeMillis {
            assertThrows(TimeoutCancellationException::class.java) {
                runBlocking {
                    withTimeout(150) { OkHttpSourceApi(client).fetch(url) }
                }
            }
        }

        assertEquals(true, started.await(2, TimeUnit.SECONDS))
        assertEquals(true, finished.await(2, TimeUnit.SECONDS))
        assertEquals(true, elapsed < 2_000)
    }
}
