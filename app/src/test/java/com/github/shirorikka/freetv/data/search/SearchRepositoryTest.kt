package com.github.shirorikka.freetv.data.search

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.source.ScriptedSourceApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SearchRepository] 的 seam 测试：唯一测试边界是 [ScriptedSourceApi]（经
 * [com.github.shirorikka.freetv.data.source.SourceApi] 接口），fake 模拟
 * 404/超时/脏 JSON/正常响应混合，断言聚合行为本身。
 */
class SearchRepositoryTest {

    private val sourceA = PlaySource(name = "源A", api = "https://a.example/api.php/provide/vod", detail = null)
    private val sourceB = PlaySource(name = "源B", api = "https://b.example/api.php/provide/vod", detail = null)
    private val sourceC = PlaySource(name = "源C", api = "https://c.example/api.php/provide/vod", detail = null)

    private fun searchResponse(vararg names: String): String {
        val list = names.joinToString(",") { """{"vod_name":"$it","vod_pic":"https://pic.example/$it.jpg"}""" }
        return """{"code":1,"msg":"数据返回成功","page":1,"pagecount":1,"limit":20,"total":0,"list":[$list]}"""
    }

    @Test
    fun queriesAllSourcesConcurrentlyAndAggregatesResultsGroupedBySource() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                "${sourceA.api}?wd=matrix" to searchResponse("matrix"),
                "${sourceB.api}?wd=matrix" to searchResponse("matrix2", "matrix3"),
            ),
            delaysMillis = mapOf(
                "${sourceA.api}?wd=matrix" to 30,
                "${sourceB.api}?wd=matrix" to 30,
            ),
        )
        val repository = SearchRepository(api)

        val snapshots = repository.search(listOf(sourceA, sourceB), "matrix").toList()
        val final = snapshots.last()

        assertEquals(2, final.total)
        assertEquals(2, final.completed)
        assertTrue(final.finished)

        val byName = final.groups.associateBy { it.source.name }
        assertEquals(listOf("matrix"), byName.getValue("源A").movies.map { it.title })
        assertEquals(listOf("matrix2", "matrix3"), byName.getValue("源B").movies.map { it.title })

        // 中间快照体现进度感：某源先返回时 completed < total
        assertTrue(snapshots.any { !it.finished && it.completed < it.total })

        // 两源确实并发查询（fake 记录的最大在途数 > 1）
        assertEquals(2, api.maxInFlight)
    }

    @Test
    fun emitsSnapshotsWithRisingProgressAsSourcesReturn() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                "${sourceA.api}?wd=x" to searchResponse("慢源影片"),
                "${sourceB.api}?wd=x" to searchResponse(),
            ),
            delaysMillis = mapOf("${sourceB.api}?wd=x" to 10),
        )
        val repository = SearchRepository(api)

        val snapshots = repository.search(listOf(sourceA, sourceB), "x").toList()

        val progress = snapshots.map { it.completed }
        assertEquals(progress.sorted(), progress) // 进度单调不减
        assertTrue(snapshots.last().finished)
    }

    @Test
    fun intermediateSnapshotsArriveWhileSlowSourceIsStillInFlight() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                "${sourceA.api}?wd=x" to searchResponse("快源影片"),
                "${sourceB.api}?wd=x" to searchResponse("慢源影片"),
            ),
            delaysMillis = mapOf("${sourceB.api}?wd=x" to 30_000L),
        )
        val repository = SearchRepository(api, timeoutMillis = 8_000L)

        // 快源已返回、慢源仍在途（8s 超时未到期）时，收集器必须已经看到
        // completed=1 的中间快照 —— 进度感要求快照在搜索期间实时发射，
        // 而不是等全部源结束后一次性补发
        var intermediateAtMillis: Long? = null
        val collector = launch {
            repository.search(listOf(sourceA, sourceB), "x").collect { snapshot ->
                if (!snapshot.finished && snapshot.completed == 1) {
                    intermediateAtMillis = testScheduler.currentTime
                }
            }
        }
        runCurrent()

        assertEquals(0L, intermediateAtMillis) // 快源返回瞬间（虚拟时间 0）就已发射

        collector.cancel()
    }

    @Test
    fun singleSourceFailureDoesNotBlockOthers() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                "${sourceA.api}?wd=x" to searchResponse("正常影片"),
                "${sourceC.api}?wd=x" to "这不是 JSON{{{",
            ),
            failures = mapOf(
                sourceB.api to java.io.IOException("HTTP 404 for ${sourceB.api}"),
            ),
        )
        val repository = SearchRepository(api)

        val final = repository.search(listOf(sourceA, sourceB, sourceC), "x").toList().last()

        assertEquals(3, final.total)
        assertEquals(3, final.completed)
        assertTrue(final.finished)

        val byName = final.groups.associateBy { it.source.name }
        // 正常源结果照常展示
        assertEquals(listOf("正常影片"), byName.getValue("源A").movies.map { it.title })
        assertFalse(byName.getValue("源A").failed)
        // 404 源与脏 JSON 源各自标记失败，不拖垮整页
        assertTrue(byName.getValue("源B").failed)
        assertTrue(byName.getValue("源C").failed)
        assertEquals(emptyList<SearchMovie>(), byName.getValue("源B").movies)
        assertEquals(emptyList<SearchMovie>(), byName.getValue("源C").movies)
    }

    @Test
    fun slowSourceTimesOutWithoutBlockingOthers() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                "${sourceB.api}?wd=x" to searchResponse("快源影片"),
            ),
            delaysMillis = mapOf("${sourceA.api}?wd=x" to 30_000L),
        )
        val repository = SearchRepository(api, timeoutMillis = 8_000L)

        val final = repository.search(listOf(sourceA, sourceB), "x").toList().last()

        assertEquals(2, final.total)
        assertTrue(final.finished)
        val byName = final.groups.associateBy { it.source.name }
        assertTrue(byName.getValue("源A").failed) // 超时 = 该源失败
        assertEquals(listOf("快源影片"), byName.getValue("源B").movies.map { it.title })
    }

    @Test
    fun allSourcesWithoutResultsYieldsEmptyAggregateNotError() = runTest {
        val api = ScriptedSourceApi(
            responses = mapOf(
                "${sourceA.api}?wd=x" to """{"code":1,"msg":"没有任何结果","list":[]}""",
                "${sourceB.api}?wd=x" to """{"code":1,"list":[]}""",
            ),
        )
        val repository = SearchRepository(api)

        val final = repository.search(listOf(sourceA, sourceB), "x").toList().last()

        assertTrue(final.finished)
        assertEquals(2, final.completed)
        // 无结果 ≠ 失败：UI 据此区分"无结果提示"与错误
        assertTrue(final.groups.all { !it.failed && it.movies.isEmpty() })
    }

    @Test
    fun dirtyFieldsAreSkippedButGoodEntriesSurvive() = runTest {
        val dirty = """{"code":1,"list":[{"vod_name":"缺封面影片"},{"no_name":1},"字符串条目",{"vod_name":"  "},{"vod_name":"完整影片","vod_pic":"https://pic.example/x.jpg"}]}"""
        val api = ScriptedSourceApi(
            responses = mapOf("${sourceA.api}?wd=x" to dirty),
        )
        val repository = SearchRepository(api)

        val final = repository.search(listOf(sourceA), "x").toList().last()

        val group = final.groups.single()
        assertFalse(group.failed)
        assertEquals(
            listOf(SearchMovie("缺封面影片", null), SearchMovie("完整影片", "https://pic.example/x.jpg")),
            group.movies,
        )
    }

    @Test
    fun keywordIsUrlEncodedSoSpecialCharactersDoNotCorruptTheQuery() = runTest {
        // URLEncoder.encode("a&b#c", "UTF-8") == "a%26b%23c"（独立推导的预期值）：
        // & 不能注入额外参数，# 不能截断 URL
        val api = ScriptedSourceApi(
            responses = mapOf("${sourceA.api}?wd=a%26b%23c" to searchResponse("影片")),
        )
        val repository = SearchRepository(api)

        repository.search(listOf(sourceA), "a&b#c").toList()

        assertEquals(listOf("${sourceA.api}?wd=a%26b%23c"), api.fetchedUrls)
    }

    @Test
    fun emptyKeywordOrNoSourcesFinishesImmediatelyWithEmptyAggregate() = runTest {
        val api = ScriptedSourceApi(responses = emptyMap())
        val repository = SearchRepository(api)

        val noKeyword = repository.search(listOf(sourceA), "  ").toList().last()
        assertTrue(noKeyword.finished)
        assertTrue(noKeyword.groups.isEmpty())
        assertEquals(0, api.fetchedUrls.size) // 未发起任何请求

        val noSources = repository.search(emptyList(), "x").toList().last()
        assertTrue(noSources.finished)
    }
}