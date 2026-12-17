package com.github.shirorikka.freetv.ui.player

import androidx.media3.common.Player
import com.github.shirorikka.freetv.data.cast.CastDevice
import com.github.shirorikka.freetv.data.cast.DlnaCastApi
import com.github.shirorikka.freetv.data.cast.RelayProxy
import com.github.shirorikka.freetv.data.detail.Episode
import com.github.shirorikka.freetv.data.detail.PlayLine
import com.github.shirorikka.freetv.data.user.InMemoryUserDataStore
import com.github.shirorikka.freetv.data.user.UserData
import com.github.shirorikka.freetv.data.user.UserDataStore
import com.github.shirorikka.freetv.ui.cast.CastController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * [PlayerController] 的播放控制层行为：倍速偏好加载/即时应用/持久化/非法值回退、
 * 锁定与控制层显隐状态、播放/暂停与 seek 委托给播放器、播放器事件同步。
 *
 * ExoPlayer 的 [Player] 是接口，这里用动态代理做脚本化 Fake，记录调用并回放事件，
 * 使控制器能在 JVM 上测试而不依赖 Android 运行时。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerControllerTest {

    private val line1 = PlayLine(
        name = "线路1",
        episodes = listOf(
            Episode("第01集", "https://a/1.m3u8"),
            Episode("第02集", "https://a/2.m3u8"),
        ),
    )
    private val line2 = PlayLine(
        name = "线路2",
        episodes = listOf(Episode("第01集", "https://b/1.m3u8")),
    )

    private fun controller(
        store: UserDataStore,
        scope: CoroutineScope,
    ): PlayerController = PlayerController(
        castController = CastController(
            castApi = object : DlnaCastApi {
                override suspend fun discover(timeoutMillis: Long): List<CastDevice> = emptyList()
                override suspend fun cast(device: CastDevice, url: String, title: String?): Boolean = false
                override suspend fun stop(): Boolean = true
            },
            relayProxy = object : RelayProxy {
                override suspend fun proxyUrlFor(mediaUrl: String): String? = null
                override fun stop() = Unit
            },
            scope = scope,
        ),
        userDataStore = store,
        scope = scope,
    )

    @Test
    fun startLoadsPersistedSpeedPreference() = runTest {
        val store = InMemoryUserDataStore(UserData(playerSpeed = 1.5f))
        val controller = controller(store, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        controller.start(listOf(line1, line2), 0, 0)

        assertEquals(1.5f, controller.state.value.speed)
    }

    @Test
    fun invalidPersistedSpeedFallsBackToNormalOnStart() = runTest {
        val rawStore = object : UserDataStore {
            override suspend fun read(): UserData = UserData(playerSpeed = Float.NaN)
            override suspend fun update(transform: (UserData) -> UserData): UserData = transform(UserData())
        }
        val controller = controller(rawStore, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        controller.start(listOf(line1, line2), 0, 0)

        assertEquals(1.0f, controller.state.value.speed)
    }

    @Test
    fun setSpeedAppliesImmediatelyPersistsAndIsRestoredNextSession() = runTest {
        val store = InMemoryUserDataStore()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val controller = controller(store, scope)
        val fake = FakePlayer()
        controller.attach(fake.player)

        controller.setSpeed(1.25f)

        assertEquals(1.25f, controller.state.value.speed)
        assertEquals(1.25f, fake.playbackSpeed)
        assertTrue(fake.calls.any { it.startsWith("setPlaybackSpeed") })
        assertEquals(1.25f, store.read().playerSpeed)

        // 下一次进入播放页（新控制器实例，同一份持久化）恢复上次选择的倍速
        val restarted = controller(store, scope)
        restarted.start(listOf(line1, line2), 0, 0)
        assertEquals(1.25f, restarted.state.value.speed)
    }

    @Test
    fun invalidSpeedSelectionFallsBackToNormalAndPersistsNormal() = runTest {
        val store = InMemoryUserDataStore(UserData(playerSpeed = 2.0f))
        val controller = controller(store, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        controller.setSpeed(9.9f)

        assertEquals(1.0f, controller.state.value.speed)
        assertEquals(1.0f, store.read().playerSpeed)
    }

    @Test
    fun speedChosenBeforeAttachIsAppliedWhenPlayerAttaches() = runTest {
        val controller = controller(
            InMemoryUserDataStore(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        controller.setSpeed(2.0f)
        val fake = FakePlayer()

        controller.attach(fake.player)

        assertEquals(2.0f, fake.playbackSpeed)
    }

    @Test
    fun userSpeedChoiceIsNotOverwrittenByPendingPersistedLoad() = runTest {
        val store = InMemoryUserDataStore(UserData(playerSpeed = 0.5f))
        val controller = controller(store, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

        // 模拟冷启动读取尚未返回时用户已手动改倍速
        controller.setSpeed(1.75f)
        controller.start(listOf(line1, line2), 0, 0)

        assertEquals(1.75f, controller.state.value.speed)
    }

    @Test
    fun lockAndUnlockControlState() = runTest {
        val controller = controller(
            InMemoryUserDataStore(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )

        controller.toggleLock()
        assertTrue(controller.state.value.locked)
        assertTrue(controller.state.value.controlsVisible)

        // 锁定时点击画面/自动隐藏都不能藏掉解锁入口
        controller.toggleControls()
        assertTrue(controller.state.value.controlsVisible)
        controller.hideControls()
        assertTrue(controller.state.value.controlsVisible)

        controller.toggleLock()
        assertFalse(controller.state.value.locked)
        assertTrue(controller.state.value.controlsVisible)

        controller.hideControls()
        assertFalse(controller.state.value.controlsVisible)
        controller.toggleControls()
        assertTrue(controller.state.value.controlsVisible)
    }

    @Test
    fun togglePlayPauseDelegatesToPlayerAndReflectsState() = runTest {
        val controller = controller(
            InMemoryUserDataStore(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        val fake = FakePlayer()
        controller.attach(fake.player)

        controller.togglePlayPause()
        assertTrue(fake.playing)
        assertTrue(fake.calls.contains("play"))
        assertTrue(controller.state.value.isPlaying)

        controller.togglePlayPause()
        assertFalse(fake.playing)
        assertTrue(fake.calls.contains("pause"))
        assertFalse(controller.state.value.isPlaying)
    }

    @Test
    fun seekToClampsToDurationAndDelegates() = runTest {
        val controller = controller(
            InMemoryUserDataStore(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        val fake = FakePlayer(durationMs = 10_000)
        controller.attach(fake.player)

        controller.seekTo(60_000)
        assertEquals(10_000, fake.positionMs)
        assertEquals(10_000, controller.state.value.positionMs)

        controller.seekTo(-100)
        assertEquals(0, fake.positionMs)
        assertEquals(0, controller.state.value.positionMs)
    }

    @Test
    fun refreshProgressReadsPlayerPositionAndDuration() = runTest {
        val controller = controller(
            InMemoryUserDataStore(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        val fake = FakePlayer(durationMs = 42_000, positionMs = 12_345)
        controller.attach(fake.player)

        controller.refreshProgress()

        assertEquals(42_000, controller.state.value.durationMs)
        assertEquals(12_345, controller.state.value.positionMs)
    }

    @Test
    fun playerListenerEventsUpdatePlaybackState() = runTest {
        val controller = controller(
            InMemoryUserDataStore(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        val fake = FakePlayer()
        controller.attach(fake.player)

        fake.emitIsPlaying(true)
        assertTrue(controller.state.value.isPlaying)

        fake.emitPlaybackState(Player.STATE_BUFFERING)
        assertTrue(controller.state.value.buffering)

        fake.emitPlaybackState(Player.STATE_READY)
        assertFalse(controller.state.value.buffering)

        fake.emitPlaybackState(Player.STATE_ENDED)
        assertTrue(controller.state.value.playbackEnded)
        assertFalse(controller.state.value.buffering)
    }

    @Test
    fun playbackFailureStillEntersErrorStateAndRetrySwitchesLine() = runTest {
        val controller = controller(
            InMemoryUserDataStore(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        controller.start(listOf(line1, line2), 0, 1)

        controller.onPlaybackFailed()
        assertTrue(controller.state.value.showError)
        assertFalse(controller.state.value.allLinesFailed)

        controller.retryAndSwitchLine()
        assertFalse(controller.state.value.showError)
        assertEquals(1, controller.state.value.lineIndex)
        assertEquals("https://b/1.m3u8", controller.state.value.currentEpisode?.url)
    }

    /** 动态代理实现 media3 [Player]：只实现控制器会调用的方法并记录调用。 */
    private class FakePlayer(
        var durationMs: Long = 0L,
        var positionMs: Long = 0L,
    ) {
        var playing = false
        var playbackState = Player.STATE_IDLE
        var playbackSpeed = 1f
        var playWhenReady = false
        val calls = mutableListOf<String>()
        private val listeners = mutableListOf<Player.Listener>()

        val player: Player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "addListener" -> {
                    listeners += args[0] as Player.Listener
                    null
                }
                "removeListener" -> {
                    listeners -= args[0] as Player.Listener
                    null
                }
                "isPlaying" -> playing
                "getPlaybackState" -> playbackState
                "getDuration" -> durationMs
                "getCurrentPosition" -> positionMs
                "play" -> {
                    calls += "play"
                    playing = true
                    playWhenReady = true
                    null
                }
                "pause" -> {
                    calls += "pause"
                    playing = false
                    playWhenReady = false
                    null
                }
                "stop" -> {
                    calls += "stop"
                    playing = false
                    null
                }
                "prepare" -> {
                    calls += "prepare"
                    null
                }
                "seekTo" -> {
                    calls += "seekTo"
                    positionMs = args[0] as Long
                    null
                }
                "setPlaybackSpeed" -> {
                    val speed = args[0] as Float
                    calls += "setPlaybackSpeed:$speed"
                    playbackSpeed = speed
                    null
                }
                "getPlaybackSpeed" -> playbackSpeed
                "setPlayWhenReady" -> {
                    playWhenReady = args[0] as Boolean
                    null
                }
                "getPlayWhenReady" -> playWhenReady
                "setMediaItem" -> {
                    calls += "setMediaItem"
                    null
                }
                "release" -> null
                "toString" -> "FakePlayer"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args[0]
                else -> defaultValue(method.returnType)
            }
        } as Player

        fun emitIsPlaying(value: Boolean) {
            playing = value
            listeners.toList().forEach { it.onIsPlayingChanged(value) }
        }

        fun emitPlaybackState(state: Int) {
            playbackState = state
            listeners.toList().forEach { it.onPlaybackStateChanged(state) }
        }

        fun emitError() {
            val error = androidx.media3.common.PlaybackException(
                "test",
                null,
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            )
            listeners.toList().forEach { it.onPlayerError(error) }
        }

        private fun defaultValue(type: Class<*>): Any? = when (type) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            java.lang.Short.TYPE -> 0.toShort()
            java.lang.Byte.TYPE -> 0.toByte()
            java.lang.Character.TYPE -> '\u0000'
            else -> null
        }
    }
}
