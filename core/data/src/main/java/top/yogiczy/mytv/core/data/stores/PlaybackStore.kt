package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.StateFlow

interface PlaybackStore {
    val playbackState: StateFlow<PlaybackState>

    suspend fun selectChannel(channelId: String, lineIndex: Int)

    suspend fun updateTransientState(state: PlayerTransientState)
}
