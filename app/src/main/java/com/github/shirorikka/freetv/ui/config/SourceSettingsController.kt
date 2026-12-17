package com.github.shirorikka.freetv.ui.config

import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.config.SourcePreferences
import com.github.shirorikka.freetv.data.user.UserData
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
 * “我的 > 播放源”列表中的一行：播放源、启用状态与上移/下移可用性。
 */
data class SourceSettingItem(
    val source: PlaySource,
    val enabled: Boolean,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean,
)

/**
 * 播放源管理列表状态（issue #27）：按用户保存顺序排列的全部配置源
 * （含禁用源），以及已启用/总数计数。
 */
data class SourceSettingsUiState(
    val items: List<SourceSettingItem> = emptyList(),
) {
    /** 已启用播放源数量（参与搜索与过滤条）。 */
    val enabledCount: Int get() = items.count { it.enabled }

    /** 当前配置的播放源总数。 */
    val totalCount: Int get() = items.size

    /** 按顺序排列的已启用播放源。 */
    val enabledSources: List<PlaySource>
        get() = items.filter { it.enabled }.map { it.source }
}

/**
 * 播放源启用状态与排序的状态持有者（issue #27）：把 [ConfigController] 当前配置的
 * 播放源与 [UserDataStore] 中保存的源偏好（[UserData.enabledBySourceApi] /
 * [UserData.sourceOrder]）合并为可观察状态；配置刷新后已有源设置保持、新源默认启用、
 * 已移除源的旧记录被忽略。
 *
 * 写操作（[toggleSource]/[moveSource]）立即更新状态并按调用顺序经 [UserDataStore.update]
 * 串行持久化（只覆盖源偏好字段，不覆盖其他用户数据）；持久化失败不撤销本次会话已生效的设置。
 * [start] 冷启动读取已保存的源偏好；读取完成前按默认（全部启用、配置顺序）展示，
 * 迟到的读取会与启动期间用户已做的选择合并，不会覆盖新选择。
 *
 * @param scope 控制器与应用同生命周期（进程级），无需取消；测试可注入确定性调度器。
 */
class SourceSettingsController(
    private val configController: ConfigController,
    private val userDataStore: UserDataStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    /** 当前会话生效的源偏好（加载后包含其他用户数据字段的只读快照，仅源字段被使用）。 */
    private val prefs = MutableStateFlow(UserData())
    private val persistMutex = Mutex()

    private val _state = MutableStateFlow(buildState(currentSources(), prefs.value))
    val state: StateFlow<SourceSettingsUiState> = _state.asStateFlow()

    private var started = false

    /**
     * 冷启动：开始跟随配置变化并读取已保存的源偏好。重复调用无副作用。
     * 读取期间用户已做的切换/排序与迟到读取合并（本地选择优先）。
     */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            configController.state.collect { refreshState() }
        }
        scope.launch {
            val stored = try {
                userDataStore.read()
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                UserData()
            }
            prefs.value = mergePreferences(stored = stored, local = prefs.value)
            refreshState()
            refreshState()
        }
    }

    /**
     * 参与搜索与过滤条的播放源：仅已启用源，按保存顺序（未列出的配置源按配置顺序追加）。
     * 直接读取最新配置与偏好，供 [SearchController] 的 `sourcesProvider` 使用。
     */
    fun enabledSources(): List<PlaySource> =
        SourcePreferences.orderedEnabledSources(currentSources(), prefs.value)

    /** 启用/禁用播放源：立即生效并异步持久化。未配置的 api 忽略。 */
    fun toggleSource(api: String, enabled: Boolean) {
        val updated = SourcePreferences.withSourceEnabled(currentSources(), prefs.value, api, enabled)
        if (updated == prefs.value) return
        updatePrefs(updated)
    }

    /** 上移/下移播放源（delta 为 -1 上移、+1 下移）：立即生效并异步持久化。 */
    fun moveSource(api: String, delta: Int) {
        if (delta == 0) return
        val updated = SourcePreferences.withSourceMoved(currentSources(), prefs.value, api, delta)
        if (updated == prefs.value) return
        updatePrefs(updated)
    }

    /**
     * 按当前会话的源偏好计算给定配置源列表的展示状态（顺序、启用标志与计数）。
     * 供 UI 与给定配置快照同步渲染，避免配置刚更新时的短暂空列表。
     */
    fun settingsFor(sources: List<PlaySource>): SourceSettingsUiState =
        buildState(sources, prefs.value)

    private fun updatePrefs(updated: UserData) {
        prefs.value = updated
        refreshState()
        persistPrefs()
    }

    private fun persistPrefs() {
        scope.launch {
            persistMutex.withLock {
                try {
                    userDataStore.update { current ->
                        val merged = mergePreferences(stored = current, local = prefs.value)
                        current.copy(
                            enabledBySourceApi = merged.enabledBySourceApi,
                            sourceOrder = merged.sourceOrder,
                        )
                    }
                } catch (cause: CancellationException) {
                    throw cause
                } catch (cause: Exception) {
                    // 持久化失败不撤销本次会话已生效的设置；下次启动回退到上次成功保存的值
                }
            }
        }
    }

    private fun currentSources(): List<PlaySource> =
        configController.state.value.config?.sources.orEmpty()

    private fun refreshState() {
        _state.value = buildState(currentSources(), prefs.value)
    }

    private companion object {
        /**
         * 合并存储中的源偏好与本地会话选择：本地已做的切换优先（同 api 覆盖存储值），
         * 本地排序非空时以本地物化的完整顺序为准，否则沿用存储中保存的顺序。
         */
        fun mergePreferences(stored: UserData, local: UserData): UserData = local.copy(
            enabledBySourceApi = stored.enabledBySourceApi + local.enabledBySourceApi,
            sourceOrder = local.sourceOrder.ifEmpty { stored.sourceOrder },
        )

        fun buildState(sources: List<PlaySource>, data: UserData): SourceSettingsUiState {
            val ordered = SourcePreferences.orderedSources(sources, data)
            val lastIndex = ordered.lastIndex
            return SourceSettingsUiState(
                items = ordered.mapIndexed { index, source ->
                    SourceSettingItem(
                        source = source,
                        enabled = SourcePreferences.isEnabled(source.api, data),
                        canMoveUp = index > 0,
                        canMoveDown = index < lastIndex,
                    )
                },
            )
        }
    }
}
