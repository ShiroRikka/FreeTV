package com.github.shirorikka.freetv.ui.config

import com.github.shirorikka.freetv.data.config.InMemoryConfigStore
import com.github.shirorikka.freetv.data.config.RecommendedConfig
import com.github.shirorikka.freetv.data.config.SourceConfigRepository
import com.github.shirorikka.freetv.data.search.SearchControllerTestSupport
import com.github.shirorikka.freetv.data.search.SearchRepository
import com.github.shirorikka.freetv.data.source.SourceApi
import com.github.shirorikka.freetv.data.user.FakeSharedPreferences
import com.github.shirorikka.freetv.data.user.InMemoryUserDataStore
import com.github.shirorikka.freetv.data.user.SharedPrefsUserDataStore
import com.github.shirorikka.freetv.data.user.UserData
import com.github.shirorikka.freetv.data.user.UserDataStore
import com.github.shirorikka.freetv.ui.search.SearchController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * [SourceSettingsController] 行为测试（issue #27）：
 * - 列出全部配置播放源及启用数量，默认全部启用、按配置顺序；
 * - 禁用/启用与上移/下移立即生效并持久化，重启后保留；
 * - 配置刷新后已有源设置保持、新源默认启用、已移除源的旧记录被忽略；
 * - 启动读取未完成时的用户操作不被迟到读取覆盖；
 * - 仅启用源按保存顺序提供给搜索控制器：禁用源不发请求、不出现在过滤条、
 *   不参与聚合，源顺序决定并列默认源选择。
 */
class SourceSettingsControllerTest {

    private val apiA = "https://a.example/api.php/provide/vod"
    private val apiB = "https://b.example/api.php/provide/vod"
    private val apiC = "https://c.example/api.php/provide/vod"
    private val apiD = "https://d.example/api.php/provide/vod"

    private fun configJson(vararg sources: Pair<String, String>): String {
        val entries = sources.joinToString(",") { (name, api) ->
            """"$name": {"name": "$name", "api": "$api"}"""
        }
        return """{"cache_time": 0, "api_site": {$entries}}"""
    }

    private val configABC = configJson("源A" to apiA, "源B" to apiB, "源C" to apiC)
    private val configABD = configJson("源A" to apiA, "源B" to apiB, "源D" to apiD)

    /** 可变更响应的配置接口 fake：支持刷新后换成新配置或失败。 */
    private class MutableConfigApi(var body: String) : SourceApi {
        var fail = false
        val fetchedUrls = mutableListOf<String>()

        override suspend fun fetch(url: String): String {
            fetchedUrls += url
            if (fail) throw IOException("network down")
            return body
        }
    }

    private fun TestScope.configController(
        api: SourceApi,
        store: InMemoryConfigStore = InMemoryConfigStore(),
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
    ): ConfigController = ConfigController(
        repository = SourceConfigRepository(api, store),
        scope = CoroutineScope(backgroundScope.coroutineContext + dispatcher),
    )

    private fun TestScope.settingsController(
        configController: ConfigController,
        store: UserDataStore,
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
    ): SourceSettingsController = SourceSettingsController(
        configController = configController,
        userDataStore = store,
        scope = CoroutineScope(dispatcher),
    )

    @Test
    fun listsAllSourcesEnabledByDefaultInConfigOrder() = runTest {
        val api = MutableConfigApi(configABC)
        val configController = configController(api)
        val settings = settingsController(configController, InMemoryUserDataStore())

        configController.start()
        settings.start()
        advanceUntilIdle()

        val state = settings.state.value
        assertEquals(listOf("源A", "源B", "源C"), state.items.map { it.source.name })
        assertTrue(state.items.all { it.enabled })
        assertEquals(3, state.enabledCount)
        assertEquals(3, state.totalCount)
        assertFalse(state.items.first().canMoveUp)
        assertTrue(state.items.first().canMoveDown)
        assertFalse(state.items.last().canMoveDown)
        // 默认偏好状态：enabled 标志反映缺失键视为启用
        assertEquals(listOf("源A", "源B", "源C"), settings.enabledSources().map { it.name })
    }

