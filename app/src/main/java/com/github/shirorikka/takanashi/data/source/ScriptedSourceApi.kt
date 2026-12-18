package com.github.shirorikka.takanashi.data.source

/**
 * [SourceApi] 的测试用脚本化实现：按 URL 查表返回预先喂入的原始 JSON 文本，
 * 也可为 URL 脚本化失败（模拟 404/超时）或延迟响应。
 * 未脚本化的 URL 抛 [UnknownUrlException]，避免测试静默拿到空串。
 */
class ScriptedSourceApi(
    private val responses: Map<String, String>,
    private val failures: Map<String, Exception> = emptyMap(),
    private val delaysMillis: Map<String, Long> = emptyMap(),
) : SourceApi {

    class UnknownUrlException(url: String) : Exception("No scripted response for URL: $url")

    private val _fetchedUrls = mutableListOf<String>()

    /** 已调用 [fetch] 的 URL 记录（含未脚本化而失败的调用），供测试断言拉取行为。 */
    val fetchedUrls: List<String> get() = _fetchedUrls.toList()

    private var inFlight = 0

    /** [fetch] 同时执行过的最大并发数，供测试断言并发查询行为。 */
    var maxInFlight: Int = 0
        private set

    override suspend fun fetch(url: String): String {
        _fetchedUrls += url
        inFlight++
        maxInFlight = maxOf(maxInFlight, inFlight)
        try {
            delaysMillis[url]?.let { kotlinx.coroutines.delay(it) }
            failures[url]?.let { throw it }
            return responses[url] ?: throw UnknownUrlException(url)
        } finally {
            inFlight--
        }
    }
}