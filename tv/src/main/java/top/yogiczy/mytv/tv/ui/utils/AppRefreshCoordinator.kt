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
         * or if a refresh is running and Ready was previously reached.
         */
        SessionStart,

        /**
         * User-initiated reload. Always triggers a refresh, cancelling any
         * ongoing refresh.
         */
        UserReload,
    }

    private var sessionInitialRefreshDone = false
    private var wasEverReady = false
    private var settingsRefreshJob: Job? = null
    private val settingsRefreshScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Requests a MainViewModel initialization refresh.
     *
     * For [Reason.SessionStart]:
     * - Skips if [sessionInitialRefreshDone] is true
     * - Skips if a refresh is running (state is Loading) and Ready was previously reached
     * - Still allows init if state is Error/Loading and no successful Ready was reached
     *
     * For [Reason.UserReload]:
     * - Always calls mainViewModel.init() which handles its own cancellation
     */
    fun requestInit(mainViewModel: MainViewModel, reason: Reason) {
        when (reason) {
            Reason.SessionStart -> {
                // Skip if already done
                if (sessionInitialRefreshDone) return

                val currentState = mainViewModel.uiState.value
                val isRefreshRunning = currentState is MainUiState.Loading

                // Track whether Ready was ever reached
                if (currentState is MainUiState.Ready) {
                    wasEverReady = true
                }

                // Skip if refresh is running AND Ready was previously reached
                // (meaning we've successfully loaded data before, so another refresh is redundant)
                if (isRefreshRunning && wasEverReady) return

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
        wasEverReady = false
    }
}
