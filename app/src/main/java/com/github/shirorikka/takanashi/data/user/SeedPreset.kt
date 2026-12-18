package com.github.shirorikka.takanashi.data.user

/** 9 套主题种子色预设（默认清爽绿）。 */
enum class SeedPreset(
    val id: String,
    val displayName: String,
    val seedArgb: Long,
) {
    FreshGreen("fresh-green", "清爽绿", 0xFF22C55E),
    Teal("teal", "青色", 0xFF009688),
    Blue("blue", "蓝色", 0xFF2196F3),
    Indigo("indigo", "靛蓝", 0xFF3F51B5),
    Violet("violet", "紫罗兰", 0xFF6750A4),
    Pink("pink", "粉色", 0xFFE91E63),
    Yellow("yellow", "黄色", 0xFFFFEB3B),
    Orange("orange", "橙色", 0xFFFF9800),
    DeepOrange("deep-orange", "深橙", 0xFFFF5722),
    ;

    companion object {
        val DEFAULT: SeedPreset = FreshGreen

        fun fromId(id: String?): SeedPreset =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
