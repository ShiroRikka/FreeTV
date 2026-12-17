package com.github.shirorikka.freetv.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.data.user.ThemeMode
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.config.SourceSettingsController
import com.github.shirorikka.freetv.ui.settings.AppInfo
import com.github.shirorikka.freetv.ui.settings.CacheClearResult
import com.github.shirorikka.freetv.ui.settings.SettingsController

/**
 * “我的”一级 Tab：主题模式三选一（跟随系统/浅色/深色，选择立即生效并持久化）、
 * “播放源”区块（配置 URL、刷新、错误重试，以及每个播放源的启用开关、
 * 上移/下移排序与已启用/总数展示）、图片缓存清理（含结果反馈）
 * 与关于（应用名、静态应用简介、版本）。整页纵向滚动，小屏下各区块也不会被挤出屏幕。
 */
@Composable
fun MineScreen(
    configController: ConfigController,
    sourceSettingsController: SourceSettingsController,
    settingsController: SettingsController,
    appInfo: AppInfo,
) {
    val themeMode by settingsController.themeMode.collectAsState()
    val cacheResult by settingsController.cacheClearResult.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.screen_mine_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        item {
            MineSection(title = stringResource(R.string.mine_theme_section)) {
                ThemeModeRow(
                    selected = themeMode,
                    onSelect = settingsController::setThemeMode,
                )
            }
        }
        item {
            MineSection(title = stringResource(R.string.mine_sources_section)) {
                ConfigSourceSection(
                    controller = configController,
                    sourceSettingsController = sourceSettingsController,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                )
            }
        }
        item {
            MineSection(title = stringResource(R.string.mine_cache_section)) {
                CacheSection(
                    result = cacheResult,
                    onClearCache = settingsController::clearCache,
                )
            }
        }
        item {
            MineSection(title = stringResource(R.string.mine_about_section)) {
                AboutSection(appInfo)
            }
        }
    }
}

@Composable
private fun MineSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            content()
        }
    }
}

@Composable
private fun ThemeModeRow(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    // 大字体/窄屏下三枚选项仍可横向滚动，不挤压换行
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ThemeMode.entries.forEach { mode ->
            FilterChip(
                selected = selected == mode,
                onClick = { onSelect(mode) },
                label = { Text(stringResource(mode.labelRes())) },
            )
        }
    }
}

@StringRes
private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.System -> R.string.mine_theme_system
    ThemeMode.Light -> R.string.mine_theme_light
    ThemeMode.Dark -> R.string.mine_theme_dark
}

@Composable
private fun CacheSection(
    result: CacheClearResult?,
    onClearCache: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onClearCache) {
            Text(stringResource(R.string.mine_cache_clear))
        }
        result?.let {
            Text(
                text = stringResource(
                    when (it) {
                        CacheClearResult.Cleared -> R.string.mine_cache_cleared
                        CacheClearResult.Failed -> R.string.mine_cache_failed
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (it == CacheClearResult.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun AboutSection(appInfo: AppInfo) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = appInfo.name,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.mine_about_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (appInfo.versionName.isNotBlank()) {
            Text(
                text = stringResource(
                    R.string.mine_about_version,
                    appInfo.versionName,
                    appInfo.versionCode,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
