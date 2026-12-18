package com.github.shirorikka.takanashi.data.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.source.SourceApi

/**
 * 搜索测试共用的可切换响应 fake 与搜索响应 JSON 构造器：
 * 模拟源失败后恢复、重试在途挂起、新搜索后旧响应迟到等场景。
 */
internal object SearchControllerTestSupport {

    fun searchJson(vararg titles: String): String {
        val list = titles.joinToString(",") { title ->
            """{"vod_name":"$title","vod_id":1,"vod_play_from":"m3u8","vod_play_url":"第01集${'$'}https://cdn.example/$title.m3u8"}"""
        }
        return """{"code":1,"list":[$list]}"""
    }

    class SwitchableSourceApi(private val sources: List<PlaySource>) : SourceApi {
        val fetchedUrls = mutableListOf<String>()
        private val handlers = mutableMapOf<String, suspend (String) -> String>()

        fun respond(source: PlaySource, vararg titles: String) {
            val body = searchJson(*titles)
            handlers[source.api] = { body }
        }

        fun respondRaw(source: PlaySource, body: String) {
            handlers[source.api] = { body }
        }

        fun fail(source: PlaySource, error: Exception) {
            handlers[source.api] = { throw error }
        }

        fun handle(source: PlaySource, handler: suspend (String) -> String) {
            handlers[source.api] = handler
        }

        override suspend fun fetch(url: String): String {
            fetchedUrls += url
            val source = sources.firstOrNull { url.startsWith(it.api + "?") }
                ?: throw IllegalStateException("unexpected url $url")
            val handler = handlers[source.api]
                ?: throw IllegalStateException("no handler for ${source.api}")
            return handler(url)
        }
    }
}
