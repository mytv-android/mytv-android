package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.translation

interface TranslationEngine {
    suspend fun translate(text: String, sourceLang: String, targetLang: String): String?
}
