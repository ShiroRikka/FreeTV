package com.github.shirorikka.takanashi.data.cast

/**
 * **中转投屏**（见 GLOSSARY.md / ADR-0002）的本机播放流代理边界。
 *
 * 与 [DlnaCastApi] 同层：真实 HTTP 收发属于集成性质，不做自动化测试
 * （spec Testing Decisions），只手动验证；上层只认这个接口。
 *
 * 代理仅转发播放流（m3u8 及其分片、密钥），搜索与详情始终由应用直连
 * 播放源，不经过本接口。调用方负责吞掉异常并翻译成状态。
 */
interface RelayProxy {

    /**
     * 确保本机代理在运行，并返回电视可拉取的局域网地址，用于转发 [mediaUrl]。
     * 每次调用把可代理范围重置为 [mediaUrl] 与其播放列表引用的资源。
     *
     * @return 电视可访问的 http 地址；null 表示无法启动（未连局域网、
     *   前台服务或端口不可用）。
     */
    suspend fun proxyUrlFor(mediaUrl: String): String?

    /** 停止本机代理与前台服务；未运行时安全。 */
    fun stop()
}
