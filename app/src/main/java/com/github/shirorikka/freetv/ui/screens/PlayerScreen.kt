package com.github.shirorikka.freetv.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.github.shirorikka.freetv.R
import com.github.shirorikka.freetv.data.cast.CastDevice
import com.github.shirorikka.freetv.data.user.UserData
import com.github.shirorikka.freetv.ui.cast.ActiveCast
import com.github.shirorikka.freetv.ui.cast.CastController
import com.github.shirorikka.freetv.ui.cast.CastMode
import com.github.shirorikka.freetv.ui.cast.CastUiState
import com.github.shirorikka.freetv.ui.player.PlayerController
import com.github.shirorikka.freetv.ui.player.PlayerLogic
import com.github.shirorikka.freetv.ui.player.PlayerUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 播放页：全屏沉浸式 ExoPlayer 画面 + 自绘 Compose 控制层。
 *
 * - ExoPlayer 只作为渲染表面（[PlayerView.useController] = false），所有控制由
 *   自绘控制层完成：播放/暂停、进度条拖动、倍速菜单（0.5X–2X，偏好持久化）、
 *   锁定/解锁、全屏横竖屏切换、投屏与设置入口；
 * - 单击画面显隐控制层，播放中 3.5 秒无操作自动隐藏；播放期间屏幕常亮；
 * - 播放失败（403/超时/解码错误）时显示错误 + 一键"重试并切换线路"，
 *   全部线路失败时显示明确失败提示并提供返回按钮，行为与既有逻辑一致；
 * - 顶栏"投屏"打开投屏面板（[CastPanel] / [CastStatusBar]），流程与既有投屏一致；
 * - 锁定状态只保留解锁与必要返回，系统返回键仍可离开播放页。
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
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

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

    // 进度刷新：控制层显示当前播放位置与总时长
    LaunchedEffect(player) {
        while (isActive) {
            controller.refreshProgress()
            delay(PROGRESS_REFRESH_MILLIS)
        }
    }

    val activity = context.findActivity()

    // 沉浸式全屏：进入播放页隐藏系统栏，离开时恢复
    DisposableEffect(activity) {
        val window = activity?.window
        val insetsController = window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).also { insets ->
                insets.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insets.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // 播放期间屏幕常亮；暂停/离开播放页时清除标记，避免耗电
    val isPlaying = state.isPlaying
    DisposableEffect(activity, isPlaying) {
        val window = activity?.window
        if (window != null) {
            if (isPlaying) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            if (isPlaying) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // 离开播放页恢复系统默认方向策略（Activity 处理配置变化不重建，旋转不打断播放）
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // 音量/亮度：沿用原有自绘滑杆；亮度只在用户拖动后写窗口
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

    // 控制层局部 UI 状态
    var speedMenuOpen by remember { mutableStateOf(false) }
    var settingsVisible by remember { mutableStateOf(false) }
    var seekingPositionMs by remember { mutableStateOf<Long?>(null) }
    // 每次交互递增：重置自动隐藏计时并显示控制层
    var interactionTick by remember { mutableIntStateOf(0) }
    val touch: () -> Unit = {
        interactionTick++
        controller.onUserInteraction()
    }

    // 3.5 秒无操作自动隐藏（仅播放中且未暂停、未出错、未锁定、菜单未展开时）
    LaunchedEffect(
        state.controlsVisible,
        state.isPlaying,
        state.locked,
        state.showError,
        state.allLinesFailed,
        cast.sheetVisible,
        speedMenuOpen,
        settingsVisible,
        interactionTick,
    ) {
        val shouldAutoHide = state.controlsVisible &&
            state.isPlaying &&
            !state.locked &&
            !state.showError &&
            !state.allLinesFailed &&
            !cast.sheetVisible &&
            !speedMenuOpen &&
            !settingsVisible
        if (!shouldAutoHide) return@LaunchedEffect
        delay(CONTROLS_AUTO_HIDE_MILLIS)
        speedMenuOpen = false
        seekingPositionMs = null
        controller.hideControls()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 视频渲染表面：禁用 PlayerView 内置控制，由下方 Compose 控制层接管
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    this.player = player
                }
            },
            update = { view -> if (view.player !== player) view.player = player },
            modifier = Modifier.fillMaxSize(),
        )

        // 单击画面显隐控制层（位于控件之下，不遮挡按钮/滑杆/面板）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    if (state.showError || state.allLinesFailed) return@clickable
                    speedMenuOpen = false
                    settingsVisible = false
                    interactionTick++
                    controller.toggleControls()
                },
        )

        // 缓冲指示（自定义控制层里显示，替代 PlayerView 内置缓冲圈）
        if (state.buffering && !state.showError && !state.allLinesFailed && !state.locked) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White,
            )
        }

        // 锁定状态：只保留解锁与必要返回
        if (state.locked) {
            LockedControls(
                onBack = onBack,
                onUnlock = {
                    interactionTick++
                    controller.toggleLock()
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(16.dp),
            )
        } else if (state.controlsVisible && !state.showError && !state.allLinesFailed) {
            PlayerTopBar(
                state = state,
                onBack = {
                    touch()
                    onBack()
                },
                onCast = {
                    touch()
                    castController.open()
                },
                onSettings = {
                    touch()
                    settingsVisible = !settingsVisible
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding(),
            )

            PlayerBottomBar(
                state = state,
                seekingPositionMs = seekingPositionMs,
                speedMenuOpen = speedMenuOpen,
                isLandscape = isLandscape,
                onTogglePlayPause = {
                    touch()
                    controller.togglePlayPause()
                },
                onSeekChange = { fraction ->
                    touch()
                    val duration = state.durationMs
                    seekingPositionMs = if (duration > 0L) {
                        (duration * fraction).toLong().coerceIn(0L, duration)
                    } else {
                        0L
                    }
                },
                onSeekFinished = {
                    seekingPositionMs?.let { controller.seekTo(it) }
                    seekingPositionMs = null
                    interactionTick++
                },
                onSpeedMenuOpen = {
                    touch()
                    speedMenuOpen = true
                },
                onSpeedMenuDismiss = { speedMenuOpen = false },
                onSpeedSelected = { speed ->
                    controller.setSpeed(speed)
                    speedMenuOpen = false
                    interactionTick++
                },
                onToggleOrientation = {
                    touch()
                    activity?.requestedOrientation = if (isLandscape) {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                },
                onLock = {
                    touch()
                    controller.toggleLock()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            )
        }

        // 投屏面板展开时悬浮在画面中央（可滚动，避免小屏被裁切）
        if (cast.visible && cast.sheetVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 88.dp, bottom = 144.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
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
                }
            }
        } else if (cast.visible) {
            cast.active?.let { active ->
                CastStatusBar(
                    active = active,
                    needsRecast = cast.needsRecast,
                    onRecast = castController::open,
                    onStop = castController::stop,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 136.dp),
                )
            }
        }

        // 设置面板：音量/亮度滑杆（后续票在此基础上追加自动下一集等开关）
        if (settingsVisible && !state.locked && !state.showError && !state.allLinesFailed) {
            SettingsPanel(
                volume = volume,
                onVolumeChange = {
                    touch()
                    volume = it
                },
                brightness = brightness,
                onBrightnessChange = {
                    touch()
                    brightnessTouched = true
                    brightness = it
                },
                onClose = {
                    touch()
                    settingsVisible = false
                },
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            )
        }

        // 播放失败/全部线路失败的覆盖层始终位于最上层，按钮可点击且文案与既有行为一致
        when {
            // 全部线路失败：明确失败提示，用户不会困在错误页
            state.allLinesFailed -> AllLinesFailedOverlay(onBack)
            // 单条线路失败：错误 + 一键"重试并切换线路"
            state.showError -> PlaybackErrorOverlay(
                onRetryAndSwitch = {
                    interactionTick++
                    controller.retryAndSwitchLine()
                },
                onBack = onBack,
            )
        }
    }
}

