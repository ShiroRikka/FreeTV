package com.github.shirorikka.takanashi.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.github.shirorikka.takanashi.data.user.SeedPreset

/**
 * Takanashi 主题色板：9 套种子预设 × 浅 / 深色静态色表（由种子色确定性派生 M3 风格 role）。
 * 默认种子为清爽绿 `#22C55E`；OLED 纯黑由深色方案派生。
 */
object TakanashiColorSchemes {

    val LIGHT_PRIMARY_DEFAULT: Color = Color(SeedPreset.DEFAULT.seedArgb)

    fun light(preset: SeedPreset): ColorScheme {
        val seed = preset.seedArgb
        val primary = seed
        val onPrimary = contrastOn(seed)
        val primaryContainer = mix(seed, WHITE, 0.80f)
        val onPrimaryContainer = mix(seed, BLACK, 0.70f)
        val secondary = mix(seed, GRAY_MID, 0.55f)
        val onSecondary = contrastOn(secondary)
        val secondaryContainer = mix(seed, WHITE, 0.84f)
        val onSecondaryContainer = mix(seed, BLACK, 0.65f)
        val tertiary = mix(seed, GREEN_ACCENT, 0.45f)
        val onTertiary = contrastOn(tertiary)
        val tertiaryContainer = mix(seed, WHITE, 0.78f)
        val onTertiaryContainer = mix(seed, BLACK, 0.72f)
        val background = mix(seed, WHITE, 0.955f)
        val onBackground = TEXT_LIGHT
        val surface = background
        val onSurface = TEXT_LIGHT
        val surfaceVariant = mix(seed, WHITE, 0.86f)
        val onSurfaceVariant = TEXT_VARIANT_LIGHT
        val outline = mix(seed, GRAY_MID, 0.80f)
        return lightColorScheme(
            primary = Color(primary),
            onPrimary = Color(onPrimary),
            primaryContainer = Color(primaryContainer),
            onPrimaryContainer = Color(onPrimaryContainer),
            secondary = Color(secondary),
            onSecondary = Color(onSecondary),
            secondaryContainer = Color(secondaryContainer),
            onSecondaryContainer = Color(onSecondaryContainer),
            tertiary = Color(tertiary),
            onTertiary = Color(onTertiary),
            tertiaryContainer = Color(tertiaryContainer),
            onTertiaryContainer = Color(onTertiaryContainer),
            error = Color(ERROR_LIGHT),
            onError = Color(WHITE),
            errorContainer = Color(ERROR_CONTAINER_LIGHT),
            onErrorContainer = Color(ERROR_ON_CONTAINER_LIGHT),
            background = Color(background),
            onBackground = Color(onBackground),
            surface = Color(surface),
            onSurface = Color(onSurface),
            surfaceVariant = Color(surfaceVariant),
            onSurfaceVariant = Color(onSurfaceVariant),
            surfaceContainerLowest = Color(mix(seed, WHITE, 0.975f)),
            surfaceContainerLow = Color(mix(seed, WHITE, 0.93f)),
            surfaceContainer = Color(mix(seed, WHITE, 0.91f)),
            surfaceContainerHigh = Color(mix(seed, WHITE, 0.885f)),
            surfaceContainerHighest = Color(mix(seed, WHITE, 0.86f)),
            surfaceDim = Color(mix(seed, WHITE, 0.87f)),
            surfaceBright = Color(mix(seed, WHITE, 0.97f)),
            surfaceTint = Color(primary),
            outline = Color(outline),
            outlineVariant = Color(mix(seed, WHITE, 0.72f)),
            inverseSurface = Color(mix(seed, BLACK, 0.80f)),
            inverseOnSurface = Color(mix(seed, WHITE, 0.90f)),
            inversePrimary = Color(mix(seed, WHITE, 0.30f)),
            scrim = Color(BLACK),
        )
    }

