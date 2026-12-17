package com.github.shirorikka.freetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import coil.imageLoader
import com.github.shirorikka.freetv.data.cast.LocalRelayProxy
import com.github.shirorikka.freetv.data.cast.UpnpDlnaCastApi
import com.github.shirorikka.freetv.data.config.SharedPrefsConfigStore
import com.github.shirorikka.freetv.data.config.SourceConfigRepository
import com.github.shirorikka.freetv.data.detail.DetailRepository
import com.github.shirorikka.freetv.data.search.SearchRepository
import com.github.shirorikka.freetv.data.source.OkHttpSourceApi
import com.github.shirorikka.freetv.data.user.SharedPrefsUserDataStore
import com.github.shirorikka.freetv.ui.cast.CastController
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.config.SourceSettingsController
import com.github.shirorikka.freetv.ui.detail.DetailController
import com.github.shirorikka.freetv.ui.favorites.FavoritesController
import com.github.shirorikka.freetv.ui.history.ContinueWatchingController
import com.github.shirorikka.freetv.ui.history.PlayHistoryController
import com.github.shirorikka.freetv.ui.navigation.FreeTvNavHost
import com.github.shirorikka.freetv.ui.player.PlaybackResumeController
import com.github.shirorikka.freetv.ui.player.PlayerController
import com.github.shirorikka.freetv.ui.search.SearchController
import com.github.shirorikka.freetv.ui.settings.CoilImageCacheCleaner
import com.github.shirorikka.freetv.ui.settings.SettingsController
import com.github.shirorikka.freetv.ui.settings.loadAppInfo
import com.github.shirorikka.freetv.ui.theme.FreeTVTheme
import com.github.shirorikka.freetv.ui.theme.useDarkColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MainActivity : ComponentActivity() {

    private var castApi: UpnpDlnaCastApi? = null
    private var relayProxy: LocalRelayProxy? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 简单对象图：SourceApi seam 的生产实现 + 薄持久化，无 DI 框架。
        val prefs = getSharedPreferences("freetv_config", MODE_PRIVATE)
        val sourceApi = OkHttpSourceApi()
        val configController = ConfigController(
            SourceConfigRepository(
                sourceApi = sourceApi,
                store = SharedPrefsConfigStore(prefs),
            ),
        )
        // 用户数据（主题偏好、播放倍速、搜索精确匹配开关、播放源启用与排序等）
        // 全应用共享同一份持久化存储：设置页、播放器、搜索页与播放源管理写的是同一份快照，
        // 读-改-写不会互相覆盖。
        val userDataStore = SharedPrefsUserDataStore(
            getSharedPreferences("freetv_user", MODE_PRIVATE),
        )
        // 播放源管理（issue #27）：启用状态、排序与配置合并；搜索只拿到启用源且按保存顺序
        val sourceSettingsController = SourceSettingsController(
            configController = configController,
            userDataStore = userDataStore,
        )
        val searchController = SearchController(
            repository = SearchRepository(sourceApi),
            sourcesProvider = sourceSettingsController::enabledSources,
            userDataStore = userDataStore,
        )
        // 冷启动读取已保存的播放源偏好与精确匹配开关（读取完成前按默认展示）
        sourceSettingsController.start()
        searchController.start()

        // 收藏（issue #29）：搜索卡片、详情页与收藏 Tab 共享同一控制器，切换收藏实时同步
        val favoritesController = FavoritesController(userDataStore = userDataStore)
        favoritesController.start()

        // 播放历史（issue #36）：读取播放器写入的播放记录，收藏页历史分段展示/删除/清空
        val playHistoryController = PlayHistoryController(userDataStore = userDataStore)
        playHistoryController.start()

        val detailRepository = DetailRepository(sourceApi)
        val detailController = DetailController(detailRepository)
        // 历史点击续播（issue #36）：按记录重新拉取详情校验线路/集后启动播放（issue #37 复用）
        val playbackResumeController = PlaybackResumeController(detailRepository::fetchDetail)
        // 搜索首屏“继续观看”（issue #37）：与收藏页历史分段共享播放历史与续播校验控制器
        val continueWatchingController = ContinueWatchingController(
            playHistoryController = playHistoryController,
            playbackResumeController = playbackResumeController,
        )
        // DLNA 控制点（直投）：库在首次投屏时才初始化，随 Activity 销毁释放
        val castApi = UpnpDlnaCastApi(this)
        this.castApi = castApi
        // 中转投屏的本机代理：首次投出时才启动监听与前台服务；进程内共享，
        // 旋转屏幕重建 Activity 时继续为电视供流
        val relayProxy = LocalRelayProxy.shared(applicationContext)
        this.relayProxy = relayProxy
        val castController = CastController(castApi, relayProxy)

        // 播放器倍速读取/写入后的回调（含对 ExoPlayer 的调用）留在主线程；
        // 与控制器同生命周期，旋转等配置变化不重建（见 AndroidManifest configChanges）
        val playerController = PlayerController(
            castController = castController,
            userDataStore = userDataStore,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )

        // “我的”页设置：主题先读持久化值，读取完成前按跟随系统展示
        val settingsController = SettingsController(
            userDataStore = userDataStore,
            cacheCleaner = CoilImageCacheCleaner(applicationContext.imageLoader),
        )
        settingsController.start()
        val appInfo = loadAppInfo(this)

        setContent {
            val themeMode by settingsController.themeMode.collectAsState()
            FreeTVTheme(darkTheme = themeMode.useDarkColors(isSystemInDarkTheme())) {
                FreeTvNavHost(
                    configController = configController,
                    sourceSettingsController = sourceSettingsController,
                    searchController = searchController,
                    favoritesController = favoritesController,
                    playHistoryController = playHistoryController,
                    playbackResumeController = playbackResumeController,
                    continueWatchingController = continueWatchingController,
                    detailController = detailController,
                    playerController = playerController,
                    castController = castController,
                    settingsController = settingsController,
                    appInfo = appInfo,
                )
            }
        }
    }

    override fun onDestroy() {
        // 释放 SSDP 发现线程与组播锁。旋转屏幕也会走到这里：此时投屏状态随
        // Activity 一起重建，电视上的直投本身不受影响（电视自己拉流）。
        castApi?.shutdown()
        castApi = null
        // 中转代理与前台服务是进程级的：旋转重建时不能停，否则电视上的中转流
        // 会被打断；只有真正离开应用（finish）才停掉，避免后台常驻。
        if (isFinishing) relayProxy?.stop()
        relayProxy = null
        super.onDestroy()
    }
}