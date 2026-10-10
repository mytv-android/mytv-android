package com.github.mytv.android.ui.screensold.videoplayer.player

import android.view.SurfaceView
import android.view.TextureView
import android.webkit.JavascriptInterface
import kotlinx.coroutines.CoroutineScope
import com.github.mytv.core.data.utils.Logger

/**
 * 基于 WebView 的 VideoPlayer 实现。
 * 通过 JS Bridge 控制页面内 <video> 元素的播放，
 * 并通过 @JavascriptInterface 回调将播放事件传递到 VideoPlayer 的 trigger 体系。
 *
 * 使用方式：
 * 1. 创建实例并通过 [setSystemWebView] 或 [setX5WebView] 绑定 WebView
 * 2. 将 [jsInterface] 注册到 WebView 的 "Android" JS 对象
 * 3. 通过 VideoPlayerState.attachWebViewPlayer() 接入状态管理
 */
class WebViewVideoPlayer(
    coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope) {

    private val logger = Logger.create("WebViewVideoPlayer")

    /** 用于执行 JS 代码的 lambda，由 WebViewScreen 通过 setXxxWebView 设置 */
    private var evaluateJs: ((String) -> Unit)? = null

    private var cachedVolume: Float = 1f
    private var cachedSpeed: Float = 1f

    /** 暴露给 WebView 的 JS 接口实例，需注册到 addJavascriptInterface */
    val jsInterface = WebViewJSInterface()

    /** 绑定系统 WebView（android.webkit.WebView） */
    fun setSystemWebView(webView: android.webkit.WebView?) {
        evaluateJs = webView?.let { wv -> { js -> wv.evaluateJavascript(js, null) } }
    }

    /** 绑定 X5 WebView（com.tencent.smtt.sdk.WebView） */
    fun setX5WebView(webView: com.tencent.smtt.sdk.WebView?) {
        evaluateJs = webView?.let { wv -> { js -> wv.evaluateJavascript(js, null) } }
    }

    // ==================== VideoPlayer 抽象方法实现 ====================

    override fun play() {
        evaluateJs?.invoke("window.__wvp_play && window.__wvp_play()")
    }

    override fun pause() {
        evaluateJs?.invoke("window.__wvp_pause && window.__wvp_pause()")
    }

    override fun seekTo(position: Long) {
        evaluateJs?.invoke("window.__wvp_seekTo && window.__wvp_seekTo($position)")
    }

    override fun stop() {
        super.stop()
        evaluateJs?.invoke("window.__wvp_stop && window.__wvp_stop()")
    }

    override fun setVolume(volume: Float) {
        cachedVolume = volume
        evaluateJs?.invoke("window.__wvp_setVolume && window.__wvp_setVolume($volume)")
    }

    override fun getVolume(): Float = cachedVolume

    override fun setSpeed(speed: Float) {
        cachedSpeed = speed
        evaluateJs?.invoke("window.__wvp_setSpeed && window.__wvp_setSpeed($speed)")
    }

    override fun getSpeed(): Float = cachedSpeed

    // WebView 自行渲染画面，以下方法为空实现
    override fun selectVideoTrack(track: Metadata.Video?) {}
    override fun selectAudioTrack(track: Metadata.Audio?) {}
    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {}
    override fun setVideoSurfaceView(surfaceView: SurfaceView) {}
    override fun setVideoTextureView(textureView: TextureView) {}
    override fun setSubtitleSurfaceView(surfaceView: SurfaceView) {}
    override fun setSubtitleTextureView(textureView: TextureView) {}
    override fun setSurfaceFrameRate(frameRate: Float) {}
    override fun reattachSurface() {}

    override fun release() {
        super.release()
        evaluateJs = null
        jsInterface.onCloseTempChannelScreen = null
        jsInterface.onUpdatePlaceholderVisible = null
        jsInterface.onLogCallback = null
    }

    // ==================== JS Bridge 接口 ====================

    /**
     * WebView JS 接口，注册到 WebView 的 "Android" 对象上。
     * 包含原有的 changeVideoResolution / updatePlaceholderVisible / log 方法，
     * 以及播放事件回调方法，通过 VideoPlayer 的 triggerXxx 分发事件到 VideoPlayerState。
     */
    inner class WebViewJSInterface {

        /** 视频分辨率变化时的附加 UI 回调（如关闭临时频道屏幕） */
        var onCloseTempChannelScreen: (() -> Unit)? = null
        var onUpdatePlaceholderVisible: ((Boolean, String) -> Unit)? = null
        var onLogCallback: ((String, Int) -> Unit)? = null

        @JavascriptInterface
        fun changeVideoResolution(width: Int, height: Int) {
            metadata = metadata.copy(
                video = (metadata.video ?: Metadata.Video()).copy(
                    width = width,
                    height = height,
                )
            )
            triggerResolution(width, height)
            triggerReady()
            onUpdatePlaceholderVisible?.invoke(false, "")
            onCloseTempChannelScreen?.invoke()
        }

        @JavascriptInterface
        fun updatePlaceholderVisible(visible: Boolean, message: String) {
            onUpdatePlaceholderVisible?.invoke(visible, message)
        }

        @JavascriptInterface
        fun log(message: String, level: Int) {
            onLogCallback?.invoke(message, level)
        }

        @JavascriptInterface
        fun onIsPlayingChanged(isPlaying: Boolean) {
            triggerIsPlayingChanged(isPlaying)
        }

        @JavascriptInterface
        fun onBuffering(isBuffering: Boolean) {
            triggerBuffering(isBuffering)
        }

        @JavascriptInterface
        fun onPlaybackEnded() {
            triggerPlaybackEnded()
        }

        @JavascriptInterface
        fun onError(message: String, code: Int) {
            triggerError(PlaybackException(message, code))
        }

        @JavascriptInterface
        fun onDurationChanged(durationMs: Long) {
            triggerDuration(durationMs)
        }

        @JavascriptInterface
        fun onCurrentPositionChanged(positionMs: Long) {
            triggerCurrentPosition(positionMs)
        }

        @JavascriptInterface
        fun onVolumeChanged(volume: Float) {
            cachedVolume = volume
        }

        @JavascriptInterface
        fun onSpeedChanged(speed: Float) {
            cachedSpeed = speed
        }
    }
}
