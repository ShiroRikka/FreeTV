package com.github.shirorikka.takanashi.data.source

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * CMS 采集站 URL 构造的纯函数（采集站协议实测，issue #9），供搜索、详情等
 * 所有走 [SourceApi] 的采集站请求复用。
 *
 * 规则：
 * - 普通 api：已有 `?` 时用 `&` 衔接，否则用 `?`；api 以 `?`/`&` 结尾时直接续接，
 *   尾部 `/` 原样保留（`.../vod/?ac=...`，不会拼出双 `?`）。
 * - `?url=<目标>` 打包代理源（api 查询串只有 `url=` 一个参数）：先解码出内层
 *   目标地址，把参数并入内层地址的查询串（内层已有 `?` 用 `&`，否则用 `?`），
 *   再把整个内层地址百分号编码回 `url=` 的值，而不是直接拼在包装 URL 上。
 */
object CmsUrls {

    /** 桌面 Chrome 浏览器 UA：部分采集站拒绝空 UA / 非浏览器 UA（返回 403）。 */
    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

    /**
     * 把已编码好的查询参数 [params]（如 `ac=videolist&wd=...`）拼到采集站 [api] 上。
     * 正确处理 `?url=` 打包代理源、api 自带查询串与尾部 `/`。
     */
    fun build(api: String, params: String): String {
        val queryStart = api.indexOf('?')
        if (queryStart >= 0) {
            val query = api.substring(queryStart + 1)
            if (query.startsWith("url=") && !query.contains('&')) {
                val base = api.substring(0, queryStart)
                val inner = decodeLenient(query.removePrefix("url="))
                val merged = appendParams(inner, params)
                return "$base?url=${encodeQueryValue(merged)}"
            }
        }
        return appendParams(api, params)
    }

    /** 搜索主契约：`ac=videolist&wd=<编码关键词>&pg=<页码>`。 */
    fun search(api: String, keyword: String, page: Int = 1): String =
        build(api, "ac=videolist&wd=${encodeQueryValue(keyword)}&pg=$page")

    /** 旧搜索契约（主契约返回空列表或不可解析时回退）：`wd=<编码关键词>`。 */
    fun legacySearch(api: String, keyword: String): String =
        build(api, "wd=${encodeQueryValue(keyword)}")

    /**
     * 查询参数值的百分号编码：空格编码为 `%20` 而非 `+`，`&`、`#`、`+`、`%`
     * 等特殊字符不会破坏或截断查询串。
     */
    fun encodeQueryValue(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun appendParams(url: String, params: String): String = when {
        params.isEmpty() -> url
        url.endsWith("?") || url.endsWith("&") -> url + params
        url.contains('?') -> "$url&$params"
        else -> "$url?$params"
    }

    private fun decodeLenient(raw: String): String =
        try {
            URLDecoder.decode(raw, "UTF-8")
        } catch (_: IllegalArgumentException) {
            raw
        }
}
