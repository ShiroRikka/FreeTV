package com.github.shirorikka.takanashi.ui.history

import com.github.shirorikka.takanashi.data.user.FakeSharedPreferences
import com.github.shirorikka.takanashi.data.user.Favorite
import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import com.github.shirorikka.takanashi.data.user.PlayRecord
import com.github.shirorikka.takanashi.data.user.SearchHistoryEntry
import com.github.shirorikka.takanashi.data.user.SharedPrefsUserDataStore
import com.github.shirorikka.takanashi.data.user.ThemeMode
import com.github.shirorikka.takanashi.data.user.UserData
import com.github.shirorikka.takanashi.data.user.UserDataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayHistoryController] 行为测试（issue #36）：冷启动按最近观看时间倒序加载、
 * 刷新拿到播放器直接写入的记录、删除单条与清空历史立即生效并持久化、不覆盖其他
 * 用户数据字段与并发写入的其他记录、跨重启保留、损坏/持久化失败不崩溃。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayHistoryControllerTest {

    private val apiA = "https://a.example/api.php/provide/vod"
    private val apiB = "https://b.example/api.php/provide/vod"

    private fun record(
        ruleId: String = apiA,
        vodId: String = "100",
        title: String = "测试影片",
        updatedAtMillis: Long = 100L,
    ) = PlayRecord(
        ruleId = ruleId,
        vodId = vodId,
        title = title,
        posterUrl = "https://img.example/$vodId.jpg",
        lineIndex = 0,
        lineName = "线路1",
        episodeIndex = 0,
        episodeName = "第01集",
        positionMs = 120_000L,
        durationMs = 1_000_000L,
        updatedAtMillis = updatedAtMillis,
    )

    private fun TestScope.controller(
        store: UserDataStore = InMemoryUserDataStore(),
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
    ) = PlayHistoryController(
        userDataStore = store,
        scope = CoroutineScope(dispatcher),
    )

    @Test
    fun startLoadsPersistedRecordsSortedByUpdatedAtDescending() = runTest {
        val old = record(vodId = "1", title = "较早", updatedAtMillis = 100L)
        val newest = record(ruleId = apiB, vodId = "2", title = "最新", updatedAtMillis = 300L)
        val middle = record(vodId = "3", title = "中间", updatedAtMillis = 200L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(old, newest, middle)))
        val controller = controller(store)

        controller.start()

        assertEquals(listOf("最新", "中间", "较早"), controller.records.value.map { it.title })
        assertEquals(listOf(300L, 200L, 100L), controller.records.value.map { it.updatedAtMillis })
    }

    @Test
    fun refreshPicksUpRecordsWrittenDirectlyToStoreAfterLoad() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(store)
        controller.start()
        assertTrue(controller.records.value.isEmpty())

        // 模拟 PlayerController 在播放页直接写存储（不经过本控制器）
        val played = record(vodId = "9", title = "刚看完", updatedAtMillis = 500L)
        store.update { it.copy(playRecords = listOf(played)) }

        controller.refresh()

        assertEquals(listOf(played), controller.records.value)
    }

    @Test
    fun refreshReplacesStaleStateAndKeepsNewestFirst() = runTest {
        val first = record(vodId = "1", title = "旧进度", updatedAtMillis = 100L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(first)))
        val controller = controller(store)
        controller.start()

        val updatedFirst = first.copy(positionMs = 300_000L, updatedAtMillis = 400L)
        val second = record(ruleId = apiB, vodId = "2", title = "新影片", updatedAtMillis = 300L)
        store.update { it.copy(playRecords = listOf(second, updatedFirst)) }

        controller.refresh()

        assertEquals(listOf("旧进度", "新影片"), controller.records.value.map { it.title })
        assertEquals(300_000L, controller.records.value.first().positionMs)
    }

    @Test
    fun removeRecordRemovesOnlyMatchingKeyImmediatelyAndPersistsWithoutTouchingOtherUserData() = runTest {
        val keep = record(ruleId = apiB, vodId = "2", title = "保留", updatedAtMillis = 200L)
        val drop = record(vodId = "1", title = "删除", updatedAtMillis = 100L)
        val initial = UserData(
            themeMode = ThemeMode.Dark,
            playerSpeed = 1.5f,
            enabledBySourceApi = mapOf(apiA to false),
            favorites = listOf(
                Favorite(ruleId = apiA, vodId = "1", title = "收藏一", savedAtMillis = 50L),
            ),
            searchHistory = listOf(SearchHistoryEntry("关键词", 60L)),
            playRecords = listOf(keep, drop),
        )
        val store = InMemoryUserDataStore(initial)
        val controller = controller(store)
        controller.start()

        controller.removeRecord(apiA, "1")

        assertEquals(listOf("保留"), controller.records.value.map { it.title })
        val stored = store.read()
        assertEquals(listOf("保留"), stored.playRecords.map { it.title })
        assertEquals(initial.favorites, stored.favorites)
        assertEquals(initial.searchHistory, stored.searchHistory)
        assertEquals(initial.themeMode, stored.themeMode)
        assertEquals(initial.playerSpeed, stored.playerSpeed)
        assertEquals(initial.enabledBySourceApi, stored.enabledBySourceApi)
    }

    @Test
    fun removeRecordKeepsOtherRecordsWrittenToStoreAfterLastRefresh() = runTest {
        val first = record(vodId = "1", title = "一", updatedAtMillis = 100L)
        val second = record(vodId = "2", title = "二", updatedAtMillis = 200L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(first, second)))
        val controller = controller(store)
        controller.start()

        // 本控制器加载后，播放器又写入了一条新记录
        val third = record(vodId = "3", title = "三", updatedAtMillis = 300L)
        store.update { data ->
            data.copy(playRecords = listOf(third) + data.playRecords)
        }

        controller.removeRecord(apiA, "1")
        advanceUntilIdle()

        val storedTitles = store.read().playRecords.map { it.title }.toSet()
        assertEquals(setOf("三", "二"), storedTitles)
        assertEquals(listOf("三", "二"), controller.records.value.map { it.title })
    }

    @Test
    fun removeRecordWithBlankOrUnknownKeyIsNoOp() = runTest {
        val existing = record(vodId = "1", title = "保留", updatedAtMillis = 100L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(existing)))
        val controller = controller(store)
        controller.start()

        controller.removeRecord(" ", "1")
        controller.removeRecord(apiA, "")
        controller.removeRecord(apiA, "不存在")
        controller.removeRecord(apiB, "1") // 同 vodId 不同源不误删

        assertEquals(listOf(existing), controller.records.value)
        assertEquals(listOf(existing), store.read().playRecords)
    }

    @Test
    fun clearHistoryEmptiesStateImmediatelyAndPersistsWithoutTouchingOtherUserData() = runTest {
        val first = record(vodId = "1", title = "一", updatedAtMillis = 100L)
        val second = record(vodId = "2", title = "二", updatedAtMillis = 200L)
        val favorite = Favorite(ruleId = apiA, vodId = "1", title = "收藏一", savedAtMillis = 50L)
        val store = InMemoryUserDataStore(
            UserData(favorites = listOf(favorite), playRecords = listOf(first, second)),
        )
        val controller = controller(store)
        controller.start()

        controller.clearHistory()

        assertTrue(controller.records.value.isEmpty())
        assertTrue(store.read().playRecords.isEmpty())
        assertEquals(listOf(favorite), store.read().favorites)
    }

    @Test
    fun removeAndClearArePersistedAcrossRestartThroughSharedPreferences() = runTest {
        val prefs = FakeSharedPreferences()
        val first = record(vodId = "1", title = "一", updatedAtMillis = 100L)
        val second = record(ruleId = apiB, vodId = "2", title = "二", updatedAtMillis = 200L)
        val firstStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        firstStore.update { it.copy(playRecords = listOf(first, second)) }

        val firstController = controller(firstStore)
        firstController.start()
        firstController.removeRecord(apiA, "1")

        val secondStore = SharedPrefsUserDataStore(
            prefs,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val restarted = controller(secondStore)
        restarted.start()
        assertEquals(listOf("二"), restarted.records.value.map { it.title })

        restarted.clearHistory()

        val thirdStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val third = controller(thirdStore)
        third.start()
        assertTrue(third.records.value.isEmpty())
        assertTrue(thirdStore.read().playRecords.isEmpty())
    }

    @Test
    fun clearDuringStartupLoadIsNotOverriddenByStaleReadAndPersists() = runTest {
        val first = record(vodId = "1", title = "一", updatedAtMillis = 100L)
        val second = record(vodId = "2", title = "二", updatedAtMillis = 200L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(first, second)))
        val controller = controller(store, dispatcher = StandardTestDispatcher(testScheduler))

        controller.start()
        controller.clearHistory()
        assertTrue(controller.records.value.isEmpty())

        advanceUntilIdle()

        assertTrue(controller.records.value.isEmpty())
        assertTrue(store.read().playRecords.isEmpty())
    }

    @Test
    fun removeDuringStartupLoadKeepsRemovalAndOtherRecords() = runTest {
        val first = record(vodId = "1", title = "一", updatedAtMillis = 100L)
        val second = record(vodId = "2", title = "二", updatedAtMillis = 200L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(first, second)))
        val controller = controller(store, dispatcher = StandardTestDispatcher(testScheduler))

        controller.start()
        controller.removeRecord(apiA, "1")

        advanceUntilIdle()

        assertEquals(listOf("二"), controller.records.value.map { it.title })
        assertEquals(listOf("二"), store.read().playRecords.map { it.title })
    }

    @Test
    fun rapidSuccessiveRemovalsDoNotRevertEachOther() = runTest {
        val first = record(vodId = "1", title = "一", updatedAtMillis = 100L)
        val second = record(vodId = "2", title = "二", updatedAtMillis = 200L)
        val third = record(vodId = "3", title = "三", updatedAtMillis = 300L)
        val store = InMemoryUserDataStore(UserData(playRecords = listOf(first, second, third)))
        val controller = controller(store, dispatcher = StandardTestDispatcher(testScheduler))
        controller.start()
        advanceUntilIdle()

        controller.removeRecord(apiA, "3")
        controller.removeRecord(apiA, "1")
        assertTrue(controller.records.value.none { it.vodId == "3" })

        advanceUntilIdle()

        assertEquals(listOf("二"), controller.records.value.map { it.title })
        assertEquals(listOf("二"), store.read().playRecords.map { it.title })
    }

    @Test
    fun failedPersistDoesNotCrashOrUndoLocalState() = runTest {
        val first = record(vodId = "1", title = "一", updatedAtMillis = 100L)
        val failingStore = object : UserDataStore {
            override suspend fun read(): UserData = UserData(playRecords = listOf(first))
            override suspend fun update(transform: (UserData) -> UserData): UserData =
                throw IllegalStateException("disk full")
        }
        val controller = controller(failingStore)
        controller.start()

        controller.removeRecord(apiA, "1")
        assertTrue(controller.records.value.isEmpty())

        controller.clearHistory()
        assertTrue(controller.records.value.isEmpty())
    }

    @Test
    fun failedReadFallsBackToEmptyHistoryWithoutCrash() = runTest {
        val failingStore = object : UserDataStore {
            override suspend fun read(): UserData = throw IllegalStateException("corrupt")
            override suspend fun update(transform: (UserData) -> UserData): UserData = transform(UserData())
        }
        val controller = controller(failingStore)

        controller.start()
        controller.refresh()

        assertTrue(controller.records.value.isEmpty())
    }

    @Test
    fun historySortedDropsInvalidKeysAndIsStableForEqualTimestamps() {
        val invalid = record(vodId = " ", title = "脏数据", updatedAtMillis = 999L)
        val olderFirst = record(vodId = "1", title = "先", updatedAtMillis = 100L)
        val olderSecond = record(vodId = "2", title = "后", updatedAtMillis = 100L)
        val newer = record(vodId = "3", title = "新", updatedAtMillis = 200L)

        val sorted = historySorted(listOf(olderFirst, invalid, olderSecond, newer))

        assertEquals(listOf("新", "先", "后"), sorted.map { it.title })
    }

    @Test
    fun corruptStoredJsonFallsBackToEmptyHistoryAndNextRemovalHealsStorage() = runTest {
        val prefs = FakeSharedPreferences(
            mapOf(SharedPrefsUserDataStore.KEY_USER_DATA to "{\"themeMode\":\"Dark\",\"playRecords\":[{\"vodId\":\""),
        )
        val store = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val controller = controller(store)
        controller.start()
        assertTrue(controller.records.value.isEmpty())

        val fresh = record(vodId = "7", title = "新记录")
        store.update { it.copy(playRecords = listOf(fresh)) }
        val restartedStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val restarted = controller(restartedStore)
        restarted.start()
        assertEquals(listOf("新记录"), restarted.records.value.map { it.title })
    }
}
