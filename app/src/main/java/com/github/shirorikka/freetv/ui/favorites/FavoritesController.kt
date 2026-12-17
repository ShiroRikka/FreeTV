package com.github.shirorikka.freetv.ui.favorites

import com.github.shirorikka.freetv.data.user.Favorite
import com.github.shirorikka.freetv.data.user.FavoriteKey
import com.github.shirorikka.freetv.data.user.InMemoryUserDataStore
import com.github.shirorikka.freetv.data.user.UserDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 收藏状态持有者（issue #29）：全应用共享同一实例，搜索卡片、详情页与收藏 Tab
 * 观察同一个 [favorites] 状态，任一处切换收藏，其他处立即同步。
 *
 * - 唯一键为 `(sourceApi, vodId)`：同片多源各自独立；[toggleFavorite] 已收藏则取消，
 *   未收藏则以 [clock] 当前时间记录保存时间并插到最前；
 * - [favorites] 始终按保存时间倒序（同时间新插入的在前）；状态在调用线程同步更新，
 *   随后异步串行持久化到 [userDataStore]（按最新内存状态写回，连续操作不会旧值覆盖新值）；
 * - [start] 冷启动读取已保存的收藏；读取期间用户已做收藏操作时合并本地操作与已存收藏，
 *   不丢弃任一方的数据；
 * - 持久化失败不回滚本次会话已生效的状态，也不崩溃；下次启动回退到上次成功保存的列表。
 *
 * @param userDataStore 收藏持久化存储；默认纯内存实现（仅测试/预览用），
 *   生产由 MainActivity 注入全应用共享的 [UserDataStore] 并在启动时调用 [start]。
 * @param scope 持久化协程作用域（与应用同生命周期）。
 * @param clock 保存时间来源（毫秒时间戳），测试可注入。
 */
class FavoritesController(
    private val userDataStore: UserDataStore = InMemoryUserDataStore(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _favorites = MutableStateFlow<List<Favorite>>(emptyList())

    /** 全部收藏，按保存时间倒序（最新收藏在前）；UI 收集它来实时反映收藏状态。 */
    val favorites: StateFlow<List<Favorite>> = _favorites.asStateFlow()

    /** 保护 [_favorites] 与本地操作标记的短临界区（不挂起）。 */
    private val localLock = Any()

    /** 串行化所有持久化读写，保证并发更新不会互相覆盖。 */
    private val persistMutex = Mutex()

    private var started = false
    private var userModified = false
    private val removedKeys = mutableSetOf<FavoriteKey>()

    /**
     * 冷启动读取已保存的收藏；重复调用无副作用。读取失败时按空列表处理。
     * 读取完成前用户已切换收藏时，把已存收藏与本地操作合并后写回，迟到的读取不覆盖新操作。
     */
    fun start() {
        synchronized(localLock) {
            if (started) return
            started = true
        }
        scope.launch {
            persistMutex.withLock {
                val stored = try {
                    userDataStore.read().sanitized().favorites
                } catch (cause: CancellationException) {
                    throw cause
                } catch (cause: Exception) {
                    emptyList()
                }
                var mergedToPersist: List<Favorite>? = null
                synchronized(localLock) {
                    if (!userModified) {
                        _favorites.value = stored
                    } else {
                        // 本地操作优先：本地移除的键不再保留；本地新增/更新的键覆盖已存同名条目
                        val local = _favorites.value
                        val localKeys = local.mapTo(HashSet()) { it.key }
                        val merged = (local + stored.filter { it.key !in removedKeys && it.key !in localKeys })
                            .sortedByDescending { it.savedAtMillis }
                        _favorites.value = merged
                        mergedToPersist = merged
                    }
                }
                mergedToPersist?.let { writeFavorites(it) }
            }
        }
    }

    /** 是否已收藏 [sourceApi] 上 `vodId` 的影片（按当前内存状态同步判断）。 */
    fun isFavorite(sourceApi: String, vodId: String): Boolean =
        _favorites.value.any { it.sourceApi == sourceApi && it.vodId == vodId }

    /**
     * 切换收藏：已收藏（同键）则移除；未收藏则新增并以 [clock] 当前时间作为保存时间、排在最前。
     * 缺少源 api 或影片 id 的条目不合法，直接忽略。
     */
    fun toggleFavorite(favorite: Favorite) {
        if (!favorite.hasValidKey()) return
        val key = favorite.key
        val now = clock()
        synchronized(localLock) {
            val current = _favorites.value
            if (current.any { it.key == key }) {
                _favorites.value = current.filterNot { it.key == key }
                removedKeys += key
            } else {
                val added = favorite.copy(savedAtMillis = now)
                _favorites.value = (listOf(added) + current).sortedByDescending { it.savedAtMillis }
                removedKeys -= key
            }
            userModified = true
        }
        persistAsync()
    }

    /**
     * 明确收藏一部影片（幂等）：同键已存在时只更新展示字段（标题/封面/年份/备注），
     * 保留原保存时间与排序位置，不重复插入；不存在时以 [clock] 当前时间新增并排在最前。
     */
    fun addFavorite(favorite: Favorite) {
        if (!favorite.hasValidKey()) return
        val key = favorite.key
        val now = clock()
        synchronized(localLock) {
            val current = _favorites.value
            val existing = current.firstOrNull { it.key == key }
            _favorites.value = if (existing != null) {
                current.map { if (it.key == key) favorite.copy(savedAtMillis = existing.savedAtMillis) else it }
            } else {
                val added = favorite.copy(savedAtMillis = now)
                (listOf(added) + current).sortedByDescending { it.savedAtMillis }
            }
            removedKeys -= key
            userModified = true
        }
        persistAsync()
    }

    /** 按唯一键移除收藏（幂等）：不存在时无状态变化。 */
    fun removeFavorite(sourceApi: String, vodId: String) {
        if (sourceApi.isBlank() || vodId.isBlank()) return
        val key = FavoriteKey(sourceApi, vodId)
        synchronized(localLock) {
            val current = _favorites.value
            _favorites.value = current.filterNot { it.key == key }
            removedKeys += key
            userModified = true
        }
        persistAsync()
    }

    /**
     * 异步持久化当前内存中的最新收藏列表。所有写入经 [persistMutex] 串行，
     * 且快照在执行时读取，因此连续快速切换时后写入的总是最新状态。
     */
    private fun persistAsync() {
        scope.launch {
            persistMutex.withLock {
                writeFavorites(_favorites.value)
            }
        }
    }

    private suspend fun writeFavorites(favorites: List<Favorite>) {
        try {
            userDataStore.update { it.copy(favorites = favorites) }
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: Exception) {
            // 持久化失败不回滚本次会话已生效的状态；下次启动回退到上次成功保存的列表
        }
    }

    private fun Favorite.hasValidKey(): Boolean = sourceApi.isNotBlank() && vodId.isNotBlank()
}
