package com.github.shirorikka.takanashi.data.rule

import com.github.shirorikka.takanashi.data.config.PlaySource
import kotlinx.serialization.Serializable

/**
 * 一条已安装规则（见 GLOSSARY.md「已安装规则」）：规则文件字段 + 本地元信息。
 *
 * @param id 规则标识（小写字母、数字与连字符）。
 * @param name 展示名称。
 * @param api 搜索接口地址。
 * @param version 内容版本（默认 1）。
 * @param author 作者（可选）。
 * @param installedAtMillis 本地安装/更新时间。
 * @param source 本地来源（`repository` / `paste` / `file`）。
 */
@Serializable
data class InstalledRule(
    val id: String,
    val name: String,
    val api: String,
    val version: Int = 1,
    val author: String? = null,
    val installedAtMillis: Long = 0L,
    val source: String = "",
) {
    /** 转为搜索/播放链路使用的播放源视图。 */
    fun toPlaySource(): PlaySource = PlaySource(ruleId = id, name = name, api = api)
}

/** 解析/校验规则文件时发现的单个字段错误（字段名 + 中文提示）。 */
data class RuleFieldError(
    val field: String,
    val message: String,
)

/** 规则整文件原子校验结果。 */
sealed interface RuleValidationResult {
    data class Valid(val rule: InstalledRule) : RuleValidationResult
    data class Invalid(val errors: List<RuleFieldError>) : RuleValidationResult
}

/** 规则仓储页面展示的规则索引条目（来自远端 `index.json`）。 */
@Serializable
data class RuleIndexEntry(
    val id: String,
    val name: String,
    val api: String,
    val version: Int = 1,
    val author: String = "",
    val lastUpdate: String = "",
)

/** 规则索引中的已下架规则条目。 */
@Serializable
data class DeprecatedRuleEntry(
    val id: String,
    val name: String,
    val since: String = "",
    val reason: String? = null,
)

/** 规则索引（`index.json`）。 */
data class RuleIndex(
    val schemaVersion: Int,
    val rules: List<RuleIndexEntry>,
    val deprecated: List<DeprecatedRuleEntry>,
) {
    fun deprecatedById(): Map<String, DeprecatedRuleEntry> = deprecated.associateBy { it.id }
}
