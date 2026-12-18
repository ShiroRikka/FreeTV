package com.github.shirorikka.takanashi.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.shirorikka.takanashi.R
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 一级导航仅有三个 Tab：搜索（默认首页）、收藏（页内分段：收藏 / 历史）、我的。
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
        val start: TopLevelDestination = Search
    }
}

/** 二级路由：详情与播放器全屏；规则管理 / 规则仓库 / 外观 / 导入 / 引导 / 仓库设置。 */
object SecondaryDestination {
    const val ARG_RULE_ID = "ruleId"
    const val ARG_SOURCE_API = ARG_RULE_ID
    const val ARG_VOD_ID = "vodId"

    const val Detail = "detail/{ruleId}/{vodId}"
    const val Player = "player"
    const val RuleManagement = "rules"
    const val RuleRepository = "rules/repository"
    const val RuleRepositorySettings = "rules/repository/settings"
    const val RuleImport = "rules/import"
    const val Appearance = "appearance"
    const val Onboarding = "onboarding"

    fun detailRoute(ruleId: String, vodId: String): String =
        "detail/${encode(ruleId)}/${encode(vodId)}"

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun decode(value: String): String = URLDecoder.decode(value, "UTF-8")

    /** 宽屏判定：可用宽度 ≥ 600dp 时切换 NavigationRail + 顶部搜索 FAB + 左侧圆角内容面板。 */
    fun useNavigationRail(widthDp: Float): Boolean = widthDp >= WIDE_LAYOUT_MIN_WIDTH_DP

    /** 全屏页面不显示一级导航（详情与播放器）。 */
    fun isFullscreen(route: String?): Boolean =
        route == Detail || route == Player

    const val WIDE_LAYOUT_MIN_WIDTH_DP = 600f

    val allSecondaryRoutes: Set<String> = setOf(
        Detail,
        Player,
        RuleManagement,
        RuleRepository,
        RuleRepositorySettings,
        RuleImport,
        Appearance,
        Onboarding,
    )
}
