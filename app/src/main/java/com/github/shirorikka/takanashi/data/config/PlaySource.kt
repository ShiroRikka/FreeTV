package com.github.shirorikka.takanashi.data.config

/**
 * 一个播放源（见 GLOSSARY.md「播放源」）：由已安装规则派生，对外提供 CMS 搜索能力。
 *
 * @param ruleId 所属已安装规则的规则标识（身份键前缀）。
 * @param name 展示名称。
 * @param api 搜索接口地址（`api.php/provide/vod` 等 CMS 入口）。
 */
data class PlaySource(
    val ruleId: String,
    val name: String,
    val api: String,
)
