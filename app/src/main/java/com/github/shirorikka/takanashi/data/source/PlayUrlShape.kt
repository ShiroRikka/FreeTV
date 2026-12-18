package com.github.shirorikka.takanashi.data.source

/**
 * 播放地址形态判定（纯函数）：
 * - 可播地址：`http(s)://` 开头（忽略大小写）且不含空白；
 * - `/share/<id>` 播放页形态：URL 路径（`?`/`#` 之前）以 `/share/` 开头（忽略大小写）。
 */
object PlayUrlShape {

    fun isPlayableHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it.isWhitespace() }) return false
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    fun isSharePageUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return false
        val rest = trimmed.substring(schemeEnd + 3)
        val slash = rest.indexOf('/')
        if (slash < 0) return false
        val pathAndMore = rest.substring(slash)
        val end = pathAndMore.indexOfFirst { it == '?' || it == '#' }
            .let { if (it < 0) pathAndMore.length else it }
        val path = pathAndMore.substring(0, end)
        return path.startsWith("/share/", ignoreCase = true)
    }
}
