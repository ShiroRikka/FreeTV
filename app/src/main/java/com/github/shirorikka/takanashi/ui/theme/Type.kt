package com.github.shirorikka.takanashi.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.github.shirorikka.takanashi.R
import com.github.shirorikka.takanashi.data.user.ThemeMode
import com.github.shirorikka.takanashi.ui.theme.TakanashiTypeTokens as T

/**
 * 默认内置 Mi Sans（Regular + SemiBold 两档；此处以品牌字体族别名提供，
 * 开启「使用系统字体」时切回平台默认字体族）。
 */
val MiSansFontFamily: FontFamily = FontFamily(
    Font(R.font.misans_regular, FontWeight.Normal),
    Font(R.font.misans_semibold, FontWeight.SemiBold),
)
val SystemFontFamily: FontFamily = FontFamily.Default

fun fontFamilyFor(useSystemFont: Boolean): FontFamily =
    if (useSystemFont) SystemFontFamily else MiSansFontFamily

fun TakanashiTypography(useSystemFont: Boolean = false): Typography {
    val family = fontFamilyFor(useSystemFont)
    fun style(token: T.TextToken): TextStyle = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight(token.weight),
        fontSize = token.sizeSp.sp,
        lineHeight = token.lineHeightSp.sp,
        letterSpacing = 0.sp,
    )
    return Typography(
        displayLarge = style(T.displayLarge),
        displayMedium = style(T.displayLarge),
        displaySmall = style(T.displayLarge),
        headlineLarge = style(T.headlineLarge),
        headlineMedium = style(T.headlineMedium),
        headlineSmall = style(T.headlineSmall),
        titleLarge = style(T.titleLarge),
        titleMedium = style(T.titleMedium),
        titleSmall = style(T.titleSmall),
        bodyLarge = style(T.bodyMedium),
        bodyMedium = style(T.bodyMedium),
        bodySmall = style(T.bodySmall),
        labelLarge = style(T.labelLarge),
        labelMedium = style(T.labelMedium),
        labelSmall = style(T.labelSmall),
    )
}

/** 把用户选择的主题模式与系统深浅色合成为实际是否使用深色配色。 */
fun ThemeMode.useDarkColors(systemInDarkTheme: Boolean): Boolean = when (this) {
    ThemeMode.System -> systemInDarkTheme
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}
