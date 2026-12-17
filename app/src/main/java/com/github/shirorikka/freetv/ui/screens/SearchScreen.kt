package com.github.shirorikka.freetv.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.search.SearchMovie
import com.github.shirorikka.freetv.data.search.SourceSearchResult
import com.github.shirorikka.freetv.ui.search.SearchController
import com.github.shirorikka.freetv.ui.search.SearchUiState

/**
 * 聚合搜索页：输入关键词后对全部播放源并发搜索，结果按源分组展示，
 * 可按源过滤；搜索中显示进度（已返回 N/M 源）；单个源失败只标记该源；
 * 全部源无结果时给出明确提示。每条结果为带封面、片名、年份/备注与集数的
 * 海报卡片，封面缺失或加载失败显示占位图；点击影片即回调 [onOpenMovie] 进入详情页。
 */
@Composable
fun SearchScreen(
    controller: SearchController,
    onOpenMovie: (source: PlaySource, movie: SearchMovie) -> Unit,
) {
    val state by controller.state.collectAsState()
    var keywordText by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.screen_search_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )

        OutlinedTextField(
            value = keywordText,
            onValueChange = { keywordText = it },
            label = { Text(stringResource(R.string.search_keyword_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { controller.search(keywordText) },
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { controller.search(keywordText) },
            enabled = keywordText.isNotBlank() && !state.searching,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.search_action))
        }

        SearchBody(
            state = state,
            onSelectSource = controller::setSourceFilter,
            onOpenMovie = onOpenMovie,
        )
    }
}

@Composable
private fun ColumnScope.SearchBody(
    state: SearchUiState,
    onSelectSource: (PlaySource?) -> Unit,
    onOpenMovie: (source: PlaySource, movie: SearchMovie) -> Unit,
) {
    val aggregate = state.aggregate
    when {
        aggregate == null -> Unit // 尚未搜索：只显示输入区

        state.searching -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = stringResource(
                    R.string.search_progress,
                    aggregate.completed,
                    aggregate.total,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        aggregate.groups.isEmpty() -> EmptySearchHint(R.string.search_no_sources)

        aggregate.groups.all { it.failed } -> EmptySearchHint(R.string.search_all_failed)

        aggregate.groups.filter { !it.failed }.all { it.movies.isEmpty() } ->
            EmptySearchHint(R.string.search_no_results)

        else -> {
            SourceFilterRow(
                groups = aggregate.groups,
                selected = state.sourceFilter,
                onSelect = onSelectSource,
            )
            val visible = aggregate.groups
                .filter { !it.failed && it.movies.isNotEmpty() }
                .filter { state.sourceFilter == null || it.source == state.sourceFilter }
            if (visible.isEmpty()) {
                // 过滤到了无结果/失败的源：给出明确提示而非空白
                val group = aggregate.groups.firstOrNull { it.source == state.sourceFilter }
                EmptySearchHint(
                    if (group?.failed == true) R.string.search_group_failed
                    else R.string.search_no_results,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(visible) { group ->
                        SourceResultGroup(group, onOpenMovie)
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceFilterRow(
    groups: List<SourceSearchResult>,
    selected: PlaySource?,
    onSelect: (PlaySource?) -> Unit,
) {
    // 播放源配置常见几十项，过滤条横向滚动避免挤压/溢出
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.search_filter_all)) },
        )
        groups.forEach { group ->
            FilterChip(
                selected = selected == group.source,
                onClick = { onSelect(group.source) },
                label = { Text(group.source.name) },
            )
        }
    }
}

@Composable
private fun SourceResultGroup(
    group: SourceSearchResult,
    onOpenMovie: (source: PlaySource, movie: SearchMovie) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = group.source.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.search_group_count, group.movies.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            group.movies.forEach { movie ->
                MoviePosterCard(
                    movie = movie,
                    onClick = { onOpenMovie(group.source, movie) },
                )
            }
        }
    }
}

/** 单部影片的海报卡片：封面（缺失/失败显示占位图）、片名、年份/备注、集数。 */
@Composable
private fun MoviePosterCard(
    movie: SearchMovie,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = movie.hasDetail, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PosterThumb(movie)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = movie.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (movie.hasDetail) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(movie.year, movie.remarks).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.search_episode_count, movie.episodeCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                if (!movie.hasDetail) {
                    // 无 vod_id 无法拉详情：明确告知而非静默无响应
                    Text(
                        text = stringResource(R.string.search_movie_no_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 2:3 封面缩略图；无封面或 Coil 加载失败时显示占位图标而非空白。 */
@Composable
private fun PosterThumb(movie: SearchMovie) {
    val posterModifier = Modifier
        .width(64.dp)
        .aspectRatio(2f / 3f)
        .clip(MaterialTheme.shapes.small)
        .background(MaterialTheme.colorScheme.surfaceVariant)
    if (movie.posterUrl != null) {
        SubcomposeAsyncImage(
            model = movie.posterUrl,
            contentDescription = stringResource(R.string.search_poster_desc, movie.title),
            contentScale = ContentScale.Crop,
            modifier = posterModifier,
            loading = { PosterPlaceholder(Modifier.fillMaxSize()) },
            error = { PosterPlaceholder(Modifier.fillMaxSize()) },
        )
    } else {
        PosterPlaceholder(posterModifier)
    }
}

@Composable
private fun PosterPlaceholder(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_poster_placeholder),
            contentDescription = stringResource(R.string.search_poster_placeholder_desc),
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun EmptySearchHint(messageRes: Int) {
    Text(
        text = stringResource(messageRes),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
