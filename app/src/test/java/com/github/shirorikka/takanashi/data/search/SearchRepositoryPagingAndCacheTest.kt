package com.github.shirorikka.takanashi.data.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.source.HttpStatusException
import com.github.shirorikka.takanashi.data.source.ScriptedSourceApi
import com.github.shirorikka.takanashi.data.source.SourceApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多页合并与搜索缓存（ADR-0004）：
 * - 第 1 页立即发射，按 `pagecount` 并发补抓第 2..min(pagecount, 3) 页并按页码合并；
 * - 非空 `vod_id` 跨页去重（保留首次出现），空 `vod_id` 条目不合并；
 * - 后续页失败/超时忽略，不把整源标记失败；旧 `?wd=` 回退页不触发分页；
 * - 成功页结果按 TTL 缓存（跨搜索与重试复用），失败不缓存。
 */
class SearchRepositoryPagingAndCacheTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")

    private fun pageUrl(api: String, keyword: String = "x", page: Int) =
        "$api?ac=videolist&wd=$keyword&pg=$page"

    private fun legacyUrl(api: String, keyword: String = "x") = "$api?wd=$keyword"

    private fun entry(
        title: String,
        id: String = title,
        pageUrl: String = "https://cdn.example/$id.m3u8",
    ) = """{"vod_name":"$title","vod_id":"$id","vod_pic":"https://pic.example/$id.jpg","vod_play_from":"m3u8","vod_play_url":"第01集${'$'}$pageUrl"}"""

    private fun page(pageCount: Int, vararg entries: String): String =
        """{"code":1,"pagecount":$pageCount,"list":[${entries.joinToString(",")}]}"""

    @Test
    fun fetchesAdditionalPagesUpToPageCountMergesByPageOrderAndDeduplicatesVodId() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                pageUrl(sourceA.api, page = 1) to page(9, entry("一", "1"), entry("二", "2"), entry("无ID一", "")),
                // 第 3 页先返回、第 2 页后返回：合并仍按页码顺序并跨页去重（重复 id "2" 只保留第 1 页条目）
                pageUrl(sourceA.api, page = 2) to page(9, entry("二重复", "2"), entry("三", "3"), entry("无ID二", "")),
                pageUrl(sourceA.api, page = 3) to page(9, entry("四", "4")),
            ),
            delaysMillis = mapOf(
                pageUrl(sourceA.api, page = 2) to 1_000L,
                pageUrl(sourceA.api, page = 3) to 100L,
            ),
        )
        val repository = SearchRepository(api)

        val snapshots = repository.search(listOf(sourceA), "x").toList()
        val final = snapshots.last().groups.single()

        assertFalse(final.failed)
        assertNull(final.failureReason)
        assertEquals(
            listOf("一", "二", "无ID一", "三", "无ID二", "四"),
            final.movies.map { it.title },
        )
        assertEquals("二", final.movies[1].title)
        // pagecount=9 被上限 3 页截断：只请求第 1、2、3 页，不请求第 4 页
        assertEquals(
            setOf(
                pageUrl(sourceA.api, page = 1),
                pageUrl(sourceA.api, page = 2),
                pageUrl(sourceA.api, page = 3),
            ),
            api.fetchedUrls.toSet(),
        )
        assertEquals(3, api.fetchedUrls.size)
        // 逐步发射：先第 1 页 3 条，随后第 3 页先到合入 1 条，最后第 2 页到达补齐
        val movieTitlesOverTime = snapshots
            .filter { it.groups.isNotEmpty() }
            .map { snapshot -> snapshot.groups.single().movies.map { movie -> movie.title } }
        assertEquals(listOf("一", "二", "无ID一"), movieTitlesOverTime.first())
        assertTrue(movieTitlesOverTime.contains(listOf("一", "二", "无ID一", "四")))
        assertEquals(listOf("一", "二", "无ID一", "三", "无ID二", "四"), movieTitlesOverTime.last())
        // completed 始终统计已返回第 1 页的源数，不因后续页更新增长（首帧为初始进度 0/1）
        assertEquals(0, snapshots.first().completed)
        assertTrue(snapshots.drop(1).all { it.completed == 1 && it.total == 1 })
    }

    @Test
    fun pageCountOneDoesNotFetchAdditionalPages() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                pageUrl(sourceA.api, page = 1) to page(1, entry("单片", "1")),
            ),
        )
        val repository = SearchRepository(api)

        val group = repository.search(listOf(sourceA), "x").toList().last().groups.single()

        assertFalse(group.failed)
        assertEquals(listOf("单片"), group.movies.map { it.title })
        assertEquals(listOf(pageUrl(sourceA.api, page = 1)), api.fetchedUrls)
    }

    @Test
    fun laterPageFailureIsIgnoredWithoutMarkingSourceFailed() = runTest {
        val p1 = pageUrl(sourceA.api, page = 1)
        val p2 = pageUrl(sourceA.api, page = 2)
        val p3 = pageUrl(sourceA.api, page = 3)
        val api = ScriptedSourceApi(
            responses = mapOf(
                p1 to page(3, entry("一", "1")),
                p2 to "不是 JSON{{{",
                p3 to page(3, entry("三", "3")),
            ),
            failures = mapOf(
                p2 to HttpStatusException(503, p2),
            ),
        )
        val repository = SearchRepository(api)

        val group = repository.search(listOf(sourceA), "x").toList().last().groups.single()

        assertFalse(group.failed)
        assertNull(group.failureReason)
        // 第 2 页 HTTP 失败被忽略，保留第 1、3 页结果
        assertEquals(listOf("一", "三"), group.movies.map { it.title })
    }

    @Test
    fun laterPageTimeoutIsIgnoredWhileFirstPageResultSurvives() = runTest {
        val p1 = pageUrl(sourceA.api, page = 1)
        val p2 = pageUrl(sourceA.api, page = 2)
        val p3 = pageUrl(sourceA.api, page = 3)
        val api = ScriptedSourceApi(
            responses = mapOf(
                p1 to page(3, entry("一", "1")),
                p2 to page(3, entry("二", "2")),
                p3 to page(3, entry("三", "3")),
            ),
            delaysMillis = mapOf(
                p2 to 30_000L,
                p3 to 100L,
            ),
        )
        val repository = SearchRepository(api, timeoutMillis = 8_000L)

        val group = repository.search(listOf(sourceA), "x").toList().last().groups.single()

        assertFalse(group.failed)
        assertEquals(listOf("一", "三"), group.movies.map { it.title })
    }

    @Test
    fun legacyFallbackDoesNotTriggerAdditionalPagesEvenWhenPageCountIsPresent() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                pageUrl(sourceA.api, page = 1) to """{"code":1,"pagecount":5,"list":[]}""",
                legacyUrl(sourceA.api) to page(5, entry("旧契约影片", "9")),
            ),
        )
        val repository = SearchRepository(api)

        val group = repository.search(listOf(sourceA), "x").toList().last().groups.single()

        assertFalse(group.failed)
        assertEquals(listOf("旧契约影片"), group.movies.map { it.title })
        // 仅第 1 页主请求 + 旧契约回退，不请求 pg=2
        assertEquals(
            listOf(pageUrl(sourceA.api, page = 1), legacyUrl(sourceA.api)),
            api.fetchedUrls,
        )
    }

    @Test
    fun successfulPagesAreCachedWithinTtlAndRefetchedAfterExpiry() = runTest {
        val p1 = pageUrl(sourceA.api, page = 1)
        val p2 = pageUrl(sourceA.api, page = 2)
        val api = ScriptedSourceApi(
            responses = mapOf(
                p1 to page(2, entry("一", "1")),
                p2 to page(2, entry("二", "2")),
            ),
        )
        var now = 1_000L
        val repository = SearchRepository(api, nowMillis = { now }, cacheTtlMillis = 10_000L)

        val first = repository.search(listOf(sourceA), "x").toList().last().groups.single()
        assertEquals(listOf("一", "二"), first.movies.map { it.title })
        assertEquals(setOf(p1, p2), api.fetchedUrls.toSet())

        // TTL 内重复搜索：第 1 页与后续页均命中缓存，不再发起网络请求
        val requestedBefore = api.fetchedUrls.size
        now += 9_999L
        val cached = repository.search(listOf(sourceA), "x").toList().last().groups.single()
        assertEquals(listOf("一", "二"), cached.movies.map { it.title })
        assertEquals(requestedBefore, api.fetchedUrls.size)

        // 过期后重新请求
        now += 2L
        repository.search(listOf(sourceA), "x").toList()
        assertEquals(requestedBefore + 2, api.fetchedUrls.size)
    }

    @Test
    fun successfulEmptyResultIsCachedButFailureIsNot() = runTest {
        val p1 = pageUrl(sourceA.api, page = 1)
        val failingApi = object : SourceApi {
            var calls = 0
            override suspend fun fetch(url: String): String {
                calls++
                if (calls == 1) throw HttpStatusException(503, url)
                return page(1, entry("恢复影片", "1"))
            }
        }
        val repository = SearchRepository(failingApi)

        val failed = repository.querySource(sourceA, "x")
        assertTrue(failed.failed)
        val recovered = repository.querySource(sourceA, "x")
        assertFalse(recovered.failed)
        assertEquals(listOf("恢复影片"), recovered.movies.map { it.title })
        assertEquals(2, failingApi.calls)

        // 成功结果已缓存：再次查询不再请求
        val cached = repository.querySource(sourceA, "x")
        assertEquals(listOf("恢复影片"), cached.movies.map { it.title })
        assertEquals(2, failingApi.calls)

        // 成功空结果（主契约 list 为空 + 旧契约也为空）同样只缓存一次
        val emptyApi = ScriptedSourceApi(
            responses = mapOf(
                pageUrl(sourceA.api, "y", page = 1) to """{"code":1,"list":[]}""",
                legacyUrl(sourceA.api, "y") to """{"code":1,"list":[]}""",
            ),
        )
        val emptyRepository = SearchRepository(emptyApi)
        emptyRepository.search(listOf(sourceA), "y").toList()
        emptyRepository.search(listOf(sourceA), "y").toList()
        assertEquals(
            listOf(pageUrl(sourceA.api, "y", page = 1), legacyUrl(sourceA.api, "y")),
            emptyApi.fetchedUrls,
        )
    }

    @Test
    fun failedLaterPageIsNotCachedAndRetryRefetchesIt() = runTest {
        val p1 = pageUrl(sourceA.api, page = 1)
        val p2 = pageUrl(sourceA.api, page = 2)
        var p2Calls = 0
        val api = object : SourceApi {
            override suspend fun fetch(url: String): String = when (url) {
                p1 -> page(2, entry("一", "1"))
                p2 -> {
                    p2Calls++
                    if (p2Calls == 1) throw HttpStatusException(503, url)
                    page(2, entry("二", "2"))
                }
                else -> throw IllegalStateException("unexpected url $url")
            }
        }
        val repository = SearchRepository(api)

        val first = repository.search(listOf(sourceA), "x").toList().last().groups.single()
        assertEquals(listOf("一"), first.movies.map { it.title })

        // 单源重试：第 1 页命中缓存，失败的第 2 页重新请求
        val retried = repository.querySource(sourceA, "x")
        assertFalse(retried.failed)
        assertEquals(listOf("一", "二"), retried.movies.map { it.title })
        assertEquals(2, p2Calls)
    }

    @Test
    fun retryReplacesSourceGroupInPlaceWithAllPages() = runTest {
        val p1 = pageUrl(sourceA.api, page = 1)
        var attempt = 0
        val api = object : SourceApi {
            override suspend fun fetch(url: String): String = when (url) {
                p1 -> {
                    attempt++
                    if (attempt == 1) throw HttpStatusException(503, url)
                    page(2, entry("重试一", "1"))
                }
                pageUrl(sourceA.api, page = 2) -> page(2, entry("重试二", "2"))
                else -> throw IllegalStateException("unexpected url $url")
            }
        }
        val repository = SearchRepository(api)

        val failed = repository.search(listOf(sourceA), "x").toList().last().groups.single()
        assertTrue(failed.failed)

        val recovered = repository.querySource(sourceA, "x")
        assertFalse(recovered.failed)
        assertEquals(listOf("重试一", "重试二"), recovered.movies.map { it.title })
    }
}
