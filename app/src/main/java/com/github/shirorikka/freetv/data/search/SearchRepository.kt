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
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 聚合搜索（见 GLOSSARY.md「搜索结果」）：对全部播放源的 CMS 搜索接口
 * （`api.php/provide/vod?ac=videolist&wd=关键词&pg=1`）并发查询，随各源返回
 * 逐步发射聚合快照。URL 构造统一走 [CmsUrls]（含 `?url=` 打包代理源）。
 *
 * 多页合并（ADR-0004）：第 1 页照常立即展示；主契约第 1 页成功且 `pagecount > 1` 时，
 * 再并发抓取第 2 页至第 `min(pagecount, [maxPages])` 页（默认最多 3 页），每页到达即
 * 按页码顺序重建该源影片列表（按非空 `vod_id` 去重，保留每页首个条目）并原位更新快照。
 * 后续页超时/失败/不可解析只忽略该页，不把整源标记失败。旧 `?wd=` 回退页不触发分页。
 *
 * 主契约 `ac=videolist` 成功返回空列表或不可解析响应时，回退旧 `?wd=` 契约；
 * 网络失败/超时直接视为该源失败，不回退。主契约返回了非空 `list` 但条目
 * 全部被过滤（如全是 0 集条目）时属于成功空结果，不再回退、不标记失败。
 *
 * 搜索缓存（ADR-0004）：按 `(api, 关键词, 页)` 在进程内缓存 TTL 10 分钟的成功页结果
 * （含成功空结果），失败（超时/HTTP/解析/网络）不缓存；缓存跨搜索与单源重试共享。
 *
 * 容错原则：单个源超时/失败/返回脏数据只标记该源 failed 并归类原因
 * （见 [SourceFailureReason]），不影响其余源；全部源失败或无结果时快照
 * 照常发射（groups 为空或全部 failed），由 UI 提示。单源重试经 [querySource]
 * 只重新请求该源（第 1 页与成功的后续页，失败页因未缓存会重试）。
 * MVP 不做跨源去重。
 *
 * 网络侧 seam 是 [SourceApi]，经脚本化 fake 驱动。
 */
