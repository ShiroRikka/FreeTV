package com.github.shirorikka.freetv.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.shirorikka.freetv.R

/**
 * 导航骨架的四个主要页面。后续票在此之上填充业务内容，
 * 路由与页面边界保持不变。
 */
enum class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
) {
    Search("search", R.string.nav_search, Icons.Filled.Search),
    Detail("detail/{sourceApi}/{vodId}", R.string.nav_detail, Icons.Filled.Info),
    Player("player", R.string.nav_player, Icons.Filled.PlayArrow),
    Config("config", R.string.nav_config, Icons.Filled.Settings),
    ;

    /**
     * 底部导航跳转用的稳定路由。详情页必须携带"播放源 + vod_id"参数才能
     * 有意义地渲染，直接点击进入只会显示空态或上一部影片，因此底栏点击
     * 详情时回到搜索页，由用户在结果中选片。
     */
    val topLevelRoute: String
        get() = if (this == Detail) Search.route else route

    companion object {
        const val ARG_SOURCE_API = "sourceApi"
        const val ARG_VOD_ID = "vodId"

        /** 构造详情页带参路由。 */
        fun detailRoute(sourceApi: String, vodId: String): String =
            "detail/${encode(sourceApi)}/${encode(vodId)}"

        /** 路由参数编码：api 与 vod_id 都可能含 `/`、`?`、`&` 等字符。 */
        private fun encode(value: String): String =
            java.net.URLEncoder.encode(value, "UTF-8")

        /** 路由参数解码。 */
        fun decode(value: String): String = java.net.URLDecoder.decode(value, "UTF-8")
    }
}