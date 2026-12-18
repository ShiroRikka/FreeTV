package com.github.shirorikka.takanashi.data.source

import java.net.URI

/** 从 API 地址提取展示用主机名（解析失败时原样返回）。 */
fun apiHost(api: String): String {
    val trimmed = api.trim()
    if (trimmed.isEmpty()) return ""
    return try {
        URI(trimmed).host?.takeIf { it.isNotBlank() } ?: trimmed
    } catch (_: Exception) {
        trimmed
    }
}
