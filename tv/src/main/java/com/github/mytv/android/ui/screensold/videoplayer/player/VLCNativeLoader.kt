package com.github.mytv.android.ui.screensold.videoplayer.player

object VLCNativeLoader {
    fun isLoaded(): Boolean = NativeLibraryManager.isLoaded(NativeComponent.VLC)

    suspend fun ensureLoaded(): Boolean {
        val result = NativeLibraryManager.ensureLoaded(NativeComponent.VLC)
        if (result) {
            NativeLibraryManager.loadSoFiles(NativeComponent.VLC)
        }
        return result
    }
}