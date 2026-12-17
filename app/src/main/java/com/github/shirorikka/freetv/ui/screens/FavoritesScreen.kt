package com.github.shirorikka.freetv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.data.config.PlaySource
import com.github.shirorikka.freetv.data.user.Favorite
import com.github.shirorikka.freetv.ui.components.FavoriteToggleButton
import com.github.shirorikka.freetv.ui.components.PosterImage
import com.github.shirorikka.freetv.ui.favorites.FavoritesController
import com.github.shirorikka.freetv.ui.favorites.resolveFavoriteSource
import kotlinx.coroutines.launch

/** 收藏页分段（issue #29 收藏；历史分段由后续票填充内容）。 */
private enum class FavoritesSegment(val labelRes: Int) {
    Favorites(R.string.favorites_segment_favorites),
    History(R.string.favorites_segment_history),
}

/**
 * “收藏”一级 Tab（issue #29）：分段切换“收藏 / 历史”，收藏分段展示按保存时间倒序的
 * 圆角海报卡片网格（封面占位、片名、年份/备注）。
 *
 * - 点击卡片：按收藏的源 api 在当前播放源配置中解析来源（[resolveFavoriteSource]），
 *   解析成功经 [onOpenFavorite] 进入该源详情（仅主源，不携带同片其他源候选）；
 *   来源已不在配置中时以 Snackbar 温和提示、不崩溃也不跳转；
 * - 卡片右上角爱心按钮移除收藏，收藏列表立即更新（空态随之出现）；
 * - 空态展示说明与收藏入口提示；历史分段暂为占位文案（后续票接入）。
 */
@Composable
fun FavoritesScreen(
    favoritesController: FavoritesController,
    sources: List<PlaySource>,
    onOpenFavorite: (PlaySource, Favorite) -> Unit,
) {
    val favorites by favoritesController.favorites.collectAsState()
    var segment by rememberSaveable { mutableStateOf(FavoritesSegment.Favorites) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val sourceMissingHint = stringResource(R.string.favorite_source_missing)

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.screen_favorites_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            FavoritesSegmentTabs(
                selected = segment,
                onSelect = { segment = it },
            )
            when (segment) {
                FavoritesSegment.Favorites -> FavoritesSection(
                    favorites = favorites,
                    onOpen = { favorite ->
                        val source = resolveFavoriteSource(sources, favorite)
                        if (source == null) {
                            scope.launch { snackbarHostState.showSnackbar(sourceMissingHint) }
                        } else {
                            onOpenFavorite(source, favorite)
                        }
                    },
                    onRemove = { favorite ->
                        favoritesController.removeFavorite(favorite.sourceApi, favorite.vodId)
                    },
                )

                FavoritesSegment.History -> HistoryPlaceholder()
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/** 分段切换条：收藏（默认）/ 历史。 */
@Composable
private fun FavoritesSegmentTabs(
    selected: FavoritesSegment,
    onSelect: (FavoritesSegment) -> Unit,
) {
    PrimaryTabRow(
        selectedTabIndex = selected.ordinal,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        FavoritesSegment.entries.forEach { item ->
            val isSelected = item == selected
            Tab(
                selected = isSelected,
                onClick = { onSelect(item) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = {
                    Text(
                        text = stringResource(item.labelRes),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                    )
                },
            )
        }
    }
}

@Composable
private fun ColumnScope.FavoritesSection(
    favorites: List<Favorite>,
    onOpen: (Favorite) -> Unit,
    onRemove: (Favorite) -> Unit,
) {
    if (favorites.isEmpty()) {
        EmptyFavoritesHint(modifier = Modifier.weight(1f))
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(
            items = favorites,
            key = { favorite -> "${favorite.sourceApi}\u0000${favorite.vodId}" },
        ) { favorite ->
            FavoriteMovieCard(
                favorite = favorite,
                onClick = { onOpen(favorite) },
                onRemove = { onRemove(favorite) },
            )
        }
    }
}

/** 收藏海报卡片：2:3 封面（含占位图）、右上角移除收藏按钮、片名与年份/备注。 */
@Composable
private fun FavoriteMovieCard(
    favorite: Favorite,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                PosterImage(posterUrl = favorite.posterUrl, title = favorite.title)
                FavoriteToggleButton(
                    isFavorite = true,
                    onToggle = onRemove,
                    onScrim = true,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = favorite.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(favorite.year, favorite.remarks).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 收藏为空时的友好空态：图标 + 文案 + 收藏入口提示。 */
@Composable
private fun EmptyFavoritesHint(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = stringResource(R.string.favorites_empty),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.favorites_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 历史分段占位（issue #36 接入播放/搜索历史）。 */
@Composable
private fun ColumnScope.HistoryPlaceholder() {
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.history_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
