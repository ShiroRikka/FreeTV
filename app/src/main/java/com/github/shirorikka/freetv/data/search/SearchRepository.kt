package com.github.shirorikka.freetv.data.search

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.detail.parsePlayLines
import com.github.shirorikka.freetv.data.source.CmsUrls
import com.github.shirorikka.freetv.data.source.CoverUrl
import com.github.shirorikka.freetv.data.source.HttpStatusException
import com.github.shirorikka.freetv.data.source.SourceApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

/**
 * 聚合搜索（见 GLOSSARY.md「搜索结果」）：对全部播放源的 CMS 搜索接口
 * （`api.php/provide/vod?ac=videolist&wd=关键词&pg=1`）并发查询，随各源返回
 * 逐步发射聚合快照。URL 构造统一走 [CmsUrls]（含 `?url=` 打包代理源）。
 *
 * 主契约 `ac=videolist` 成功返回空列表或不可解析响应时，回退旧 `?wd=` 契约；
 * 网络失败/超时直接视为该源失败，不回退。主契约返回了非空 `list` 但条目
 * 全部被过滤（如全是 0 集条目）时属于成功空结果，不再回退、不标记失败。
 *
 * 容错原则：单个源超时/失败/返回脏数据只标记该源 failed 并归类原因
 * （见 [SourceFailureReason]），不影响其余源；全部源失败或无结果时快照
 * 照常发射（groups 为空或全部 failed），由 UI 提示。单源重试经 [querySource]
 * 只重新请求该源第 1 页（与聚合搜索共用同一套查询/解析/分类逻辑）。
 * MVP 不做跨源去重。
 *
 * 网络侧 seam 是 [SourceApi]，经脚本化 fake 驱动。
 */
