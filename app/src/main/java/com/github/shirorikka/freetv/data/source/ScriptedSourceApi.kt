package com.github.shirorikka.freetv.data.source

/**
 * [SourceApi] 的测试用脚本化实现：按 URL 查表返回预先喂入的原始 JSON 文本。
 * 未脚本化的 URL 抛 [UnknownUrlException]，避免测试静默拿到空串。
 */
class ScriptedSourceApi(
    private val responses: Map<String, String>,
) : SourceApi {

    class UnknownUrlException(url: String) : Exception("No scripted response for URL: $url")

    private val _fetchedUrls = mutableListOf<String>()

    /** 已调用 [fetch] 的 URL 记录（含未脚本化而失败的调用），供测试断言拉取行为。 */
    val fetchedUrls: List<String> get() = _fetchedUrls.toList()

    override suspend fun fetch(url: String): String {
        _fetchedUrls += url
        return responses[url] ?: throw UnknownUrlException(url)
    }
}