    @Test
    fun togglingSourceDisablesItImmediatelyAndPersistsAcrossRestart() = runTest {
        val prefs = FakeSharedPreferences()
        val api = MutableConfigApi(configABC)
        val configStore = InMemoryConfigStore()
        val firstConfig = configController(api, configStore)
        val firstStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val first = settingsController(firstConfig, firstStore)
        firstConfig.start()
        first.start()
        advanceUntilIdle()

        first.toggleSource(apiB, false)

        val afterDisable = first.state.value
        assertFalse(afterDisable.items.first { it.source.api == apiB }.enabled)
        assertEquals(2, afterDisable.enabledCount)
        assertEquals(3, afterDisable.totalCount)
        assertEquals(listOf("源A", "源C"), first.enabledSources().map { it.name })
        advanceUntilIdle()
        assertFalse(firstStore.read().enabledBySourceApi.getValue(apiB))

        // 模拟重启：新的控制器与存储实例读取同一份 SharedPreferences 与配置缓存
        val restartedConfig = configController(api, configStore)
        val restartedStore = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        val restarted = settingsController(restartedConfig, restartedStore)
        restartedConfig.start()
        restarted.start()
        advanceUntilIdle()

        assertEquals(2, restarted.state.value.enabledCount)
        assertFalse(restarted.state.value.items.first { it.source.api == apiB }.enabled)
        assertEquals(listOf("源A", "源C"), restarted.enabledSources().map { it.name })

        // 重新启用后恢复并持久化
        restarted.toggleSource(apiB, true)
        assertTrue(restarted.state.value.items.first { it.source.api == apiB }.enabled)
        assertEquals(3, restarted.state.value.enabledCount)
        assertEquals(listOf("源A", "源B", "源C"), restarted.enabledSources().map { it.name })
        advanceUntilIdle()
        assertTrue(restartedStore.read().enabledBySourceApi.getValue(apiB))
    }

    @Test
    fun movingSourcesUpdatesOrderAndMoveFlagsAndPersists() = runTest {
        val store = InMemoryUserDataStore()
        val api = MutableConfigApi(configABC)
        val configController = configController(api)
        val settings = settingsController(configController, store)
        configController.start()
        settings.start()
        advanceUntilIdle()

        // [A, B, C]：把 C 上移两次 → [C, A, B]
        settings.moveSource(apiC, -1)
        assertEquals(listOf("源A", "源C", "源B"), settings.state.value.items.map { it.source.name })
        settings.moveSource(apiC, -1)
        assertEquals(listOf("源C", "源A", "源B"), settings.state.value.items.map { it.source.name })
        assertEquals(listOf("源C", "源A", "源B"), settings.enabledSources().map { it.name })
        assertFalse(settings.state.value.items.first().canMoveUp)
        assertTrue(settings.state.value.items.first().canMoveDown)
        assertTrue(settings.state.value.items.last().canMoveUp)
        assertFalse(settings.state.value.items.last().canMoveDown)

        // 已在顶部继续上移：顺序不变
        settings.moveSource(apiC, -1)
        assertEquals(listOf("源C", "源A", "源B"), settings.state.value.items.map { it.source.name })

        // 把 B 上移一位 → [C, B, A]；再下移回到 [C, A, B]
        settings.moveSource(apiB, -1)
        assertEquals(listOf("源C", "源B", "源A"), settings.state.value.items.map { it.source.name })
        advanceUntilIdle()
        assertEquals(listOf(apiC, apiB, apiA), store.read().sourceOrder)

        settings.moveSource(apiB, +1)
        assertEquals(listOf("源C", "源A", "源B"), settings.state.value.items.map { it.source.name })
        advanceUntilIdle()
        assertEquals(listOf(apiC, apiA, apiB), store.read().sourceOrder)

        // 未配置的源与零位移不改变状态
        settings.moveSource("https://unknown.example/api", -1)
        settings.moveSource(apiA, 0)
        assertEquals(listOf("源C", "源A", "源B"), settings.state.value.items.map { it.source.name })
    }

