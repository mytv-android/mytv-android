package top.yogiczy.mytv.core.data.stores

interface RefreshCoordinator {
    suspend fun ensureAutoRefreshStarted()

    suspend fun refreshChannels(reason: RefreshReason = RefreshReason.Manual)

    suspend fun refreshEpg(reason: RefreshReason = RefreshReason.Manual)

    suspend fun refreshAll(reason: RefreshReason = RefreshReason.Manual) {
        refreshChannels(reason)
        refreshEpg(reason)
    }
}
