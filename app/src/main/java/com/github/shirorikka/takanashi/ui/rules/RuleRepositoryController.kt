package com.github.shirorikka.takanashi.ui.rules

import com.github.shirorikka.takanashi.data.rule.InstalledRule
import com.github.shirorikka.takanashi.data.rule.RuleIndex
import com.github.shirorikka.takanashi.data.rule.RuleIndexEntry
import com.github.shirorikka.takanashi.data.rule.RuleIndexLoadResult
import com.github.shirorikka.takanashi.data.rule.RuleRepositoryClient
import com.github.shirorikka.takanashi.data.rule.RuleRepositoryUrl
import com.github.shirorikka.takanashi.data.rule.RuleStore
import com.github.shirorikka.takanashi.data.rule.RepositoryUrlResult
import com.github.shirorikka.takanashi.data.rule.RuleValidationResult
import com.github.shirorikka.takanashi.data.rule.RuleValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RuleFilter(val label: String) {
    All("全部"),
    Installed("已安装"),
    Updatable("可更新"),
}

enum class RuleSort(val label: String) {
    Recent("最近更新"),
    Name("名称"),
}

enum class RuleRepositoryErrorKind {
    DefaultUnavailable,
    CustomUnavailable,
    Incompatible,
}

/** 规则仓库页 UI 状态。 */
data class RuleRepositoryUiState(
    val loading: Boolean = false,
    val entries: List<RuleIndexEntry> = emptyList(),
    val query: String = "",
    val filter: RuleFilter = RuleFilter.All,
    val sort: RuleSort = RuleSort.Recent,
    val installedVersions: Map<String, Int> = emptyMap(),
    val installingIds: Set<String> = emptySet(),
    val errorKind: RuleRepositoryErrorKind? = null,
    val stale: Boolean = false,
    val skippedInvalid: Int = 0,
    val usedMirror: String? = null,
    val message: String? = null,
    val effectiveRepositoryUrl: String = "",
    val customRepositoryUrl: String? = null,
    val activeMirror: String = "",
    val settingsError: String? = null,
) {
    val allCount: Int get() = entries.size
    val installedCount: Int get() = entries.count { installedVersions[it.id] != null }
    val updatableCount: Int get() = entries.count { entry ->
        val installed = installedVersions[entry.id] ?: return@count false
        entry.version > installed
    }

    val visibleEntries: List<RuleIndexEntry>
        get() {
            val q = query.trim()
            val filtered = entries.filter { entry ->
                val matchesQuery = q.isEmpty() ||
                    entry.name.contains(q, ignoreCase = true) ||
                    entry.author.contains(q, ignoreCase = true)
                if (!matchesQuery) return@filter false
                when (filter) {
                    RuleFilter.All -> true
                    RuleFilter.Installed -> installedVersions[entry.id] != null
                    RuleFilter.Updatable -> {
                        val installed = installedVersions[entry.id]
                        installed != null && entry.version > installed
                    }
                }
            }
            return when (sort) {
                RuleSort.Recent -> filtered.sortedWith(
                    compareByDescending<RuleIndexEntry> { it.lastUpdate }.thenBy { it.id },
                )
                RuleSort.Name -> filtered.sortedWith(
                    compareBy<RuleIndexEntry> { it.name.lowercase() }.thenBy { it.id },
                )
            }
        }

    fun isInstalled(entry: RuleIndexEntry): Boolean = installedVersions.containsKey(entry.id)

    fun isUpdatable(entry: RuleIndexEntry): Boolean {
        val installed = installedVersions[entry.id] ?: return false
        return entry.version > installed
    }
}

/**
 * 规则仓库浏览 / 安装 / 自定义地址控制器。
 */
