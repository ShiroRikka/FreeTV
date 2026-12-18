package com.github.shirorikka.takanashi.ui.search

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.search.SearchControllerTestSupport
import com.github.shirorikka.takanashi.data.search.SearchRepository
import com.github.shirorikka.takanashi.data.source.SourceApi
import com.github.shirorikka.takanashi.data.user.FakeSharedPreferences
import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import com.github.shirorikka.takanashi.data.user.SearchHistoryEntry
import com.github.shirorikka.takanashi.data.user.SharedPrefsUserDataStore
import com.github.shirorikka.takanashi.data.user.UserData
import com.github.shirorikka.takanashi.data.user.UserDataStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SearchController] 搜索历史行为测试（issue #28）：
 * 有效搜索发起时写入历史（空白忽略、规整去重、重复搜索置顶、最多 20 条）、
 * 移除单条与清空、冷启动读取、重启后保留（清空后不恢复）、
 * 读写失败不崩溃、持久化不覆盖其他偏好且总是写回最新历史。
 */
class SearchControllerSearchHistoryTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")

    private fun TestScope.controller(
        api: SourceApi,
        store: UserDataStore = InMemoryUserDataStore(),
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
        now: () -> Long = { 1_000L },
    ): SearchController = SearchController(
        repository = SearchRepository(api),
        sourcesProvider = { listOf(sourceA) },
        scope = CoroutineScope(backgroundScope.coroutineContext + dispatcher),
        userDataStore = store,
        currentYearProvider = { 2026 },
        nowMillisProvider = now,
    )

    private fun apiWithResult(): SearchControllerTestSupport.SwitchableSourceApi =
        SearchControllerTestSupport.SwitchableSourceApi(listOf(sourceA)).apply {
            respond(sourceA, "结果影片")
        }

    private fun keywords(controller: SearchController): List<String> =
        controller.state.value.searchHistory.map { it.keyword }

    @Test
    fun validSearchIsRecordedImmediatelyWithTimestamp() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(apiWithResult(), store = store, now = { 5_000L })

        controller.search("  凡人修仙传  ")

        val expected = listOf(SearchHistoryEntry("凡人修仙传", 5_000L))
        assertEquals(expected, controller.state.value.searchHistory)
        assertEquals(expected, store.read().searchHistory)
    }

    @Test
    fun blankSearchIsIgnoredAndNotRecorded() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(apiWithResult(), store = store)

        controller.search("")
        controller.search("   \u3000  ")

        assertNull(controller.state.value.aggregate)
        assertEquals("", controller.state.value.keyword)
        assertTrue(controller.state.value.searchHistory.isEmpty())
        assertTrue(store.read().searchHistory.isEmpty())
    }

    @Test
    fun repeatedSearchMovesToFrontAndUsesLatestNormalizedKeyword() = runTest {
        val store = InMemoryUserDataStore()
        var clock = 100L
        val controller = controller(apiWithResult(), store = store, now = { clock++ })

        controller.search("ABC")
        controller.search("其他影片")
        controller.search("  abc  ")
        controller.search("ＡＢＣ")

        assertEquals(listOf("ＡＢＣ", "其他影片"), keywords(controller))
        assertEquals(
            listOf(
                SearchHistoryEntry("ＡＢＣ", 103L),
                SearchHistoryEntry("其他影片", 101L),
            ),
            controller.state.value.searchHistory,
        )
        assertEquals(controller.state.value.searchHistory, store.read().searchHistory)
    }

    @Test
    fun historyIsCappedAtTwentyEntriesInStateAndStore() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(apiWithResult(), store = store)

        repeat(23) { index -> controller.search("关键词$index") }

        val history = controller.state.value.searchHistory
        assertEquals(20, history.size)
        assertEquals("关键词22", history.first().keyword)
        assertEquals("关键词3", history.last().keyword)
        assertEquals(history, store.read().searchHistory)
    }

    @Test
    fun removeSingleEntryByNormalizedKeyUpdatesStateAndStore() = runTest {
        val store = InMemoryUserDataStore(
            UserData(
                searchHistory = listOf(
                    SearchHistoryEntry("ABC", 3L),
                    SearchHistoryEntry("其他影片", 2L),
                    SearchHistoryEntry("旧关键词", 1L),
                ),
            ),
        )
        val controller = controller(apiWithResult(), store = store)
        controller.start()
        assertEquals(listOf("ABC", "其他影片", "旧关键词"), keywords(controller))

        controller.removeSearchHistory("  abc ")

        assertEquals(listOf("其他影片", "旧关键词"), keywords(controller))
        assertEquals(
            listOf(SearchHistoryEntry("其他影片", 2L), SearchHistoryEntry("旧关键词", 1L)),
            store.read().searchHistory,
        )
        // 移除不存在（或空白）的关键词是安全的无操作
        controller.removeSearchHistory("不存在")
        controller.removeSearchHistory("   ")
        assertEquals(listOf("其他影片", "旧关键词"), keywords(controller))
    }

    @Test
    fun clearHistoryEmptiesStateAndPersistenceAndDoesNotReturnAfterRestart() = runTest {
        val prefs = FakeSharedPreferences()
        val io = UnconfinedTestDispatcher(testScheduler)
        val firstStore = SharedPrefsUserDataStore(prefs, ioDispatcher = io)
        val first = controller(apiWithResult(), store = firstStore)
        first.start()
        first.search("凡人修仙传")
        first.search("其他影片")
        assertEquals(2, first.state.value.searchHistory.size)
        assertEquals(2, SharedPrefsUserDataStore(prefs, ioDispatcher = io).read().searchHistory.size)

        first.clearSearchHistory()

        assertTrue(first.state.value.searchHistory.isEmpty())
        val raw = prefs.getString(SharedPrefsUserDataStore.KEY_USER_DATA, null)
        assertTrue("raw=$raw", raw != null && !raw.contains("searchHistory"))
        assertTrue(SharedPrefsUserDataStore(prefs, ioDispatcher = io).read().searchHistory.isEmpty())

        // 模拟重启：新控制器读取同一份存储，历史仍为空
        val restartedStore = SharedPrefsUserDataStore(prefs, ioDispatcher = io)
        val restarted = controller(apiWithResult(), store = restartedStore)
        restarted.start()
        assertTrue(restarted.state.value.searchHistory.isEmpty())
    }

    @Test
    fun startLoadsPersistedHistory() = runTest {
        val store = InMemoryUserDataStore(
            UserData(searchHistory = listOf(SearchHistoryEntry("凡人修仙传", 10L))),
        )
        val controller = controller(apiWithResult(), store = store)

        assertTrue(controller.state.value.searchHistory.isEmpty())
        controller.start()

        assertEquals(listOf(SearchHistoryEntry("凡人修仙传", 10L)), controller.state.value.searchHistory)
    }

    @Test
    fun historySurvivesRestartThroughSharedPreferences() = runTest {
        val prefs = FakeSharedPreferences()
        val io = UnconfinedTestDispatcher(testScheduler)
        val first = controller(apiWithResult(), store = SharedPrefsUserDataStore(prefs, ioDispatcher = io))
        first.start()
        first.search("凡人修仙传")
        first.search("其他影片")
        first.removeSearchHistory("凡人修仙传")

        val restarted = controller(
            apiWithResult(),
            store = SharedPrefsUserDataStore(prefs, ioDispatcher = io),
        )
        restarted.start()

        assertEquals(listOf("其他影片"), keywords(restarted))
    }

    @Test
    fun lateStartupLoadDoesNotOverrideHistoryChangedBeforeItCompletes() = runTest {
        val gate = CompletableDeferred<UserData>()
        val store = object : UserDataStore {
            var current = UserData()
            override suspend fun read(): UserData = gate.await()

            override suspend fun update(transform: (UserData) -> UserData): UserData =
                transform(current).also { current = it }
        }
        val controller = SearchController(
            repository = SearchRepository(apiWithResult()),
            sourcesProvider = { listOf(sourceA) },
            scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
            userDataStore = store,
            currentYearProvider = { 2026 },
            nowMillisProvider = { 42L },
        )

        controller.start()
        controller.search("新关键词")
        assertEquals(listOf("新关键词"), keywords(controller))

        // 迟到的启动读取带着旧历史返回，不得覆盖本次会话刚产生的历史
        gate.complete(UserData(searchHistory = listOf(SearchHistoryEntry("旧历史", 1L))))
        advanceUntilIdle()

        assertEquals(listOf("新关键词"), keywords(controller))
        assertEquals(listOf("新关键词"), store.current.searchHistory.map { it.keyword })
    }

    @Test
    fun failedHistoryReadOrWriteDoesNotCrashAndKeepsSessionHistory() = runTest {
        val failingStore = object : UserDataStore {
            override suspend fun read(): UserData = throw IllegalStateException("corrupt")

            override suspend fun update(transform: (UserData) -> UserData): UserData =
                throw IllegalStateException("disk full")
        }
        val controller = controller(apiWithResult(), store = failingStore)

        controller.start()
        assertTrue(controller.state.value.searchHistory.isEmpty())

        controller.search("凡人修仙传")
        controller.search("其他影片")
        assertEquals(listOf("其他影片", "凡人修仙传"), keywords(controller))

        controller.removeSearchHistory("其他影片")
        assertEquals(listOf("凡人修仙传"), keywords(controller))

        controller.clearSearchHistory()
        assertTrue(controller.state.value.searchHistory.isEmpty())
    }

    @Test
    fun historyPersistenceKeepsOtherPreferencesAndViceVersa() = runTest {
        val prefs = FakeSharedPreferences()
        val io = UnconfinedTestDispatcher(testScheduler)
        val store = SharedPrefsUserDataStore(prefs, ioDispatcher = io)
        store.update {
            it.copy(themeMode = com.github.shirorikka.takanashi.data.user.ThemeMode.Dark, exactMatchEnabled = false)
        }
        val controller = controller(apiWithResult(), store = store)
        controller.start()

        controller.search("凡人修仙传")
        controller.setExactMatchEnabled(true)

        val afterSearch = SharedPrefsUserDataStore(prefs, ioDispatcher = io).read()
        assertEquals(listOf("凡人修仙传"), afterSearch.searchHistory.map { it.keyword })
        assertTrue(afterSearch.exactMatchEnabled)
        assertEquals(com.github.shirorikka.takanashi.data.user.ThemeMode.Dark, afterSearch.themeMode)

        controller.clearSearchHistory()
        controller.search("其他影片")

        val afterClearAndSearch = SharedPrefsUserDataStore(prefs, ioDispatcher = io).read()
        assertEquals(listOf("其他影片"), afterClearAndSearch.searchHistory.map { it.keyword })
        assertTrue(afterClearAndSearch.exactMatchEnabled)

        // 其他偏好后续更新不会把搜索历史覆盖回空
        controller.setExactMatchEnabled(false)
        val final = SharedPrefsUserDataStore(prefs, ioDispatcher = io).read()
        assertEquals(listOf("其他影片"), final.searchHistory.map { it.keyword })
    }

    @Test
    fun rapidHistoryChangesPersistTheLatestSnapshot() = runTest {
        val store = InMemoryUserDataStore()
        val controller = SearchController(
            repository = SearchRepository(apiWithResult()),
            sourcesProvider = { listOf(sourceA) },
            scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
            userDataStore = store,
            currentYearProvider = { 2026 },
            nowMillisProvider = { 1L },
        )

        controller.search("a")
        controller.search("b")
        controller.search("c")
        controller.removeSearchHistory("c")
        assertEquals(listOf("b", "a"), keywords(controller))

        advanceUntilIdle()

        assertEquals(listOf("b", "a"), store.read().searchHistory.map { it.keyword })
    }

    @Test
    fun exactMatchToggleAndHistoryWritesAreSerialized() = runTest {
        val store = InMemoryUserDataStore()
        val controller = SearchController(
            repository = SearchRepository(apiWithResult()),
            sourcesProvider = { listOf(sourceA) },
            scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
            userDataStore = store,
            currentYearProvider = { 2026 },
            nowMillisProvider = { 1L },
        )

        controller.setExactMatchEnabled(false)
        controller.search("a")
        controller.search("b")
        advanceUntilIdle()

        val data = store.read()
        assertEquals(false, data.exactMatchEnabled)
        assertEquals(listOf("b", "a"), data.searchHistory.map { it.keyword })
    }
}
