package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.StateFlow

interface SettingsStore {
    val settings: StateFlow<AppSettings>

    suspend fun update(transform: (AppSettings) -> AppSettings)

    suspend fun updateSource(transform: (SourceSettings) -> SourceSettings) {
        update { settings -> settings.copy(source = transform(settings.source)) }
    }

    suspend fun updateEpg(transform: (EpgSettings) -> EpgSettings) {
        update { settings -> settings.copy(epg = transform(settings.epg)) }
    }

    suspend fun updatePlayback(transform: (PlaybackSettings) -> PlaybackSettings) {
        update { settings -> settings.copy(playback = transform(settings.playback)) }
    }
}
