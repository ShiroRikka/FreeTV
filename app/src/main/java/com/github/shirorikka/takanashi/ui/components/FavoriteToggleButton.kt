package com.github.shirorikka.takanashi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.shirorikka.takanashi.R

/** 已收藏爱心的强调色（暖红）：与未收藏的空心图标一眼区分。 */
val FavoriteActiveColor = Color(0xFFFF5A6E)

/**
 * 收藏/取消收藏切换按钮（issue #29）：
 * - 已收藏显示实心暖红爱心，未收藏显示空心爱心；
 * - contentDescription 随状态在“收藏/取消收藏”间切换；
 * - [onScrim] 为 true 时在图标后叠加半透明深色圆底，叠在封面/头图上仍清晰可见。
 */
@Composable
fun FavoriteToggleButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    inactiveTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onScrim: Boolean = false,
) {
    val alpha = if (enabled) 1f else 0.38f
    val appearance = if (onScrim) {
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
    } else {
        Modifier.size(40.dp)
    }
    IconButton(
        onClick = onToggle,
        enabled = enabled,
        modifier = modifier.then(appearance),
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = stringResource(
                if (isFavorite) R.string.favorite_remove else R.string.favorite_add,
            ),
            tint = (if (isFavorite) FavoriteActiveColor else inactiveTint).copy(alpha = alpha),
            modifier = Modifier.size(22.dp),
        )
    }
}
