package com.github.shirorikka.takanashi.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * 设计令牌（#63 原型）：圆角、形状、动效、按压缩放与面板时长。
 */
object TakanashiTokens {
    const val CORNER_XS = 8
    const val CORNER_SM = 12
    const val CORNER_MD = 16
    const val CORNER_LG = 20
    const val CARD_CORNER = 28
    const val ONBOARDING_CARD_CORNER = 32
    const val POSTER_CORNER = 16
    const val INPUT_CORNER = 16
    const val EPISODE_CELL_CORNER = 14
    const val HERO_TILE_TOP_CORNER = 28
    const val HERO_TILE_BOTTOM_CORNER = 62
    const val RULE_CARD_SELECTED_CORNER = 20
    const val PANEL_TOP_CORNER = 28
    const val PANEL_MAX_HEIGHT_FRACTION = 0.8f
    const val LANDSCAPE_SIDEBAR_WIDTH_DP = 360
    const val WIDE_LAYOUT_MIN_WIDTH_DP = 600
    const val CONTENT_PANEL_CORNER_DP = 16

    const val PRESS_SCALE = 0.97f
    const val PANEL_OPEN_DURATION_MS = 250
    const val PANEL_CLOSE_DURATION_MS = 200

    /** 按压（<1）与恢复（1.0）的弹簧规格。 */
    val SPRING_SPATIAL = SpringSpec(stiffness = 380f, dampingRatio = 0.8f)
    val SPRING_FAST = SpringSpec(stiffness = 800f, dampingRatio = 0.6f)
    val SPRING_EFFECTS = SpringSpec(stiffness = 1600f, dampingRatio = 1.0f)

    /** 卡片圆角：28；规则卡选中圆角 28→20。 */
    fun ruleCardCorner(selected: Boolean): Int =
        if (selected) RULE_CARD_SELECTED_CORNER else CARD_CORNER

    data class SpringSpec(
        val stiffness: Float,
        val dampingRatio: Float,
    )
}

/** 字号令牌（字号 / 行高 / 字重）。 */
object TakanashiTypeTokens {
    data class TextToken(val sizeSp: Float, val lineHeightSp: Float, val weight: Int)

    val displayLarge = TextToken(28f, 36f, 800)
    val headlineLarge = TextToken(26f, 32f, 800)
    val headlineMedium = TextToken(24f, 30f, 800)
    val headlineSmall = TextToken(20f, 26f, 700)
    val titleLarge = TextToken(17f, 24f, 800)
    val titleMedium = TextToken(15f, 22f, 700)
    val titleSmall = TextToken(14f, 20f, 700)
    val bodyMedium = TextToken(13f, 20f, 400)
    val bodySmall = TextToken(11.5f, 16f, 400)
    val labelLarge = TextToken(13f, 18f, 500)
    val labelMedium = TextToken(11.5f, 16f, 500)
    val labelSmall = TextToken(10.5f, 14f, 500)
}

/** M3 圆角层级：8 / 12 / 16 / 20，额外大圆角 28（卡片）。 */
val TakanashiShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(TakanashiTokens.CORNER_XS.dp),
    small = RoundedCornerShape(TakanashiTokens.CORNER_SM.dp),
    medium = RoundedCornerShape(TakanashiTokens.CORNER_MD.dp),
    large = RoundedCornerShape(TakanashiTokens.CORNER_LG.dp),
    extraLarge = RoundedCornerShape(TakanashiTokens.CARD_CORNER.dp),
)
