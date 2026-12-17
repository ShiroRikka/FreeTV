package com.github.shirorikka.freetv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.shirorikka.freetv.R

/**
 * 空态占位页：骨架阶段只证明导航可达，业务内容由后续票填充。
 */
@Composable
fun PlaceholderScreen(titleRes: Int, hintRes: Int) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(hintRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
fun SearchScreen() = PlaceholderScreen(R.string.screen_search_title, R.string.screen_placeholder_hint)

@Composable
fun DetailScreen() = PlaceholderScreen(R.string.screen_detail_title, R.string.screen_placeholder_hint)

@Composable
fun PlayerScreen() = PlaceholderScreen(R.string.screen_player_title, R.string.screen_placeholder_hint)

@Composable
fun ConfigScreen() = PlaceholderScreen(R.string.screen_config_title, R.string.screen_placeholder_hint)