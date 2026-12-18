package com.github.shirorikka.takanashi.ui.favorites

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.user.FakeSharedPreferences
import com.github.shirorikka.takanashi.data.user.Favorite
import com.github.shirorikka.takanashi.data.user.FavoriteKey
import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import com.github.shirorikka.takanashi.data.user.SharedPrefsUserDataStore
import com.github.shirorikka.takanashi.data.user.UserData
import com.github.shirorikka.takanashi.data.user.UserDataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [FavoritesController] 行为测试（issue #29）：唯一键 (ruleId, vodId)、按保存时间倒序、
 * 立即生效并异步持久化、跨重启保留、同片多源各自独立、启动读取与用户操作竞态、
 * 损坏数据回退与持久化失败不撤销状态；搜索卡片与详情页共用同一控制器时状态实时同步。
 */
class FavoritesControllerTest {

    private val sourceA = PlaySource(ruleId = "https://a.example/api.php/provide/vod", name = "源A", api = "https://a.example/api.php/provide/vod")
    private val sourceB = PlaySource(ruleId = "https://b.example/api.php/provide/vod", name = "源B", api = "https://b.example/api.php/provide/vod")

    private fun favorite(
        source: PlaySource = sourceA,
        vodId: String = "100",
        title: String = "测试影片",
        posterUrl: String? = "https://img.example/100.jpg",
        year: String? = "2024",
        remarks: String? = "更新至10集",
        savedAtMillis: Long = 0L,
    ) = Favorite(
        ruleId = source.api,
        vodId = vodId,
        title = title,
        posterUrl = posterUrl,
        year = year,
        remarks = remarks,
        savedAtMillis = savedAtMillis,
    )

    private fun TestScope.controller(
        store: UserDataStore = InMemoryUserDataStore(),
        clock: () -> Long = { 1_000L },
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
    ) = FavoritesController(
        userDataStore = store,
        scope = CoroutineScope(dispatcher),
        clock = clock,
    )

    @Test
    fun toggleAddsFavoriteWithClockTimeImmediatelyAndPersists() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(store, clock = { 100L })
        controller.start()
        val movie = favorite()

        controller.toggleFavorite(movie)

