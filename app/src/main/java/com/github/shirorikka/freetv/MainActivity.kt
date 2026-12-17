package com.github.shirorikka.freetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.shirorikka.freetv.data.cast.LocalRelayProxy
import com.github.shirorikka.freetv.data.cast.UpnpDlnaCastApi
import com.github.shirorikka.freetv.data.config.SharedPrefsConfigStore
import com.github.shirorikka.freetv.data.config.SourceConfigRepository
import com.github.shirorikka.freetv.data.detail.DetailRepository
import com.github.shirorikka.freetv.data.search.SearchRepository
import com.github.shirorikka.freetv.data.source.OkHttpSourceApi
import com.github.shirorikka.freetv.ui.cast.CastController
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.detail.DetailController
import com.github.shirorikka.freetv.ui.navigation.FreeTvNavHost
import com.github.shirorikka.freetv.ui.player.PlayerController
import com.github.shirorikka.freetv.ui.search.SearchController
import com.github.shirorikka.freetv.ui.theme.FreeTVTheme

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
        val searchController = SearchController(
            repository = SearchRepository(sourceApi),
            sourcesProvider = {
                configController.state.value.config?.sources.orEmpty()
            },
        )

        val detailController = DetailController(DetailRepository(sourceApi))
        // DLNA 控制点（直投）：库在首次投屏时才初始化，随 Activity 销毁释放
        val castApi = UpnpDlnaCastApi(this)
        this.castApi = castApi
        // 中转投屏的本机代理：首次投出时才启动监听与前台服务，随 Activity 销毁停止
        val relayProxy = LocalRelayProxy(applicationContext)
        this.relayProxy = relayProxy
        val castController = CastController(castApi, relayProxy)
        val playerController = PlayerController(castController)

        setContent {
            FreeTVTheme {
                FreeTvNavHost(
                    configController = configController,
                    searchController = searchController,
                    detailController = detailController,
                    playerController = playerController,
                    castController = castController,
                )
            }
        }
    }

    override fun onDestroy() {
        // 释放 SSDP 发现线程与组播锁。旋转屏幕也会走到这里：此时投屏状态随
        // Activity 一起重建，电视上的直投本身不受影响（电视自己拉流）。
        castApi?.shutdown()
        castApi = null
        // 中转代理与前台服务一并停止：Activity 重建后投屏状态已清空，
        // 留着代理只会让电视继续拉一个应用已不认识的会话
        relayProxy?.stop()
        relayProxy = null
        super.onDestroy()
    }
}