package com.github.shirorikka.takanashi.ui.rules

import com.github.shirorikka.takanashi.data.user.UserDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 是否应进入首启引导页：没有已安装规则且引导尚未完成。 */
fun shouldShowOnboarding(installedCount: Int, onboardingCompleted: Boolean): Boolean =
    installedCount == 0 && !onboardingCompleted

/** 首启引导状态。 */
data class OnboardingUiState(
    val completed: Boolean = false,
    val pendingSkipConfirm: Boolean = false,
)

/**
 * 首启引导状态机：继续/跳过在无已安装规则时弹「暂不添加规则？」二次确认，
 * 确认后持久化引导完成状态到 `takanashi_user`。
 */
class OnboardingController(
    private val userDataStore: UserDataStore,
    private val installedCountProvider: () -> Int,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            val stored = try {
                userDataStore.read().onboardingCompleted
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                false
            }
            _state.value = _state.value.copy(completed = stored)
        }
    }

    /** 点继续 / 跳过：若没有任何已安装规则则进入二次确认，否则直接完成。 */
    fun requestLeave() {
        if (installedCountProvider() == 0) {
            _state.value = _state.value.copy(pendingSkipConfirm = true)
        } else {
            complete()
        }
    }

    fun confirmSkip() {
        _state.value = _state.value.copy(pendingSkipConfirm = false)
        complete()
    }

    fun cancelSkip() {
        _state.value = _state.value.copy(pendingSkipConfirm = false)
    }

    fun complete() {
        _state.value = _state.value.copy(completed = true, pendingSkipConfirm = false)
        scope.launch {
            try {
                userDataStore.update { it.copy(onboardingCompleted = true) }
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
            }
        }
    }
}