@Composable
private fun PlayerTopBar(
    state: PlayerUiState,
    onBack: () -> Unit,
    onCast: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(OVERLAY_BAR_COLOR)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onBack) { Text(stringResource(R.string.player_back)) }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.currentEpisode?.name ?: stringResource(R.string.player_no_episode),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            state.currentLineName?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.LightGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 没有可播的集就没有可投的内容，不给出无效入口
        if (state.canPlay) {
            Button(onClick = onCast) { Text(stringResource(R.string.cast_title)) }
        }
        TextButton(onClick = onSettings) {
            Text(text = stringResource(R.string.player_settings), color = Color.White)
        }
    }
}

@Composable
private fun PlayerBottomBar(
    state: PlayerUiState,
    seekingPositionMs: Long?,
    speedMenuOpen: Boolean,
    isLandscape: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onSpeedMenuOpen: () -> Unit,
    onSpeedMenuDismiss: () -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onToggleOrientation: () -> Unit,
    onLock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val duration = state.durationMs
    val shownPosition = (seekingPositionMs ?: state.positionMs).coerceIn(0L, maxOf(duration, 0L))
    val sliderFraction = if (duration > 0L) {
        (shownPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = modifier
            .background(OVERLAY_BAR_COLOR)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = onTogglePlayPause) {
                Text(
                    stringResource(
                        if (state.isPlaying) R.string.player_pause else R.string.player_play,
                    ),
                )
            }
            Text(
                text = PlayerLogic.formatTime(shownPosition),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
            Slider(
                value = sliderFraction,
                onValueChange = onSeekChange,
                onValueChangeFinished = onSeekFinished,
                enabled = duration > 0L,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = PlayerLogic.formatTime(duration),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box {
                TextButton(onClick = onSpeedMenuOpen) {
                    Text(
                        text = stringResource(
                            R.string.player_speed,
                            PlayerLogic.speedLabel(state.speed),
                        ),
                        color = Color.White,
                    )
                }
                DropdownMenu(
                    expanded = speedMenuOpen,
                    onDismissRequest = onSpeedMenuDismiss,
                ) {
                    UserData.PLAYER_SPEED_OPTIONS.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(PlayerLogic.speedLabel(option)) },
                            onClick = { onSpeedSelected(option) },
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onToggleOrientation) {
                Text(
                    text = stringResource(
                        if (isLandscape) R.string.player_rotate_portrait
                        else R.string.player_rotate_landscape,
                    ),
                    color = Color.White,
                )
            }
            TextButton(onClick = onLock) {
                Text(text = stringResource(R.string.player_lock), color = Color.White)
            }
        }
    }
}

/** 锁定状态下的最小控制层：只保留解锁与必要返回。 */
@Composable
private fun LockedControls(
    onBack: () -> Unit,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onBack) { Text(stringResource(R.string.player_back)) }
        Button(onClick = onUnlock) { Text(stringResource(R.string.player_unlock)) }
    }
}