class SearchRepository(
    private val sourceApi: SourceApi,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {

    /**
     * 对 [sources] 并发搜索 [keyword]，逐步发射聚合快照。
     * 收集完 Flow 即代表全部源已返回（成功或失败）。
     */
    fun search(sources: List<PlaySource>, keyword: String): Flow<SearchAggregate> = flow {
        val trimmed = keyword.trim()
        if (sources.isEmpty() || trimmed.isEmpty()) {
            // 未发起任何查询：所有源视为"已返回"（空结果），快照立即完成
            emit(
                SearchAggregate(
                    groups = emptyList(),
                    completed = sources.size,
                    total = sources.size,
                ),
            )
            return@flow
        }

        emit(SearchAggregate(groups = emptyList(), completed = 0, total = sources.size))

        val results = Channel<SourceSearchResult>(Channel.UNLIMITED)
        coroutineScope {
            sources.forEach { source ->
                launch { results.send(querySource(source, trimmed)) }
            }
            // 在并发作用域内边收边发：每个源返回立即发射快照，
            // 进度（N/M）在搜索期间实时更新，而非等全部源结束后补发
            var groups = emptyList<SourceSearchResult>()
            repeat(sources.size) {
                val result = results.receive()
                groups = groups + result
                emit(
                    SearchAggregate(
                        groups = groups,
                        completed = groups.size,
                        total = sources.size,
                    ),
                )
            }
            results.close()
        }
    }

    /**
     * 单源查询（[search] 的并发单元与单源重试共用）：只请求该源第 1 页
     * （主契约 `pg=1`；主响应为空列表或不可解析时按既有契约回退旧 `?wd=` 契约）。
     *
     * 失败不抛出，而是按 [SourceFailureReason] 分类返回：超时 → Timeout、
     * 非 2xx HTTP → HttpError、响应无法解析 → ParseError、其他传输错误 → NetworkError。
     * 协程取消向上传播，绝不折算为"源失败"；关键词为空白时不发请求，返回成功空结果。
     */
    suspend fun querySource(source: PlaySource, keyword: String): SourceSearchResult {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            return SourceSearchResult(source = source, movies = emptyList())
        }
        return try {
            val movies = withTimeout(timeoutMillis) {
                fetchMovies(source.api, trimmed)
            }
            SourceSearchResult(source = source, movies = movies)
        } catch (cause: TimeoutCancellationException) {
            // 单源超时 = 该源失败，不向上传播
            SourceSearchResult.failed(source, SourceFailureReason.Timeout)
        } catch (cause: CancellationException) {
            throw cause // 协程取消不是"源失败"，向上传播
        } catch (cause: HttpStatusException) {
            SourceSearchResult.failed(source, SourceFailureReason.HttpError)
        } catch (cause: SourceParseException) {
            SourceSearchResult.failed(source, SourceFailureReason.ParseError)
        } catch (cause: IOException) {
            // 连接失败、读取中断等传输错误
            SourceSearchResult.failed(source, SourceFailureReason.NetworkError)
        } catch (cause: Exception) {
            // 未知异常同样只标记该源失败，不阻塞其余源
            SourceSearchResult.failed(source, SourceFailureReason.NetworkError)
        }
    }

    /**
     * 一次源查询（同受单源超时约束）：
     * 1. 主契约 [CmsUrls.search]；响应可解析且 `list` 非空即返回解析结果
     *    （即使条目全被过滤成空列表，也算成功空结果，不回退）；
     * 2. 主响应 `list` 为空或不可解析时，回退旧契约 [CmsUrls.legacySearch]；
     *    回退仍失败/不可解析则抛出，由调用方标记该源失败；回退成功但空 = 成功空结果。
     * 主契约的网络失败/超时直接抛出，不回退。
     */
    private suspend fun fetchMovies(api: String, keyword: String): List<SearchMovie> {
        val primaryRaw = sourceApi.fetch(CmsUrls.search(api, keyword))
        val primaryPage = parseOrNull(primaryRaw, api)
        if (primaryPage != null && primaryPage.listed > 0) return primaryPage.movies

        val legacyRaw = sourceApi.fetch(CmsUrls.legacySearch(api, keyword))
        return parsePage(legacyRaw, api).movies
    }

    /** 解析失败（不可解析的 JSON）返回 null；可解析但无有效条目返回空页。 */
    private fun parseOrNull(raw: String, api: String): ParsedPage? =
        try {
            parsePage(raw, api)
        } catch (_: Exception) {
            null
        }

    /**
     * 宽容解析 CMS 搜索响应（`{"code":1,"list":[{"vod_name":...,"vod_pic":...}]}`）：
     * 根节点不是对象、`list` 缺失/类型错误 → 空结果（不算失败）；
     * 条目不是对象或缺 `vod_name` → 跳过该条目；`vod_pic` 按所属源 [api] 的
     * origin 规整为绝对地址，缺失/非法 → null；
     * 没有任何可播放分集（见 [parsePlayLines]）的 0 集条目 → 过滤掉；
     * JSON 整体不可解析时抛异常，由调用方标记该源失败。
     */
    internal fun parseMovies(raw: String, api: String): List<SearchMovie> = parsePage(raw, api).movies

    private fun parsePage(raw: String, api: String): ParsedPage {
        val root = try {
            json.parseToJsonElement(raw)
        } catch (cause: Exception) {
            // 响应整体不是合法 JSON：归为"响应无法解析"而不是网络错误
            throw SourceParseException("Unparseable search response from $api", cause)
        }
        val rootObject = root as? JsonObject ?: return ParsedPage(listed = 0, movies = emptyList())
        val list = rootObject["list"] as? JsonArray ?: return ParsedPage(listed = 0, movies = emptyList())
        val movies = list.mapNotNull { element -> parseMovie(element, api) }
        return ParsedPage(listed = list.size, movies = movies)
    }

    private fun parseMovie(element: JsonElement, api: String): SearchMovie? {
        val item = element as? JsonObject ?: return null
        val title = item.stringOrNull("vod_name")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val lines = parsePlayLines(
            playFrom = item.stringOrNull("vod_play_from").orEmpty(),
            playUrl = item.stringOrNull("vod_play_url").orEmpty(),
        )
        val episodeCount = lines.maxOfOrNull { it.episodes.size } ?: 0
        if (episodeCount == 0) return null // 0 集条目：没有任何可播分集
        return SearchMovie(
            title = title,
            posterUrl = CoverUrl.normalize(item.stringOrNull("vod_pic"), api),
            vodId = item.stringOrNull("vod_id")?.trim().orEmpty(),
            year = item.stringOrNull("vod_year")
                ?.trim()
                ?.takeIf { YEAR_PATTERN.matches(it) },
            remarks = item.stringOrNull("vod_remarks")
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            episodeCount = episodeCount,
        )
    }

    private data class ParsedPage(
        val listed: Int,
        val movies: List<SearchMovie>,
    )

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

    private companion object {
        // DOM 式手动遍历 JsonElement，天然忽略未知键，无需额外配置
        val json = Json

        /** `vod_year` 只接受四位数字年份（如 `2026`）；`0`/空/异常值一律丢弃。 */
        val YEAR_PATTERN = Regex("\\d{4}")

        /** 坏源快速超时：单源搜索最长等待时间。 */
        const val DEFAULT_TIMEOUT_MILLIS = 8_000L
    }
}
