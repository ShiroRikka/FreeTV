package com.github.shirorikka.takanashi.data.source

/**
 * 领域层与采集站网络之间的 seam（投屏走另一条 seam：DlnaCastApi）。
 *
 * 输入一个 URL，返回服务端响应的原始 JSON 文本。本 seam 不做任何解析——
 * 配置解析、搜索等业务逻辑属于后续票，只消费这里返回的原始文本。
 */
interface SourceApi {
    /**
     * 获取 [url] 的原始响应文本。
     *
     * @throws Exception 网络失败或 URL 不可用时抛出。
     */
    suspend fun fetch(url: String): String
}