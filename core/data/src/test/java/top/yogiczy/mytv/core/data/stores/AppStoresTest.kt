package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppStoresTest {
    @Test
    fun appSettings_defaultsKeepIndependentSections() {
        val settings = AppSettings()

        assertEquals(UiSettings(), settings.ui)
        assertEquals(SourceSettings(), settings.source)
        assertEquals(EpgSettings(), settings.epg)
        assertEquals(PlaybackSettings(), settings.playback)
        assertEquals(CloudSyncSettings(), settings.cloudSync)
        assertEquals(0L, settings.version)
    }

    @Test
    fun libraryState_tracksChannelAndEpgVersionsSeparately() {
        val state = LibraryState(
            channels = DataLoadState.Ready,
            epg = DataLoadState.Refreshing,
            channelDataVersion = 10L,
            epgDataVersion = 3L,
        )

        assertEquals(DataLoadState.Ready, state.channels)
        assertEquals(DataLoadState.Refreshing, state.epg)
        assertEquals(10L, state.channelDataVersion)
        assertEquals(3L, state.epgDataVersion)
    }

    @Test
    fun dataChangeDomains_matchApprovedSpec() {
        assertEquals(
            listOf(
                DataChangeDomain.SETTINGS,
                DataChangeDomain.CHANNELS,
                DataChangeDomain.EPG,
                DataChangeDomain.PLAYBACK,
            ),
            DataChangeDomain.entries.toList(),
        )
    }

    @Test
    fun settingsStore_sectionUpdatesDelegateThroughUpdate() {
        val store = FakeSettingsStore()

        kotlinx.coroutines.runBlocking {
            store.updateEpg { epg -> epg.copy(enabled = false) }
            store.updatePlayback { playback -> playback.copy(currentChannelId = "channel-1") }
        }

        assertFalse(store.settings.value.epg.enabled)
        assertEquals("channel-1", store.settings.value.playback.currentChannelId)
    }

    @Test
    fun refreshCoordinator_refreshAllRunsChannelsThenEpg() {
        val coordinator = RecordingRefreshCoordinator()

        kotlinx.coroutines.runBlocking {
            coordinator.refreshAll(RefreshReason.Manual)
        }

        assertEquals(listOf("channels:Manual", "epg:Manual"), coordinator.calls)
    }

    @Test
    fun dataChangeNotifier_transportsOnlyDomainVersionAndIds() {
        val notifier = RecordingDataChangeNotifier()
        val event = DataChangeEvent(
            domain = DataChangeDomain.EPG,
            version = 5L,
            changedIds = setOf("channel-1"),
        )

        notifier.notifyChanged(event)

        assertEquals(event, notifier.lastEvent)
        assertEquals(DataChangeDomain.EPG, notifier.lastEvent?.domain)
        assertEquals(5L, notifier.lastEvent?.version)
        assertEquals(setOf("channel-1"), notifier.lastEvent?.changedIds)
    }

    private class FakeSettingsStore : SettingsStore {
        private val mutableSettings = MutableStateFlow(AppSettings())
        override val settings = mutableSettings

        override suspend fun update(transform: (AppSettings) -> AppSettings) {
            mutableSettings.value = transform(mutableSettings.value)
        }
    }

    private class RecordingRefreshCoordinator : RefreshCoordinator {
        val calls = mutableListOf<String>()

        override suspend fun ensureAutoRefreshStarted() {
            calls += "auto"
        }

        override suspend fun refreshChannels(reason: RefreshReason) {
            calls += "channels:$reason"
        }

        override suspend fun refreshEpg(reason: RefreshReason) {
            calls += "epg:$reason"
        }
    }

    private class RecordingDataChangeNotifier : DataChangeNotifier {
        override val changes = kotlinx.coroutines.flow.emptyFlow<DataChangeEvent>()
        var lastEvent: DataChangeEvent? = null

        override fun notifyChanged(event: DataChangeEvent) {
            lastEvent = event
        }
    }
}
