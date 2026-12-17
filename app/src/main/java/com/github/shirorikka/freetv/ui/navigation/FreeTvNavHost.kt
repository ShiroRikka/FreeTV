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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.data.search.MovieSourceCandidate
import com.github.shirorikka.freetv.ui.cast.CastController
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.config.SourceSettingsController
import com.github.shirorikka.freetv.ui.detail.DetailController
import com.github.shirorikka.freetv.ui.favorites.FavoritesController
import com.github.shirorikka.freetv.ui.history.ContinueWatchingController
import com.github.shirorikka.freetv.ui.history.PlayHistoryController
import com.github.shirorikka.freetv.ui.player.PlaybackMovieInfo
import com.github.shirorikka.freetv.ui.player.PlaybackResumeController
import com.github.shirorikka.freetv.ui.player.PlayerController
import com.github.shirorikka.freetv.ui.search.SearchConfigStatus
import com.github.shirorikka.freetv.ui.search.SearchController
import com.github.shirorikka.freetv.ui.search.resolveSearchConfigStatus
import com.github.shirorikka.freetv.ui.screens.ConfigErrorGuidance
import com.github.shirorikka.freetv.ui.screens.DetailScreen
import com.github.shirorikka.freetv.ui.screens.FavoritesScreen
import com.github.shirorikka.freetv.ui.screens.MineScreen
import com.github.shirorikka.freetv.ui.screens.PlayerScreen
import com.github.shirorikka.freetv.ui.screens.SearchScreen
import com.github.shirorikka.freetv.ui.settings.AppInfo
import com.github.shirorikka.freetv.ui.settings.SettingsController

/**
 * 应用导航骨架：一级 Tab（搜索/收藏/我的）共用底栏；
 * 详情与播放为全屏二级页，不显示底栏。冷启动时触发播放源配置加载；
 * 加载失败且无缓存时，在播放源区块之外的页面顶部显示错误引导与重试入口
 * （搜索首屏自身有配置引导与前往“我的”入口，避免重复展示横幅）。
 */
