package com.github.shirorikka.freetv.data.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 宽容地解析播放源配置 JSON：`{cache_time, api_site: {key: {name, api, detail}}`。
 *
 * 解析原则（缺字段≠崩溃）：
 * - 根节点必须是 JSON 对象，否则抛 [SourceConfigException]；
 * - `cache_time` 缺失/非法 → 0（每次冷启动都重新拉取）；数字或数字字符串均可；
 * - `api_site` 缺失/类型错误 → 空播放源列表；
 * - 单个播放源条目缺 `name` → 用键名兜底；缺 `detail` → null；
 *   缺可用 `api`（缺失或空白）或条目不是对象 → 跳过该条目。
 */
class SourceConfigParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawJson: String): SourceConfig {
        val root = try {
            json.parseToJsonElement(rawJson)
        } catch (cause: Exception) {
            throw SourceConfigException("配置 JSON 无法解析", cause)
        }
        val rootObject = root as? JsonObject
            ?: throw SourceConfigException("配置根节点不是 JSON 对象")

        val cacheTimeSeconds = (rootObject["cache_time"] as? JsonPrimitive)
            ?.content
            ?.toLongOrNull()
            ?: 0L

        val apiSite = rootObject["api_site"] as? JsonObject ?: JsonObject(emptyMap())
        val sources = apiSite.mapNotNull { (key, element) ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val api = entry["api"]?.jsonPrimitiveOrNullContent()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val name = entry["name"]?.jsonPrimitiveOrNullContent()
                ?.takeIf { it.isNotBlank() }
                ?: key
            val detail = entry["detail"]?.jsonPrimitiveOrNullContent()
                ?.takeIf { it.isNotBlank() }
            PlaySource(name = name, api = api, detail = detail)
        }

        return SourceConfig(sources = sources, cacheTimeSeconds = cacheTimeSeconds)
    }

    private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNullContent(): String? =
        (this as? JsonPrimitive)?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.content
}