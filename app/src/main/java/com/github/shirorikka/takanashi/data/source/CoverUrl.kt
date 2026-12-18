package com.github.shirorikka.takanashi.data.source

import java.net.URI

/**
 * 封面地址规整的纯函数（采集站封面实测，issue #9）：把 CMS 的 `vod_pic`
 * 转为可交给 Coil 加载的绝对 http(s) 地址。**搜索与详情共用本实现**，保证同一套规则。
 *
 * 规则：
 * - 空白/缺失、含内部空白或控制字符的脏值 → null（UI 显示占位图）；
 * - 绝对 `http(s)://…` → 仅 trim，原样保留（含 `https://host//upload/…` 双斜杠路径）；
 * - 协议相对 `//host/…` → 按 `https` 补全；
 * - 相对路径（`/upload/…` 或 `upload/…`）→ 相对源 [api] 的 origin（scheme + host[:port]）补全；
 * - 非 http(s) scheme、语法非法、缺少 host/authority 或无法确定 origin → null。
 */
object CoverUrl {

    private val SCHEME_PREFIX = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

    /**
     * 把 [raw]（CMS `vod_pic` 原文）规整为绝对 http(s) 地址；[api] 是所属播放源的
     * 采集站 api 地址，用于解析相对路径。不可用时返回 null。
     */
    fun normalize(raw: String?, api: String): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
        val candidate = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            hasHttpScheme(trimmed) -> trimmed
            SCHEME_PREFIX.containsMatchIn(trimmed) -> return null
            else -> resolveRelative(trimmed, api) ?: return null
        }
        return candidate.takeIf(::isValidHttpUrl)
    }

    private fun hasHttpScheme(value: String): Boolean =
        value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)

    private fun resolveRelative(path: String, api: String): String? {
        val trimmedApi = api.trim()
        if (trimmedApi.isEmpty() || trimmedApi.any { it.isWhitespace() || it.isISOControl() }) return null
        val base = parseUri(trimmedApi) ?: return null
        val scheme = base.scheme ?: return null
        if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) {
            return null
        }
        val authority = base.rawAuthority?.takeIf { it.isNotBlank() } ?: return null
        val origin = "$scheme://$authority"
        return if (path.startsWith("/")) origin + path else "$origin/$path"
    }

    private fun isValidHttpUrl(value: String): Boolean {
        val uri = parseUri(value) ?: return false
        val scheme = uri.scheme ?: return false
        if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) {
            return false
        }
        return !uri.rawAuthority.isNullOrBlank()
    }

    private fun parseUri(value: String): URI? =
        try {
            URI(value)
        } catch (_: Exception) {
            null
        }
}
