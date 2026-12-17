package com.github.shirorikka.freetv.data.detail

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.source.SourceApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/**
 * 影片详情（见 GLOSSARY.md「影片」「线路」「集」）：封面、简介与全部播放线路。
 *
 * @param title 片名。
 * @param posterUrl 封面地址；缺失为 null。
 * @param synopsis 简介；缺失或为空串时为 null。
 * @param lines 全部有效播放线路（每条至少一集），按采集站给出的顺序。
 */
data class MovieDetail(
    val title: String,
    val posterUrl: String?,
    val synopsis: String?,
    val lines: List<PlayLine>,
) {
    /** 没有可播放线路的详情不可播，UI 应显示"无可播放线路"。 */
    val playable: Boolean get() = lines.any { it.episodes.isNotEmpty() }
}

/**
 * 影片详情拉取：按 [PlaySource] 的 CMS 详情接口
 * （`api.php/provide/vod?ac=detail&ids=<vod_id>`）取回原始 JSON 并解析。
 *
 * 容错原则与搜索一致：单次失败（超时/网络/脏数据）整体抛出，由 UI 显示
 * 错误与重试；但字段级脏数据宽容——缺封面/简介不算失败，线路地址按
 * [parsePlayLines] 的宽容规则解析。
 *
 * 唯一测试 seam 是 [SourceApi]。
 */
class DetailRepository(
    private val sourceApi: SourceApi,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {

    /**
     * 拉取 [source] 上 `vod_id` 为 [movieId] 的影片详情。
     *
     * @throws Exception 网络失败/超时/响应不可解析时抛出。
     */
    suspend fun fetchDetail(source: PlaySource, movieId: String): MovieDetail {
        val raw = try {
            withTimeout(timeoutMillis) {
                sourceApi.fetch(detailUrl(source.api, movieId))
            }
        } catch (cause: TimeoutCancellationException) {
            throw DetailFetchException("详情请求超时", cause)
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: Exception) {
            throw DetailFetchException("详情请求失败", cause)
        }
        return try {
            parseDetail(raw)
        } catch (cause: DetailFetchException) {
            throw cause // 字段级失败原因原样保留
        } catch (cause: Exception) {
            throw DetailFetchException("详情响应无法解析", cause)
        }
    }

    /**
     * CMS 详情接口地址：`api?ac=detail&ids=<id>`
     * （api 已带查询串时用 `&` 衔接）。
     */
    private fun detailUrl(api: String, movieId: String): String {
        val separator = if (api.contains('?')) '&' else '?'
        val encoded = URLEncoder.encode(movieId, "UTF-8")
        return "$api${separator}ac=detail&ids=$encoded"
    }

    /**
     * 宽容解析 CMS 详情响应：
     * `{"code":1,"list":[{"vod_name":…,"vod_pic":…,"vod_content":…,"vod_play_url":…}]}`
     *
     * - 根节点/`list`/首条目不是对象 → [DetailFetchException]（无可展示内容）；
     * - 缺 `vod_name` 或全空白 → [DetailFetchException]（无法确认点开的影片）；
     * - 缺 `vod_pic`/`vod_content` → null，不算失败；
     * - `vod_play_url` 缺失/非字符串 → 无线路，详情仍可展示但不可播；
 * - `vod_play_from` 提供线路名（真实 CMS 的形状），缺失时回退到票面示例
 *   的"线路名内嵌在地址串"形状（见 [parsePlayLines]）。
     */
    private fun parseDetail(raw: String): MovieDetail {
        val root = Json.parseToJsonElement(raw) as? JsonObject
            ?: throw DetailFetchException("详情响应根节点不是对象")
        val list = root["list"] as? JsonArray
            ?: throw DetailFetchException("详情响应缺少 list")
        val item = list.firstOrNull() as? JsonObject
            ?: throw DetailFetchException("详情响应 list 为空")

        val title = item["vod_name"]?.stringOrNull()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw DetailFetchException("详情响应缺少片名")

        return MovieDetail(
            title = title,
            posterUrl = item["vod_pic"]?.stringOrNull()?.takeIf { it.isNotBlank() },
            synopsis = item["vod_content"]?.stringOrNull()
                ?.let(::stripHtml)
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            lines = parsePlayLines(
                playFrom = item["vod_play_from"]?.stringOrNull().orEmpty(),
                playUrl = item["vod_play_url"]?.stringOrNull().orEmpty(),
            ),
        )
    }

    private fun JsonElement.stringOrNull(): String? =
        (this as? JsonPrimitive)?.takeUnless { this is JsonNull }?.content

    /** 简介常含 HTML 标签/换行符，剥成纯文本供 UI 直接展示。 */
    private fun stripHtml(html: String): String =
        html.replace(BR_TAG, "\n")
            .replace(TAG, "")
            .replace(ENTITY_NBSP, " ")
            .replace(ENTITY_AMP, "&")
            .replace(ENTITY_LT, "<")
            .replace(ENTITY_GT, ">")
            .replace(SPACE_RUN, " ")

    private companion object {
        /** 坏源快速超时：单次详情请求最长等待时间。 */
        const val DEFAULT_TIMEOUT_MILLIS = 8_000L

        val BR_TAG = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        val TAG = Regex("<[^>]*>")
        val SPACE_RUN = Regex("[\\t ]+")
        const val ENTITY_NBSP = "&nbsp;"
        const val ENTITY_AMP = "&amp;"
        const val ENTITY_LT = "&lt;"
        const val ENTITY_GT = "&gt;"
    }
}

/** 详情拉取或解析失败；消息面向日志，UI 只显示统一的错误提示。 */
class DetailFetchException(message: String, cause: Throwable? = null) : Exception(message, cause)