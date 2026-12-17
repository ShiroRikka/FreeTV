package com.github.shirorikka.freetv.data.source

/**
 * [SourceApi] 的测试用脚本化实现：按 URL 查表返回预先喂入的原始 JSON 文本。
 * 未脚本化的 URL 抛 [UnknownUrlException]，避免测试静默拿到空串。
 */
class ScriptedSourceApi(
    private val responses: Map<String, String>,
) : SourceApi {

    class UnknownUrlException(url: String) : Exception("No scripted response for URL: $url")

    override suspend fun fetch(url: String): String =
        responses[url] ?: throw UnknownUrlException(url)
}