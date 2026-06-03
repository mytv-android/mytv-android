package top.yogiczy.mytv.tv.ui.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.tv.ui.screen.main.MainUiState
import top.yogiczy.mytv.tv.ui.screen.main.MainViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel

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
         * Initial refresh at session start. Will be skipped if already done
         * this process session. If a refresh is already running, it will not
         * start another.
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
     * - Skips if [sessionInitialRefreshDone] is true (already ran this session)
     * - Skips if a refresh is already running (state is Loading)
     * - Otherwise performs init and marks session done
     *
     * For [Reason.UserReload]:
     * - Always calls mainViewModel.init() which handles its own cancellation
     */
    fun requestInit(mainViewModel: MainViewModel, reason: Reason) {
        when (reason) {
            Reason.SessionStart -> {
                // Skip if already done this process session
                if (sessionInitialRefreshDone) return

                // Skip if a refresh is already running
                val currentState = mainViewModel.uiState.value
                if (currentState is MainUiState.Loading) return

                // Perform the init
                mainViewModel.initInternal()
                sessionInitialRefreshDone = true
            }
            Reason.UserReload -> {
                // User reload always triggers init, which handles its own cancellation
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
