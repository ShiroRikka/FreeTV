package com.github.shirorikka.takanashi.data.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleRepositoryUrlTest {

    @Test
    fun acceptsHttpHttpsDirectoryAndIndexJsonAndNormalizesToDirectory() {
        assertEquals(
            "https://repo.example.test/rules/",
            (RuleRepositoryUrl.validate("https://repo.example.test/rules") as RepositoryUrlResult.Valid).baseUrl,
        )
        assertEquals(
            "https://repo.example.test/rules/",
            (RuleRepositoryUrl.validate("https://repo.example.test/rules/index.json") as RepositoryUrlResult.Valid).baseUrl,
        )
        assertEquals(
            "http://selfhosted.example.test:8080/",
            (RuleRepositoryUrl.validate("http://selfhosted.example.test:8080") as RepositoryUrlResult.Valid).baseUrl,
        )
    }

    @Test
    fun rejectsGithubWebUrlAndInvalidShapes() {
        val github = RuleRepositoryUrl.validate("https://github.com/ShiroRikka/TakanashiRules/blob/main/index.json")
        assertTrue(github is RepositoryUrlResult.Invalid)
        assertTrue((github as RepositoryUrlResult.Invalid).message.contains("raw"))
        listOf(
            "ftp://example.test/rules",
            "https://user:pass@example.test/rules",
            "https://example.test/rules?a=1",
            "https://example.test/rules#frag",
            "https:///rules",
            "not a url",
        ).forEach { raw ->
            assertTrue("url=$raw", RuleRepositoryUrl.validate(raw) is RepositoryUrlResult.Invalid)
        }
    }
}
