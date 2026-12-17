package com.github.shirorikka.freetv.data.search

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.source.CmsUrls
import com.github.shirorikka.freetv.data.source.SourceApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 聚合搜索（见 GLOSSARY.md「搜索结果」）：对全部播放源的 CMS 搜索接口
 * （`api.php/provide/vod?ac=videolist&wd=关键词&pg=1`）并发查询，随各源返回
 * 逐步发射聚合快照。URL 构造统一走 [CmsUrls]（含 `?url=` 打包代理源）。
 *
 * 主契约 `ac=videolist` 成功返回空列表或不可解析响应时，回退旧 `?wd=` 契约；
 * 网络失败/超时直接视为该源失败，不回退。
 *
 * 容错原则：单个源超时/失败/返回脏数据只标记该源 failed，不影响其余源；
 * 全部源失败或无结果时快照照常发射（groups 为空或全部 failed），由 UI 提示。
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

    private suspend fun querySource(source: PlaySource, keyword: String): SourceSearchResult {
        return try {
            val movies = withTimeout(timeoutMillis) {
                fetchMovies(source.api, keyword)
            }
            SourceSearchResult(source = source, movies = movies, failed = false)
        } catch (cause: TimeoutCancellationException) {
            // 单源超时 = 该源失败，不向上传播
            SourceSearchResult.failed(source)
        } catch (cause: CancellationException) {
            throw cause // 协程取消不是"源失败"，向上传播
        } catch (cause: Exception) {
            // 网络失败、脏 JSON 都只标记该源失败，不阻塞其余源
            SourceSearchResult.failed(source)
        }
    }

    /**
     * 一次源查询（同受单源超时约束）：
     * 1. 主契约 [CmsUrls.search]；成功且解析出非空影片列表即返回；
     * 2. 主响应为空列表或不可解析时，回退旧契约 [CmsUrls.legacySearch]；
     *    回退仍失败/不可解析则抛出，由调用方标记该源失败；回退成功但空 = 成功空结果。
     * 主契约的网络失败/超时直接抛出，不回退。
     */
    private suspend fun fetchMovies(api: String, keyword: String): List<SearchMovie> {
        val primaryRaw = sourceApi.fetch(CmsUrls.search(api, keyword))
        val primaryMovies = parseOrNull(primaryRaw)
        if (!primaryMovies.isNullOrEmpty()) return primaryMovies

        val legacyRaw = sourceApi.fetch(CmsUrls.legacySearch(api, keyword))
        return parseMovies(legacyRaw)
    }

    /** 解析失败（不可解析的 JSON）返回 null；可解析但无有效条目返回空列表。 */
    private fun parseOrNull(raw: String): List<SearchMovie>? =
        try {
            parseMovies(raw)
        } catch (_: Exception) {
            null
        }

    /**
     * 宽容解析 CMS 搜索响应（`{"code":1,"list":[{"vod_name":...,"vod_pic":...}]}`）：
     * 根节点不是对象、`list` 缺失/类型错误 → 空结果（不算失败）；
     * 条目不是对象或缺 `vod_name` → 跳过该条目；缺 `vod_pic` → null。
     * JSON 整体不可解析时抛异常，由调用方标记该源失败。
     */
    private fun parseMovies(raw: String): List<SearchMovie> {
        val root = json.parseToJsonElement(raw)
        val rootObject = root as? JsonObject ?: return emptyList()
        val list = rootObject["list"] as? JsonArray ?: return emptyList()
        return list.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val title = item["vod_name"]?.jsonPrimitiveOrNullContent()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val poster = item["vod_pic"]?.jsonPrimitiveOrNullContent()
                ?.takeIf { it.isNotBlank() }
            val vodId = item["vod_id"]?.jsonPrimitiveOrNullContent()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                .orEmpty()
            SearchMovie(title = title, posterUrl = poster, vodId = vodId)
        }
    }

    private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNullContent(): String? =
        (this as? kotlinx.serialization.json.JsonPrimitive)
            ?.takeUnless { it is kotlinx.serialization.json.JsonNull }
            ?.content

    private companion object {
        // DOM 式手动遍历 JsonElement，天然忽略未知键，无需额外配置
        val json = Json

        /** 坏源快速超时：单源搜索最长等待时间。 */
        const val DEFAULT_TIMEOUT_MILLIS = 8_000L
    }
}