class RuleRepositoryController(
    private val ruleStore: RuleStore,
    private val client: RuleRepositoryClient,
    private val management: RuleManagementController,
    private val onIndexLoaded: (RuleIndex) -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(RuleRepositoryUiState())
    val state: StateFlow<RuleRepositoryUiState> = _state.asStateFlow()

    private var loaded = false

    fun load(force: Boolean = false) {
        if (loaded && !force && _state.value.entries.isNotEmpty()) return
        loaded = true
        scope.launch { performLoad(force) }
    }

    fun refresh() {
        loaded = true
        scope.launch { performLoad(force = true) }
    }

    private suspend fun performLoad(force: Boolean) {
        val custom = try {
            ruleStore.loadCustomRepositoryUrl()
        } catch (cause: CancellationException) {
            throw cause
        } catch (_: Exception) {
            null
        }
        val installed = syncInstalled()
        _state.update {
            it.copy(
                loading = it.entries.isEmpty(),
                customRepositoryUrl = custom,
                effectiveRepositoryUrl = custom ?: client.defaultBaseUrl,
                activeMirror = client.activeMirrorName(),
                installedVersions = installed,
                settingsError = null,
            )
        }
        val result = try {
            client.loadIndex(force)
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: Exception) {
            RuleIndexLoadResult.Failure(customRepository = custom != null, cause = cause)
        }
        when (result) {
            is RuleIndexLoadResult.Success -> {
                onIndexLoaded(result.index)
                _state.update { state ->
                    state.copy(
                        loading = false,
                        entries = result.index.rules,
                        errorKind = null,
                        stale = false,
                        skippedInvalid = result.skippedInvalid,
                        usedMirror = result.usedMirror,
                        activeMirror = client.activeMirrorName(),
                        message = if (result.skippedInvalid > 0) {
                            "已忽略 ${result.skippedInvalid} 条无效规则"
                        } else {
                            state.message
                        },
                        installedVersions = syncInstalled(),
                    )
                }
            }
            is RuleIndexLoadResult.Incompatible -> {
                _state.update { state ->
                    state.copy(
                        loading = false,
                        entries = emptyList(),
                        errorKind = RuleRepositoryErrorKind.Incompatible,
                        stale = false,
                        installedVersions = syncInstalled(),
                    )
                }
            }
            is RuleIndexLoadResult.Failure -> {
                _state.update { state ->
                    if (state.entries.isNotEmpty()) {
                        state.copy(
                            loading = false,
                            stale = true,
                            errorKind = null,
                            installedVersions = syncInstalled(),
                        )
                    } else {
                        state.copy(
                            loading = false,
                            errorKind = if (result.customRepository) {
                                RuleRepositoryErrorKind.CustomUnavailable
                            } else {
                                RuleRepositoryErrorKind.DefaultUnavailable
                            },
                            stale = false,
                            installedVersions = syncInstalled(),
                        )
                    }
                }
            }
        }
    }

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun setFilter(filter: RuleFilter) {
        _state.update { it.copy(filter = filter) }
    }

    fun setSort(sort: RuleSort) {
        _state.update { it.copy(sort = sort) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /** 同步当前已安装规则版本到仓库列表状态。 */
    fun syncInstalledRules(rules: List<InstalledRule>) {
        val map = rules.associate { it.id to it.version }
        _state.update { it.copy(installedVersions = map) }
    }

    private fun syncInstalled(): Map<String, Int> =
        management.state.value.rules.associate { it.id to it.version }

    /** 安装或更新一条规则（仓库页一键执行，无二次确认）。 */
    fun install(entry: RuleIndexEntry) {
        if (entry.id in _state.value.installingIds) return
        _state.update { it.copy(installingIds = it.installingIds + entry.id, message = null) }
        scope.launch { installInternal(entry) }
    }

    /** 更新仓库列表中所有可更新的活跃规则。 */
    fun updateAll() {
        val targets = _state.value.entries.filter { entry ->
            val installed = _state.value.installedVersions[entry.id] ?: return@filter false
            entry.version > installed
        }
        if (targets.isEmpty()) {
            _state.update { it.copy(message = "已是最新") }
            return
        }
        _state.update { state ->
            state.copy(
                installingIds = state.installingIds + targets.map { it.id },
                message = null,
            )
        }
        scope.launch {
            var updatedCount = 0
            for (entry in targets) {
                val message = installInternal(entry)
                if (message != null) updatedCount++
            }
            _state.update { it.copy(message = if (updatedCount > 0) "已更新 $updatedCount 条规则" else "已是最新") }
        }
    }

    /** 拉取并安装单条规则；返回成功提示，失败返回 null。 */
    private suspend fun installInternal(entry: RuleIndexEntry): String? {
        val raw = try {
            client.fetchRuleFile(entry.id)
        } catch (cause: CancellationException) {
            throw cause
        } catch (_: Exception) {
            _state.update { state ->
                state.copy(
                    installingIds = state.installingIds - entry.id,
                    message = "安装失败：无法拉取规则文件",
                )
            }
            return null
        }
        val validation = RuleValidator.validate(raw)
        if (validation !is RuleValidationResult.Valid) {
            _state.update { state ->
                state.copy(
                    installingIds = state.installingIds - entry.id,
                    message = "安装失败：规则格式错误",
                )
            }
            return null
        }
        val parsed = validation.rule
        if (parsed.id != entry.id) {
            _state.update { state ->
                state.copy(
                    installingIds = state.installingIds - entry.id,
                    message = "安装失败：规则标识与索引不一致",
                )
            }
            return null
        }
        val rule = parsed.copy(installedAtMillis = clock(), source = "repository")
        val local = management.state.value.rules.firstOrNull { it.id == entry.id }
        if (local != null && rule.version < local.version) {
            _state.update { state ->
                state.copy(
                    installingIds = state.installingIds - entry.id,
                    message = "已是最新",
                )
            }
            return null
        }
        val message = management.installFromRepository(rule)
        onIndexLoadedSafeRefresh()
        val installed = syncInstalled()
        _state.update { state ->
            state.copy(
                installingIds = state.installingIds - entry.id,
                installedVersions = installed,
                message = message ?: state.message,
            )
        }
        return message
    }

    private fun onIndexLoadedSafeRefresh() {
        // 已安装版本变化后，管理页的可更新列表由管理控制器自行刷新；这里仅同步状态
    }

    /** 更新自定义仓库地址；留空恢复默认。返回是否保存成功。 */
    fun applyRepositorySettings(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            scope.launch {
                ruleStore.saveCustomRepositoryUrl(null)
                client.clearIndexCache()
                _state.update {
                    it.copy(
                        customRepositoryUrl = null,
                        effectiveRepositoryUrl = client.defaultBaseUrl,
                        settingsError = null,
                        stale = false,
                        errorKind = null,
                    )
                }
                performLoad(force = true)
            }
            return true
        }
        return when (val validation = RuleRepositoryUrl.validate(trimmed)) {
            is RepositoryUrlResult.Invalid -> {
                _state.update { it.copy(settingsError = validation.message) }
                false
            }
            is RepositoryUrlResult.Valid -> {
                scope.launch {
                    ruleStore.saveCustomRepositoryUrl(validation.baseUrl)
                    client.clearIndexCache()
                    _state.update {
                        it.copy(
                            customRepositoryUrl = validation.baseUrl,
                            effectiveRepositoryUrl = validation.baseUrl,
                            settingsError = null,
                            stale = false,
                            errorKind = null,
                        )
                    }
                    performLoad(force = true)
                }
                true
            }
        }
    }

    fun clearSettingsError() {
        _state.update { it.copy(settingsError = null) }
    }
}

private typealias RuleRepositoryUrlResult = com.github.shirorikka.takanashi.data.rule.RepositoryUrlResult
