package top.yogiczy.mytv.core.data.stores

/** Snapshot of small app settings. Phase 2 maps this to DataStore. */
data class AppSettings(
    val ui: UiSettings = UiSettings(),
    val source: SourceSettings = SourceSettings(),
    val epg: EpgSettings = EpgSettings(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val cloudSync: CloudSyncSettings = CloudSyncSettings(),
    val version: Long = 0L,
)

data class UiSettings(
    val densityScaleRatio: Float = 0f,
    val fontScaleRatio: Float = 1f,
    val debugShowFps: Boolean = false,
    val debugShowLayoutGrids: Boolean = false,
)

data class SourceSettings(
    val currentSourceId: String = "",
    val cacheTimeMillis: Long = 0L,
    val hiddenGroupNames: Set<String> = emptySet(),
    val hiddenChannelPatterns: Set<String> = emptySet(),
    val similarChannelMerge: Boolean = true,
)

data class EpgSettings(
    val enabled: Boolean = true,
    val currentEpgSourceId: String = "",
    val followIptvSource: Boolean = false,
    val loadAll: Boolean = false,
    val refreshTimeThresholdHour: Int = 2,
)

data class PlaybackSettings(
    val currentChannelId: String = "",
    val currentLineIndex: Int = 0,
    val playerCore: Int = 0,
)

data class CloudSyncSettings(
    val autoPull: Boolean = false,
    val provider: String = "",
)

data class LibraryState(
    val channels: DataLoadState = DataLoadState.Empty,
    val epg: DataLoadState = DataLoadState.Empty,
    val lastSourceRefreshAt: Long = 0L,
    val lastEpgRefreshAt: Long = 0L,
    val channelDataVersion: Long = 0L,
    val epgDataVersion: Long = 0L,
)

sealed interface DataLoadState {
    data object Empty : DataLoadState
    data object Cached : DataLoadState
    data object Refreshing : DataLoadState
    data object Ready : DataLoadState
    data class Failed(val message: String?) : DataLoadState
}

data class ChannelGroupSnapshot(
    val id: String,
    val sourceId: String,
    val name: String,
    val channels: List<ChannelSnapshot> = emptyList(),
)

data class ChannelSnapshot(
    val id: String,
    val sourceId: String,
    val groupId: String,
    val name: String,
    val standardName: String,
    val epgId: String = "",
    val epgName: String = "",
    val logo: String? = null,
    val channelNumber: Int? = null,
)

data class RecentProgrammeSnapshot(
    val channelId: String,
    val title: String,
    val startAt: Long,
    val endAt: Long,
)

data class PlaybackState(
    val currentChannelId: String = "",
    val currentLineIndex: Int = 0,
    val transient: PlayerTransientState = PlayerTransientState.Idle,
)

sealed interface PlayerTransientState {
    data object Idle : PlayerTransientState
    data object Buffering : PlayerTransientState
    data object Playing : PlayerTransientState
    data class Failed(val message: String?) : PlayerTransientState
}

enum class RefreshReason {
    Auto,
    Manual,
}

enum class DataChangeDomain {
    SETTINGS,
    CHANNELS,
    EPG,
    PLAYBACK,
}

data class DataChangeEvent(
    val domain: DataChangeDomain,
    val version: Long,
    val changedIds: Set<String> = emptySet(),
)
