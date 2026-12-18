package com.github.shirorikka.takanashi.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航骨架契约：底栏只有 搜索/收藏/我的 三个一级 Tab，默认首页为搜索；
 * 详情与播放是二级全屏路由，不出现在底栏中。
 */
class NavigationSkeletonTest {

    @Test
    fun bottomBarHasExactlySearchFavoritesAndMine() {
        assertEquals(
            listOf("search", "favorites", "mine"),
            TopLevelDestination.entries.map { it.route },
        )
    }

    @Test
    fun searchIsTheColdStartDestination() {
        assertEquals(TopLevelDestination.Search, TopLevelDestination.entries.first())
    }

    @Test
    fun detailAndPlayerAreNotTopLevelDestinations() {
        val topLevelRoutes = TopLevelDestination.entries.map { it.route }.toSet()
        assertTrue(SecondaryDestination.Detail !in topLevelRoutes)
        assertTrue(SecondaryDestination.Player !in topLevelRoutes)
    }

    @Test
    fun detailRouteRoundTripsEncodedArguments() {
        val ruleId = "example-zy"
        val route = SecondaryDestination.detailRoute(ruleId, "123")
        val parts = route.removePrefix("detail/").split("/")
        assertEquals(ruleId, SecondaryDestination.decode(parts[0]))
        assertEquals("123", SecondaryDestination.decode(parts[1]))
    }

    @Test
    fun secondaryRoutesCoverRulesAppearanceImportOnboardingAndSettings() {
        val routes = SecondaryDestination.allSecondaryRoutes
        assertTrue(SecondaryDestination.RuleManagement in routes)
        assertTrue(SecondaryDestination.RuleRepository in routes)
        assertTrue(SecondaryDestination.RuleRepositorySettings in routes)
        assertTrue(SecondaryDestination.Appearance in routes)
        assertTrue(SecondaryDestination.RuleImport in routes)
        assertTrue(SecondaryDestination.Onboarding in routes)
        assertTrue(SecondaryDestination.Detail in routes)
        assertTrue(SecondaryDestination.Player in routes)
    }

    @Test
    fun wideLayoutUsesRailAt600dp() {
        assertTrue(SecondaryDestination.useNavigationRail(600f))
        assertTrue(SecondaryDestination.useNavigationRail(900f))
        assertEquals(false, SecondaryDestination.useNavigationRail(599f))
    }

    @Test
    fun onboardingOnlyWhenNoRulesAndNotCompleted() {
        assertTrue(com.github.shirorikka.takanashi.ui.rules.shouldShowOnboarding(0, false))
        assertEquals(false, com.github.shirorikka.takanashi.ui.rules.shouldShowOnboarding(1, false))
        assertEquals(false, com.github.shirorikka.takanashi.ui.rules.shouldShowOnboarding(0, true))
    }
}
