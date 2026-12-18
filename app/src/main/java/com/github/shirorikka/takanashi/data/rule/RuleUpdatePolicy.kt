package com.github.shirorikka.takanashi.data.rule

/** 规则更新冲突与版本策略（纯函数）。 */
object RuleUpdatePolicy {

    /** 导入时与已安装规则的冲突类型。 */
    enum class ConflictKind {
        New,
        Update,
        OverwriteSameVersion,
        DuplicateApiDifferentId,
    }

    data class Conflict(
        val kind: ConflictKind,
        val message: String,
    )

    /** 远端版本是否严格高于本地（只有严格更高才更新，绝不降级）。 */
    fun isUpdateAvailable(localVersion: Int, remoteVersion: Int): Boolean =
        remoteVersion > localVersion

    /** 是否存在同规则标识但版本更低的导入（拒绝）。 */
    fun isLowerVersion(localVersion: Int, incomingVersion: Int): Boolean =
        incomingVersion < localVersion

    /** 判断导入规则的冲突；返回冲突信息或 null 表示拒绝（版本更低）。 */
    fun checkConflict(rule: InstalledRule, installed: List<InstalledRule>): Conflict? {
        val sameId = installed.firstOrNull { it.id == rule.id }
        if (sameId != null) {
            return when {
                isLowerVersion(sameId.version, rule.version) -> null
                sameId.version == rule.version -> Conflict(
                    kind = ConflictKind.OverwriteSameVersion,
                    message = "将覆盖已安装的同版本规则",
                )
                else -> Conflict(
                    kind = ConflictKind.Update,
                    message = "将更新 v${sameId.version} → v${rule.version}",
                )
            }
        }
        val sameApi = installed.any { normalizeApiForDedupe(it.api) == normalizeApiForDedupe(rule.api) }
        return if (sameApi) {
            Conflict(
                kind = ConflictKind.DuplicateApiDifferentId,
                message = "已存在相同 API 的其他规则，继续导入将新增规则",
            )
        } else {
            Conflict(kind = ConflictKind.New, message = "")
        }
    }

    /** 写入规则：同 id 原位覆盖保留列表位置；新 id 追加末尾。 */
    fun applyRule(rules: List<InstalledRule>, rule: InstalledRule): List<InstalledRule> {
        val index = rules.indexOfFirst { it.id == rule.id }
        return if (index >= 0) {
            rules.toMutableList().also { it[index] = rule }
        } else {
            rules + rule
        }
    }

    /** 跨规则 API 去重比较键：scheme / host 小写并去尾部 `/`。 */
    fun normalizeApiForDedupe(api: String): String {
        val trimmed = api.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd < 0) return trimmed.trimEnd('/')
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        val rest = trimmed.substring(schemeEnd + 3)
        val slash = rest.indexOf('/')
        val authority = if (slash < 0) rest else rest.substring(0, slash)
        val path = if (slash < 0) "" else rest.substring(slash)
        val lowerAuthority = authority.lowercase()
        val combinedPath = if (path == "/") "" else path
        return "$scheme://$lowerAuthority$combinedPath".trimEnd('/')
    }

    /** 已安装规则中可更新的规则标识：远端版本严格更高且未下架。 */
    fun updatableIds(installed: List<InstalledRule>, index: RuleIndex): Set<String> {
        val deprecatedIds = index.deprecated.mapTo(HashSet()) { it.id }
        val remoteById = index.rules.associateBy { it.id }
        return installed
            .filter { it.id !in deprecatedIds }
            .mapNotNull { local ->
                val remote = remoteById[local.id] ?: return@mapNotNull null
                if (isUpdateAvailable(local.version, remote.version)) local.id else null
            }
            .toSet()
    }
}
