package com.github.shirorikka.takanashi.data.rule

import java.net.URI

/** 自定义规则仓库地址校验结果。 */
sealed interface RepositoryUrlResult {
    /** 合法地址；[baseUrl] 为规范化后的目录基址（以 `/` 结尾）。 */
    data class Valid(val baseUrl: String) : RepositoryUrlResult
    data class Invalid(val message: String) : RepositoryUrlResult
}

/**
 * 规则仓库地址校验与规范化（纯函数）：
 * - 必须为 http/https、host 非空、无 userinfo / query / fragment；
 * - 可为目录或以 `index.json` 结尾（规范化为目录基址）；
 * - 拒绝 `github.com` 网页地址并提示改用 raw 地址。
 */
object RuleRepositoryUrl {

    fun validate(raw: String): RepositoryUrlResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return RepositoryUrlResult.Invalid("仓库地址不能为空")
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
            return RepositoryUrlResult.Invalid("仓库地址不能包含空白或控制字符")
        }
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return RepositoryUrlResult.Invalid("仓库地址必须以 http:// 或 https:// 开头")
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return RepositoryUrlResult.Invalid("仓库地址不是合法 URL")
        }
        val scheme = uri.scheme
        if (scheme == null || (!scheme.equals("http", true) && !scheme.equals("https", true))) {
            return RepositoryUrlResult.Invalid("仓库地址必须以 http:// 或 https:// 开头")
        }
        if (uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) {
            return RepositoryUrlResult.Invalid("仓库地址不能包含用户名或密码")
        }
        if (uri.rawQuery != null) return RepositoryUrlResult.Invalid("仓库地址不能包含查询参数")
        if (uri.rawFragment != null) return RepositoryUrlResult.Invalid("仓库地址不能包含片段")
        val host = uri.host?.trim().orEmpty()
        if (host.isEmpty()) return RepositoryUrlResult.Invalid("仓库地址必须包含非空主机名")
        if (host.equals("github.com", true) || host.equals("www.github.com", true)) {
            return RepositoryUrlResult.Invalid("请使用 raw 地址（如 raw.githubusercontent.com），不要填 github.com 网页地址")
        }
        var normalized = trimmed
        if (normalized.endsWith("/index.json", ignoreCase = true)) {
            normalized = normalized.dropLast("index.json".length)
        }
        if (!normalized.endsWith("/")) normalized += "/"
        return RepositoryUrlResult.Valid(normalized)
    }
}
