package com.github.shirorikka.freetv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.github.shirorikka.freetv.data.user.ThemeMode
import com.github.shirorikka.freetv.data.user.UserData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FreeTV 主题的配色契约：浅色/深色两套 ColorScheme 都使用品牌主色 #22C55E，
 * 并且背景与前景各自适配对应明暗模式。
 */
class ThemeTest {

    private val brandGreen = Color(0xFF22C55E)

    @Test
    fun lightSchemeUsesBrandPrimary() {
        assertEquals(brandGreen, FreeTVLightColorScheme.primary)
    }

    @Test
    fun darkSchemeUsesBrandPrimary() {
        assertEquals(brandGreen, FreeTVDarkColorScheme.primary)
    }

    @Test
    fun lightAndDarkSchemesUseModeAppropriateBackgrounds() {
        assertTrue(FreeTVLightColorScheme.background.luminance() > 0.7f)
        assertTrue(FreeTVDarkColorScheme.background.luminance() < 0.1f)
    }

    @Test
    fun textColorsContrastWithTheirBackgroundsInBothModes() {
        assertTrue(FreeTVLightColorScheme.onBackground.luminance() < 0.2f)
        assertTrue(FreeTVDarkColorScheme.onBackground.luminance() > 0.7f)
        assertTrue(FreeTVLightColorScheme.onPrimary.luminance() < FreeTVLightColorScheme.primary.luminance())
        assertTrue(FreeTVDarkColorScheme.onPrimary.luminance() < FreeTVDarkColorScheme.primary.luminance())
    }

    @Test
    fun darkSchemeIsNotTheSameAsLightScheme() {
        assertTrue(FreeTVLightColorScheme.surface != FreeTVDarkColorScheme.surface)
        assertTrue(FreeTVLightColorScheme.onSurfaceVariant != FreeTVDarkColorScheme.onSurfaceVariant)
    }

    /** 首次启动默认主题为跟随系统：系统深浅色决定实际配色。 */
    @Test
    fun defaultThemeModeFollowsSystemDarkness() {
        assertEquals(ThemeMode.System, UserData().themeMode)
        assertFalse(ThemeMode.System.useDarkColors(systemInDarkTheme = false))
        assertTrue(ThemeMode.System.useDarkColors(systemInDarkTheme = true))
    }

    /** 手动浅色/深色覆盖系统深浅色。 */
    @Test
    fun lightAndDarkModesOverrideSystemDarkness() {
        assertFalse(ThemeMode.Light.useDarkColors(systemInDarkTheme = true))
        assertTrue(ThemeMode.Dark.useDarkColors(systemInDarkTheme = false))
    }
}
