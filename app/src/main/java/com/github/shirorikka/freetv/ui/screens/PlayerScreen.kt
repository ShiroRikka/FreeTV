package com.github.shirorikka.freetv.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.data.cast.CastDevice
import com.github.shirorikka.freetv.ui.cast.ActiveCast
import com.github.shirorikka.freetv.ui.cast.CastController
import com.github.shirorikka.freetv.ui.cast.CastMode
import com.github.shirorikka.freetv.ui.cast.CastUiState
import com.github.shirorikka.freetv.ui.player.PlayerController
import com.github.shirorikka.freetv.ui.player.PlayerUiState

/**
 * 播放页：ExoPlayer 播放当前线路当前集的 m3u8/HLS 流。
 *
 * - 播放失败（403/超时/解码错误）时显示错误 + 一键"重试并切换线路"，
 *   点击后从下一条未失败线路重试（状态机见 [PlayerController]）；
 * - 全部线路失败时显示明确失败提示并提供返回按钮，用户不会困在错误页；
 * - 暂停/进度拖动由 PlayerView 自带控制器提供；音量/亮度为本页自绘滑杆；
 * - 顶栏"投屏"打开直投面板：发现局域网 DLNA 设备、选择后把当前线路地址推给
 *   电视（状态机见 [CastController]）。
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    controller: PlayerController,
    castController: CastController,
    onBack: () -> Unit,
) {
    val state by controller.state.collectAsState()
    val cast by castController.state.collectAsState()
    val context = LocalContext.current
    // 中转投屏的前台服务通知在 Android 13+ 需要通知权限；拒绝只影响通知可见性
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 拒绝通知权限不影响中转投屏本身 */ }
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
        PlayerHeader(
            state = state,
            onBack = onBack,
            onCast = castController::open,
            // 没有可播的集就没有可投的内容，不给出无效入口
            showCast = state.canPlay,
        )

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

        // 投屏面板展开时可能比剩余空间更高：单独放进可滚动区域占满剩余高度，
        // 不把面板塞进视频区（视频区要保持 16:9），也不影响下方滑杆的拖动
        if (cast.visible) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (cast.sheetVisible) {
                    CastPanel(
                        cast = cast,
                        onModeSelect = { mode ->
                            if (mode == CastMode.Relay &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            castController.selectMode(mode)
                        },
                        onSelect = castController::castTo,
                        onRediscover = castController::open,
                        onClose = castController::close,
                        onStop = castController::stop,
                    )
                } else {
                    cast.active?.let { active ->
                        CastStatusBar(
                            active = active,
                            needsRecast = cast.needsRecast,
                            onRecast = castController::open,
                            onStop = castController::stop,
                        )
                    }
                }
            }
        }

        if (state.canPlay && !state.allLinesFailed && !cast.sheetVisible) {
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
private fun PlayerHeader(
    state: PlayerUiState,
    onBack: () -> Unit,
    onCast: () -> Unit,
    showCast: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onBack) { Text(stringResource(R.string.player_back)) }
        Column(modifier = Modifier.weight(1f)) {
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
        if (showCast) {
            Button(onClick = onCast) { Text(stringResource(R.string.cast_title)) }
        }
    }
}

/**
 * 投屏面板：投屏方式（直投 / 中转投屏）、发现中 / 未发现设备 / 设备列表。
 * 未发现设备时给明确提示与重试入口，而不是一个空白列表；中转模式明示
 * "手机须留在局域网且保持前台"。
 */
@Composable
private fun CastPanel(
    cast: CastUiState,
    onModeSelect: (CastMode) -> Unit,
    onSelect: (CastDevice) -> Unit,
    onRediscover: () -> Unit,
    onClose: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        modifier = Modifier.card(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.cast_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onClose) { Text(stringResource(R.string.cast_close)) }
        }

        Text(
            text = stringResource(R.string.cast_mode_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CastMode.entries.forEach { mode ->
                FilterChip(
                    selected = cast.mode == mode,
                    onClick = { onModeSelect(mode) },
                    enabled = !cast.casting,
                    label = { Text(stringResource(mode.labelRes())) },
                )
            }
        }
        Text(
            text = stringResource(
                if (cast.mode == CastMode.Relay) {
                    R.string.cast_relay_note
                } else {
                    R.string.cast_direct_note
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when {
            cast.discovering -> {
                CircularProgressIndicator()
                Text(
                    text = stringResource(R.string.cast_discovering),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            cast.noDevicesFound -> {
                Text(
                    text = stringResource(R.string.cast_no_devices_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.cast_no_devices_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onRediscover) {
                    Text(stringResource(R.string.cast_retry_discovery))
                }
            }

            else -> Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                cast.devices.forEach { device ->
                    CastDeviceRow(
                        device = device,
                        casting = cast.castingTo == device,
                        onClick = { onSelect(device) },
                    )
                }
            }
        }

        when {
            cast.relayUnavailable -> Text(
                text = stringResource(R.string.cast_relay_unavailable_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )

            cast.castFailed -> Text(
                text = stringResource(R.string.cast_failed_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (cast.castConnected) {
            Button(onClick = onStop) { Text(stringResource(R.string.cast_stop)) }
        }
    }
}

private fun CastMode.labelRes(): Int = when (this) {
    CastMode.Direct -> R.string.cast_mode_direct
    CastMode.Relay -> R.string.cast_mode_relay
}

@Composable
private fun CastDeviceRow(
    device: CastDevice,
    casting: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = !casting, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = if (casting) {
                stringResource(R.string.cast_casting_to, device.name)
            } else {
                stringResource(R.string.cast_cast_to, device.name)
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = device.address,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 已投出时的状态条：显示目标设备；线路切换后提示电视上还是旧线路，
 * 提供"重新投屏"（推新线路地址）与"停止投屏"。
 */
@Composable
private fun CastStatusBar(
    active: ActiveCast,
    needsRecast: Boolean,
    onRecast: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        modifier = Modifier.card(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                if (active.mode == CastMode.Relay) {
                    R.string.cast_relay_status
                } else {
                    R.string.cast_status
                },
                active.device.name,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (active.mode == CastMode.Relay) {
            Text(
                text = stringResource(R.string.cast_relay_active_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (needsRecast) {
            Text(
                text = stringResource(R.string.cast_stale_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (needsRecast) {
                Button(onClick = onRecast) { Text(stringResource(R.string.cast_recast)) }
            }
            Button(onClick = onStop) { Text(stringResource(R.string.cast_stop)) }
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
        modifier = Modifier.card(horizontal = 24.dp, vertical = 16.dp),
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

/** 播放页侧栏卡片的统一外观：整宽圆角卡片 + surface 背景 + 16dp 内边距。 */
@Composable
private fun Modifier.card(horizontal: Dp, vertical: Dp): Modifier = this
    .fillMaxWidth()
    .padding(horizontal = horizontal, vertical = vertical)
    .clip(RoundedCornerShape(8.dp))
    .background(MaterialTheme.colorScheme.surface)
    .padding(16.dp)

/** 屏幕亮度最低不透全黑，保留可见性。 */
private const val MIN_BRIGHTNESS = 0.05f

/** 系统未设置亮度覆盖时的滑杆初始值。 */
private const val DEFAULT_BRIGHTNESS = 1f

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}