package com.github.shirorikka.takanashi.data.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleValidatorTest {

    @Test
    fun validRuleWithMinimalFieldsDefaultsVersionOne() {
        val result = RuleValidator.validate(
            """{"id":"example-zy","name":"示例资源","api":"https://example.test/api.php/provide/vod"}""",
        )
        assertTrue(result is RuleValidationResult.Valid)
        val rule = (result as RuleValidationResult.Valid).rule
        assertEquals("example-zy", rule.id)
        assertEquals("示例资源", rule.name)
        assertEquals("https://example.test/api.php/provide/vod", rule.api)
        assertEquals(1, rule.version)
        assertEquals(null, rule.author)
    }

    @Test
    fun validRuleSupportsHttpProxyAndNonStandardPath() {
        val http = RuleValidator.validate(
            """{"id":"a","name":"甲","api":"http://example.test/api.php/provide/vod","version":2,"author":"作者"}""",
        )
        assertTrue(http is RuleValidationResult.Valid)
        assertEquals(2, (http as RuleValidationResult.Valid).rule.version)
        val proxied = RuleValidator.validate(
            """{"id":"b","name":"乙","api":"https://proxy.test/?url=https://inner.test/api.php/provide/vod"}""",
        )
        assertTrue(proxied is RuleValidationResult.Valid)
        val nonStandard = RuleValidator.validate(
            """{"id":"c","name":"丙","api":"https://example.test/provide/vod/from/x/at/json"}""",
        )
        assertTrue(nonStandard is RuleValidationResult.Valid)
    }

    @Test
    fun rejectsUnknownFieldsAndOldConfigAndArrays() {
        val unknown = RuleValidator.validate(
            """{"id":"a","name":"甲","api":"https://example.test/api","cache_time":3600}""",
        )
        assertTrue(unknown is RuleValidationResult.Invalid)
        assertTrue((unknown as RuleValidationResult.Invalid).errors.any { it.field == "cache_time" })
        val array = RuleValidator.validate("""[{"id":"a","name":"甲","api":"https://example.test/api"}]""")
        assertTrue(array is RuleValidationResult.Invalid)
        val old = RuleValidator.validate("""{"cache_time":3600,"api_site":{"x":"https://example.test/api"}}""")
        assertTrue(old is RuleValidationResult.Invalid)
        assertTrue((old as RuleValidationResult.Invalid).errors.any { it.field == "cache_time" })
    }

    @Test
    fun rejectsInvalidIds() {
        listOf("", "A", "-a", "a_b", "a b", "a".repeat(41)).forEach { id ->
            val result = RuleValidator.validate("""{"id":"$id","name":"甲","api":"https://example.test/api"}""")
            assertTrue("id=$id", result is RuleValidationResult.Invalid)
        }
    }

    @Test
    fun rejectsInvalidNames() {
        val badNames = listOf(
            "",
            "🎬资源",
            " 资源",
            "资源 ",
            "资  源",
            "-资源",
            "资源-",
            "·资源",
            "资源·",
            "一".repeat(31),
        )
        badNames.forEach { name ->
            val result = RuleValidator.validate("""{"id":"a","name":"$name","api":"https://example.test/api"}""")
            assertTrue("name=[$name]", result is RuleValidationResult.Invalid)
        }
    }

    @Test
    fun acceptsNamesWithSingleInternalSpaceOrMiddleDot() {
        assertTrue(RuleValidator.validate("""{"id":"a","name":"360 资源","api":"https://example.test/api"}""") is RuleValidationResult.Valid)
        assertTrue(RuleValidator.validate("""{"id":"a","name":"魔都·动漫","api":"https://example.test/api"}""") is RuleValidationResult.Valid)
        assertTrue(RuleValidator.validate("""{"id":"a","name":"iKun资源","api":"https://example.test/api"}""") is RuleValidationResult.Valid)
    }

    @Test
    fun rejectsInvalidApis() {
        val badApis = listOf(
            "ftp://example.test/api",
            "example.test/api",
            "https://",
            "https://user:pass@example.test/api",
            "https://example.test/api path",
        )
        badApis.forEach { api ->
            val result = RuleValidator.validate("""{"id":"a","name":"甲","api":"$api"}""")
            assertTrue("api=$api", result is RuleValidationResult.Invalid)
        }
    }

    @Test
    fun rejectsBadVersionAndAuthorButAllowsMissing() {
        assertTrue(RuleValidator.validate("""{"id":"a","name":"甲","api":"https://example.test/api","version":0}""") is RuleValidationResult.Invalid)
        assertTrue(RuleValidator.validate("""{"id":"a","name":"甲","api":"https://example.test/api","version":"1"}""") is RuleValidationResult.Invalid)
        assertTrue(RuleValidator.validate("""{"id":"a","name":"甲","api":"https://example.test/api","version":1.5}""") is RuleValidationResult.Invalid)
        assertTrue(RuleValidator.validate("""{"id":"a","name":"甲","api":"https://example.test/api","author":""}""") is RuleValidationResult.Invalid)
        assertTrue(RuleValidator.validate("""{"id":"a","name":"甲","api":"https://example.test/api","author":"${"作".repeat(41)}"}""") is RuleValidationResult.Invalid)
        assertTrue(RuleValidator.validate("""{"id":"a","name":"甲","api":"https://example.test/api","author":"作者"}""") is RuleValidationResult.Valid)
    }
}
