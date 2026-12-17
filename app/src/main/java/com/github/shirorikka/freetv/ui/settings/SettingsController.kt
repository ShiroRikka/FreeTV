package com.github.shirorikka.freetv.ui.settings

import com.github.shirorikka.freetv.data.user.ThemeMode
import com.github.shirorikka.freetv.data.user.UserDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** “我的”页缓存清理的结果反馈。 */
enum class CacheClearResult {
    Cleared,
    Failed,
}

/**
 * “我的”页设置与全局主题共用的状态持有者：
 * - 主题模式：初始为跟随系统，[start] 读取已保存偏好；[setThemeMode] 立即生效并异步持久化；
 * - 缓存清理：[clearCache] 调用 [ImageCacheCleaner]，把成功/失败反馈到 [cacheClearResult]。
 *
 * 状态只在 [scope] 的调度器与调用方（UI 主线程）之间读写，默认调度器为
 * `Dispatchers.Main.immediate`，因此选择会同步反映到 [themeMode] 且持久化按调用顺序执行。
 */
class SettingsController(
    private val userDataStore: UserDataStore,
    private val cacheCleaner: ImageCacheCleaner,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {

    private val _themeMode = MutableStateFlow(ThemeMode.System)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _cacheClearResult = MutableStateFlow<CacheClearResult?>(null)
    val cacheClearResult: StateFlow<CacheClearResult?> = _cacheClearResult.asStateFlow()

    private var started = false
    private var userChoseTheme = false

    /** 冷启动读取已保存的主题偏好；缺失/损坏时保持默认跟随系统。重复调用无副作用。 */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            val stored = try {
                userDataStore.read().themeMode
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                ThemeMode.System
            }
            // 读取期间用户已手动选择：迟到的旧值不能覆盖新选择
            if (!userChoseTheme) _themeMode.value = stored
        }
    }

    /** 选择主题：立即生效并异步持久化到 [UserDataStore]。 */
    fun setThemeMode(mode: ThemeMode) {
        userChoseTheme = true
        _themeMode.value = mode
        scope.launch {
            try {
                userDataStore.update { it.copy(themeMode = mode) }
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                // 持久化失败不撤销本次会话已生效的选择；下次启动回退到上次成功保存的模式
            }
        }
    }

    /** 清理图片内存/磁盘缓存，结果写入 [cacheClearResult] 供页面反馈。 */
    fun clearCache() {
        scope.launch {
            _cacheClearResult.value = try {
                cacheCleaner.clear()
                CacheClearResult.Cleared
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                CacheClearResult.Failed
            }
        }
    }
}
