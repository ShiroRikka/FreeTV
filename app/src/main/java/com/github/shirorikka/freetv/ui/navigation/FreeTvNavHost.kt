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
import androidx.navigation.NavType
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.search.SearchMovie
import com.github.shirorikka.freetv.ui.cast.CastController
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.detail.DetailController
import com.github.shirorikka.freetv.ui.player.PlayerController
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
fun FreeTvNavHost(
    configController: ConfigController,
    searchController: SearchController,
    detailController: DetailController,
    playerController: PlayerController,
    castController: CastController,
) {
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
                            navController.navigate(destination.topLevelRoute) {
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
                composable(TopLevelDestination.Search.route) {
                    SearchScreen(
                        controller = searchController,
                        onOpenMovie = { source: PlaySource, movie: SearchMovie ->
                            navController.navigate(
                                TopLevelDestination.detailRoute(source.api, movie.vodId),
                            )
                        },
                    )
                }
                composable(
                    route = TopLevelDestination.Detail.route,
                    arguments = listOf(
                        navArgument(TopLevelDestination.ARG_SOURCE_API) {
                            type = NavType.StringType
                        },
                        navArgument(TopLevelDestination.ARG_VOD_ID) {
                            type = NavType.StringType
                        },
                    ),
                ) { entry ->
                    val sourceApi = TopLevelDestination.decode(
                        entry.arguments?.getString(TopLevelDestination.ARG_SOURCE_API).orEmpty(),
                    )
                    val vodId = TopLevelDestination.decode(
                        entry.arguments?.getString(TopLevelDestination.ARG_VOD_ID).orEmpty(),
                    )
                    val sourceConfig by configController.state.collectAsState()
                    val source = sourceConfig.config?.sources
                        ?.firstOrNull { it.api == sourceApi }
                    DetailScreen(
                        controller = detailController,
                        onPlayEpisode = { lines, lineIndex, episodeIndex ->
                            detailController.selectEpisode(episodeIndex)
                            playerController.start(lines, lineIndex, episodeIndex)
                            navController.navigate(TopLevelDestination.Player.route)
                        },
                        onRetry = { source?.let { detailController.open(it, vodId) } },
                    )
                    LaunchedEffect(sourceApi, vodId, source) {
                        if (source != null) {
                            detailController.open(source, vodId)
                        } else {
                            detailController.failOpen()
                        }
                    }
                }
                composable(TopLevelDestination.Player.route) {
                    PlayerScreen(
                        controller = playerController,
                        castController = castController,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(TopLevelDestination.Config.route) { ConfigScreen(configController) }
            }
        }
    }
}