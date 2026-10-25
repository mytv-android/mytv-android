package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRModelManager
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRModels
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Refresh installation status without changing model-row identity or doing disk IO per row. */
@Composable
internal fun rememberInstalledAsrModels(
    revision: Any,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): State<Set<String>?> = produceState<Set<String>?>(null, revision, ioDispatcher) {
    value = withContext(ioDispatcher) {
        ASRModels.available.filter { ASRModelManager.isModelDownloaded(it) }
            .mapTo(mutableSetOf()) { it.id }
    }
}
