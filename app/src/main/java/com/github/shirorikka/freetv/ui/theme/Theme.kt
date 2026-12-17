package com.github.shirorikka.freetv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

// 影院风格固定暗色主题：不跟随系统、不用动态取色，保证放映氛围一致。
private val CinemaColorScheme = darkColorScheme(
    primary = CinemaAmber,
    onPrimary = CinemaOnAmber,
    primaryContainer = CinemaOnAmber,
    onPrimaryContainer = CinemaAmber,
    secondary = CinemaTextSecondary,
    onSecondary = CinemaBlack,
    background = CinemaBlack,
    onBackground = CinemaTextPrimary,
    surface = CinemaSurface,
    onSurface = CinemaTextPrimary,
    surfaceVariant = CinemaSurfaceVariant,
    onSurfaceVariant = CinemaTextSecondary,
    outline = CinemaTextSecondary,
)

@Composable
fun FreeTVTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinemaColorScheme,
        typography = Typography,
        content = content,
    )
}