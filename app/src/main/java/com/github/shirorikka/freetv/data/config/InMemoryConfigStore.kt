package com.github.shirorikka.freetv.data.config

/**
 * [ConfigStore] 的纯内存实现：JVM 单元测试与 UI 预览用，不落盘。
 */
class InMemoryConfigStore : ConfigStore {
    private var cachedConfig: CachedConfig? = null
    private var customUrl: String? = null

    override suspend fun loadCachedConfig(): CachedConfig? = cachedConfig

    override suspend fun saveCachedConfig(config: CachedConfig) {
        cachedConfig = config
    }

    override suspend fun loadCustomUrl(): String? = customUrl

    override suspend fun saveCustomUrl(url: String) {
        customUrl = url
    }
}