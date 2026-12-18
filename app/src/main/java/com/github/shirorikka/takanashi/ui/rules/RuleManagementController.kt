package com.github.shirorikka.takanashi.ui.rules

import com.github.shirorikka.takanashi.data.config.PlaySource
import com.github.shirorikka.takanashi.data.config.SourcePreferences
import com.github.shirorikka.takanashi.data.rule.DeprecatedRuleEntry
import com.github.shirorikka.takanashi.data.rule.InstalledRule
import com.github.shirorikka.takanashi.data.rule.RuleFieldError
import com.github.shirorikka.takanashi.data.rule.RuleIndex
import com.github.shirorikka.takanashi.data.rule.RuleRepositoryClient
import com.github.shirorikka.takanashi.data.rule.RuleStore
import com.github.shirorikka.takanashi.data.rule.RuleUpdatePolicy
import com.github.shirorikka.takanashi.data.rule.RuleValidationResult
import com.github.shirorikka.takanashi.data.rule.RuleValidator
import com.github.shirorikka.takanashi.data.source.apiHost
import com.github.shirorikka.takanashi.data.user.UserData
import com.github.shirorikka.takanashi.data.user.UserDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 导入预览（确认摘要 + 冲突提示）。 */
data class ImportPreview(
    val rule: InstalledRule,
    val conflict: RuleUpdatePolicy.Conflict,
    val summary: ImportSummary,
)

/** 确认摘要：名称 / 规则标识 / API 主机 / 版本。 */
data class ImportSummary(
    val name: String,
    val id: String,
    val apiHost: String,
    val version: Int,
)

sealed interface ImportPrepareResult {
    data class Invalid(val errors: List<RuleFieldError>) : ImportPrepareResult
    data class Preview(val preview: ImportPreview) : ImportPrepareResult
}

/** 规则管理页 UI 状态。 */
data class RuleManagementUiState(
    val loaded: Boolean = false,
    val rules: List<InstalledRule> = emptyList(),
    val enabledById: Map<String, Boolean> = emptyMap(),
    val deprecatedById: Map<String, DeprecatedRuleEntry> = emptyMap(),
    val updatableIds: Set<String> = emptySet(),
    val pendingDelete: InstalledRule? = null,
    val pendingImport: ImportPreview? = null,
    val importErrors: List<RuleFieldError> = emptyList(),
    val message: String? = null,
    val error: String? = null,
    val checkingUpdates: Boolean = false,
    val updateNotice: String? = null,
    val customRepositoryUrl: String? = null,
) {
    val installedCount: Int get() = rules.size
    val enabledCount: Int get() = rules.count { enabledById[it.id] ?: true }
    fun isEnabled(ruleId: String): Boolean = enabledById[ruleId] ?: true
    fun isDeprecated(ruleId: String): Boolean = ruleId in deprecatedById
    fun isUpdatable(ruleId: String): Boolean = ruleId in updatableIds
}

/**
 * 已安装规则管理、本地导入、更新检查与偏好持久化控制器。
 *
 * 规则安装 / 覆盖更新 / 删除成功后调用 [onRuleChanged]（接线 `SearchRepository.invalidateRule`）；
 * 启用 / 禁用 / 排序不触发缓存失效。
 */