@Composable
private fun SettingsPanel(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    brightness: Float,
    onBrightnessChange: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 420.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(OVERLAY_PANEL_COLOR)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.player_settings_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) {
                Text(text = stringResource(R.string.cast_close), color = Color.White)
            }
        }
        AdjusterPanel(
            volume = volume,
            onVolumeChange = onVolumeChange,
            brightness = brightness,
            onBrightnessChange = onBrightnessChange,
        )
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
            text = stringResource(cast.mode.noteRes()),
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

/** 面板里选中该模式时展示的说明/代价提示。 */
private fun CastMode.noteRes(): Int = when (this) {
    CastMode.Direct -> R.string.cast_direct_note
    CastMode.Relay -> R.string.cast_relay_note
}

/** 已投出状态条的标题文案。 */
private fun CastMode.statusRes(): Int = when (this) {
    CastMode.Direct -> R.string.cast_status
    CastMode.Relay -> R.string.cast_relay_status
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(OVERLAY_PANEL_COLOR)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(active.mode.statusRes(), active.device.name),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
        )
        if (active.mode == CastMode.Relay) {
            Text(
                text = stringResource(R.string.cast_relay_active_note),
                style = MaterialTheme.typography.bodySmall,
                color = Color.LightGray,
            )
        }
        if (needsRecast) {
            Text(
                text = stringResource(R.string.cast_stale_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Color.LightGray,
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
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(R.string.player_volume),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
        )
        Slider(value = volume, onValueChange = onVolumeChange, valueRange = 0f..1f)

        Text(
            text = stringResource(R.string.player_brightness),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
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
private fun Modifier.card(horizontal: androidx.compose.ui.unit.Dp, vertical: androidx.compose.ui.unit.Dp): Modifier =
    this
        .fillMaxWidth()
        .padding(horizontal = horizontal, vertical = vertical)
        .clip(MaterialTheme.shapes.medium)
        .background(MaterialTheme.colorScheme.surface)
        .padding(16.dp)

/** 屏幕亮度最低不透全黑，保留可见性。 */
private const val MIN_BRIGHTNESS = 0.05f

/** 系统未设置亮度覆盖时的滑杆初始值。 */
private const val DEFAULT_BRIGHTNESS = 1f

/** 控制层顶部/底部栏的半透明底色。 */
private val OVERLAY_BAR_COLOR = Color(0xB3000000)

/** 浮层面板（投屏/设置/投屏状态）底色。 */
private val OVERLAY_PANEL_COLOR = Color(0xF21E1E1E)

/** 播放中无操作后自动隐藏控制层的等待时间。 */
private const val CONTROLS_AUTO_HIDE_MILLIS = 3_500L

/** 进度刷新间隔：控制层显示当前播放位置的精度。 */
private const val PROGRESS_REFRESH_MILLIS = 500L

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
