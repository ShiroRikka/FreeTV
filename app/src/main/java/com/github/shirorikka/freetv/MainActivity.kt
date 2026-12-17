package com.github.shirorikka.freetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
        val playerController = PlayerController()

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
}