class RuleManagementController(
    private val ruleStore: RuleStore,
    private val userDataStore: UserDataStore,
    private val ruleRepository: RuleRepositoryClient,
    private val onRuleChanged: (String) -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(RuleManagementUiState())
    val state: StateFlow<RuleManagementUiState> = _state.asStateFlow()

    private var prefData = UserData()
    private val persistMutex = Mutex()
    private var started = false
    private var prefTouched = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            val storedRules = try {
                ruleStore.loadRules()
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                emptyList()
            }
            val storedUser = try {
                userDataStore.read()
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                UserData()
            }
            if (!prefTouched) prefData = storedUser
            val ordered = orderRules(storedRules, prefData)
            val customUrl = try {
                ruleStore.loadCustomRepositoryUrl()
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                null
            }
            _state.update { state ->
                state.copy(
                    loaded = true,
                    rules = ordered,
                    enabledById = ordered.associate { it.id to SourcePreferences.isEnabled(it.id, prefData) },
                    customRepositoryUrl = customUrl,
                )
            }
            silentCheckUpdates()
        }
    }

    fun allPlaySources(): List<PlaySource> = _state.value.rules.map { it.toPlaySource() }

    fun enabledPlaySources(): List<PlaySource> {
        val current = _state.value
        return current.rules
            .filter { current.isEnabled(it.id) }
            .map { it.toPlaySource() }
    }

    fun toggleRule(ruleId: String, enabled: Boolean) {
        val current = _state.value
        if (current.rules.none { it.id == ruleId }) return
        val sources = current.rules.map { it.toPlaySource() }
        val updated = SourcePreferences.withSourceEnabled(sources, prefData, ruleId, enabled)
        if (updated == prefData) return
        prefData = updated
        prefTouched = true
        _state.update { it.copy(enabledById = it.enabledById + (ruleId to enabled)) }
        persistPrefs()
    }

    fun moveRule(ruleId: String, delta: Int) {
        if (delta == 0) return
        val current = _state.value
        val sources = current.rules.map { it.toPlaySource() }
        val updated = SourcePreferences.withSourceMoved(sources, prefData, ruleId, delta)
        if (updated == prefData) return
        prefData = updated
        prefTouched = true
        val reordered = orderRules(current.rules, prefData)
        _state.update { it.copy(rules = reordered) }
        persistPrefs()
    }

    fun requestDelete(ruleId: String) {
        val target = _state.value.rules.firstOrNull { it.id == ruleId } ?: return
        _state.update { it.copy(pendingDelete = target) }
    }

    fun cancelDelete() {
        _state.update { it.copy(pendingDelete = null) }
    }

    fun confirmDelete() {
        val target = _state.value.pendingDelete ?: return
        val remaining = _state.value.rules.filterNot { it.id == target.id }
        prefData = prefData.copy(
            enabledBySourceApi = prefData.enabledBySourceApi - target.id,
            sourceOrder = prefData.sourceOrder.filterNot { it == target.id },
        )
        _state.update {
            it.copy(
                rules = remaining,
                pendingDelete = null,
                enabledById = it.enabledById - target.id,
                updatableIds = it.updatableIds - target.id,
                message = "已删除规则：${target.name}",
            )
        }
        onRuleChanged(target.id)
        persistRules(remaining)
        persistPrefs()
    }

    /** 校验导入文本并生成确认摘要；版本更低时拒绝。 */
    fun prepareImport(rawJson: String, source: String = "paste"): ImportPrepareResult {
        return when (val validation = RuleValidator.validate(rawJson)) {
            is RuleValidationResult.Invalid -> ImportPrepareResult.Invalid(validation.errors)
            is RuleValidationResult.Valid -> {
                val incoming = validation.rule.copy(
                    installedAtMillis = clock(),
                    source = source,
                )
                val installed = _state.value.rules
                val local = installed.firstOrNull { it.id == incoming.id }
                if (local != null && RuleUpdatePolicy.isLowerVersion(local.version, incoming.version)) {
                    ImportPrepareResult.Invalid(
                        listOf(RuleFieldError("version", "规则版本低于本地，不能导入")),
                    )
                } else {
                    val conflict = RuleUpdatePolicy.checkConflict(incoming, installed)
                        ?: RuleUpdatePolicy.Conflict(RuleUpdatePolicy.ConflictKind.New, "")
                    ImportPrepareResult.Preview(
                        ImportPreview(
                            rule = incoming,
                            conflict = conflict,
                            summary = summaryOf(incoming),
                        ),
                    )
                }
            }
        }
    }

    fun stageImport(preview: ImportPreview) {
        _state.update { it.copy(pendingImport = preview, importErrors = emptyList(), error = null) }
    }

    fun cancelImport() {
        _state.update { it.copy(pendingImport = null, importErrors = emptyList()) }
    }

    /** 确认写入预览中的规则；返回提示文案。 */
    fun confirmImport(preview: ImportPreview? = _state.value.pendingImport): String? {
        val target = preview ?: return null
        val existing = _state.value.rules.firstOrNull { it.id == target.rule.id }
        val message = if (existing == null) {
            "已安装规则：${target.rule.name}"
        } else {
            "已更新规则：${target.rule.name}（v${existing.version} → v${target.rule.version}）"
        }
        applyInstalledRule(target.rule, message)
        return message
    }

    /** 来自规则仓库的安装 / 更新（不接受降级）。 */
    fun installFromRepository(rule: InstalledRule): String? {
        val existing = _state.value.rules.firstOrNull { it.id == rule.id }
        if (existing != null && rule.version < existing.version) return null
        if (existing != null && rule.version == existing.version) {
            val message = "已安装规则：${rule.name}"
            _state.update { it.copy(message = message) }
            return message
        }
        val message = if (existing == null) {
            "已安装规则：${rule.name}"
        } else {
            "已更新规则：${rule.name}（v${existing.version} → v${rule.version}）"
        }
        applyInstalledRule(rule, message)
        return message
    }

    private fun applyInstalledRule(rule: InstalledRule, message: String) {
        val updatedRules = RuleUpdatePolicy.applyRule(_state.value.rules, rule)
        // 新规则默认启用
        val enabledMap = _state.value.enabledById + (rule.id to true)
        prefData = prefData.copy(
            enabledBySourceApi = prefData.enabledBySourceApi + (rule.id to true),
        )
        _state.update {
            it.copy(
                rules = updatedRules,
                enabledById = enabledMap,
                pendingImport = null,
                importErrors = emptyList(),
                message = message,
                updatableIds = it.updatableIds - rule.id,
            )
        }
        onRuleChanged(rule.id)
        persistRules(updatedRules)
        persistPrefs()
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, error = null) }
    }

    fun dismissUpdateNotice() {
        _state.update { it.copy(updateNotice = null) }
    }

    /** 应用远端规则索引（更新已下架标注与可更新列表），不改变已安装规则副本。 */
    fun applyIndex(index: RuleIndex) {
        val deprecated = index.deprecatedById()
        val updatable = RuleUpdatePolicy.updatableIds(_state.value.rules, index)
        _state.update {
            it.copy(
                deprecatedById = deprecated,
                updatableIds = updatable,
            )
        }
    }

    /** 启动时静默检查规则索引：失败静默，仅发现可更新时给轻提示。 */
    fun silentCheckUpdates() {
        scope.launch {
            val result = try {
                ruleRepository.loadIndex(force = false)
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                return@launch
            }
            if (result !is com.github.shirorikka.takanashi.data.rule.RuleIndexLoadResult.Success) return@launch
            applyIndex(result.index)
            val n = _state.value.updatableIds.size
            if (n > 0) {
                _state.update { it.copy(updateNotice = "发现 $n 条规则可更新") }
            }
        }
    }

    /** 手动检查全部更新：绕过索引缓存，更新所有严格更高版本的非下架规则。 */
    fun checkAllUpdates() {
        scope.launch {
            _state.update { it.copy(checkingUpdates = true, message = null) }
            val result = try {
                ruleRepository.loadIndex(force = true)
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                null
            }
            when (result) {
                is com.github.shirorikka.takanashi.data.rule.RuleIndexLoadResult.Success -> {
                    applyIndex(result.index)
                    val ids = _state.value.updatableIds
                    if (ids.isEmpty()) {
                        _state.update { it.copy(checkingUpdates = false, message = "已是最新") }
                    } else {
                        val updated = updateRules(result.index, ids)
                        _state.update {
                            it.copy(
                                checkingUpdates = false,
                                message = if (updated > 0) "已更新 $updated 条规则" else "已是最新",
                            )
                        }
                    }
                }
                is com.github.shirorikka.takanashi.data.rule.RuleIndexLoadResult.Incompatible -> {
                    _state.update {
                        it.copy(checkingUpdates = false, message = "规则索引不兼容/损坏")
                    }
                }
                else -> _state.update { it.copy(checkingUpdates = false, message = "检查更新失败") }
            }
        }
    }

    /** 单条检查更新：已下架提示并跳过；只有远端严格更高才更新。 */
    fun checkUpdate(ruleId: String) {
        scope.launch {
            _state.update { it.copy(checkingUpdates = true, message = null) }
            val result = try {
                ruleRepository.loadIndex(force = true)
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                null
            }
            when (result) {
                is com.github.shirorikka.takanashi.data.rule.RuleIndexLoadResult.Success -> {
                    applyIndex(result.index)
                    if (ruleId in _state.value.deprecatedById) {
                        _state.update {
                            it.copy(checkingUpdates = false, message = "规则已下架")
                        }
                        return@launch
                    }
                    val local = _state.value.rules.firstOrNull { it.id == ruleId }
                    val remote = result.index.rules.firstOrNull { it.id == ruleId }
                    if (local == null || remote == null || !RuleUpdatePolicy.isUpdateAvailable(local.version, remote.version)) {
                        _state.update { it.copy(checkingUpdates = false, message = "已是最新") }
                    } else {
                        val updated = updateRules(result.index, setOf(ruleId))
                        _state.update {
                            it.copy(
                                checkingUpdates = false,
                                message = if (updated > 0) "已更新 $updated 条规则" else "已是最新",
                            )
                        }
                    }
                }
                is com.github.shirorikka.takanashi.data.rule.RuleIndexLoadResult.Incompatible -> {
                    _state.update {
                        it.copy(checkingUpdates = false, message = "规则索引不兼容/损坏")
                    }
                }
                else -> _state.update { it.copy(checkingUpdates = false, message = "检查更新失败") }
            }
        }
    }

    /** 拉取远端规则文件并更新指定规则；返回成功更新数量。 */
    private suspend fun updateRules(index: RuleIndex, ids: Set<String>): Int {
        var updated = 0
        for (id in ids) {
            val remote = index.rules.firstOrNull { it.id == id } ?: continue
            val local = _state.value.rules.firstOrNull { it.id == id } ?: continue
            if (!RuleUpdatePolicy.isUpdateAvailable(local.version, remote.version)) continue
            val raw = try {
                ruleRepository.fetchRuleFile(id)
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                continue
            }
            val validation = RuleValidator.validate(raw)
            if (validation !is RuleValidationResult.Valid) continue
            val rule = validation.rule.copy(installedAtMillis = clock(), source = "repository")
            if (rule.id != id || rule.version < remote.version) continue
            val message = "已更新规则：${rule.name}（v${local.version} → v${rule.version}）"
            applyInstalledRule(rule, message)
            updated++
        }
        return updated
    }

    private fun summaryOf(rule: InstalledRule) = ImportSummary(
        name = rule.name,
        id = rule.id,
        apiHost = apiHost(rule.api),
        version = rule.version,
    )

    private fun persistRules(rules: List<InstalledRule>) {
        scope.launch {
            persistMutex.withLock {
                try {
                    ruleStore.saveRules(rules)
                } catch (cause: CancellationException) {
                    throw cause
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun persistPrefs() {
        val snapshot = prefData
        scope.launch {
            persistMutex.withLock {
                try {
                    userDataStore.update { current ->
                        current.copy(
                            enabledBySourceApi = snapshot.enabledBySourceApi,
                            sourceOrder = snapshot.sourceOrder,
                        )
                    }
                } catch (cause: CancellationException) {
                    throw cause
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun orderRules(rules: List<InstalledRule>, data: UserData): List<InstalledRule> {
        val orderIndex = data.sourceOrder.withIndex().associate { (index, id) -> id to index }
        return rules.sortedBy { orderIndex[it.id] ?: Int.MAX_VALUE }
    }
}
