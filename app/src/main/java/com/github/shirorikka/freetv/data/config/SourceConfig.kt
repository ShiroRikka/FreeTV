package com.github.shirorikka.freetv.data.config

/**
 * 一个播放源：对外提供影片搜索能力的远程采集站（见 GLOSSARY.md「播放源」）。
 *
 * @param name 展示名称；配置中缺失时回退为 api_site 的键。
 * @param api 搜索接口地址（`api.php/provide/vod`）。
 * @param detail 播放源详情页地址；配置中可缺失。
 */
data class PlaySource(
    val name: String,
    val api: String,
    val detail: String?,
)

/**
 * 解析后的播放源配置。
 *
 * @param sources 全部可用播放源。
 * @param cacheTimeSeconds 配置建议缓存时长（秒）；配置缺失或非法时为 0，
 *   即视为立即可过期、每次冷启动都会尝试重新拉取。
 */
data class SourceConfig(
    val sources: List<PlaySource>,
    val cacheTimeSeconds: Long,
)

/** 配置文本整体不可解析（非 JSON 对象等）时抛出；个别字段缺失不算。 */
class SourceConfigException(message: String, cause: Throwable? = null) : Exception(message, cause)