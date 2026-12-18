package com.github.shirorikka.takanashi.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.github.shirorikka.takanashi.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 2:3 影片封面（issue #22/#29 共用）：按 [PosterFallbackState] 的策略加载——
 * 主封面 [posterUrl] 加载失败时依次尝试 [fallbackPosterUrls]（聚合卡片的其他源封面），
 * 全部失败后延迟 2 秒重试主封面一次，仍失败或没有可用地址时显示占位图标。
 */
@Composable
fun PosterImage(
    posterUrl: String?,
    title: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    placeholderIconSize: Dp = 32.dp,
    fallbackPosterUrls: List<String> = emptyList(),
) {
    val state = remember(posterUrl, fallbackPosterUrls) {
        PosterFallbackState(
            posterUrl = posterUrl,
            fallbackPosterUrls = fallbackPosterUrls,
        )
    }
    var generation by remember(state) { mutableIntStateOf(0) }
    var gaveUp by remember(state) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val url = state.currentUrl

    if (url == null || gaveUp) {
        PosterPlaceholder(modifier, placeholderIconSize)
        return
    }

    key(generation) {
        SubcomposeAsyncImage(
            model = url,
            contentDescription = stringResource(R.string.search_poster_desc, title),
            contentScale = ContentScale.Crop,
            modifier = modifier,
            loading = { PosterPlaceholder(Modifier.fillMaxSize(), placeholderIconSize) },
            error = { PosterPlaceholder(Modifier.fillMaxSize(), placeholderIconSize) },
            onError = {
                when (val decision = state.onError()) {
                    is PosterErrorDecision.SwitchTo -> generation++
                    is PosterErrorDecision.RetryAfterDelay -> {
                        scope.launch {
                            delay(decision.delayMillis)
                            state.beginRetry()
                            generation++
                        }
                    }
                    PosterErrorDecision.ShowPlaceholder -> gaveUp = true
                }
            },
        )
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
