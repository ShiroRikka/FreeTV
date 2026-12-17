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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.github.shirorikka.freetv.data.search.SourceFailureReason
import com.github.shirorikka.freetv.data.search.SourceSearchResult
import com.github.shirorikka.freetv.ui.search.SearchController
import com.github.shirorikka.freetv.ui.search.SearchUiState

/**
 * 聚合搜索页：输入关键词后对全部播放源并发搜索，结果按源分组展示，
 * 可按源过滤；搜索中显示进度（已返回 N/M 源）；单个源失败只标记该源，
 * 在状态区汇总为“失败 N”，展开后列出失败源名称、原因类别与单源重试入口；
 * 全部源无结果/全部源失败/部分源失败时均有明确提示。每条结果为带封面、片名、
 * 年份/备注与集数的海报卡片，封面缺失或加载失败显示占位图；点击影片即回调
 * [onOpenMovie] 进入详情页。
 */
@Composable
fun SearchScreen(
    controller: SearchController,
    onOpenMovie: (source: PlaySource, movie: SearchMovie) -> Unit,
) {
    val state by controller.state.collectAsState()
    var keywordText by rememberSaveable { mutableStateOf("") }
    var failuresExpanded by rememberSaveable { mutableStateOf(false) }

    // 新搜索开始时收起失败面板；结果返回后若仍有失败源可再次展开
    LaunchedEffect(state.searching) {
        if (state.searching) failuresExpanded = false
    }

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
            failuresExpanded = failuresExpanded,
            onToggleFailures = { failuresExpanded = !failuresExpanded },
            onRetrySource = controller::retrySource,
            onSelectSource = controller::setSourceFilter,
            onOpenMovie = onOpenMovie,
        )
    }
}

@Composable
private fun ColumnScope.SearchBody(
    state: SearchUiState,
    failuresExpanded: Boolean,
    onToggleFailures: () -> Unit,
    onRetrySource: (PlaySource) -> Unit,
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

        else -> {
            val failed = state.failedSources
            val succeededWithMovies = aggregate.groups.filter { !it.failed && it.movies.isNotEmpty() }
            when {
                // 全部源失败：明确提示 + 失败列表（含原因与单源重试）
                aggregate.groups.all { it.failed } -> {
                    FailedSourcesSection(
                        failed = failed,
                        retrying = state.retryingSources,
                        expanded = failuresExpanded,
                        onToggle = onToggleFailures,
                        onRetry = onRetrySource,
                    )
                    EmptySearchHint(R.string.search_all_failed)
                }

                // 没有任何成功源返回影片（可能同时有失败源）
                succeededWithMovies.isEmpty() -> {
                    if (failed.isNotEmpty()) {
                        FailedSourcesSection(
                            failed = failed,
                            retrying = state.retryingSources,
                            expanded = failuresExpanded,
                            onToggle = onToggleFailures,
                            onRetry = onRetrySource,
                        )
                    }
                    EmptySearchHint(R.string.search_no_results)
                }

                // 部分源失败：失败汇总仍显示在状态区，成功源结果照常展示
                else -> {
                    if (failed.isNotEmpty()) {
                        FailedSourcesSection(
                            failed = failed,
                            retrying = state.retryingSources,
                            expanded = failuresExpanded,
                            onToggle = onToggleFailures,
                            onRetry = onRetrySource,
                        )
                    }
                    SourceFilterRow(
                        groups = succeededWithMovies,
                        selected = state.sourceFilter,
                        onSelect = onSelectSource,
                    )
                    val visible = succeededWithMovies
                        .filter { state.sourceFilter == null || it.source == state.sourceFilter }
                    if (visible.isEmpty()) {
                        // 过滤到了无结果的源：给出明确提示而非空白
                        EmptySearchHint(R.string.search_no_results)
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
    }
}

/**
 * 失败源状态区：汇总为“失败 N”筛选芯片，点按展开/收起失败源列表；
 * 每项展示源名称、失败原因类别与单源重试入口（重试中禁用并提示）。
 */
@Composable
private fun FailedSourcesSection(
    failed: List<SourceSearchResult>,
    retrying: Set<PlaySource>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRetry: (PlaySource) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = expanded,
            onClick = onToggle,
            label = { Text(stringResource(R.string.search_failed_count, failed.size)) },
            colors = FilterChipDefaults.filterChipColors(
                labelColor = MaterialTheme.colorScheme.error,
                selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
        )
        if (expanded) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    failed.forEach { group ->
                        FailedSourceRow(
                            group = group,
                            retrying = group.source in retrying,
                            onRetry = { onRetry(group.source) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FailedSourceRow(
    group: SourceSearchResult,
    retrying: Boolean,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = group.source.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            group.failureReason?.let { reason ->
                Text(
                    text = stringResource(reason.labelRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        TextButton(
            onClick = onRetry,
            enabled = !retrying,
        ) {
            Text(
                text = stringResource(
                    if (retrying) R.string.search_retry_source_in_progress
                    else R.string.search_retry_source,
                ),
            )
        }
    }
}

private fun SourceFailureReason.labelRes(): Int = when (this) {
    SourceFailureReason.Timeout -> R.string.search_failure_timeout
    SourceFailureReason.HttpError -> R.string.search_failure_http
    SourceFailureReason.ParseError -> R.string.search_failure_parse
    SourceFailureReason.NetworkError -> R.string.search_failure_network
}

@Composable
private fun SourceFilterRow(
    groups: List<SourceSearchResult>,
    selected: PlaySource?,
    onSelect: (PlaySource?) -> Unit,
) {
    // 播放源配置常见几十项，过滤条横向滚动避免挤压/溢出；失败源在失败面板中展示，不占过滤芯片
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
