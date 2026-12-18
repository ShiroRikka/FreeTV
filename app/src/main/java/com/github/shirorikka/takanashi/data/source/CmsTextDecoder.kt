package com.github.shirorikka.takanashi.data.source

/**
 * CMS 响应文本解码（纯函数，搜索与详情共用）：
 * 1. `Content-Type` 带有效 `charset` → 按该 charset 解码；
 * 2. 否则先用严格 UTF-8 解码（遇非法字节即失败），失败回退 GB18030；
 * 3. 去掉前导 BOM（`\uFEFF`），再 trim 首尾空白。
 */
object CmsTextDecoder {

    private val CHARSET_PARAM = Regex("charset\\s*=\\s*\"?([^\";\\s]+)\"?", RegexOption.IGNORE_CASE)

    fun decode(bytes: ByteArray, contentType: String? = null): String {
        val charset = charsetFromContentType(contentType)
        val text = if (charset != null) {
            String(bytes, charset)
        } else {
            try {
                strictUtf8(bytes)
            } catch (_: Exception) {
                String(bytes, java.nio.charset.Charset.forName("GB18030"))
            }
        }
        return text.removePrefix("\uFEFF").trim()
    }

    fun charsetFromContentType(contentType: String?): java.nio.charset.Charset? {
        val value = contentType ?: return null
        val name = CHARSET_PARAM.find(value)?.groupValues?.getOrNull(1)?.trim() ?: return null
        if (name.isEmpty()) return null
        return try {
            val charset = java.nio.charset.Charset.forName(name)
            if (charset.canEncode()) charset else null
        } catch (_: Exception) {
            null
        }
    }

    private fun strictUtf8(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        return decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    }
}
