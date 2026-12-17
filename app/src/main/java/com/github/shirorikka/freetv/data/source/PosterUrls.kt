package com.github.shirorikka.freetv.data.source

/**
 * 封面地址规整（采集站协议实测，issue #9 第 4 节）：详情与搜索共用同一套规则。
 *
 * - 绝对 `http(s)://` 地址：`trim()` 后原样保留（含 `https://ddmf.net//upload/…`
 *   这类双斜杠路径，原样可用不改写）；
 * - 协议相对 `//host/path`：补成 `https://host/path`；
 * - 站内相对路径（`/upload/a.jpg` 或 `upload/a.jpg`）：拼到采集站 api 的
 *   `scheme://host[:port]` 源站上；
 * - 空白、非 http(s) scheme、缺少 host、含空白/控制字符等脏值：null。
 *
 * 纯函数，无网络依赖；搜索侧（issue #20）落地后可改为共用本实现。
 */
object PosterUrls {

    private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):")

    /**
     * 把 [raw]（CMS `vod_pic` 原文）规整为可加载的封面 URL；[api] 是该条目的
     * 播放源 api 地址，用于解析相对路径。不可用时返回 null。
     */
    fun normalize(raw: String?, api: String): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.any { it.isWhitespace() || it.isISOControl() }) return null

        if (value.startsWith("//")) {
            val rest = value.removePrefix("//")
            return if (authorityOf(rest).isNotEmpty()) "https:$value" else null
        }

        val schemeMatch = SCHEME.find(value)
        if (schemeMatch != null) {
            val scheme = schemeMatch.groupValues[1].lowercase()
            if (scheme != "http" && scheme != "https") return null
            val rest = value.substring(schemeMatch.range.last + 1)
            if (!rest.startsWith("//")) return null
            return if (authorityOf(rest.removePrefix("//")).isNotEmpty()) value else null
        }

        // 相对路径：拼到采集站 api 的源站上
        val origin = apiOrigin(api) ?: return null
        return if (value.startsWith("/")) "$origin$value" else "$origin/$value"
    }

    private fun apiOrigin(api: String): String? {
        val trimmed = api.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val authority = authorityOf(trimmed.substring(schemeEnd + 3))
        if (authority.isEmpty()) return null
        return "$scheme://$authority"
    }

    /** 取 `host[:port]`（去掉路径/查询/fragment）；为空表示没有 authority。 */
    private fun authorityOf(valueAfterSlashes: String): String =
        valueAfterSlashes.substringBefore('/').substringBefore('?').substringBefore('#')
}