@Composable
fun FreeTvNavHost(
    configController: ConfigController,
    sourceSettingsController: SourceSettingsController,
    searchController: SearchController,
    favoritesController: FavoritesController,
    playHistoryController: PlayHistoryController,
    playbackResumeController: PlaybackResumeController,
    continueWatchingController: ContinueWatchingController,
    detailController: DetailController,
    playerController: PlayerController,
    castController: CastController,
    settingsController: SettingsController,
    appInfo: AppInfo,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isTopLevel = currentDestination?.hierarchy?.any { destination ->
        TopLevelDestination.entries.any { it.route == destination.route }
    } == true
    val configState by configController.state.collectAsState()
    val sourceSettingsState by sourceSettingsController.state.collectAsState()
    val searchState by searchController.state.collectAsState()
    // 已启用的播放源数量（issue #28）：以 settingsState 作为偏好变化的失效信号，
    // 按当前配置快照计算，避免配置刚刷新时的短暂空列表。
    val enabledSourceCount = remember(configState.config, sourceSettingsState) {
        sourceSettingsController.settingsFor(configState.config?.sources.orEmpty()).enabledCount
    }
    val searchConfigStatus = resolveSearchConfigStatus(configState, enabledSourceCount)
    // 聚合搜索卡片 → 详情的同片其他源候选交接（issue #22，#26 据此提供详情内切换源）：
    // 键为（播放源 api, vodId），仅内存保存；进程重建或从收藏等入口进入时无候选，仅主源可用。
    val candidatesByTarget = remember {
        mutableMapOf<Pair<String, String>, List<MovieSourceCandidate>>()
    }
    // 最近一次交给详情控制器的打开目标（播放源 api + vodId）：从播放页返回详情时保留
    // 当前选中的源与选集位置，不重复 open；从搜索卡片重新进入时清空以确保重新加载。
    var openedDetailKey by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun navigateToTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // 播放历史与“继续观看”续播共用：启动播放并进入播放页（续播位置由 PlayerController 按记录恢复）
    val startResumePlayback: (List<PlayLine>, Int, Int, PlaybackMovieInfo) -> Unit =
        { lines, lineIndex, episodeIndex, movie ->
            playerController.start(lines, lineIndex, episodeIndex, movie)
            navController.navigate(SecondaryDestination.Player)
        }

    LaunchedEffect(configController) {
        configController.start()
    }

    Scaffold(
        bottomBar = {
            if (isTopLevel) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        val selected = currentDestination?.hierarchy
                            ?.any { it.route == destination.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateToTopLevel(destination.route) },
                            icon = { Icon(destination.icon, contentDescription = null) },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // “我的 > 播放源”与搜索首屏各自已展示错误引导与重试，横幅避免重复
            val searchHomeShowsOwnErrorGuidance =
                currentDestination?.route == TopLevelDestination.Search.route &&
                    searchState.aggregate == null &&
                    searchConfigStatus == SearchConfigStatus.Error
            if (configState.error != null && !configState.loading &&
                currentDestination?.route != TopLevelDestination.Mine.route &&
                !searchHomeShowsOwnErrorGuidance
            ) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    ConfigErrorGuidance(onRetry = configController::refresh)
                }
            }
            NavHost(
                navController = navController,
                startDestination = TopLevelDestination.start.route,
                modifier = Modifier.fillMaxSize(),
            ) {
                composable(TopLevelDestination.Search.route) {
                    SearchScreen(
                        controller = searchController,
                        favoritesController = favoritesController,
                        continueWatchingController = continueWatchingController,
                        onOpenMovie = { target ->
                            val entry = target.entry
                            candidatesByTarget[entry.source.api to entry.movie.vodId] =
                                target.candidates
                            openedDetailKey = null
                            navController.navigate(
                                SecondaryDestination.detailRoute(entry.source.api, entry.movie.vodId),
                            )
                        },
                        onResumeContinue = { record ->
                            // 继续观看续播（issue #37）：与历史续播相同的校验——按点击时的最新配置
                            // 源与启用状态校验记录，成功则以记录的线路/集启动播放并进入播放页
                            // （续播位置由 PlayerController 按记录恢复）；失败返回结果由搜索页温和提示
                            val inputs = resumeInputs(configController, sourceSettingsController)
                            continueWatchingController.resume(
                                record = record,
                                sources = inputs.sources,
                                enabledSourceApis = inputs.enabledSourceApis,
                                onStart = startResumePlayback,
                            )
                        },
                        onOpenContinueDetail = { record ->
                            // 续播降级“去详情”：按记录的源与影片重新进入详情页（清掉残留候选并强制
                            // 重新 open）；源已不在配置中时不会走到这里（canOpenDetail 为 false）
                            val sourceApi = record.sourceApi.trim()
                            val vodId = record.vodId.trim()
                            candidatesByTarget.remove(sourceApi to vodId)
                            openedDetailKey = null
                            navController.navigate(SecondaryDestination.detailRoute(sourceApi, vodId))
                        },
                        configStatus = searchConfigStatus,
                        onOpenMine = { navigateToTopLevel(TopLevelDestination.Mine.route) },
                        onRetryConfig = configController::refresh,
                    )
                }
                composable(TopLevelDestination.Favorites.route) {
                    FavoritesScreen(
                        favoritesController = favoritesController,
                        playHistoryController = playHistoryController,
                        sources = configState.config?.sources.orEmpty(),
                        onOpenFavorite = { source, favorite ->
                            // 收藏进入详情仅主源：清掉同键可能残留的搜索候选并强制重新 open，
                            // 避免复用上次从搜索进入时切到候选源的状态（issue #29）
                            candidatesByTarget.remove(source.api to favorite.vodId)
                            openedDetailKey = null
                            navController.navigate(
                                SecondaryDestination.detailRoute(source.api, favorite.vodId),
                            )
                        },
                        onResumeRecord = { record ->
                            // 历史续播（issue #36）：按点击时的最新配置源与启用状态校验记录，
                            // 成功则以记录的线路/集与影片元信息启动播放并进入播放页（续播位置由
                            // PlayerController 按记录恢复）；失败返回对应结果由收藏页温和提示
                            val inputs = resumeInputs(configController, sourceSettingsController)
                            playbackResumeController.resume(
                                record = record,
                                sources = inputs.sources,
                                enabledSourceApis = inputs.enabledSourceApis,
                                onStart = startResumePlayback,
                            )
                        },
                    )
                }
                composable(TopLevelDestination.Mine.route) {
                    MineScreen(
                        configController = configController,
                        sourceSettingsController = sourceSettingsController,
                        settingsController = settingsController,
                        appInfo = appInfo,
                    )
                }
                composable(
                    route = SecondaryDestination.Detail,
                    arguments = listOf(
                        navArgument(SecondaryDestination.ARG_SOURCE_API) {
                            type = NavType.StringType
                        },
                        navArgument(SecondaryDestination.ARG_VOD_ID) {
                            type = NavType.StringType
                        },
                    ),
                ) { entry ->
                    val sourceApi = SecondaryDestination.decode(
                        entry.arguments?.getString(SecondaryDestination.ARG_SOURCE_API).orEmpty(),
                    )
                    val vodId = SecondaryDestination.decode(
                        entry.arguments?.getString(SecondaryDestination.ARG_VOD_ID).orEmpty(),
                    )
                    val sourceConfig by configController.state.collectAsState()
                    val source = sourceConfig.config?.sources
                        ?.firstOrNull { it.api == sourceApi }
                    val candidates = candidatesByTarget[sourceApi to vodId].orEmpty()
                    DetailScreen(
                        controller = detailController,
                        favoritesController = favoritesController,
                        routeSourceApi = sourceApi,
                        routeVodId = vodId,
                        sourceAvailable = source != null,
                        onPlayEpisode = { lines, lineIndex, episodeIndex ->
                            val current = detailController.state.value
                            val detail = current.detail
                            val sourceApi = current.selectedSource?.api
                            val vodId = current.selectedVodId
                            detailController.selectEpisode(episodeIndex)
                            // 带上当前详情元信息（源 api + vodId 唯一键），供播放记录/续播使用
                            val movie = if (detail != null && sourceApi != null && vodId != null) {
                                PlaybackMovieInfo(
                                    sourceApi = sourceApi,
                                    vodId = vodId,
                                    title = detail.title,
                                    posterUrl = detail.posterUrl,
                                    year = detail.year,
                                    remarks = detail.remarks,
                                )
                            } else {
                                null
                            }
                            playerController.start(lines, lineIndex, episodeIndex, movie)
                            navController.navigate(SecondaryDestination.Player)
                        },
                        onRetry = { detailController.retry() },
                        onBack = { navController.popBackStack() },
                    )
                    LaunchedEffect(sourceApi, vodId, source) {
                        val targetKey = sourceApi to vodId
                        if (source != null) {
                            if (openedDetailKey != targetKey) {
                                detailController.open(source, vodId, candidates)
                                openedDetailKey = targetKey
                            }
                        } else {
                            openedDetailKey = null
                            detailController.failOpen()
                        }
                    }
                }
                composable(SecondaryDestination.Player) {
                    PlayerScreen(
                        controller = playerController,
                        castController = castController,
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }
    }
}

/** 点击续播时的最新配置快照：全部播放源（含禁用）与已启用源 api 集合。 */
private data class ResumeInputs(
    val sources: List<PlaySource>,
    val enabledSourceApis: Set<String>,
)

private fun resumeInputs(
    configController: ConfigController,
    sourceSettingsController: SourceSettingsController,
): ResumeInputs {
    val sources = configController.state.value.config?.sources.orEmpty()
    val enabledApis = sourceSettingsController
        .settingsFor(sources)
        .enabledSources
        .mapTo(HashSet()) { it.api }
    return ResumeInputs(sources = sources, enabledSourceApis = enabledApis)
}
