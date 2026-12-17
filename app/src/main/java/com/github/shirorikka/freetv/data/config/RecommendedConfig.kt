package com.github.shirorikka.freetv.data.config

/**
 * 硬编码的推荐配置 URL（ADR-0001：零内置源，只硬编码 URL 字符串）。
 * 推荐 URL 失效时更新此常量即可恢复。
 */
object RecommendedConfig {
    const val DEFAULT_URL =
        "https://gh-proxy.org/github.com/hafrey1/LunaTV-config/raw/refs/heads/main/jin18.json"
}