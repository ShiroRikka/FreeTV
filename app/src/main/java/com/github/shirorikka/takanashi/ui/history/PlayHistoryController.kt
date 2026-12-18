package com.github.shirorikka.takanashi.ui.history

import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import com.github.shirorikka.takanashi.data.user.PlayRecord
import com.github.shirorikka.takanashi.data.user.UserData
import com.github.shirorikka.takanashi.data.user.UserDataStore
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
 * 播放历史状态持有者（issue #36）：读取 [UserData.playRecords]（播放记录由
 * [com.github.shirorikka.takanashi.ui.player.PlayerController] 在播放页直接写入
 * [UserDataStore]）并按最近观看时间倒序展示，支持删除单条与清空历史。
 *
 * - [records] 始终按 [PlayRecord.updatedAtMillis] 倒序（同时间保持存储顺序），并过滤缺少
 *   唯一键的脏记录；[start] 冷启动加载一次，[refresh] 重新从存储读取（从播放页返回收藏
 *   页或切到历史分段时调用，以拿到播放器在此期间写入的最新进度）；
 * - [removeRecord] / [clearHistory] 立即更新内存状态（UI 无等待），随后在 [scope] 中
 *   串行异步持久化：写入时基于存储中的最新快照按唯一键删除 / 清空记录列表，不覆盖
 *   其他功能（收藏、搜索历史、偏好等）以及播放器同时写入的其他记录；
 * - 读取失败时保留当前状态、按空历史处理；持久化失败不回滚本次会话已生效的状态，
 *   也不崩溃，下次启动回退到上次成功保存的历史；
 * - 读取/刷新期间用户已删除或清空时，迟到的读取结果不覆盖本地操作。
 *
 * @param userDataStore 用户数据持久化存储；默认纯内存实现（测试/预览），生产由
 *   MainActivity 注入全应用共享的存储并在启动时调用 [start]。
 * @param scope 持久化与加载协程作用域（与应用同生命周期），测试可注入确定性调度器。
 */
class PlayHistoryController(
    private val userDataStore: UserDataStore = InMemoryUserDataStore(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _records = MutableStateFlow<List<PlayRecord>>(emptyList())

    /** 播放历史记录，按最近观看时间倒序（最新在前）；UI 收集它实时展示。 */
    val records: StateFlow<List<PlayRecord>> = _records.asStateFlow()

    /** 保护 [_records]、[started] 与 [mutationGeneration] 的短临界区（不挂起）。 */
    private val localLock = Any()

    /** 串行化全部读取-改-写，保证删除/清空按调用顺序落盘且不与刷新交错。 */
    private val persistMutex = Mutex()

    private var started = false

    /** 每次本地删除/清空自增：迟到的读取结果发现代数变化时不得覆盖本地状态。 */
    private var mutationGeneration = 0L

    /** 冷启动读取已保存的播放记录；重复调用无副作用。读取失败按空历史处理。 */
    fun start() {
        val firstStart = synchronized(localLock) {
            if (started) false else {
                started = true
                true
            }
        }
        if (!firstStart) return
        scope.launch { refresh() }
    }

    /**
     * 重新从存储读取播放记录并更新 [records]（按更新时间倒序）。
     * 供收藏页显示/切到历史分段/从播放页返回时调用，拿到播放器直接写入的最新记录。
     * 读取期间本地已发生删除/清空时，本次读取结果不覆盖本地状态（随后的持久化会写入最新值）。
     */
    suspend fun refresh() {
        persistMutex.withLock {
            val generation = synchronized(localLock) { mutationGeneration }
            val stored = try {
                userDataStore.read().playRecords
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                return
            }
            synchronized(localLock) {
                if (mutationGeneration == generation) {
                    _records.value = historySorted(stored)
                }
            }
        }
    }

    /**
     * 删除一条历史记录（按唯一键 `(ruleId, vodId)`，幂等）：内存状态立即移除该记录，
     * 随后只从存储中删掉同一键，不影响其他记录与其他用户数据字段。
     * 键为空白时忽略。
     */
    fun removeRecord(ruleId: String, vodId: String) {
        if (ruleId.isBlank() || vodId.isBlank()) return
        val generation = synchronized(localLock) {
            _records.value = _records.value.filterNot { it.matches(ruleId, vodId) }
            ++mutationGeneration
        }
        persistAsync(generation) { data ->
            if (data.playRecords.none { it.matches(ruleId, vodId) }) {
                data
            } else {
                data.copy(playRecords = data.playRecords.filterNot { it.matches(ruleId, vodId) })
            }
        }
    }

    /** 清空全部播放历史（幂等）：内存状态立即清空，随后把存储中的 [UserData.playRecords] 置空。 */
    fun clearHistory() {
        val generation = synchronized(localLock) {
            _records.value = emptyList()
            ++mutationGeneration
        }
        persistAsync(generation) { data ->
            if (data.playRecords.isEmpty()) data else data.copy(playRecords = emptyList())
        }
    }

    /**
     * 在 [scope] 中串行落盘一次修改：基于存储中的最新快照应用 [transform]，成功后若期间
     * 没有更新的本地操作则以落盘结果同步内存状态（包含其他功能并发写入的记录）。
     */
    private fun persistAsync(generation: Long, transform: (UserData) -> UserData) {
        scope.launch {
            persistMutex.withLock {
                val updated = try {
                    userDataStore.update(transform)
                } catch (cause: CancellationException) {
                    throw cause
                } catch (cause: Exception) {
                    // 持久化失败不回滚本次会话已生效的状态；下次启动回退到上次成功保存的历史
                    return@withLock
                }
                synchronized(localLock) {
                    if (mutationGeneration == generation) {
                        _records.value = historySorted(updated.playRecords)
                    }
                }
            }
        }
    }
}

/**
 * 播放历史的展示顺序（纯函数）：过滤缺少唯一键的脏记录，按最近观看时间
 * [PlayRecord.updatedAtMillis] 倒序；时间相同保持原有顺序（稳定排序）。
 */
fun historySorted(records: List<PlayRecord>): List<PlayRecord> =
    records.filter { it.hasValidKey }.sortedByDescending { it.updatedAtMillis }
