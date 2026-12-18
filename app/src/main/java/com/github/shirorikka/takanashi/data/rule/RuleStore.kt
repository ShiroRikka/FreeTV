package com.github.shirorikka.takanashi.data.rule

import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 已安装规则与自定义规则仓库地址的持久化边界。
 * 生产实现为 SharedPreferences `takanashi_rules`；测试用 [InMemoryRuleStore]。
 */
interface RuleStore {
    suspend fun loadRules(): List<InstalledRule>
    suspend fun saveRules(rules: List<InstalledRule>)
    suspend fun loadCustomRepositoryUrl(): String?
    suspend fun saveCustomRepositoryUrl(url: String?)
}

/**
 * SharedPreferences 实现：已安装规则以 JSON 数组存入 `installed_rules_json`，
 * 自定义仓库地址存入 `custom_repository_url`。损坏数据宽容回退为空。
 */
class SharedPrefsRuleStore(
    private val prefs: SharedPreferences,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : RuleStore {

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun loadRules(): List<InstalledRule> = withContext(ioDispatcher) {
        decodeRules(prefs.getString(KEY_RULES, null))
    }

    override suspend fun saveRules(rules: List<InstalledRule>) = mutex.withLock {
        withContext(ioDispatcher) {
            val encoded = json.encodeToString(ListSerializer(InstalledRule.serializer()), rules)
            prefs.edit().putString(KEY_RULES, encoded).commit()
            Unit
        }
    }

    override suspend fun loadCustomRepositoryUrl(): String? = withContext(ioDispatcher) {
        prefs.getString(KEY_CUSTOM_REPOSITORY_URL, null)?.trim()?.takeIf(String::isNotEmpty)
    }

    override suspend fun saveCustomRepositoryUrl(url: String?) = mutex.withLock {
        withContext(ioDispatcher) {
            val editor = prefs.edit()
            if (url.isNullOrBlank()) editor.remove(KEY_CUSTOM_REPOSITORY_URL) else editor.putString(KEY_CUSTOM_REPOSITORY_URL, url)
            editor.commit()
            Unit
        }
    }

    private fun decodeRules(raw: String?): List<InstalledRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString(ListSerializer(InstalledRule.serializer()), raw)
                .filter { it.id.isNotBlank() && it.name.isNotBlank() && it.api.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        const val KEY_RULES = "installed_rules_json"
        const val KEY_CUSTOM_REPOSITORY_URL = "custom_repository_url"
    }
}

/** 测试与预览用的内存实现。 */
class InMemoryRuleStore(
    initialRules: List<InstalledRule> = emptyList(),
    initialCustomRepositoryUrl: String? = null,
) : RuleStore {
    private var rules: List<InstalledRule> = initialRules
    private var customUrl: String? = initialCustomRepositoryUrl

    override suspend fun loadRules(): List<InstalledRule> = rules

    override suspend fun saveRules(rules: List<InstalledRule>) {
        this.rules = rules
    }

    override suspend fun loadCustomRepositoryUrl(): String? = customUrl

    override suspend fun saveCustomRepositoryUrl(url: String?) {
        customUrl = url?.trim()?.takeIf(String::isNotEmpty)
    }
}
