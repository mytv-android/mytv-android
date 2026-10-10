package com.github.mytv.android.ui.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.github.mytv.android.ui.screen.main.MainViewModel
import com.github.mytv.android.ui.screen.settings.SettingsViewModel

/**
 * Coordinates app-wide refresh requests to deduplicate session-start refreshes
 * and debounce settings refresh calls.
 */
object AppRefreshCoordinator {
    /**
     * The reason for requesting a refresh.
     */
    enum class Reason {
        /**
         * Initial refresh at session start. It runs at most once in this process session.
         */
        SessionStart,

        /**
         * User-initiated reload. Always triggers a refresh, cancelling any
         * ongoing refresh.
         */
        UserReload,
    }

    private var sessionInitialRefreshDone = false
    private var settingsRefreshJob: Job? = null
    private val settingsRefreshScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Requests a MainViewModel initialization refresh.
     *
     * For [Reason.SessionStart]:
     * - Runs only once in this process session
     * - Marks the session refresh as started before calling init to prevent re-entry
     *
     * For [Reason.UserReload]:
     * - Always calls mainViewModel.init() which handles its own cancellation
     */
    fun requestInit(mainViewModel: MainViewModel, reason: Reason) {
        when (reason) {
            Reason.SessionStart -> {
                if (sessionInitialRefreshDone) return
                sessionInitialRefreshDone = true
                mainViewModel.initInternal()
            }
            Reason.UserReload -> {
                mainViewModel.init()
            }
        }
    }

    /**
     * Requests a settings refresh with 300ms debouncing.
     *
     * Multiple rapid calls will only result in a single refresh after the
     * debounce period elapses without further calls.
     */
    fun requestSettingsRefresh(settingsViewModel: SettingsViewModel) {
        settingsRefreshJob?.cancel()
        settingsRefreshJob = settingsRefreshScope.launch {
            delay(300)
            settingsViewModel.refresh()
        }
    }

    /**
     * Resets the session state. For testing or explicit session reset.
     */
    fun resetSessionState() {
        sessionInitialRefreshDone = false
    }
}
