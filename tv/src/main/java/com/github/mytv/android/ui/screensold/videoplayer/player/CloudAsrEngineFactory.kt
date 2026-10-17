package com.github.mytv.android.ui.screensold.videoplayer.player

import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.utils.Configs
import kotlin.coroutines.cancellation.CancellationException

/**
 * 云端 ASR 引擎工厂。
 *
 * 各厂商的协议形态一致（一条 WebSocket 同时出原文与译文），差异只在端点、鉴权和
 * 报文格式，因此按 [ASRModel.modelType] 分派到对应引擎，播放链路无需关心厂商。
 * 引擎的凭据一律从 [Configs] 现取，保证用户在设置里改完立即生效。
 */
internal object CloudAsrEngineFactory {

    /**
     * 构造并初始化引擎；型号未知或初始化失败返回 null（调用方据此回退到下一模型）。
     * 协程取消会向上抛出，不做静默降级。
     */
    suspend fun create(model: ASRModel): ASRStreamingEngine? {
        val targetLang = Configs.videoPlayerASRTranslationTargetLang
        // 显式声明成接口类型：initialize() 只在各厂商的具体类上（接口不带），
        // 初始化时按具体类型分派，返回给播放链路的一律是接口。
        val engine: ASRStreamingEngine = when (model.modelType) {
            ASRModels.TYPE_GEMINI_LIVE -> GeminiLiveASREngine(
                apiKey = Configs.videoPlayerASRGeminiApiKey,
                endpoint = Configs.videoPlayerASRGeminiEndpoint.ifBlank { GeminiLiveASREngine.DEFAULT_ENDPOINT },
                targetLanguageCode = GeminiLiveASREngine.toBcp47(targetLang),
            )
            ASRModels.TYPE_ALIYUN_LIVETRANSLATE -> AliyunLiveTranslateASREngine(
                apiKey = Configs.videoPlayerASRAliyunApiKey,
                endpoint = Configs.videoPlayerASRAliyunEndpoint.ifBlank { AliyunLiveTranslateASREngine.DEFAULT_ENDPOINT },
                modelId = AliyunLiveTranslateASREngine.DEFAULT_MODEL_ID,
                targetLanguageCode = targetLang,
            )
            ASRModels.TYPE_SONIOX_LIVE -> SonioxLiveTranslateASREngine(
                apiKey = Configs.videoPlayerASRSonioxApiKey,
                endpoint = SonioxLiveTranslateASREngine.DEFAULT_ENDPOINT,
                targetLanguageCode = targetLang,
            )
            else -> return null
        }
        return try {
            val initialized = when (engine) {
                is GeminiLiveASREngine -> engine.initialize()
                is AliyunLiveTranslateASREngine -> engine.initialize()
                is SonioxLiveTranslateASREngine -> engine.initialize()
                else -> true
            }
            if (initialized) {
                engine
            } else {
                engine.release()
                Snackbar.show("云端字幕连接失败（${vendorLabel(model.modelType)}），请检查 API Key 与端点")
                null
            }
        } catch (e: CancellationException) {
            engine.release()
            throw e
        }
    }

    private fun vendorLabel(modelType: String): String = when (modelType) {
        ASRModels.TYPE_GEMINI_LIVE -> "Gemini"
        ASRModels.TYPE_ALIYUN_LIVETRANSLATE -> "阿里云百炼"
        ASRModels.TYPE_SONIOX_LIVE -> "Soniox"
        else -> modelType
    }
}
