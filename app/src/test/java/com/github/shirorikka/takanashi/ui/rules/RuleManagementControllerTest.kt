package com.github.shirorikka.takanashi.ui.rules

import com.github.shirorikka.takanashi.data.rule.InstalledRule
import com.github.shirorikka.takanashi.data.rule.InMemoryRuleStore
import com.github.shirorikka.takanashi.data.rule.RuleRepositoryClient
import com.github.shirorikka.takanashi.data.source.ScriptedSourceApi
import com.github.shirorikka.takanashi.data.user.FakeSharedPreferences
import com.github.shirorikka.takanashi.data.user.InMemoryUserDataStore
import com.github.shirorikka.takanashi.data.user.SharedPrefsUserDataStore
import com.github.shirorikka.takanashi.data.user.UserData
import com.github.shirorikka.takanashi.data.user.UserDataStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleManagementControllerTest {

    private val ruleA = InstalledRule(id = "a-rule", name = "甲规则", api = "https://a.example.test/api", version = 1)
    private val ruleB = InstalledRule(id = "b-rule", name = "乙规则", api = "https://b.example.test/api", version = 1)

    private fun TestScope.controller(
        store: InMemoryRuleStore = InMemoryRuleStore(),
        userDataStore: UserDataStore = InMemoryUserDataStore(),
        client: RuleRepositoryClient = RuleRepositoryClient(ScriptedSourceApi(emptyMap()), store),
        invalidated: MutableList<String> = mutableListOf(),
    ) = RuleManagementController(
        ruleStore = store,
        userDataStore = userDataStore,
        ruleRepository = client,
        onRuleChanged = { invalidated += it },
        scope = this,
        clock = { 1234L },
    )

    @Test
    fun importValidationAndConflictMatrix() = runTest {
        val store = InMemoryRuleStore(listOf(ruleA, ruleB))
        val controller = controller(store)
        controller.start()
        advanceUntilIdle()

        val invalid = controller.prepareImport("""{"id":"x","name":"坏🎬","api":"https://x.test/api"}""")
        assertTrue(invalid is ImportPrepareResult.Invalid)
        val lower = controller.prepareImport("""{"id":"a-rule","name":"甲规则","api":"https://a.example.test/api","version":0}""")
        assertTrue(lower is ImportPrepareResult.Invalid)
        val higher = controller.prepareImport("""{"id":"a-rule","name":"甲规则","api":"https://a.example.test/api","version":2}""")
        assertTrue(higher is ImportPrepareResult.Preview)
        assertEquals("将更新 v1 → v2", (higher as ImportPrepareResult.Preview).preview.conflict.message)
        val same = controller.prepareImport("""{"id":"a-rule","name":"甲规则","api":"https://a.example.test/api","version":1}""") as ImportPrepareResult.Preview
        assertEquals("将覆盖已安装的同版本规则", same.preview.conflict.message)
        val duplicateApi = controller.prepareImport("""{"id":"c-rule","name":"丙规则","api":"https://a.example.test/api","version":1}""") as ImportPrepareResult.Preview
        assertEquals(
            com.github.shirorikka.takanashi.data.rule.RuleUpdatePolicy.ConflictKind.DuplicateApiDifferentId,
            duplicateApi.preview.conflict.kind,
        )
        val lowercase = controller.prepareImport("""{"id":"a-rule","name":"甲规则","api":"https://a.example.test/api","version":-1}""")
        assertTrue(lowercase is ImportPrepareResult.Invalid)
    }

    @Test
    fun importPreviewShowsSummaryAndConfirmReplacesInPlaceAndInvalidatesCache() = runTest {
        val store = InMemoryRuleStore(listOf(ruleA, ruleB))
        val invalidated = mutableListOf<String>()
        val controller = controller(store, invalidated = invalidated)
        controller.start()
        advanceUntilIdle()

        val preview = (controller.prepareImport(
            """{"id":"a-rule","name":"甲规则新版","api":"https://new.example.test/api","version":2}""",
        ) as ImportPrepareResult.Preview).preview
        assertEquals("甲规则新版", preview.summary.name)
        assertEquals("a-rule", preview.summary.id)
        assertEquals("new.example.test", preview.summary.apiHost)
        assertEquals(2, preview.summary.version)
        assertTrue(invalidated.isEmpty())

        val message = controller.confirmImport(preview)!!
        assertTrue(message.contains("已更新规则"))
        advanceUntilIdle()
        assertEquals(listOf("a-rule", "b-rule"), controller.state.value.rules.map { it.id })
        assertEquals(2, controller.state.value.rules.first().version)
        assertEquals(listOf("a-rule"), invalidated)
        assertEquals(2, store.loadRules().first().version)

        val newPreview = (controller.prepareImport(
            """{"id":"c-rule","name":"丙规则","api":"https://c.example.test/api"}""",
            source = "paste",
        ) as ImportPrepareResult.Preview).preview
        controller.confirmImport(newPreview)
        advanceUntilIdle()
        assertEquals(listOf("a-rule", "b-rule", "c-rule"), controller.state.value.rules.map { it.id })
        assertTrue(controller.state.value.isEnabled("c-rule"))
        assertEquals(listOf("a-rule", "c-rule"), invalidated)
    }

    @Test
    fun toggleAndMovePersistPrefsWithoutInvalidatingCache() = runTest {
        val store = InMemoryRuleStore(listOf(ruleA, ruleB))
        val prefs = FakeSharedPreferences()
        val userStore = SharedPrefsUserDataStore(prefs, UnconfinedTestDispatcher())
        val invalidated = mutableListOf<String>()
        val controller = controller(store, userDataStore = userStore, invalidated = invalidated)
        controller.start()
        advanceUntilIdle()

        controller.toggleRule("a-rule", false)
        controller.moveRule("b-rule", -1)
        advanceUntilIdle()

        assertFalse(controller.state.value.isEnabled("a-rule"))
        assertEquals(listOf("b-rule", "a-rule"), controller.state.value.rules.map { it.id })
        assertTrue(invalidated.isEmpty())
        val saved = userStore.read()
        assertEquals(false, saved.enabledBySourceApi["a-rule"])
        assertEquals(listOf("b-rule", "a-rule"), saved.sourceOrder)

        // 重启后恢复
        val restarted = controller(store, userDataStore = userStore)
        restarted.start()
        advanceUntilIdle()
        assertEquals(listOf("b-rule", "a-rule"), restarted.state.value.rules.map { it.id })
        assertFalse(restarted.state.value.isEnabled("a-rule"))
    }

    @Test
    fun deleteRequiresConfirmationAndInvalidatesCache() = runTest {
        val store = InMemoryRuleStore(listOf(ruleA, ruleB))
        val invalidated = mutableListOf<String>()
        val controller = controller(store, invalidated = invalidated)
        controller.start()
        advanceUntilIdle()

        controller.requestDelete("a-rule")
        assertEquals("a-rule", controller.state.value.pendingDelete?.id)
        assertTrue(invalidated.isEmpty())
        controller.cancelDelete()
        assertEquals(null, controller.state.value.pendingDelete)
        assertEquals(2, controller.state.value.rules.size)

        controller.requestDelete("a-rule")
        controller.confirmDelete()
        advanceUntilIdle()
        assertEquals(listOf("b-rule"), controller.state.value.rules.map { it.id })
        assertEquals(listOf("a-rule"), invalidated)
        assertEquals(listOf("b-rule"), store.loadRules().map { it.id })
    }

    @Test
    fun silentCheckReportsUpdatableAndDeprecatedWithoutTouchingInstalledCopies() = runTest {
        val base = RuleRepositoryClient.DEFAULT_BASE_URL
        val indexUrl = base + "index.json"
        val ghost = "https://gh-proxy.org/$indexUrl"
        val indexJson = """{"schemaVersion":1,"rules":[
            {"id":"a-rule","name":"甲规则","api":"https://a.example.test/api","version":2,"author":"","lastUpdate":"2026-12-19"},
            {"id":"b-rule","name":"乙规则","api":"https://b.example.test/api","version":1,"author":"","lastUpdate":"2026-12-18"}
        ],"deprecated":[{"id":"b-rule","name":"乙规则","since":"2026-12-19","reason":"失效"}]}"""
        val store = InMemoryRuleStore(listOf(ruleA, ruleB))
        val client = RuleRepositoryClient(ScriptedSourceApi(mapOf(ghost to indexJson)), store)
        val controller = controller(store, client = client)
        controller.start()
        advanceUntilIdle()

        val state = controller.state.value
        assertEquals(setOf("a-rule"), state.updatableIds)
        assertEquals("发现 1 条规则可更新", state.updateNotice)
        assertEquals("失效", state.deprecatedById["b-rule"]?.reason)
        assertTrue(state.isEnabled("b-rule"))
        assertEquals(1, state.rules.first { it.id == "a-rule" }.version)
    }

    @Test
    fun manualCheckUpdatesOnlyStrictlyHigherVersionsAndSkipsDeprecated() = runTest {
        val base = RuleRepositoryClient.DEFAULT_BASE_URL
        val indexUrl = base + "index.json"
        val ghost = "https://gh-proxy.org/$indexUrl"
        val ruleAFile = base + "a-rule.json"
        val ghostRuleA = "https://gh-proxy.org/$ruleAFile"
        val indexJson = """{"schemaVersion":1,"rules":[
            {"id":"a-rule","name":"甲规则","api":"https://a.example.test/api","version":2,"author":"","lastUpdate":"2026-12-19"},
            {"id":"b-rule","name":"乙规则","api":"https://b.example.test/api","version":5,"author":"","lastUpdate":"2026-12-19"}
        ],"deprecated":[{"id":"b-rule","name":"乙规则","since":"2026-12-19","reason":"失效"}]}"""
        val ruleJson = """{"id":"a-rule","name":"甲规则","api":"https://a.example.test/api","version":2}"""
        val api = ScriptedSourceApi(mapOf(ghost to indexJson, ghostRuleA to ruleJson))
        val store = InMemoryRuleStore(listOf(ruleA, ruleB))
        val invalidated = mutableListOf<String>()
        val controller = controller(store, client = RuleRepositoryClient(api, store), invalidated = invalidated)
        controller.start()
        advanceUntilIdle()

        // 单条检查已下架规则：提示并跳过
        controller.checkUpdate("b-rule")
        advanceUntilIdle()
        assertEquals("规则已下架", controller.state.value.message)

        // 全部更新：只更新 a-rule 到 v2，b-rule 保持 v1
        controller.checkAllUpdates()
        advanceUntilIdle()
        assertEquals(2, controller.state.value.rules.first { it.id == "a-rule" }.version)
        assertEquals(1, controller.state.value.rules.first { it.id == "b-rule" }.version)
        assertEquals(listOf("a-rule"), invalidated)
        assertEquals("已更新 1 条规则", controller.state.value.message)

        // 再次检查无更新
        controller.checkAllUpdates()
        advanceUntilIdle()
        assertEquals("已是最新", controller.state.value.message)
    }

    @Test
    fun onboardingPersistCompletedStateAndConfirmationFlow() = runTest {
        val prefs = FakeSharedPreferences()
        val store = SharedPrefsUserDataStore(prefs, UnconfinedTestDispatcher())
        var installed = 0
        val onboarding = OnboardingController(store, { installed }, this)
        onboarding.start()
        advanceUntilIdle()
        assertTrue(shouldShowOnboarding(installed, onboarding.state.value.completed))

        onboarding.requestLeave()
        assertTrue(onboarding.state.value.pendingSkipConfirm)
        onboarding.cancelSkip()
        assertFalse(onboarding.state.value.pendingSkipConfirm)
        assertFalse(onboarding.state.value.completed)

        onboarding.requestLeave()
        onboarding.confirmSkip()
        advanceUntilIdle()
        assertTrue(onboarding.state.value.completed)
        assertTrue(store.read().onboardingCompleted)
        assertFalse(shouldShowOnboarding(0, onboarding.state.value.completed))

        installed = 1
        val second = OnboardingController(store, { installed }, this)
        second.start()
        advanceUntilIdle()
        assertTrue(second.state.value.completed)
    }

    @Test
    fun userDataAppearanceFieldsRoundTripAndInvalidValuesFallback() = runTest {
        val prefs = FakeSharedPreferences(
            mapOf(
                SharedPrefsUserDataStore.KEY_USER_DATA to
                    """{"themeMode":"Dark","seedPresetId":"blue","dynamicColor":true,"oledOptimized":true,"useSystemFont":true,"onboardingCompleted":true}""",
            ),
        )
        val data = SharedPrefsUserDataStore(prefs).read()
        assertEquals("blue", data.seedPresetId)
        assertTrue(data.dynamicColor && data.oledOptimized && data.useSystemFont && data.onboardingCompleted)
        assertEquals(
            "fresh-green",
            SharedPrefsUserDataStore(
                FakeSharedPreferences(mapOf(SharedPrefsUserDataStore.KEY_USER_DATA to """{"seedPresetId":"nope"}""")),
            ).read().seedPresetId,
        )
        // 旧 JSON 缺新字段可读
        val legacy = SharedPrefsUserDataStore(
            FakeSharedPreferences(mapOf(SharedPrefsUserDataStore.KEY_USER_DATA to """{"themeMode":"Light"}""")),
        ).read()
        assertEquals("fresh-green", legacy.seedPresetId)
        assertFalse(legacy.dynamicColor)
        assertFalse(legacy.useSystemFont)
        assertEquals(UserData(), legacy.copy(themeMode = UserData().themeMode))
    }
}