    @Test
    fun refreshKeepsExistingSettingsDefaultsNewSourcesAndIgnoresRemovedSources() = runTest {
        val store = InMemoryUserDataStore()
        val api = MutableConfigApi(configABC)
        val configController = configController(api)
        val settings = settingsController(configController, store)
        configController.start()
        settings.start()
        advanceUntilIdle()

        // 已有设置：禁用 B，顺序 [C, A, B]
        settings.toggleSource(apiB, false)
        settings.moveSource(apiC, -1)
        settings.moveSource(apiC, -1)
        advanceUntilIdle()
        assertEquals(listOf("源C", "源A", "源B"), settings.state.value.items.map { it.source.name })

        // 刷新配置：C 被移除、新增 D（A、B 保留且顺序为 A, B）
        api.body = configABD
        configController.refresh()
        advanceUntilIdle()

        val items = settings.state.value.items
        // 已保存顺序里只剩 A、B 生效，新源 D 追加在末尾
        assertEquals(listOf("源A", "源B", "源D"), items.map { it.source.name })
        // 已有源的启用状态保持：B 仍禁用；新源 D 默认启用
        assertTrue(items.first { it.source.api == apiA }.enabled)
        assertFalse(items.first { it.source.api == apiB }.enabled)
        assertTrue(items.first { it.source.api == apiD }.enabled)
        assertEquals(2, settings.state.value.enabledCount)
        assertEquals(3, settings.state.value.totalCount)
        assertEquals(listOf("源A", "源D"), settings.enabledSources().map { it.name })
        // 偏好中残留的已移除源 C 被忽略，不影响新源的排序与启用
        assertTrue(store.read().sourceOrder.contains(apiC))
    }

    @Test
    fun failedRefreshWithoutCacheLeavesSettingsIntactAndCacheFallbackKeepsSources() = runTest {
        val store = InMemoryUserDataStore()
        val api = MutableConfigApi(configABC)
        val configStore = InMemoryConfigStore()
        val configController = configController(api, configStore)
        val settings = settingsController(configController, store)
        configController.start()
        settings.start()
        advanceUntilIdle()
        settings.toggleSource(apiA, false)
        advanceUntilIdle()
        val before = settings.state.value

        // 失败但有缓存：回退缓存，源列表与设置保持不变
        api.fail = true
        configController.refresh()
        advanceUntilIdle()
        assertEquals(before, settings.state.value)

        // 失败且从未成功过（空缓存）：配置为空，但偏好记录仍在存储中
        val freshConfig = configController(api, InMemoryConfigStore())
        val freshSettings = settingsController(freshConfig, store)
        freshConfig.start()
        freshSettings.start()
        advanceUntilIdle()
        assertTrue(freshSettings.state.value.items.isEmpty())
        assertTrue(freshSettings.enabledSources().isEmpty())
        assertFalse(store.read().enabledBySourceApi.getValue(apiA))
    }

