package com.github.shirorikka.freetv.ui.player

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.data.user.InMemoryUserDataStore
import com.github.shirorikka.freetv.data.user.UserData
import com.github.shirorikka.freetv.data.user.UserDataStore
import com.github.shirorikka.freetv.ui.cast.CastController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 播放页状态持有者：持有 [PlayerUiState]，把"播放失败"与"重试并切换线路"
 * 两个事件翻译成 [PlayerLogic] 的状态变化，并驱动 ExoPlayer 换源。
 *
 * 同时承担自定义控制层的全部动作：播放/暂停、拖动进度、倍速切换（即时生效并
 * 经 [UserDataStore] 持久化，下次进入播放页恢复）、锁定/解锁、控制层显隐，
 * 以及选集/换源底部面板的显隐与线路/集切换（[selectLine]、[selectEpisode]）。
 *
 * 播放结束（STATE_ENDED）交给 [PlayerLogic.onPlaybackEnded] 状态机：自动下一集
 * 开启且当前线路有下一集时自动切到下一集并重新加载；最后一集或关闭时进入结束态
 * （[PlayerController.replay] 可重播当前集）；重复的结束事件被去重。自动下一集
 * 开关同样经 [UserDataStore] 持久化（默认开启，[setAutoNextEpisode] 修改）。
 *
 * 线路/集变化时把当前地址喂给 [castController]：播放页的投屏状态由它持有，
 * 本类只负责在正确时机通知"播的内容换了"。
 *
 * ExoPlayer 的具体实例由 UI 层创建（需要 Context），本类只通过 [attach]/
 * [release] 观察其事件并下发命令，因此可以在 JVM 上单测状态机与播放器委托。
 *
 * @param userDataStore 倍速与自动下一集偏好持久化；默认纯内存实现便于测试。
 * @param scope 读取/写入偏好的协程作用域；生产由 Activity 注入主线程作用域，
 *   确保对播放器的调用发生在 ExoPlayer 的 applicaton 线程上。
 */
