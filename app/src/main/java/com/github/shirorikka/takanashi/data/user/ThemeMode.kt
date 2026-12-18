package com.github.shirorikka.takanashi.data.user

/**
 * 主题模式偏好：跟随系统（默认）、固定浅色、固定深色。
 * 持久化为枚举名（JSON 字符串），不要重命名已有枚举值，否则旧数据无法识别。
 */
enum class ThemeMode {
    System,
    Light,
    Dark,
}
