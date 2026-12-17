package com.github.shirorikka.freetv.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.ui.player.PlayerController
import com.github.shirorikka.freetv.ui.player.PlayerUiState

/**
 * 播放页：ExoPlayer 播放当前线路当前集的 m3u8/HLS 流。
 *
 * - 播放失败（403/超时/解码错误）时显示错误 + 一键"重试并切换线路"，
 *   点击后从下一条未失败线路重试（状态机见 [PlayerController]）；
 * - 全部线路失败时显示明确失败提示并提供返回按钮，用户不会困在错误页；
 * - 暂停/进度拖动由 PlayerView 自带控制器提供；音量/亮度为本页自绘滑杆。
 */
@Composable
fun PlayerScreen(
    controller: PlayerController,
    onBack: () -> Unit,
) {
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }

    // 播放器只在组合存续期间存在：离开页面解绑并释放，避免后台占用解码器
    DisposableEffect(player) {
        controller.attach(player)
        onDispose {
            // 只解绑不重置状态：状态由下次 start() 覆盖，避免退出瞬间闪空
            controller.release()
            player.release()
        }
    }

    val activity = context.findActivity()
    var volume by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(volume) { player.volume = volume }

    // 进入时记住原有亮度覆盖值。BRIGHTNESS_OVERRIDE_NONE (-1f) 表示"跟随系统"，
    // 此时滑杆从系统默认值起算，不能把它当作亮度 0 写回窗口（否则一进播放页就黑屏）。
    val originalBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    var brightness by remember(activity) {
        mutableFloatStateOf(
            if (originalBrightness < 0f) DEFAULT_BRIGHTNESS else originalBrightness,
        )
    }
    // 只在用户真正拖动过滑杆后才写窗口，避免进入页面就改动屏幕亮度
    var brightnessTouched by remember(activity) { mutableStateOf(false) }
    LaunchedEffect(brightness, brightnessTouched) {
        if (!brightnessTouched) return@LaunchedEffect
        val window = activity?.window ?: return@LaunchedEffect
        val attributes = window.attributes
        attributes.screenBrightness = brightness.coerceIn(MIN_BRIGHTNESS, 1f)
        window.attributes = attributes
    }
    // 离开播放页恢复进入前的亮度设置（可能是"跟随系统"）
    DisposableEffect(activity) {
        onDispose {
            activity?.window?.let { window ->
                val attributes = window.attributes
                attributes.screenBrightness = originalBrightness
                window.attributes = attributes
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        PlayerHeader(state, onBack)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        this.player = player
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            when {
                // 全部线路失败：明确失败提示，用户不会困在错误页
                state.allLinesFailed -> AllLinesFailedOverlay(onBack)
                // 单条线路失败：错误 + 一键"重试并切换线路"
                state.showError -> PlaybackErrorOverlay(
                    onRetryAndSwitch = controller::retryAndSwitchLine,
                    onBack = onBack,
                )
            }
        }

        if (state.canPlay && !state.allLinesFailed) {
            AdjusterPanel(
                volume = volume,
                onVolumeChange = { volume = it },
                brightness = brightness,
                onBrightnessChange = {
                    brightnessTouched = true
                    brightness = it
                },
            )
        }
    }
}

@Composable
private fun PlayerHeader(state: PlayerUiState, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onBack) { Text(stringResource(R.string.player_back)) }
        Column {
            Text(
                text = state.currentEpisode?.name ?: stringResource(R.string.player_no_episode),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            state.currentLineName?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.LightGray,
                )
            }
        }
    }
}

@Composable
private fun PlaybackErrorOverlay(
    onRetryAndSwitch: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xCC000000))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.player_error_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Text(
                text = stringResource(R.string.player_error_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Color.LightGray,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRetryAndSwitch) {
                    Text(stringResource(R.string.player_retry_switch_line))
                }
                Button(onClick = onBack) { Text(stringResource(R.string.player_back)) }
            }
        }
    }
}

@Composable
private fun AllLinesFailedOverlay(onBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEE000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            Text(
                text = stringResource(R.string.player_all_lines_failed_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Text(
                text = stringResource(R.string.player_all_lines_failed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Color.LightGray,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onBack) { Text(stringResource(R.string.player_back)) }
        }
    }
}

@Composable
private fun AdjusterPanel(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    brightness: Float,
    onBrightnessChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.player_volume),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Slider(value = volume, onValueChange = onVolumeChange, valueRange = 0f..1f)

        Text(
            text = stringResource(R.string.player_brightness),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Slider(
            value = brightness.coerceAtLeast(MIN_BRIGHTNESS),
            onValueChange = onBrightnessChange,
            valueRange = MIN_BRIGHTNESS..1f,
        )
    }
}

/** 屏幕亮度最低不透全黑，保留可见性。 */
private const val MIN_BRIGHTNESS = 0.05f

/** 系统未设置亮度覆盖时的滑杆初始值。 */
private const val DEFAULT_BRIGHTNESS = 1f

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}