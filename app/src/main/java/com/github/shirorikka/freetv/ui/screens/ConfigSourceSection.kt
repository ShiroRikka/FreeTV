package com.github.shirorikka.freetv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.config.ConfigUiState
import com.github.shirorikka.freetv.ui.config.SourceSettingItem
import com.github.shirorikka.freetv.ui.config.SourceSettingsController
import com.github.shirorikka.freetv.ui.config.SourceSettingsUiState

/**
 * “我的 > 播放源”区块：查看/修改配置 URL、手动刷新、错误重试，
 * 以及按用户保存顺序排列的播放源管理列表（issue #27）：
 * - 顶部显示已启用/总播放源数量；
 * - 每个播放源一行：名称与 api、启用/禁用 Switch、上移/下移按钮；
 * - 禁用行弱化展示并标注“已禁用”；禁用源不参与搜索、不出现在过滤条；
 * - 刷新后已有源的启用与排序保持、新源默认启用、已移除源的旧记录被忽略。
 * 区块按内容自然撑开（列表直接铺开、不再嵌套懒加载列表），可放进“我的”页的滚动容器。
 */
@Composable
fun ConfigSourceSection(
    controller: ConfigController,
    sourceSettingsController: SourceSettingsController,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsState()
    val settingsState by sourceSettingsController.state.collectAsState()
    // 用户正在编辑时（dirty），异步加载完成不得覆盖输入框内容
    var urlText by rememberSaveable { mutableStateOf("") }
    var urlDirty by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.url) {
        if (!urlDirty) urlText = state.url
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = urlText,
            onValueChange = {
                urlText = it
                urlDirty = true
            },
            label = { Text(stringResource(R.string.config_url_label)) },
            singleLine = true,
            enabled = !state.loading,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    urlDirty = false
                    controller.updateUrl(urlText)
                },
                enabled = !state.loading &&
                    urlText.isNotBlank() &&
                    urlText.trim() != state.url.trim(),
            ) {
                Text(stringResource(R.string.config_save_url))
            }
            Button(
                onClick = { controller.refresh() },
                enabled = !state.loading,
            ) {
                Text(stringResource(R.string.config_refresh))
            }
        }

        ConfigStatusBody(
            state = state,
            sourceSettingsController = sourceSettingsController,
            settingsState = settingsState,
            onRetry = controller::refresh,
            onToggleSource = sourceSettingsController::toggleSource,
            onMoveSource = sourceSettingsController::moveSource,
        )
    }
}

@Composable
private fun ConfigStatusBody(
    state: ConfigUiState,
    sourceSettingsController: SourceSettingsController,
    settingsState: SourceSettingsUiState,
    onRetry: () -> Unit,
    onToggleSource: (api: String, enabled: Boolean) -> Unit,
    onMoveSource: (api: String, delta: Int) -> Unit,
) {
    when {
        state.loading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = stringResource(R.string.config_loading),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.error != null -> ConfigErrorGuidance(onRetry)

        state.config != null -> {
            val config = state.config
            // 以 settingsState 作为偏好变化的失效信号，按当前配置快照同步计算展示顺序，
            // 避免配置刚刷新时出现的短暂空列表或旧顺序。
            val current = remember(config.sources, settingsState) {
                sourceSettingsController.settingsFor(config.sources)
            }
            Text(
                text = buildString {
                    append(
                        stringResource(
                            R.string.config_sources_enabled_count,
                            current.enabledCount,
                            current.totalCount,
                        ),
                    )
                    if (state.fromCache) append(stringResource(R.string.config_from_cache))
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (config.sources.isEmpty()) {
                Text(
                    text = stringResource(R.string.config_empty_sources),
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                HorizontalDivider()
                Column {
                    current.items.forEach { item ->
                        SourceSettingRow(
                            item = item,
                            onToggle = { enabled -> onToggleSource(item.source.api, enabled) },
                            onMoveUp = { onMoveSource(item.source.api, -1) },
                            onMoveDown = { onMoveSource(item.source.api, 1) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 单个播放源管理行：名称、api、上移/下移（边界禁用）与启用 Switch。
 * 禁用行整体弱化（名称与 api 变淡并标注“已禁用”）。
 */
@Composable
private fun SourceSettingRow(
    item: SourceSettingItem,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val enabled = item.enabled
    val toggleDescription = stringResource(R.string.config_source_toggle, item.source.name)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 4.dp)
                .alpha(if (enabled) 1f else DISABLED_ROW_ALPHA),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.source.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.source.api,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!enabled) {
                Text(
                    text = stringResource(R.string.config_source_disabled),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onMoveUp, enabled = item.canMoveUp) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = stringResource(R.string.config_source_move_up, item.source.name),
            )
        }
        IconButton(onClick = onMoveDown, enabled = item.canMoveDown) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(R.string.config_source_move_down, item.source.name),
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics { contentDescription = toggleDescription },
        )
    }
}

private const val DISABLED_ROW_ALPHA = 0.55f

/** 错误引导 + 重试入口：播放源区块与全局横幅共用。 */
@Composable
fun ConfigErrorGuidance(onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.config_error_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = stringResource(R.string.config_error_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onRetry) {
            Text(stringResource(R.string.config_retry))
        }
    }
}
