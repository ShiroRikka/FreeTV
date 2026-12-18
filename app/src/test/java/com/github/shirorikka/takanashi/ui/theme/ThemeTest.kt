package com.github.shirorikka.takanashi.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.github.shirorikka.takanashi.data.user.SeedPreset
import com.github.shirorikka.takanashi.data.user.ThemeMode
import com.github.shirorikka.takanashi.data.user.UserData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {

    private val brandGreen = Color(0xFF22C55E)

    @Test
    fun defaultPresetIsFreshGreenWithNinePresets() {
        assertEquals(9, SeedPreset.entries.size)
        assertEquals("fresh-green", SeedPreset.DEFAULT.id)
        assertEquals(0xFF22C55EL, SeedPreset.DEFAULT.seedArgb)
        assertEquals(brandGreen, TakanashiColorSchemes.light(SeedPreset.DEFAULT).primary)
    }

    @Test
    fun allNinePresetsHaveDistinctSeedColors() {
        val seeds = SeedPreset.entries.map { it.seedArgb }
        assertEquals(9, seeds.distinct().size)
        assertEquals(
            listOf(
                0xFF22C55EL, 0xFF009688L, 0xFF2196F3L, 0xFF3F51B5L, 0xFF6750A4L,
                0xFFE91E63L, 0xFFFFEB3BL, 0xFFFF9800L, 0xFFFF5722L,
            ),
            seeds,
        )
    }

    @Test
    fun lightAndDarkSchemesUseModeAppropriateBackgrounds() {
        val light = TakanashiColorSchemes.light(SeedPreset.DEFAULT)
        val dark = TakanashiColorSchemes.dark(SeedPreset.DEFAULT)
        assertTrue(light.background.luminance() > 0.7f)
        assertTrue(dark.background.luminance() < 0.1f)
        assertTrue(light.onBackground.luminance() < 0.2f)
        assertTrue(dark.onBackground.luminance() > 0.7f)
        assertNotEquals(light.surface, dark.surface)
    }

    @Test
    fun oledDerivationMakesSurfaceAndBackgroundPureBlack() {
        val dark = TakanashiColorSchemes.dark(SeedPreset.Blue)
        val oled = TakanashiColorSchemes.applyOled(dark)
        assertEquals(Color.Black, oled.background)
        assertEquals(Color.Black, oled.surface)
        assertEquals(Color.White, oled.onSurface)
        assertEquals(Color.Black, oled.onPrimary)
        assertEquals(Color.Black, oled.onSecondary)
    }

    @Test
    fun dynamicColorTakesPrecedenceOverSeedPreset() {
        val dynamic = TakanashiColorSchemes.dark(SeedPreset.Pink)
        val resolved = TakanashiColorSchemes.resolve(
            darkTheme = false,
            preset = SeedPreset.Blue,
            dynamicColor = true,
            oledOptimized = false,
            dynamicLight = dynamic,
        )
        assertEquals(dynamic.primary, resolved.primary)
        val seedOnly = TakanashiColorSchemes.resolve(
            darkTheme = false,
            preset = SeedPreset.Blue,
            dynamicColor = false,
            oledOptimized = false,
            dynamicLight = dynamic,
        )
        assertEquals(TakanashiColorSchemes.light(SeedPreset.Blue).primary, seedOnly.primary)
    }

    @Test
    fun typographyAndShapeMotionTokensMatchSpec() {
        assertEquals(28f, TakanashiTypeTokens.displayLarge.sizeSp)
        assertEquals(36f, TakanashiTypeTokens.displayLarge.lineHeightSp)
        assertEquals(800, TakanashiTypeTokens.displayLarge.weight)
        assertEquals(11.5f, TakanashiTypeTokens.bodySmall.sizeSp)
        assertEquals(10.5f, TakanashiTypeTokens.labelSmall.sizeSp)
        assertEquals(28, TakanashiTokens.CARD_CORNER)
        assertEquals(32, TakanashiTokens.ONBOARDING_CARD_CORNER)
        assertEquals(20, TakanashiTokens.RULE_CARD_SELECTED_CORNER)
        assertEquals(28, TakanashiTokens.ruleCardCorner(selected = false))
        assertEquals(20, TakanashiTokens.ruleCardCorner(selected = true))
        assertEquals(0.97f, TakanashiTokens.PRESS_SCALE)
        assertEquals(380f, TakanashiTokens.SPRING_SPATIAL.stiffness)
        assertEquals(0.8f, TakanashiTokens.SPRING_SPATIAL.dampingRatio)
        assertEquals(800f, TakanashiTokens.SPRING_FAST.stiffness)
        assertEquals(1600f, TakanashiTokens.SPRING_EFFECTS.stiffness)
        assertEquals(250, TakanashiTokens.PANEL_OPEN_DURATION_MS)
        assertEquals(200, TakanashiTokens.PANEL_CLOSE_DURATION_MS)
    }

    @Test
    fun defaultThemeModeAndAppearanceDefaults() {
        val data = UserData()
        assertEquals(ThemeMode.System, data.themeMode)
        assertEquals("fresh-green", data.seedPresetId)
        assertFalse(data.dynamicColor)
        assertFalse(data.oledOptimized)
        assertFalse(data.useSystemFont)
        assertFalse(data.onboardingCompleted)
        assertFalse(ThemeMode.System.useDarkColors(systemInDarkTheme = false))
        assertTrue(ThemeMode.System.useDarkColors(systemInDarkTheme = true))
        assertFalse(ThemeMode.Light.useDarkColors(systemInDarkTheme = true))
        assertTrue(ThemeMode.Dark.useDarkColors(systemInDarkTheme = false))
    }

    @Test
    fun invalidSeedPresetFallsBackToDefault() {
        assertEquals(SeedPreset.DEFAULT, UserData(seedPresetId = "bogus").sanitized().seedPreset)
        assertEquals(SeedPreset.Blue.id, UserData(seedPresetId = "blue").sanitized().seedPreset.id)
    }
}
