package com.github.shirorikka.freetv.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.shirorikka.freetv.R
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 底栏仅有三个一级 Tab：搜索（默认首页）、收藏、我的。
 * 顺序即底栏展示顺序。
 */
enum class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
) {
    Search("search", R.string.nav_search, Icons.Filled.Search),
    Favorites("favorites", R.string.nav_favorites, Icons.Filled.Favorite),
    Mine("mine", R.string.nav_mine, Icons.Filled.Person),
    ;

    companion object {
        /** 冷启动首页。 */
        val start: TopLevelDestination = Search
    }
}

/**
 * 底栏之外的全屏二级页路由：详情与播放不显示底栏。
 */
object SecondaryDestination {
    const val ARG_SOURCE_API = "sourceApi"
    const val ARG_VOD_ID = "vodId"

    const val Detail = "detail/{sourceApi}/{vodId}"
    const val Player = "player"

    /** 构造详情页带参路由。 */
    fun detailRoute(sourceApi: String, vodId: String): String =
        "detail/${encode(sourceApi)}/${encode(vodId)}"

    /** 路由参数编码：api 与 vod_id 都可能含 `/`、`?`、`&` 等字符。 */
    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** 路由参数解码。 */
    fun decode(value: String): String = URLDecoder.decode(value, "UTF-8")
}
