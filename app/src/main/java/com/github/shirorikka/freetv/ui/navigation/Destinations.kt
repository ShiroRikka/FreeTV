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
    Detail("detail", R.string.nav_detail, Icons.Filled.Info),
    Player("player", R.string.nav_player, Icons.Filled.PlayArrow),
    Config("config", R.string.nav_config, Icons.Filled.Settings),
}