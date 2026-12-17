package com.github.shirorikka.freetv.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.github.shirorikka.freetv.ui.screens.ConfigScreen
import com.github.shirorikka.freetv.ui.screens.DetailScreen
import com.github.shirorikka.freetv.ui.screens.PlayerScreen
import com.github.shirorikka.freetv.ui.screens.SearchScreen

/**
 * 应用导航骨架：底部导航 + NavHost，四个主要页面均为空态占位。
 */
@Composable
fun FreeTvNavHost() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
                TopLevelDestination.entries.forEach { destination ->
                    val selected = currentDestination?.hierarchy
                        ?.any { it.route == destination.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.startDestinationId) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = { Text(stringResource(destination.labelRes)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.Search.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopLevelDestination.Search.route) { SearchScreen() }
            composable(TopLevelDestination.Detail.route) { DetailScreen() }
            composable(TopLevelDestination.Player.route) { PlayerScreen() }
            composable(TopLevelDestination.Config.route) { ConfigScreen() }
        }
    }
}