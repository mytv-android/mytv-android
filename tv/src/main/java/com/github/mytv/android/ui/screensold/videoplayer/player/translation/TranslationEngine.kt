package com.github.mytv.android.ui.screensold.videoplayer.player.translation

interface TranslationEngine {
    suspend fun translate(text: String, sourceLang: String, targetLang: String): String?
}