class SearchRepository(
    private val sourceApi: SourceApi,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    private val cacheTtlMillis: Long = DEFAULT_CACHE_TTL_MILLIS,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val maxPages: Int = DEFAULT_MAX_PAGES,
) {

    /**
     * 对 [sources] 并发搜索 [keyword]，逐步发射聚合快照。
     * 收集完 Flow 即代表全部源第 1 页及成功的后续页均已返回或忽略。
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
            val jobs = sources.map { source ->
                launch {
                    querySourceProgressive(source, trimmed).collect { result ->
                        results.send(result)
                    }
                }
            }
            launch {
                jobs.forEach { it.join() }
                results.close()
            }
            // 在并发作用域内边收边发：每个源第 1 页返回立即发射快照，
            // 后续页到达则原位替换该源条目，进度（N/M）按已返回第 1 页的源数实时更新
            var groups = emptyList<SourceSearchResult>()
            for (result in results) {
                val index = groups.indexOfFirst { it.source == result.source }
                groups = if (index >= 0) {
                    groups.toMutableList().also { it[index] = result }
                } else {
                    groups + result
                }
                emit(
                    SearchAggregate(
                        groups = groups,
                        completed = groups.size,
                        total = sources.size,
                    ),
                )
            }
        }
    }

    /**
     * 单源查询（单源重试入口）：走与 [search] 相同的第 1 页 + 后续页流程，返回合并后的
     * 最终结果。空白关键词不发请求，返回成功空结果。
     *
     * 第 1 页失败不抛出，而是按 [SourceFailureReason] 分类返回：超时 → Timeout、
     * 非 2xx HTTP → HttpError、响应无法解析 → ParseError、其他传输错误 → NetworkError。
     * 后续页失败/超时忽略（保留已得结果，不标记失败）。协程取消向上传播，绝不折算为"源失败"。
     */
    suspend fun querySource(source: PlaySource, keyword: String): SourceSearchResult {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            return SourceSearchResult(source = source, movies = emptyList())
        }
        return querySourceProgressive(source, trimmed).last()
    }

    /**
     * 单源的分页查询流：先发射第 1 页结果（成功或失败），主契约成功且 `pagecount > 1`
     * 时再逐页发射合并后的更新结果。后续页并发抓取，按页码排序合并。
     */
    private fun querySourceProgressive(
        source: PlaySource,
        trimmedKeyword: String,
    ): Flow<SourceSearchResult> = flow {
        val api = source.api
        val firstPage = try {
            withTimeout(timeoutMillis) { loadFirstPage(api, trimmedKeyword) }
        } catch (cause: TimeoutCancellationException) {
            emit(SourceSearchResult.failed(source, SourceFailureReason.Timeout))
            return@flow
        } catch (cause: CancellationException) {
            throw cause // 协程取消不是"源失败"，向上传播
        } catch (cause: HttpStatusException) {
            emit(SourceSearchResult.failed(source, SourceFailureReason.HttpError))
            return@flow
        } catch (cause: SourceParseException) {
            emit(SourceSearchResult.failed(source, SourceFailureReason.ParseError))
            return@flow
        } catch (cause: IOException) {
            emit(SourceSearchResult.failed(source, SourceFailureReason.NetworkError))
            return@flow
        } catch (cause: Exception) {
            emit(SourceSearchResult.failed(source, SourceFailureReason.NetworkError))
            return@flow
        }

        var currentMovies = firstPage.movies
        emit(SourceSearchResult(source = source, movies = currentMovies))

        val totalPages = minOf(firstPage.pageCount, maxPages.coerceAtLeast(1))
        if (!firstPage.paginated || totalPages <= 1) return@flow

        val pages = (2..totalPages).toList()
        coroutineScope {
            val updates = Channel<Pair<Int, List<SearchMovie>>>(Channel.UNLIMITED)
            pages.forEach { page ->
                launch {
                    val movies = loadExtraPageOrNull(api, trimmedKeyword, page)
                    updates.send(page to movies)
                }
            }
            val received = mutableMapOf<Int, List<SearchMovie>>()
            repeat(pages.size) {
                val (page, movies) = updates.receive()
                if (movies.isNotEmpty()) {
                    received[page] = movies
                    val merged = mergePages(firstPage.movies, received)
                    if (merged != currentMovies) {
                        currentMovies = merged
                        emit(SourceSearchResult(source = source, movies = currentMovies))
                    }
                }
            }
            updates.close()
        }
    }

    /**
     * 第 1 页查询（含缓存）：主契约 `ac=videolist` 成功且 `list` 非空即采用；
     * 空列表或不可解析时回退旧 `?wd=` 契约并禁用分页。成功结果（含成功空结果）写入缓存，
     * 失败异常向上抛给调用方分类。
     */
    private suspend fun loadFirstPage(api: String, keyword: String): CachedPage {
        val key = CacheKey(api = api, keyword = keyword, page = 1)
        cachedPage(key)?.let { return it }

        val primaryRaw = sourceApi.fetch(CmsUrls.search(api, keyword))
        val primaryPage = parseOrNull(primaryRaw, api)
        val page = if (primaryPage != null && primaryPage.listed > 0) {
            CachedPage(
                movies = primaryPage.movies,
                pageCount = primaryPage.pageCount,
                paginated = true,
            )
        } else {
            val legacyRaw = sourceApi.fetch(CmsUrls.legacySearch(api, keyword))
            val legacyPage = parsePage(legacyRaw, api)
            CachedPage(
                movies = legacyPage.movies,
                pageCount = 1,
                paginated = false,
            )
        }
        putCache(key, page)
        return page
    }

    /**
     * 后续页查询（含缓存）：成功页写入缓存；超时、网络/HTTP 错误或不可解析只返回空列表
     * 由调用方忽略该页（不缓存失败）；非本页的协程取消向上传播。
     */
    private suspend fun loadExtraPageOrNull(
        api: String,
        keyword: String,
        page: Int,
    ): List<SearchMovie> {
        val key = CacheKey(api = api, keyword = keyword, page = page)
        cachedPage(key)?.let { return it.movies }
        return try {
            withTimeout(timeoutMillis) {
                val raw = sourceApi.fetch(CmsUrls.search(api, keyword, page))
                val parsed = parsePage(raw, api)
                putCache(
                    key,
                    CachedPage(movies = parsed.movies, pageCount = 1, paginated = false),
                )
                parsed.movies
            }
        } catch (cause: TimeoutCancellationException) {
            emptyList()
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: Exception) {
            emptyList()
        }
    }

    /** 按页码顺序合并第 1 页与已到达的后续页；非空 `vod_id` 重复的条目只保留首次出现。 */
    private fun mergePages(
        firstPage: List<SearchMovie>,
        laterPages: Map<Int, List<SearchMovie>>,
    ): List<SearchMovie> {
        val seenIds = HashSet<String>()
        val merged = ArrayList<SearchMovie>()
        fun append(movies: List<SearchMovie>) {
            for (movie in movies) {
                val id = movie.vodId.trim()
                if (id.isNotEmpty() && !seenIds.add(id)) continue
                merged += movie
            }
        }
        append(firstPage)
        laterPages.toSortedMap().values.forEach(::append)
        return merged
    }

    private fun cachedPage(key: CacheKey): CachedPage? {
        if (cacheTtlMillis <= 0L) return null
        val entry = cache[key] ?: return null
        if (nowMillis() >= entry.expiresAt) {
            cache.remove(key, entry)
            return null
        }
        return entry
    }

    private fun putCache(key: CacheKey, page: CachedPage) {
        if (cacheTtlMillis <= 0L) return
        val now = nowMillis()
        cache.entries.removeIf { (_, entry) -> entry.expiresAt <= now }
        while (cache.size >= MAX_CACHE_ENTRIES) {
            val oldest = cache.entries.minByOrNull { it.value.expiresAt }?.key ?: break
            cache.remove(oldest)
        }
        cache[key] = page.copy(expiresAt = now + cacheTtlMillis)
    }

    /** 解析失败（不可解析的 JSON）返回 null；可解析但无有效条目返回空页。 */
    private fun parseOrNull(raw: String, api: String): ParsedPage? =
        try {
            parsePage(raw, api)
        } catch (_: Exception) {
            null
        }

    /**
     * 宽容解析 CMS 搜索响应（`{"code":1,"pagecount":3,"list":[{"vod_name":...,"vod_pic":...}]}`）：
     * 根节点不是对象、`list` 缺失/类型错误 → 空结果（不算失败）；
     * `pagecount` 缺失/非法/非正数 → 1（不触发后续页）；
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
        val list = rootObject["list"] as? JsonArray
            ?: return ParsedPage(listed = 0, movies = emptyList())
        val pageCount = rootObject.stringOrNull("pagecount")
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
            ?: 1
        val movies = list.mapNotNull { element -> parseMovie(element, api) }
        return ParsedPage(listed = list.size, movies = movies, pageCount = pageCount)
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
        val pageCount: Int = 1,
    )

    /** 缓存的一页搜索结果；[paginated] 为 true 才允许继续抓取后续页（旧契约回退页为 false）。 */
    private data class CachedPage(
        val movies: List<SearchMovie>,
        val pageCount: Int,
        val paginated: Boolean,
        val expiresAt: Long = 0L,
    )

    private data class CacheKey(
        val api: String,
        val keyword: String,
        val page: Int,
    )

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

    private val cache = ConcurrentHashMap<CacheKey, CachedPage>()

    private companion object {
        // DOM 式手动遍历 JsonElement，天然忽略未知键，无需额外配置
        val json = Json

        /** `vod_year` 只接受四位数字年份（如 `2026`）；`0`/空/异常值一律丢弃。 */
        val YEAR_PATTERN = Regex("\\d{4}")

        /** 坏源快速超时：单次请求（第 1 页主/旧契约或后续页）最长等待时间。 */
        const val DEFAULT_TIMEOUT_MILLIS = 8_000L

        /** 成功页缓存 TTL（ADR-0004）：10 分钟。 */
        const val DEFAULT_CACHE_TTL_MILLIS = 10 * 60 * 1000L

        /** 每源最多抓取的页数（ADR-0004）：第 1 页 + 最多 2 页后续页。 */
        const val DEFAULT_MAX_PAGES = 3

        /** 进程内搜索缓存最大条目数，超出时先清过期再淘汰最早过期项。 */
        const val MAX_CACHE_ENTRIES = 500
    }
}