    fun dark(preset: SeedPreset): ColorScheme {
        val seed = preset.seedArgb
        val primary = mix(seed, WHITE, 0.30f)
        val onPrimary = mix(seed, BLACK, 0.85f)
        val primaryContainer = mix(seed, BLACK, 0.55f)
        val onPrimaryContainer = mix(seed, WHITE, 0.80f)
        val secondary = mix(seed, WHITE, 0.55f)
        val onSecondary = mix(seed, BLACK, 0.80f)
        val secondaryContainer = mix(seed, BLACK, 0.55f)
        val onSecondaryContainer = mix(seed, WHITE, 0.80f)
        val tertiary = mix(seed, WHITE, 0.40f)
        val onTertiary = mix(seed, BLACK, 0.82f)
        val tertiaryContainer = mix(seed, BLACK, 0.60f)
        val onTertiaryContainer = mix(seed, WHITE, 0.82f)
        val background = mix(seed, BLACK, 0.92f)
        val onBackground = TEXT_DARK
        val surface = background
        val onSurface = TEXT_DARK
        val surfaceVariant = mix(seed, BLACK, 0.75f)
        val onSurfaceVariant = TEXT_VARIANT_DARK
        val outline = mix(seed, WHITE, 0.45f)
        return darkColorScheme(
            primary = Color(primary),
            onPrimary = Color(onPrimary),
            primaryContainer = Color(primaryContainer),
            onPrimaryContainer = Color(onPrimaryContainer),
            secondary = Color(secondary),
            onSecondary = Color(onSecondary),
            secondaryContainer = Color(secondaryContainer),
            onSecondaryContainer = Color(onSecondaryContainer),
            tertiary = Color(tertiary),
            onTertiary = Color(onTertiary),
            tertiaryContainer = Color(tertiaryContainer),
            onTertiaryContainer = Color(onTertiaryContainer),
            error = Color(ERROR_DARK),
            onError = Color(ERROR_ON_DARK),
            errorContainer = Color(ERROR_CONTAINER_DARK),
            onErrorContainer = Color(ERROR_CONTAINER_ON_DARK),
            background = Color(background),
            onBackground = Color(onBackground),
            surface = Color(surface),
            onSurface = Color(onSurface),
            surfaceVariant = Color(surfaceVariant),
            onSurfaceVariant = Color(onSurfaceVariant),
            surfaceContainerLowest = Color(mix(seed, BLACK, 0.95f)),
            surfaceContainerLow = Color(mix(seed, BLACK, 0.90f)),
            surfaceContainer = Color(mix(seed, BLACK, 0.87f)),
            surfaceContainerHigh = Color(mix(seed, BLACK, 0.82f)),
            surfaceContainerHighest = Color(mix(seed, BLACK, 0.78f)),
            surfaceDim = Color(mix(seed, BLACK, 0.94f)),
            surfaceBright = Color(mix(seed, BLACK, 0.75f)),
            surfaceTint = Color(primary),
            outline = Color(outline),
            outlineVariant = Color(mix(seed, BLACK, 0.70f)),
            inverseSurface = Color(mix(seed, WHITE, 0.86f)),
            inverseOnSurface = Color(mix(seed, BLACK, 0.80f)),
            inversePrimary = Color(seed),
            scrim = Color(BLACK),
        )
    }

    /** OLED 纯黑派生：surface 与 background 纯黑、onSurface 纯白、onPrimary / onSecondary 黑。 */
    fun applyOled(scheme: ColorScheme): ColorScheme = scheme.copy(
        background = Color.Black,
        surface = Color.Black,
        onSurface = Color.White,
        onPrimary = Color.Black,
        onSecondary = Color.Black,
    )

    /**
     * 解析最终配色：
     * - 动态配色开启且提供系统动态方案时优先于种子预设；
     * - 深色且开启 OLED 时由深色方案派生纯黑。
     */
    fun resolve(
        darkTheme: Boolean,
        preset: SeedPreset,
        dynamicColor: Boolean,
        oledOptimized: Boolean,
        dynamicLight: ColorScheme? = null,
        dynamicDark: ColorScheme? = null,
    ): ColorScheme {
        val base = if (darkTheme) {
            if (dynamicColor && dynamicDark != null) dynamicDark else dark(preset)
        } else {
            if (dynamicColor && dynamicLight != null) dynamicLight else light(preset)
        }
        return if (darkTheme && oledOptimized) applyOled(base) else base
    }

    /** 色值混合（t=0 取 [a]，t=1 取 [b]），输入输出均为 ARGB。 */
    fun mix(a: Long, b: Long, t: Float): Long {
        val clamped = t.coerceIn(0f, 1f)
        fun channel(shift: Int): Long {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * clamped).toLong().coerceIn(0L, 255L)
        }
        return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun contrastOn(argb: Long): Long {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return if (luminance > 0.62) 0xFF10140F else WHITE
    }

    private const val WHITE = 0xFFFFFFFFL
    private const val BLACK = 0xFF000000L
    private const val GRAY_MID = 0xFF5F6360L
    private const val GREEN_ACCENT = 0xFF386A20L
    private const val TEXT_LIGHT = 0xFF191D17L
    private const val TEXT_VARIANT_LIGHT = 0xFF414941L
    private const val TEXT_DARK = 0xFFE0E4DCL
    private const val TEXT_VARIANT_DARK = 0xFFC1C9BEL
    private const val ERROR_LIGHT = 0xFFBA1A1AL
    private const val ERROR_CONTAINER_LIGHT = 0xFFFFDAD6L
    private const val ERROR_ON_CONTAINER_LIGHT = 0xFF410002L
    private const val ERROR_DARK = 0xFFFFB4ABL
    private const val ERROR_ON_DARK = 0xFF690005L
    private const val ERROR_CONTAINER_DARK = 0xFF93000AL
    private const val ERROR_CONTAINER_ON_DARK = 0xFFFFDAD6L
}
