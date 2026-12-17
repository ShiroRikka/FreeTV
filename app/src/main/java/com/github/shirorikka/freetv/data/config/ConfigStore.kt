package com.github.shirorikka.freetv.data.config

/** 上次成功拉取的播放源配置缓存。 */
data class CachedConfig(
    val url: String,
    val rawJson: String,
    val fetchedAtEpochMs: Long,
)

/**
 * 播放源配置缓存与用户自定义 URL 的持久化边界。
 * 生产实现为 SharedPreferences；测试用 [InMemoryConfigStore]。
 */
interface ConfigStore {
    suspend fun loadCachedConfig(): CachedConfig?
    suspend fun saveCachedConfig(config: CachedConfig)
    suspend fun loadCustomUrl(): String?
    suspend fun saveCustomUrl(url: String)
}