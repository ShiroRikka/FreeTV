package com.github.shirorikka.freetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.shirorikka.freetv.data.cast.UpnpDlnaCastApi
import com.github.shirorikka.freetv.data.config.SharedPrefsConfigStore
import com.github.shirorikka.freetv.data.config.SourceConfigRepository
import com.github.shirorikka.freetv.data.detail.DetailRepository
import com.github.shirorikka.freetv.data.search.SearchRepository
import com.github.shirorikka.freetv.data.source.OkHttpSourceApi
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.detail.DetailController
import com.github.shirorikka.freetv.ui.navigation.FreeTvNavHost
import com.github.shirorikka.freetv.ui.player.PlayerController
import com.github.shirorikka.freetv.ui.search.SearchController
import com.github.shirorikka.freetv.ui.theme.FreeTVTheme

class MainActivity : ComponentActivity() {

    private var castApi: UpnpDlnaCastApi? = null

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
        // DLNA 控制点（直投）：库生命周期与进程对齐，发现线程与缓存由它持有
        val castApi = UpnpDlnaCastApi().also { it.init(this) }
        this.castApi = castApi
        val playerController = PlayerController(castApi = castApi)

        setContent {
            FreeTVTheme {
                FreeTvNavHost(
                    configController = configController,
                    searchController = searchController,
                    detailController = detailController,
                    playerController = playerController,
                )
            }
        }
    }

    override fun onDestroy() {
        // 释放 SSDP 发现线程与组播锁；电视上的直投不受影响（电视自己拉流）
        castApi?.shutdown()
        castApi = null
        super.onDestroy()
    }
}