        val expected = movie.copy(savedAtMillis = 100L)
        assertEquals(listOf(expected), controller.favorites.value)
        assertTrue(controller.isFavorite(sourceA.api, "100"))
        assertEquals(listOf(expected), store.read().favorites)
    }

    @Test
    fun favoritesAreOrderedBySavedTimeDescendingAndRemovalKeepsOrder() = runTest {
        var now = 100L
        val store = InMemoryUserDataStore()
        val controller = controller(store, clock = { now })
        controller.start()
        val older = favorite(vodId = "1", title = "较早")
        val middle = favorite(vodId = "2", title = "中间")
        val newest = favorite(source = sourceB, vodId = "3", title = "最新")

        controller.toggleFavorite(older)
        now = 200L
        controller.toggleFavorite(middle)
        now = 300L
        controller.toggleFavorite(newest)

        assertEquals(listOf("最新", "中间", "较早"), controller.favorites.value.map { it.title })
        assertEquals(listOf(300L, 200L, 100L), controller.favorites.value.map { it.savedAtMillis })
        assertEquals(controller.favorites.value, store.read().favorites)

        controller.toggleFavorite(middle)
        assertEquals(listOf("最新", "较早"), controller.favorites.value.map { it.title })
        assertEquals(listOf("最新", "较早"), store.read().favorites.map { it.title })
    }

    @Test
    fun togglingAnAlreadyFavoritedKeyRemovesItEvenIfMetadataDiffers() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(store)
        controller.start()
        controller.toggleFavorite(favorite())
        assertTrue(controller.isFavorite(sourceA.api, "100"))

        controller.toggleFavorite(favorite(title = "改名了", posterUrl = null))

        assertTrue(controller.favorites.value.isEmpty())
        assertFalse(controller.isFavorite(sourceA.api, "100"))
        assertTrue(store.read().favorites.isEmpty())
    }

    @Test
    fun sameVodIdOnDifferentSourcesAreFavoritedIndependently() = runTest {
        var now = 100L
        val store = InMemoryUserDataStore()
        val controller = controller(store, clock = { now })
        controller.start()
        val onA = favorite(source = sourceA, vodId = "100", title = "源A版本")
        val onB = favorite(source = sourceB, vodId = "100", title = "源B版本")

        controller.toggleFavorite(onA)
        now = 200L
        controller.toggleFavorite(onB)

        assertEquals(
            listOf(FavoriteKey(sourceB.api, "100"), FavoriteKey(sourceA.api, "100")),
            controller.favorites.value.map { it.key },
        )
        assertTrue(controller.isFavorite(sourceA.api, "100"))
        assertTrue(controller.isFavorite(sourceB.api, "100"))

        controller.removeFavorite(sourceA.api, "100")

        assertEquals(listOf(FavoriteKey(sourceB.api, "100")), controller.favorites.value.map { it.key })
        assertFalse(controller.isFavorite(sourceA.api, "100"))
        assertTrue(controller.isFavorite(sourceB.api, "100"))
        assertEquals(listOf(FavoriteKey(sourceB.api, "100")), store.read().favorites.map { it.key })
    }

    @Test
    fun addFavoriteTwiceWithSameKeyUpdatesMetadataWithoutDuplicatingOrRefreshingTime() = runTest {
        var now = 100L
        val store = InMemoryUserDataStore()
        val controller = controller(store, clock = { now })
        controller.start()
        controller.toggleFavorite(favorite(vodId = "1", title = "先收藏"))
        now = 200L
        controller.toggleFavorite(favorite(vodId = "2", title = "后收藏"))

        now = 500L
        controller.addFavorite(favorite(vodId = "1", title = "先收藏（改）", posterUrl = null))

        val state = controller.favorites.value
        assertEquals(listOf("后收藏", "先收藏（改）"), state.map { it.title })
        assertEquals(1, state.count { it.vodId == "1" })
        assertEquals(100L, state.first { it.vodId == "1" }.savedAtMillis)
        assertNull(state.first { it.vodId == "1" }.posterUrl)
        assertEquals(state, store.read().favorites)

        controller.addFavorite(favorite(vodId = "1", title = "先收藏（再改）"))
        assertEquals(1, controller.favorites.value.count { it.vodId == "1" })
        assertEquals("先收藏（再改）", controller.favorites.value.first { it.vodId == "1" }.title)
        assertEquals(100L, controller.favorites.value.first { it.vodId == "1" }.savedAtMillis)
        assertEquals(controller.favorites.value, store.read().favorites)
    }

    @Test
    fun startRestoresPersistedFavoritesSortedNewestFirst() = runTest {
        val old = favorite(vodId = "1", title = "旧", savedAtMillis = 100L)
        val middle = favorite(vodId = "2", title = "中", savedAtMillis = 200L)
        val new = favorite(vodId = "3", title = "新", savedAtMillis = 300L)
        // 故意返回未排序的列表（不经过 InMemory/SharedPrefs 的规范化），验证控制器自身也会排序
        val unsortedStore = object : UserDataStore {
            override suspend fun read(): UserData = UserData(favorites = listOf(middle, new, old))
            override suspend fun update(transform: (UserData) -> UserData): UserData =
                transform(UserData(favorites = listOf(middle, new, old)))
        }
        val controller = controller(unsortedStore)
        assertTrue(controller.favorites.value.isEmpty())

        controller.start()

        assertEquals(listOf("新", "中", "旧"), controller.favorites.value.map { it.title })
        assertEquals(listOf(300L, 200L, 100L), controller.favorites.value.map { it.savedAtMillis })
    }

    @Test
    fun favoritesSurviveRestartThroughSharedPreferences() = runTest {
        val prefs = FakeSharedPreferences()
        var now = 100L
        val firstStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val first = controller(firstStore, clock = { now })
        first.start()
        first.toggleFavorite(favorite(source = sourceA, vodId = "1", title = "影片一"))
        now = 200L
        first.toggleFavorite(favorite(source = sourceB, vodId = "2", title = "影片二"))

        val restartedStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val restarted = controller(restartedStore)
        restarted.start()

        assertEquals(listOf("影片二", "影片一"), restarted.favorites.value.map { it.title })
        assertEquals(listOf(200L, 100L), restarted.favorites.value.map { it.savedAtMillis })
        assertEquals(sourceB.api, restarted.favorites.value.first().ruleId)
        assertTrue(restarted.isFavorite(sourceA.api, "1"))
        assertTrue(restarted.isFavorite(sourceB.api, "2"))
    }

    @Test
    fun corruptStoredDataFallsBackToEmptyAndNextToggleHealsStorage() = runTest {
        val prefs = FakeSharedPreferences(
            mapOf(SharedPrefsUserDataStore.KEY_USER_DATA to """{"themeMode":"Dark","favorites":[{"vodId":"""),
        )
        val store = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val controller = controller(store, clock = { 100L })
        controller.start()
        assertTrue(controller.favorites.value.isEmpty())

        controller.toggleFavorite(favorite(vodId = "7", title = "新收藏"))

        val restartedStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val restarted = controller(restartedStore)
        restarted.start()
        assertEquals(listOf("新收藏"), restarted.favorites.value.map { it.title })
        assertEquals(100L, restarted.favorites.value.single().savedAtMillis)
    }

    @Test
    fun startupLoadDoesNotOverrideToggleMadeBeforeItCompletesAndKeepsStoredFavorites() = runTest {
        val stored = favorite(vodId = "1", title = "已存收藏", savedAtMillis = 100L)
        val store = InMemoryUserDataStore(UserData(favorites = listOf(stored)))
        val controller = controller(
            store = store,
            clock = { 500L },
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        controller.start()
        controller.toggleFavorite(favorite(vodId = "2", title = "启动期间新收藏"))
        assertEquals(listOf("启动期间新收藏"), controller.favorites.value.map { it.title })

        advanceUntilIdle()

        assertEquals(listOf("启动期间新收藏", "已存收藏"), controller.favorites.value.map { it.title })
        assertEquals(listOf(500L, 100L), controller.favorites.value.map { it.savedAtMillis })
        assertEquals(listOf("启动期间新收藏", "已存收藏"), store.read().favorites.map { it.title })
    }

    @Test
    fun failedPersistDoesNotCrashOrUndoStateChange() = runTest {
        val failingStore = object : UserDataStore {
            override suspend fun read(): UserData = UserData()
            override suspend fun update(transform: (UserData) -> UserData): UserData =
                throw IllegalStateException("disk full")
        }
        val controller = controller(failingStore)
        controller.start()

        controller.toggleFavorite(favorite(vodId = "1", title = "仍应显示"))

        assertEquals(listOf("仍应显示"), controller.favorites.value.map { it.title })
        assertTrue(controller.isFavorite(sourceA.api, "1"))
    }

    @Test
    fun invalidFavoritesWithBlankKeyAreIgnored() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(store)
        controller.start()

        controller.toggleFavorite(favorite(vodId = " "))
        controller.addFavorite(favorite(source = PlaySource(ruleId = "", name = "空", api = "")))
        controller.toggleFavorite(favorite(source = PlaySource(ruleId = "", name = "空源", api = ""), vodId = "1", title = "空源"))

        assertTrue(controller.favorites.value.isEmpty())
        assertTrue(store.read().favorites.isEmpty())
    }

    @Test
    fun removeFavoriteIsIdempotentAndStartIsIdempotent() = runTest {
        val store = InMemoryUserDataStore()
        val controller = controller(store)
        controller.start()
        controller.start()

        controller.removeFavorite(sourceA.api, "not-there")

        assertTrue(controller.favorites.value.isEmpty())
        assertTrue(store.read().favorites.isEmpty())
    }
}
