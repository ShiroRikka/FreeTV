package com.github.shirorikka.takanashi.data.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleUpdatePolicyTest {

    private fun rule(id: String, api: String = "https://$id.example.test/api", version: Int = 1, name: String = id) =
        InstalledRule(id = id, name = name, api = api, version = version)

    @Test
    fun versionComparisonOnlyUpdatesWhenStrictlyHigher() {
        assertTrue(RuleUpdatePolicy.isUpdateAvailable(1, 2))
        assertFalse(RuleUpdatePolicy.isUpdateAvailable(2, 2))
        assertFalse(RuleUpdatePolicy.isUpdateAvailable(3, 2))
        assertTrue(RuleUpdatePolicy.isLowerVersion(3, 2))
        assertFalse(RuleUpdatePolicy.isLowerVersion(2, 2))
    }

    @Test
    fun conflictMatrixCoversNewUpdateOverwriteDuplicateAndLower() {
        val installed = listOf(rule("a", version = 2), rule("b", api = "https://dup.example.test/api", version = 1))
        assertEquals(
            RuleUpdatePolicy.ConflictKind.Update,
            RuleUpdatePolicy.checkConflict(rule("a", version = 3), installed)!!.kind,
        )
        assertEquals(
            "将更新 v2 → v3",
            RuleUpdatePolicy.checkConflict(rule("a", version = 3), installed)!!.message,
        )
        assertEquals(
            "将覆盖已安装的同版本规则",
            RuleUpdatePolicy.checkConflict(rule("a", version = 2), installed)!!.message,
        )
        assertNull(RuleUpdatePolicy.checkConflict(rule("a", version = 1), installed))
        assertEquals(
            RuleUpdatePolicy.ConflictKind.DuplicateApiDifferentId,
            RuleUpdatePolicy.checkConflict(
                rule("c", api = "HTTPS://DUP.EXAMPLE.TEST/api/", version = 1),
                installed,
            )!!.kind,
        )
        assertEquals(
            RuleUpdatePolicy.ConflictKind.New,
            RuleUpdatePolicy.checkConflict(rule("d"), installed)!!.kind,
        )
    }

    @Test
    fun applyRuleReplacesInPlaceAndAppendsNewRules() {
        val initial = listOf(rule("a"), rule("b"), rule("c"))
        val replaced = RuleUpdatePolicy.applyRule(initial, rule("b", version = 2))
        assertEquals(listOf("a", "b", "c"), replaced.map { it.id })
        assertEquals(2, replaced[1].version)
        val appended = RuleUpdatePolicy.applyRule(initial, rule("d"))
        assertEquals(listOf("a", "b", "c", "d"), appended.map { it.id })
    }

    @Test
    fun updatableIdsSkipsDeprecatedAndNonHigherVersions() {
        val installed = listOf(rule("a", version = 1), rule("b", version = 2), rule("c", version = 1))
        val index = RuleIndex(
            schemaVersion = 1,
            rules = listOf(
                RuleIndexEntry("a", "a", "https://a.example.test/api", 2),
                RuleIndexEntry("b", "b", "https://b.example.test/api", 2),
                RuleIndexEntry("c", "c", "https://c.example.test/api", 5),
            ),
            deprecated = listOf(DeprecatedRuleEntry("c", "c", "2026-12-19", "失效")),
        )
        assertEquals(setOf("a"), RuleUpdatePolicy.updatableIds(installed, index))
    }

    @Test
    fun normalizeApiForDedupeLowercasesSchemeHostAndTrimsTrailingSlash() {
        assertEquals(
            "https://example.test/api.php/provide/vod",
            RuleUpdatePolicy.normalizeApiForDedupe("HTTPS://Example.TEST/api.php/provide/vod/"),
        )
        assertEquals(
            "https://proxy.test/?url=https://inner.test/api",
            RuleUpdatePolicy.normalizeApiForDedupe("https://PROXY.test/?url=https://inner.test/api/"),
        )
    }
}
