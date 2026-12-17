package com.github.shirorikka.freetv.data.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * [SourceApi] 的生产实现：OkHttp 同步请求搬上 IO 线程，非 2xx 响应视为失败。
 */
class OkHttpSourceApi(
    private val client: OkHttpClient = OkHttpClient(),
) : SourceApi {

    override suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for $url")
            }
            response.body?.string() ?: throw IOException("Empty response body for $url")
        }
    }
}