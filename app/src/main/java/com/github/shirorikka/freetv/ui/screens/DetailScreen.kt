package com.github.shirorikka.freetv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.data.detail.Episode
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.ui.detail.DetailController

/**
 * 详情页：封面、简介、线路 Tab 与当前线路的集数网格（见 GLOSSARY.md「线路」「集」）。
 * 点选任意一集即回调 [onPlayEpisode]（携带全部线路与选中下标）进入播放。
 */
@Composable
fun DetailScreen(
    controller: DetailController,
    onPlayEpisode: (lines: List<PlayLine>, lineIndex: Int, episodeIndex: Int) -> Unit,
    onRetry: () -> Unit,
) {
    val state by controller.state.collectAsState()

    when {
        state.loading -> CenteredHint {
            CircularProgressIndicator()
            Text(
                text = stringResource(R.string.detail_loading),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        state.error -> CenteredHint {
            Text(
                text = stringResource(R.string.detail_error_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = stringResource(R.string.detail_error_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            Button(onClick = onRetry) { Text(stringResource(R.string.config_retry)) }
        }

        state.detail == null -> CenteredHint {
            Text(
                text = stringResource(R.string.detail_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        else -> {
            val detail = state.detail ?: return@DetailScreen
            val selectedLine = state.selectedLine
            // 整页单一滚动容器：简介再长也不会把线路 Tab 与集数网格挤出屏幕
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = detail.posterUrl,
                        contentDescription = detail.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth(0.45f)
                            .aspectRatio(2f / 3f)
                            .align(Alignment.CenterHorizontally)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    val meta = listOfNotNull(detail.year, detail.category, detail.remarks)
                        .joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    detail.synopsis?.let { synopsis ->
                        Text(
                            text = synopsis,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (detail.lines.isEmpty() || selectedLine == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.detail_no_playable_lines),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LineTabs(
                        lines = detail.lines,
                        selectedIndex = state.selectedLineIndex,
                        onSelect = controller::selectLine,
                    )
                    EpisodeGrid(
                        line = selectedLine,
                        selectedIndex = state.selectedEpisodeIndex,
                        onSelect = { index -> onPlayEpisode(detail.lines, state.selectedLineIndex, index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LineTabs(
    lines: List<PlayLine>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    // 线路数量可能很多（同一影片常有多条采集线路），Tab 行横向滚动
    PrimaryScrollableTabRow(
        selectedTabIndex = selectedIndex,
        edgePadding = 16.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        lines.forEachIndexed { index, line ->
            Tab(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                text = {
                    Text(
                        text = line.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                },
            )
        }
    }
}

/**
 * 集数网格。用 [FlowRow] 而非 LazyVerticalGrid：详情页整体在一个
 * verticalScroll 容器内，嵌套可滚动列表会因高度无界而塌成 0dp。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeGrid(
    line: PlayLine,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 4,
    ) {
        line.episodes.forEachIndexed { index, episode ->
            EpisodeCell(
                episode = episode,
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
            )
        }
    }
}

@Composable
private fun RowScope.EpisodeCell(
    episode: Episode,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .weight(1f)
            .height(44.dp)
            .clip(MaterialTheme.shapes.small)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = episode.name,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CenteredHint(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
    }
}