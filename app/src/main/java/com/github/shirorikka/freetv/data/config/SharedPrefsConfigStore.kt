package com.github.shirorikka.freetv.data.config

import android.content.SharedPreferences

/**
 * [ConfigStore] 的生产实现：SharedPreferences 薄持久化
 * （缓存的上次成功配置原文 + 拉取时间 + 用户自定义 URL）。
 */
class SharedPrefsConfigStore(
    private val prefs: SharedPreferences,
) : ConfigStore {

    override suspend fun loadCachedConfig(): CachedConfig? {
        val url = prefs.getString(KEY_URL, null) ?: return null
        val rawJson = prefs.getString(KEY_RAW_JSON, null) ?: return null
        val fetchedAtEpochMs = prefs.getLong(KEY_FETCHED_AT, 0L)
        return CachedConfig(url = url, rawJson = rawJson, fetchedAtEpochMs = fetchedAtEpochMs)
    }

    override suspend fun saveCachedConfig(config: CachedConfig) {
        prefs.edit()
            .putString(KEY_URL, config.url)
            .putString(KEY_RAW_JSON, config.rawJson)
            .putLong(KEY_FETCHED_AT, config.fetchedAtEpochMs)
            .apply()
    }

    override suspend fun loadCustomUrl(): String? =
        prefs.getString(KEY_CUSTOM_URL, null)?.takeIf { it.isNotBlank() }

    override suspend fun saveCustomUrl(url: String) {
        prefs.edit().putString(KEY_CUSTOM_URL, url).apply()
    }

    private companion object {
        const val KEY_URL = "config_cached_url"
        const val KEY_RAW_JSON = "config_cached_raw_json"
        const val KEY_FETCHED_AT = "config_cached_fetched_at"
        const val KEY_CUSTOM_URL = "config_custom_url"
    }
}