package com.github.shirorikka.freetv.data.config

import com.github.shirorikka.freetv.data.source.SourceApi
import kotlinx.coroutines.CancellationException

/** [SourceConfigRepository.load]/[SourceConfigRepository.refresh] 的结果。 */
sealed interface ConfigLoadResult {
    /** 配置可用。[fromCache] 表示来自缓存而非本次网络拉取。 */
    data class Success(val config: SourceConfig, val fromCache: Boolean) : ConfigLoadResult

    /** 拉取失败且没有任何可用缓存；UI 应显示错误引导与重试入口。 */
    data class Failure(val cause: Throwable) : ConfigLoadResult
}

/**
 * 播放源配置的生命周期管理（唯一测试 seam 为 [SourceApi]，经脚本化样本驱动）：
 *
 * - 冷启动 [load]：无缓存或缓存已超过 `cache_time` → 重新拉取；否则用缓存；
 * - [refresh]：无视缓存强制拉取（设置页手动刷新）；
 * - 拉取或解析失败 → 静默回退上次成功的缓存（无论是否过期）；
 *   从未成功过且失败 → [ConfigLoadResult.Failure]；
 * - 当前 URL 为用户自定义值，未设置过则为推荐配置 URL（ADR-0001）。
 */
class SourceConfigRepository(
    private val sourceApi: SourceApi,
    private val store: ConfigStore,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val parser = SourceConfigParser()

    suspend fun currentUrl(): String = store.loadCustomUrl() ?: RecommendedConfig.DEFAULT_URL

    suspend fun setUrl(url: String) {
        store.saveCustomUrl(url)
    }

    /** 冷启动：按 cache_time 决定是否重新拉取。 */
    suspend fun load(): ConfigLoadResult = loadOrFetch(force = false)

    /** 设置页手动刷新：强制拉取。 */
    suspend fun refresh(): ConfigLoadResult = loadOrFetch(force = true)

    private suspend fun loadOrFetch(force: Boolean): ConfigLoadResult {
        val url = currentUrl()
        val cached = store.loadCachedConfig()
        val cachedConfig = cached?.let { parseQuietly(it.rawJson) }

        if (!force && cached != null && cachedConfig != null && !isExpired(cached, cachedConfig)) {
            return ConfigLoadResult.Success(cachedConfig, fromCache = true)
        }

        return try {
            val raw = sourceApi.fetch(url)
            val config = parser.parse(raw)
            store.saveCachedConfig(
                CachedConfig(url = url, rawJson = raw, fetchedAtEpochMs = now()),
            )
            ConfigLoadResult.Success(config, fromCache = false)
        } catch (cause: CancellationException) {
            throw cause // 协程取消不是“拉取失败”，不回退缓存
        } catch (cause: Exception) {
            if (cachedConfig != null) {
                // 拉取失败但有上次成功的缓存：静默回退，无论是否过期
                ConfigLoadResult.Success(cachedConfig, fromCache = true)
            } else {
                ConfigLoadResult.Failure(cause)
            }
        }
    }

    private fun parseQuietly(rawJson: String): SourceConfig? =
        runCatching { parser.parse(rawJson) }.getOrNull()

    private fun isExpired(cached: CachedConfig, config: SourceConfig): Boolean =
        now() >= cached.fetchedAtEpochMs + config.cacheTimeSeconds * 1000L
}