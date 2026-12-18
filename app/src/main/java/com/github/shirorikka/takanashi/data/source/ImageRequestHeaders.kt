package com.github.shirorikka.takanashi.data.source

import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * 图片请求头规则（封面实测，issue #9 / ADR-0004）：Coil 加载封面时统一带桌面浏览器 UA
 * 与浏览器图片 `Accept`（与 MoonTVPlus 图片代理一致的图片类型偏好）；
 * 豆瓣图床（`img1/2/3/9.doubanio.com` 等 `*.doubanio.com`）必须带 Referer，
 * 否则返回 418。其余图床不加 Referer（避免无谓改变请求形态）。
 */
object ImageRequestHeaders {

    const val USER_AGENT_HEADER = "User-Agent"
    const val REFERER_HEADER = "Referer"
    const val ACCEPT_HEADER = "Accept"

    /** 浏览器加载 `<img>` 时的 Accept 值（ADR-0004 统一携带的图片请求头）。 */
    const val IMAGE_ACCEPT =
        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

    /** 豆瓣图床接受的 Referer（实测 `https://movie.douban.com/` 返回 200）。 */
    const val DOUBAN_REFERER = "https://movie.douban.com/"

    private const val DOUBAN_DOMAIN = "doubanio.com"

    /** [host] 是否是豆瓣图床域名（含任意子域；忽略大小写与末尾根点）。 */
    fun isDoubanImageHost(host: String): Boolean {
        val normalized = host.trim().lowercase().trimEnd('.')
        return normalized == DOUBAN_DOMAIN || normalized.endsWith(".$DOUBAN_DOMAIN")
    }

    /** 返回附加了图片请求头的副本请求（不修改原 [request]）。 */
    fun apply(request: Request): Request {
        val builder = request.newBuilder()
            .header(USER_AGENT_HEADER, CmsUrls.BROWSER_USER_AGENT)
            .header(ACCEPT_HEADER, IMAGE_ACCEPT)
        if (isDoubanImageHost(request.url.host)) {
            builder.header(REFERER_HEADER, DOUBAN_REFERER)
        }
        return builder.build()
    }
}

/** OkHttp 拦截器：给每条图片请求应用 [ImageRequestHeaders.apply]。 */
class ImageHeadersInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(ImageRequestHeaders.apply(chain.request()))
}
