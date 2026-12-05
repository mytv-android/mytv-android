package com.github.mytv.core.util.utils

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface ApkInstallState {
    data object Idle : ApkInstallState
    data object Installing : ApkInstallState
    data object AwaitingUserAction : ApkInstallState
    data object Success : ApkInstallState
    data class Failed(val message: String) : ApkInstallState
}

object ApkInstallStatus {
    const val ACTION_UPDATE = "com.github.mytv.core.util.action.INSTALL_STATUS_UPDATE"
    private const val EXTRA_STATE = "com.github.mytv.core.util.action.EXTRA_INSTALL_STATE"
    private const val EXTRA_MESSAGE = "com.github.mytv.core.util.action.EXTRA_INSTALL_MESSAGE"

    private const val STATE_IDLE = 0
    private const val STATE_INSTALLING = 1
    private const val STATE_AWAITING_USER_ACTION = 2
    private const val STATE_SUCCESS = 3
    private const val STATE_FAILED = 4

    private val _state = MutableStateFlow<ApkInstallState>(ApkInstallState.Idle)

    val state: StateFlow<ApkInstallState> = _state.asStateFlow()

    fun update(state: ApkInstallState) {
        _state.value = state
    }

    /** 更新本进程状态，并把结果显式广播给同 App 的其他进程（例如 :player）。 */
    fun publish(context: Context, state: ApkInstallState) {
        update(state)
        val intent = Intent(ACTION_UPDATE)
            .setPackage(context.packageName)
            .putExtra(EXTRA_STATE, state.code)
            .putExtra(EXTRA_MESSAGE, (state as? ApkInstallState.Failed)?.message.orEmpty())
        runCatching { context.applicationContext.sendBroadcast(intent) }
    }

    fun stateFromBroadcast(intent: Intent): ApkInstallState? =
        when (intent.getIntExtra(EXTRA_STATE, -1)) {
            STATE_IDLE -> ApkInstallState.Idle
            STATE_INSTALLING -> ApkInstallState.Installing
            STATE_AWAITING_USER_ACTION -> ApkInstallState.AwaitingUserAction
            STATE_SUCCESS -> ApkInstallState.Success
            STATE_FAILED -> ApkInstallState.Failed(
                intent.getStringExtra(EXTRA_MESSAGE).orEmpty(),
            )

            else -> null
        }

    private val ApkInstallState.code: Int
        get() = when (this) {
            ApkInstallState.Idle -> STATE_IDLE
            ApkInstallState.Installing -> STATE_INSTALLING
            ApkInstallState.AwaitingUserAction -> STATE_AWAITING_USER_ACTION
            ApkInstallState.Success -> STATE_SUCCESS
            is ApkInstallState.Failed -> STATE_FAILED
        }
}
