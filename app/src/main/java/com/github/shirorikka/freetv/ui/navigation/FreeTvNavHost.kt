package com.github.shirorikka.freetv.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.search.SearchController
import com.github.shirorikka.freetv.ui.screens.ConfigErrorGuidance
import com.github.shirorikka.freetv.ui.screens.ConfigScreen
import com.github.shirorikka.freetv.ui.screens.DetailScreen
import com.github.shirorikka.freetv.ui.screens.PlayerScreen
import com.github.shirorikka.freetv.ui.screens.SearchScreen

/**
 * 应用导航骨架：底部导航 + NavHost。冷启动时触发播放源配置加载；
 * 加载失败且无缓存时，在任意页面顶部显示错误引导与重试入口。
 */
@Composable
fun FreeTvNavHost(configController: ConfigController, searchController: SearchController) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val configState by configController.state.collectAsState()

    LaunchedEffect(configController) {
        configController.start()
    }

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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // 配置页自身已展示错误引导与重试，横幅避免重复
            if (configState.error != null && !configState.loading &&
                currentDestination?.route != TopLevelDestination.Config.route
            ) {
                Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                    ConfigErrorGuidance(onRetry = configController::refresh)
                }
            }
            NavHost(
                navController = navController,
                startDestination = TopLevelDestination.Search.route,
                modifier = Modifier.fillMaxSize(),
            ) {
                composable(TopLevelDestination.Search.route) { SearchScreen(searchController) }
                composable(TopLevelDestination.Detail.route) { DetailScreen() }
                composable(TopLevelDestination.Player.route) { PlayerScreen() }
                composable(TopLevelDestination.Config.route) { ConfigScreen(configController) }
            }
        }
    }
}