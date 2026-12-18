package com.github.shirorikka.takanashi.data.source

import java.io.IOException

/**
 * 采集站返回非 2xx HTTP 状态码（如 403/404/5xx）。
 *
 * 继承 [IOException]，对把传输失败统一按 IO 异常处理的上层保持兼容；
 * 搜索层据此把该源失败归类为
 * [com.github.shirorikka.takanashi.data.search.SourceFailureReason.HttpError]。
 */
class HttpStatusException(
    val code: Int,
    val url: String,
) : IOException("HTTP $code for $url")