    @Test
    fun selectionMadeWhileStartupLoadIsPendingIsMergedWithStoredPreferences() = runTest {
        val prefs = FakeSharedPreferences()
        val store = SharedPrefsUserDataStore(prefs, ioDispatcher = UnconfinedTestDispatcher(testScheduler))
        store.update {
            it.copy(
                enabledBySourceApi = mapOf(apiB to false),
                sourceOrder = listOf(apiC, apiA, apiB),
            )
        }
        val api = MutableConfigApi(configABC)
        // 配置已加载，但源偏好存储的启动读取尚未完成
        val configController = configController(api)
        val settings = settingsController(
            configController,
            store,
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        configController.start()
        settings.start()
        // 启动读取尚未完成时用户禁用了 A
        settings.toggleSource(apiA, false)
        assertFalse(settings.state.value.items.firstOrNull { it.source.api == apiA }?.enabled ?: false)

        advanceUntilIdle()

        val state = settings.state.value
        // 迟到的读取保留用户刚做的禁用，也保留存储里已有的 B 禁用与 C 优先顺序
        assertEquals(listOf(apiC, apiA, apiB), state.items.map { it.source.api })
        assertFalse(state.items.first { it.source.api == apiA }.enabled)
        assertFalse(state.items.first { it.source.api == apiB }.enabled)
        assertTrue(state.items.first { it.source.api == apiC }.enabled)
        val persisted = store.read()
        assertEquals(false, persisted.enabledBySourceApi[apiA])
        assertEquals(false, persisted.enabledBySourceApi[apiB])
        assertEquals(listOf(apiC, apiA, apiB), persisted.sourceOrder)
    }

    @Test
    fun persistFailureDoesNotUndoInSessionSettings() = runTest {
        val failingStore = object : UserDataStore {
            override suspend fun read(): UserData = UserData()

            override suspend fun update(transform: (UserData) -> UserData): UserData =
                throw IllegalStateException("disk full")
        }
        val api = MutableConfigApi(configABC)
        val configController = configController(api)
        val settings = settingsController(configController, failingStore)
        configController.start()
        settings.start()
        advanceUntilIdle()

        settings.toggleSource(apiB, false)
        settings.moveSource(apiC, -1)
        advanceUntilIdle()

        assertEquals(listOf("源A", "源C", "源B"), settings.state.value.items.map { it.source.name })
        assertFalse(settings.state.value.items.first { it.source.api == apiB }.enabled)
        assertEquals(listOf("源A", "源C"), settings.enabledSources().map { it.name })
    }

    @Test
    fun searchUsesOnlyEnabledSourcesInSavedOrderForRequestsFilterAndTieBreak() = runTest {
        val searchApi = SearchControllerTestSupport.SwitchableSourceApi(
            listOf(
                com.github.shirorikka.freetv.data.config.PlaySource("源A", apiA, null),
                com.github.shirorikka.freetv.data.config.PlaySource("源B", apiB, null),
                com.github.shirorikka.freetv.data.config.PlaySource("源C", apiC, null),
            ),
        )
        // 同片同名且集数相同 → 默认源应由播放源顺序（并列取靠前）决定
        searchApi.respondRaw(
            com.github.shirorikka.freetv.data.config.PlaySource("源A", apiA, null),
            """{"code":1,"list":[{"vod_name":"共同片","vod_id":"a-1","vod_play_from":"m3u8","vod_play_url":"第01集${'$'}https://cdn.example/a.m3u8"}]}""",
        )
        searchApi.respondRaw(
            com.github.shirorikka.freetv.data.config.PlaySource("源B", apiB, null),
            """{"code":1,"list":[{"vod_name":"共同片","vod_id":"b-1","vod_play_from":"m3u8","vod_play_url":"第01集${'$'}https://cdn.example/b.m3u8"}]}""",
        )
        searchApi.respondRaw(
            com.github.shirorikka.freetv.data.config.PlaySource("源C", apiC, null),
            """{"code":1,"list":[{"vod_name":"共同片","vod_id":"c-1","vod_play_from":"m3u8","vod_play_url":"第01集${'$'}https://cdn.example/c.m3u8"}]}""",
        )
        // 同一个 fake 同时响应配置拉取与搜索请求
        val combinedApi = object : SourceApi {
            override suspend fun fetch(url: String): String =
                if (url == RecommendedConfig.DEFAULT_URL) configABC else searchApi.fetch(url)
        }
        val configController = configController(combinedApi)
        val settings = settingsController(configController, InMemoryUserDataStore())
        configController.start()
        settings.start()
        advanceUntilIdle()

        // 顺序改为 [C, A, B]，并禁用 A
        settings.moveSource(apiC, -1)
        settings.moveSource(apiC, -1)
        settings.toggleSource(apiA, false)
        assertEquals(listOf("源C", "源B"), settings.enabledSources().map { it.name })

        val searchController = SearchController(
            repository = SearchRepository(searchApi),
            sourcesProvider = settings::enabledSources,
            scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        )
        searchController.search("x")

        val state = searchController.state.value
        // 过滤条按启用源与保存顺序展示（SearchScreen 直接按 state.sources 渲染），禁用源不在其中
        assertEquals(listOf("源C", "源B"), state.sources.map { it.name })
        assertEquals(listOf("源C", "源B"), state.aggregate!!.groups.map { it.source.name })
        assertEquals(2, state.aggregate!!.total)
        assertTrue("禁用源不应发出搜索请求: ${searchApi.fetchedUrls}", searchApi.fetchedUrls.none { it.startsWith(apiA) })
        assertTrue(searchApi.fetchedUrls.any { it.startsWith(apiC) })
        assertTrue(searchApi.fetchedUrls.any { it.startsWith(apiB) })

        // 聚合卡片只包含启用源；集数并列时默认源取保存顺序靠前的 C
        val card = state.aggregatedMovies.single()
        assertEquals(listOf("源C", "源B"), card.sources.map { it.source.name })
        assertEquals("源C", card.defaultSource.name)
        assertEquals("c-1", card.openTarget().entry.movie.vodId)

        // 重新启用 A：下次搜索恢复请求 A，且顺序仍为 [C, A, B]，并列默认源仍为 C
        settings.toggleSource(apiA, true)
        assertEquals(listOf("源C", "源A", "源B"), settings.enabledSources().map { it.name })
        searchController.search("y")
        val after = searchController.state.value
        assertEquals(listOf("源C", "源A", "源B"), after.sources.map { it.name })
        assertTrue(searchApi.fetchedUrls.any { it.startsWith(apiA) })
        assertEquals("源C", after.aggregatedMovies.single().defaultSource.name)
    }
}