class PlayerController(
    private val castController: CastController,
    private val userDataStore: UserDataStore = InMemoryUserDataStore(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
) {

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var player: Player? = null
    private var lastMediaUrl: String? = null
    /** 用户本次会话是否已手动改过倍速：冷启动迟到的持久化旧值不能覆盖新选择。 */
    private var speedChosenByUser = false
    /** 用户本次会话是否已手动改过自动下一集开关：同样不让迟到的旧值覆盖。 */
    private var autoNextChosenByUser = false

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            onPlaybackFailed()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { current -> PlayerLogic.setPlaying(current, isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                handlePlaybackEnded()
                return
            }
            _state.update { current ->
                PlayerLogic.setBuffering(current, playbackState == Player.STATE_BUFFERING)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            _state.update { current ->
                PlayerLogic.withProgress(
                    state = current,
                    positionMs = newPosition.positionMs,
                    durationMs = current.durationMs,
                )
            }
        }
    }

    /**
     * 进入播放页：用详情页的线路列表与用户点选的线路/集初始化状态。
     * 集下标越界时退回该线路第 0 集。保留当前会话的倍速选择并恢复持久化倍速。
     */
    fun start(lines: List<PlayLine>, lineIndex: Int, episodeIndex: Int) {
        val currentSpeed = _state.value.speed
        val currentAutoNext = _state.value.autoNextEpisode
        val initial = PlayerUiState.from(lines)
        val onLine = PlayerLogic.selectLine(initial, lineIndex)
        // 先清掉初始选中的第 0 集，再按用户点选的下标选集（越界时 selectEpisode 忽略）
        _state.value = PlayerLogic.selectEpisode(
            onLine.copy(episodeIndex = null),
            episodeIndex,
        ).copy(
            speed = currentSpeed,
            autoNextEpisode = currentAutoNext,
            locked = false,
            controlsVisible = true,
        )
        loadSpeedPreference()
        loadAutoNextPreference()
        notifyCastMedia()
        loadCurrent()
    }

    /** 绑定播放器实例并加载当前集；重复调用会换绑。新绑定时应用上次选中的倍速。 */
    fun attach(player: Player) {
        if (this.player === player) return
        this.player?.removeListener(playerListener)
        this.player = player
        player.addListener(playerListener)
        applySpeed(_state.value.speed)
        syncFromPlayer(player)
        loadCurrent()
    }

    /**
     * 解绑播放器。同时清掉 [lastMediaUrl]：UI 层每次进入播放页都会新建一个
     * ExoPlayer，若保留上次的地址，[loadCurrent] 会误判"地址未变"而跳过
     * setMediaItem，导致新播放器没有媒体源（黑屏且不报错）。
     *
     * 状态（含当前倍速）保留：下次 start() 覆盖线路/集并重新读取持久化偏好，
     * 使同一会话内离开再进入仍保持倍速。
     */
    fun release() {
        player?.removeListener(playerListener)
        player = null
        lastMediaUrl = null
    }

    /**
     * 播放失败（403/超时/解码错误）：标记当前线路失败并进入错误态，
     * 等待用户决定是否切换线路。全部线路失败时置 allLinesFailed。
     */
    fun onPlaybackFailed() {
        _state.value = PlayerLogic.markCurrentLineFailed(_state.value)
        if (_state.value.allLinesFailed) player?.stop()
    }

    /** 用户点击"重试并切换线路"：切到下一条未失败线路并重新加载。 */
    fun retryAndSwitchLine() {
        _state.value = PlayerLogic.retryAndSwitchLine(_state.value)
        if (_state.value.allLinesFailed) {
            // 全部线路失败：没有可重试的地址，停播并保留明确失败提示
            player?.stop()
            lastMediaUrl = null
            return
        }
        // 切换线路后地址必然变化；若目标地址与上次相同则强制重建（重试语义）
        notifyCastMedia()
        loadCurrent(reload = true)
    }

    /**
     * 播放器报告当前集播完（STATE_ENDED）：交给 [PlayerLogic.onPlaybackEnded] 决定
     * 自动下一集 / 进入结束态 / 忽略重复事件。自动下一集时同步投屏媒体信息并
     * 重新加载下一集；结束态停在当前集等待用户重播或返回，不自动循环。
     */
    private fun handlePlaybackEnded() {
        val outcome = PlayerLogic.onPlaybackEnded(_state.value)
        _state.value = outcome.state
        if (outcome is PlaybackEndOutcome.AutoAdvance) {
            notifyCastMedia()
            loadCurrent(reload = true)
        }
    }

    /**
     * 重播当前集（结束态下点"重播"）：清除结束态并把进度归零后重新播放；
     * 再次播完仍按当前自动下一集开关处理。
     */
    fun replay() {
        _state.value = PlayerLogic.replay(_state.value)
        val target = player ?: return
        target.seekTo(0L)
        target.play()
        _state.update { PlayerLogic.setPlaying(it, true) }
    }

    // ---- 选集/换源底部面板 ----

    /**
     * 选集：切到当前线路的第 [episodeIndex] 集并立即加载新地址。
     * 越界下标或没有当前线路时忽略；与当前集相同不重载，但处于播放失败态时
     * 视为重试（清除错误并重新加载）。切换成功后自动收起面板并同步投屏媒体信息。
     */
    fun selectEpisode(episodeIndex: Int) {
        val current = _state.value
        val line = current.currentLine ?: return
        if (line.episodeAt(episodeIndex) == null) return
        if (episodeIndex == current.episodeIndex && !current.showError) return
        _state.value = PlayerLogic.closePanel(PlayerLogic.selectEpisode(current, episodeIndex))
        notifyCastMedia()
        loadCurrent(reload = true)
    }

    /**
     * 换线路：切到第 [lineIndex] 条线路，优先保持同名集，找不到时退回该线路第 0 集；
     * 越界下标、空线路或重复点击当前线路时忽略。清除失败态，面板保持展开以便继续
     * 选集；立即加载新地址并同步投屏媒体信息（已投出的电视据此提示重新投屏）。
     */
    fun selectLine(lineIndex: Int) {
        val current = _state.value
        val line = current.lines.getOrNull(lineIndex) ?: return
        if (line.episodes.isEmpty()) return
        if (lineIndex == current.lineIndex) return
        _state.value = PlayerLogic.selectLine(current, lineIndex)
        notifyCastMedia()
        loadCurrent(reload = true)
    }

    // ---- 自定义控制层动作 ----

    /** 播放/暂停：已播放则暂停，否则播放；播完后再点从头开始。 */
    fun togglePlayPause() {
        val target = player ?: return
        if (target.isPlaying) {
            target.pause()
            _state.update { PlayerLogic.setPlaying(it, false) }
            return
        }
        if (target.playbackState == Player.STATE_ENDED) {
            target.seekTo(0L)
            _state.update { PlayerLogic.replay(it) }
        }
        target.play()
        _state.update { PlayerLogic.setPlaying(it, true) }
    }

    /** 拖动进度条到指定毫秒；收敛到 0..当前总时长后交给播放器。 */
    fun seekTo(positionMs: Long) {
        val target = player ?: return
        val duration = _state.value.durationMs
        val clamped = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        target.seekTo(clamped)
        _state.update { PlayerLogic.withProgress(it, positionMs = clamped) }
    }

    /** 刷新进度（UI 在播放页可见期间定时调用）：读取播放器当前进度与总时长。 */
    fun refreshProgress() {
        val target = player ?: return
        val rawDuration = target.duration
        val rawPosition = target.currentPosition
        _state.update { current ->
            PlayerLogic.withProgress(
                state = current,
                positionMs = rawPosition,
                durationMs = if (rawDuration > 0L) rawDuration else current.durationMs,
            )
        }
    }

    /**
     * 选择倍速：规范化后立即作用到播放器，并异步持久化到 [userDataStore]；
     * 持久化失败不撤销本次会话已生效的倍速。
     */
    fun setSpeed(speed: Float) {
        val normalized = PlayerLogic.normalizeSpeed(speed)
        speedChosenByUser = true
        _state.update { PlayerLogic.setSpeed(it, normalized) }
        applySpeed(normalized)
        scope.launch {
            try {
                userDataStore.update { it.copy(playerSpeed = normalized) }
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                // 持久化失败不崩溃；下次启动回退到上次成功保存的倍速
            }
        }
    }

    /**
     * 切换"自动下一集"开关：立即更新状态并异步持久化到 [userDataStore]，
     * 下次进入播放页恢复；持久化失败不撤销本次会话已生效的开关。
     * 关闭后当前集播完只展示结束态（重播/返回），不再自动切到下一集。
     */
    fun setAutoNextEpisode(enabled: Boolean) {
        autoNextChosenByUser = true
        _state.update { PlayerLogic.setAutoNext(it, enabled) }
        scope.launch {
            try {
                userDataStore.update { it.copy(autoNextEpisode = enabled) }
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                // 持久化失败不崩溃；下次启动回退到上次成功保存的开关
            }
        }
    }

    /** 锁定/解锁控制层；解锁后控制层保持可见。 */
    fun toggleLock() {
        _state.update { PlayerLogic.toggleLocked(it) }
    }

    /** 单击画面：切换控制层显隐（锁定时无效，保持解锁入口可见）。 */
    fun toggleControls() {
        _state.update { PlayerLogic.toggleControls(it) }
    }

    /** 任意交互：显示控制层（由页面重置自动隐藏计时）。 */
    fun onUserInteraction() {
        _state.update { PlayerLogic.showControls(it) }
    }

    /** 显示控制层。 */
    fun showControls() {
        _state.update { PlayerLogic.showControls(it) }
    }

    /** 一段时间无操作后自动隐藏控制层（锁定或选集面板展开时无效）。 */
    fun hideControls() {
        _state.update { PlayerLogic.hideControls(it) }
    }

    /** 打开选集/换源底部面板；面板展开期间控制层保持可见、自动隐藏计时暂停。 */
    fun openPanel() {
        _state.update { PlayerLogic.openPanel(it) }
    }

    /** 关闭选集/换源底部面板；控制层保持可见，自动隐藏计时重新开始。 */
    fun closePanel() {
        _state.update { PlayerLogic.closePanel(it) }
    }

    /** 切换选集/换源底部面板显隐；锁定状态下不可打开。 */
    fun togglePanel() {
        _state.update { PlayerLogic.togglePanel(it) }
    }

    /** 读取持久化倍速并应用；用户已手动选择过则不被迟到的旧值覆盖。 */
    private fun loadSpeedPreference() {
        scope.launch {
            val stored = try {
                userDataStore.read().normalizedPlayerSpeed
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                UserData.DEFAULT_PLAYER_SPEED
            }
            if (speedChosenByUser) return@launch
            _state.update { PlayerLogic.setSpeed(it, stored) }
            applySpeed(stored)
        }
    }

    private fun applySpeed(speed: Float) {
        player?.setPlaybackSpeed(PlayerLogic.normalizeSpeed(speed))
    }

    /** 读取持久化自动下一集开关；用户本次会话已手动切换过则不被迟到的旧值覆盖。 */
    private fun loadAutoNextPreference() {
        scope.launch {
            val stored = try {
                userDataStore.read().autoNextEpisode
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                UserData.DEFAULT_AUTO_NEXT_EPISODE
            }
            if (autoNextChosenByUser) return@launch
            _state.update { PlayerLogic.setAutoNext(it, stored) }
        }
    }

    /** 绑定时从播放器同步一次当前播放/缓冲/进度，避免控制层显示与实际不一致。 */
    private fun syncFromPlayer(target: Player) {
        val current = _state.value
        val rawDuration = target.duration
        _state.value = PlayerLogic.withProgress(
            state = current.copy(
                isPlaying = target.isPlaying,
                buffering = target.playbackState == Player.STATE_BUFFERING,
                playbackEnded = target.playbackState == Player.STATE_ENDED,
                endHandled = target.playbackState == Player.STATE_ENDED,
            ),
            positionMs = target.currentPosition,
            durationMs = if (rawDuration > 0L) rawDuration else current.durationMs,
        )
    }

    /**
     * 把当前集的地址交给播放器。
     *
     * @param reload true 表示同一地址也要重建媒体源（用于重试失败的地址）。
     *   地址未变化且不强制重建时只恢复播放，避免无谓重连。
     */
    private fun loadCurrent(reload: Boolean = false) {
        val target = player ?: return
        val url = _state.value.currentEpisode?.url
        if (url == null) {
            target.stop()
            lastMediaUrl = null
            return
        }
        if (!reload && url == lastMediaUrl) {
            target.playWhenReady = true
            return
        }
        lastMediaUrl = url
        // mediaId 同步为播放地址，便于在测试与调试中识别当前下发的媒体
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaId(url)
            .build()
        target.setMediaItem(item)
        target.prepare()
        target.playWhenReady = true
    }

    /**
     * 告诉投屏控制器"播的内容换了"。投屏控制器据此判断已投出的地址是否过期
     * （[com.github.shirorikka.freetv.ui.cast.CastUiState.needsRecast]）。
     */
    private fun notifyCastMedia() {
        castController.onMediaChanged(_state.value.currentEpisode?.url, castTitle())
    }

    /** 电视上显示的媒体名：集名 + 线路名，便于在电视端区分线路。 */
    private fun castTitle(): String? {
        val episode = _state.value.currentEpisode?.name ?: return null
        val line = _state.value.currentLineName ?: return episode
        return "$episode · $line"
    }
}
