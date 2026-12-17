package com.github.shirorikka.freetv.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.github.shirorikka.freetv.R

/**
 * 2:3 影片封面（issue #22/#29 共用）：posterUrl 为 null/空白或 Coil 加载失败时
 * 显示占位图标而非空白。
 */
@Composable
fun PosterImage(
    posterUrl: String?,
    title: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    placeholderIconSize: Dp = 32.dp,
) {
    if (!posterUrl.isNullOrBlank()) {
        SubcomposeAsyncImage(
            model = posterUrl,
            contentDescription = stringResource(R.string.search_poster_desc, title),
            contentScale = ContentScale.Crop,
            modifier = modifier,
            loading = { PosterPlaceholder(Modifier.fillMaxSize(), placeholderIconSize) },
            error = { PosterPlaceholder(Modifier.fillMaxSize(), placeholderIconSize) },
        )
    } else {
        PosterPlaceholder(modifier, placeholderIconSize)
    }
}

/** 封面占位：居中海报图标。 */
@Composable
fun PosterPlaceholder(modifier: Modifier = Modifier, iconSize: Dp = 32.dp) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_poster_placeholder),
            contentDescription = stringResource(R.string.search_poster_placeholder_desc),
            modifier = Modifier.size(iconSize),
        )
    }
}
