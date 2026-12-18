package com.github.shirorikka.takanashi.data.rule

import com.github.shirorikka.takanashi.data.user.FakeSharedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleStoreTest {

    @Test
    fun sharedPrefsRuleStorePersistsRulesAndCustomUrl() = runBlocking {
        val prefs = FakeSharedPreferences()
        val store = SharedPrefsRuleStore(prefs)
        val rules = listOf(
            InstalledRule(id = "a", name = "甲", api = "https://a.example.test/api", version = 2, author = "作者", installedAtMillis = 99L, source = "paste"),
            InstalledRule(id = "b", name = "乙", api = "https://b.example.test/api"),
        )
        store.saveRules(rules)
        store.saveCustomRepositoryUrl("https://repo.example.test/rules/")
        assertEquals(rules, store.loadRules())
        assertEquals("https://repo.example.test/rules/", store.loadCustomRepositoryUrl())
        assertTrue(prefs.getString(SharedPrefsRuleStore.KEY_RULES, null)!!.startsWith("["))

        store.saveCustomRepositoryUrl(null)
        assertNull(store.loadCustomRepositoryUrl())
    }

    @Test
    fun corruptedRulesJsonFallsBackToEmptyList() = runBlocking {
        val prefs = FakeSharedPreferences(
            mapOf(SharedPrefsRuleStore.KEY_RULES to "not json"),
        )
        assertTrue(SharedPrefsRuleStore(prefs).loadRules().isEmpty())
    }

    @Test
    fun inMemoryStoreWorksForTests() = runBlocking {
        val store = InMemoryRuleStore()
        val rule = InstalledRule(id = "a", name = "甲", api = "https://a.example.test/api")
        store.saveRules(listOf(rule))
        store.saveCustomRepositoryUrl(" https://repo.example.test/ ")
        assertEquals(listOf(rule), store.loadRules())
        assertEquals("https://repo.example.test/", store.loadCustomRepositoryUrl())
    }
}
