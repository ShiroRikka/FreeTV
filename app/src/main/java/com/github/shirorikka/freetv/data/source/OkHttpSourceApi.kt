package com.github.shirorikka.freetv.data.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * [SourceApi] 的生产实现：OkHttp 同步请求搬上 IO 线程，非 2xx 响应视为失败。
 *
 * 所有采集站请求统一携带桌面 Chrome UA 与 `Accept: application/json`
 * （见 [CmsUrls.BROWSER_USER_AGENT]；实测缺 UA 会被部分源 403）。
 */
class OkHttpSourceApi(
    private val client: OkHttpClient = OkHttpClient(),
) : SourceApi {

    override suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val request = defaultRequest(url)
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for $url")
            }
            response.body?.string() ?: throw IOException("Empty response body for $url")
        }
    }

    companion object {
        const val ACCEPT_JSON = "application/json"

        /** 构造发往采集站的 GET 请求，统一附加浏览器 UA 与 JSON Accept 头。 */
        fun defaultRequest(url: String): Request =
            Request.Builder()
                .url(url)
                .header("User-Agent", CmsUrls.BROWSER_USER_AGENT)
                .header("Accept", ACCEPT_JSON)
                .get()
                .build()
    }
}
