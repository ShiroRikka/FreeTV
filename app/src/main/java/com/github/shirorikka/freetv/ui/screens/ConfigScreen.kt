package com.github.shirorikka.freetv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.ui.config.ConfigController
import com.github.shirorikka.freetv.ui.config.ConfigUiState

/**
 * 播放源配置页：查看/修改配置 URL、手动刷新、展示已加载的播放源数量与列表；
 * 从未成功加载且拉取失败时显示错误引导与重试入口。
 */
@Composable
fun ConfigScreen(controller: ConfigController) {
    val state by controller.state.collectAsState()
    // 用户正在编辑时（dirty），异步加载完成不得覆盖输入框内容
    var urlText by rememberSaveable { mutableStateOf("") }
    var urlDirty by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.url) {
        if (!urlDirty) urlText = state.url
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.screen_config_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )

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

        ConfigStatusBody(state, onRetry = controller::refresh)
    }
}

@Composable
private fun ColumnScope.ConfigStatusBody(state: ConfigUiState, onRetry: () -> Unit) {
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
            Text(
                text = buildString {
                    append(stringResource(R.string.config_sources_count, config.sources.size))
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
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(config.sources, key = { it.api }) { source ->
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = source.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = source.api,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 错误引导 + 重试入口：配置页与全局横幅共用。 */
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