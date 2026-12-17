package com.github.shirorikka.freetv.ui.navigation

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
        val api = "https://example.com/api.php/provide/vod?a=1&b=2"
        val route = SecondaryDestination.detailRoute(api, "123")
        val parts = route.removePrefix("detail/").split("/")
        assertEquals(api, SecondaryDestination.decode(parts[0]))
        assertEquals("123", SecondaryDestination.decode(parts[1]))
    }
}
