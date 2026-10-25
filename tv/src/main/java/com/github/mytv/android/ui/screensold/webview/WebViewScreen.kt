package com.github.mytv.android.ui.screensold.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.CookieManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerScreenCover
import com.github.mytv.android.ui.screensold.videoplayer.player.WebViewVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.rememberVideoPlayerState
import com.github.mytv.android.ui.screensold.webview.components.WebViewPlaceholder
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.R
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.BuildConfig
import java.net.URI
import org.json.JSONObject
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewScreen(
    modifier: Modifier = Modifier,
    lineProvider: () -> ChannelLine = { ChannelLine() },
    showMetadataProvider: () -> Boolean = { false },
    state: VideoPlayerState = rememberVideoPlayerState(),
    closeTempChannelScreen: () -> Unit = { },
) {
    state.triggerInit()
    if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
    val line = lineProvider()
    val url = line.playableUrl
    val httpUserAgent = line.httpUserAgent ?: webViewPresetUserAgent(Configs.webViewUaPreset) ?: WEBVIEW_UA_DEFAULT
    // 加载风格：0=正常显示网页，1/2 时隐藏网页本体，仅显示加载百分比或黑屏
    val loadingStyle = Configs.webViewLoadingStyle
    val hideWebPage = loadingStyle != WEBVIEW_LOADING_STYLE_NORMAL
    var placeholderVisible by remember { mutableStateOf(true) }
    var placeholderMessage by remember { mutableStateOf("正在加载...") }
    val logger = remember { Logger.create("WebViewScreen") }

    LaunchedEffect(url) {
        delay(Configs.webViewLoadTimeout)
        if (placeholderVisible) {
            logger.e("WebView加载超时")
            state.triggerError("加载超时")
            placeholderVisible = false
        }
    }
    
    val onUpdatePlaceholderVisible = { visible: Boolean, message: String ->
        placeholderVisible = visible
        placeholderMessage = message
    }
    var cookies:List<String> = emptyList()
    if (url.contains("yangshipin.cn")){
        cookies = Configs.iptvHybridYangshipinCookie.split(";")
    }
    val urlHost = remember(url) { getURLHost(url) }
    val context = LocalContext.current
    val blacklist = remember(context, urlHost) { readBlacklist(context, urlHost) }
    val backgroundArgb = MaterialTheme.colorScheme.background.toArgb()

    val webViewPlayer = state.instance as WebViewVideoPlayer

    var webViewRef by remember { mutableStateOf<MyWebView?>(null) }

    // 加载阶段隐藏网页本体；脚本报告取到流后（placeholderVisible=false）恢复显示，视频本身仍渲染在 WebView 内
    val pageAlpha = if (hideWebPage && placeholderVisible) 0f else 1f

    val displayModeModifier = when (state.displayMode) {
        VideoPlayerDisplayMode.ORIGINAL -> Modifier.aspectRatio(state.aspectRatio)
        VideoPlayerDisplayMode.FILL -> Modifier.fillMaxSize()
        VideoPlayerDisplayMode.CROP -> Modifier
            .fillMaxWidth()
            .aspectRatio(state.aspectRatio)

        VideoPlayerDisplayMode.FOUR_THREE -> Modifier.aspectRatio(4f / 3)
        VideoPlayerDisplayMode.SIXTEEN_NINE -> Modifier.aspectRatio(16f / 9)
        VideoPlayerDisplayMode.WIDE -> Modifier.aspectRatio(2.35f / 1)
    }

    Box(modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            modifier = Modifier
                .align(Alignment.Center)
                .then(displayModeModifier),
            factory = { context ->
                MyWebView(context).apply {
                    webViewRef = this
                    webViewPlayer.setSystemWebView(this)
                    // 图层加速：0=关 1=硬件 2=软件
                    setLayerType(
                        when (Configs.webViewLayerAccel) {
                            1 -> View.LAYER_TYPE_HARDWARE
                            2 -> View.LAYER_TYPE_SOFTWARE
                            else -> View.LAYER_TYPE_NONE
                        },
                        null,
                    )
                    // 加载阶段不绘制网页本体，取流仍在后台继续
                    alpha = pageAlpha
                    webViewClient = MyClient(
                        onPageStarted = {
                            placeholderVisible = true
                            placeholderMessage = "正在加载网页，请稍候..."
                            logger.i("WebView开始加载页面")
                            // placeholderVisible = false
                        },
                        onPageFinished = {
                            placeholderMessage = "网页页面加载完成，正在初始化..."
                            logger.i("WebView页面加载完成")
                            // placeholderVisible = false
                        },
                        blacklist = blacklist,
                        backgroundArgb = backgroundArgb,
                    )
                    // 只显示百分比时，用页面加载进度刷新提示文案
                    webChromeClient = MyChromeClient(
                        onProgressChanged = { progress ->
                            if (loadingStyle == WEBVIEW_LOADING_STYLE_PERCENT) {
                                placeholderMessage =
                                    context.getString(R.string.ui_webview_loading_percent, progress)
                            }
                        },
                    )
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)
                    cookies.forEach { cookie ->
                        cookieManager.setCookie(".yangshipin.cn", cookie.trim())
                    }
                    cookieManager.flush()
                    
                    setBackgroundColor(backgroundArgb)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.javaScriptEnabled = true
                    // 网页缩放：0=自适应（宽视口+概览模式）；1/2/3 分别按 100%/75%/50% 初始缩放，
                    // 此时关闭宽视口与概览模式，避免两者叠加导致缩放比例不生效
                    when (Configs.webViewResolution) {
                        0 -> {
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                        }

                        else -> {
                            settings.useWideViewPort = false
                            settings.loadWithOverviewMode = false
                            // 系统 WebSettings 没有 initialScale，需在 WebView 上设置
                            setInitialScale(
                                when (Configs.webViewResolution) {
                                    1 -> 100
                                    2 -> 75
                                    else -> 50
                                },
                            )
                        }
                    }
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = Configs.webViewLoadImage
                    settings.blockNetworkImage = !Configs.webViewLoadImage
                    if(!url.startsWith("https://passer-by.com/browser")){
                        settings.userAgentString = httpUserAgent
                    }
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.setSupportZoom(false)
                    settings.displayZoomControls = false
                    settings.builtInZoomControls = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.domStorageEnabled = true
                    isHorizontalScrollBarEnabled = false
                    isVerticalScrollBarEnabled = false
                    isClickable = false
                    isFocusable = false
                    isLongClickable = false
                    isFocusableInTouchMode = false

                    addJavascriptInterface(
                        webViewPlayer.jsInterface.also { jsIf ->
                            jsIf.onCloseTempChannelScreen = { closeTempChannelScreen() }
                            jsIf.onUpdatePlaceholderVisible = onUpdatePlaceholderVisible
                            jsIf.onLogCallback = { message, level -> onLog(logger, message, level) }
                        }, "Android"
                    )
                }
            },
            update = { webView ->
                if (webView.url != url) webView.loadUrl(url)
                if (webView.alpha != pageAlpha) webView.alpha = pageAlpha
            },
        )

        DisposableEffect(Unit) {
            onDispose {
                webViewPlayer.setSystemWebView(null)
                webViewRef?.releaseForCompose()
                webViewRef = null
            }
        }

        // 只显示百分比时占位层展示进度文案，只显示黑屏时整屏黑色；取到流后占位层消失，与默认风格一致
        Visibility({ placeholderVisible }) {
            if (loadingStyle == WEBVIEW_LOADING_STYLE_BLACK) {
                WebViewPlaceholder(message = "", containerColor = Color.Black)
            } else {
                WebViewPlaceholder(message = placeholderMessage)
            }
        }
        VideoPlayerScreenCover(
            showMetadataProvider = showMetadataProvider,
            metadataProvider = state::metadata,
            errorProvider = state::error,
        )
    }
}

/** WebView 加载风格：正常显示网页 */
const val WEBVIEW_LOADING_STYLE_NORMAL = 0

/** WebView 加载风格：隐藏网页，只显示加载百分比 */
const val WEBVIEW_LOADING_STYLE_PERCENT = 1

/** WebView 加载风格：隐藏网页，只显示黑屏 */
const val WEBVIEW_LOADING_STYLE_BLACK = 2

/** 未命中 UA 预设时使用的默认 UA（Edge on Windows） */
const val WEBVIEW_UA_DEFAULT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36 Edg/126.0.0.0"

private const val WEBVIEW_UA_WINDOWS =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private const val WEBVIEW_UA_MACOS =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private const val WEBVIEW_UA_IPAD =
    "Mozilla/5.0 (iPad; CPU OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1"

/**
 * 网页 UA 预设：0=系统默认（沿用 [WEBVIEW_UA_DEFAULT]） 1=Windows 2=macOS 3=iPad
 * 返回 null 表示无预设 UA，交由调用方回退到默认 UA。
 */
fun webViewPresetUserAgent(preset: Int): String? = when (preset) {
    1 -> WEBVIEW_UA_WINDOWS
    2 -> WEBVIEW_UA_MACOS
    3 -> WEBVIEW_UA_IPAD
    else -> null
}

class MyChromeClient(
    private val onProgressChanged: (Int) -> Unit,
) : WebChromeClient() {
    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        onProgressChanged(newProgress)
    }
}

fun onLog(logger: Logger, message: String, level: Int) {
    when (level) {
        0 -> logger.d("WebViewLog: $message")
        1 -> logger.i("WebViewLog: $message")
        2 -> logger.w("WebViewLog: $message")
        3 -> logger.e("WebViewLog: $message")
        else -> logger.i("WebViewLog: $message")
    }
}

private fun WebView.releaseForCompose() {
    runCatching { stopLoading() }
    runCatching { loadUrl("about:blank") }
    runCatching { clearHistory() }
    runCatching { (parent as? ViewGroup)?.removeView(this) }
    runCatching { destroy() }
}

class MyClient(
    private val onPageStarted: () -> Unit,
    private val onPageFinished: () -> Unit,
    private val blacklist: List<String> = emptyList(),
    private val backgroundArgb: Int,
) : WebViewClient() {
    private val logger = Logger.create("WebViewClient")
    
    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse? {
        val url = request?.url.toString() ?: ""
        for (item in blacklistGlobal) {
            if (url.contains(item)) {
                return WebResourceResponse("text", "UTF-8", null) // 返回空响应以阻止加载
            }
        }
        if (blacklist.isNotEmpty()) {
            for (item in blacklist) {
                if (url.contains(item)) {
                    return WebResourceResponse("text", "UTF-8", null) // 返回空响应以阻止加载
                }
            }
        }
        return super.shouldInterceptRequest(view, request)
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        logger.i("WebView页面开始加载: $url")
        onPageStarted()
        super.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: WebView, url: String) {
        onPageFinished()
        var jsContent = ""
        if(url.startsWith("https://passer-by.com/browser")){
            jsContent = """
                Android.changeVideoResolution(1920, 1080);
            """.trimIndent()
        }
        else{
            val scriptContent = readAssetFile(view.context, "webview_player_impl.js")
            logger.i("注入脚本到WebView")
            jsContent = """
                const webview_background_color = ${backgroundArgb};
                const webview_player_timeout = ${Configs.webViewLoadTimeout.toInt()};
                $scriptContent
            """.trimIndent()
        }
        view.evaluateJavascript(jsContent) {
            logger.i("脚本注入完成")
        }
        logger.i("WebView页面注入完成: $url")
    }
}

class MyWebView(context: Context) : WebView(context) {
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        return false
    }
}

class MyWebViewInterface(
    private val onVideoResolutionChanged: (width: Int, height: Int) -> Unit = { _, _ -> },
    private val onUpdatePlaceholderVisible: (visible: Boolean, message: String) -> Unit,
    private val onLog: (message: String, level: Int) -> Unit = { _, _ -> },
    private val onIsPlayingChangedCallback: (Boolean) -> Unit = {},
    private val onBufferingCallback: (Boolean) -> Unit = {},
    private val onPlaybackEndedCallback: () -> Unit = {},
    private val onErrorCallback: (String, Int) -> Unit = { _, _ -> },
    private val onDurationChangedCallback: (Long) -> Unit = {},
    private val onCurrentPositionChangedCallback: (Long) -> Unit = {},
    private val onVolumeChangedCallback: (Float) -> Unit = {},
    private val onSpeedChangedCallback: (Float) -> Unit = {},
) {
    @JavascriptInterface
    fun changeVideoResolution(width: Int, height: Int) {
        onVideoResolutionChanged(width, height)
        onUpdatePlaceholderVisible(false, "")
    }

    @JavascriptInterface
    fun updatePlaceholderVisible(visible: Boolean, message: String) {
        onUpdatePlaceholderVisible(visible, message)
    }

    @JavascriptInterface
    fun log(message: String, level: Int) {
        onLog(message, level)
    }

    @JavascriptInterface
    fun onIsPlayingChanged(isPlaying: Boolean) {
        onIsPlayingChangedCallback(isPlaying)
    }

    @JavascriptInterface
    fun onBuffering(isBuffering: Boolean) {
        onBufferingCallback(isBuffering)
    }

    @JavascriptInterface
    fun onPlaybackEnded() {
        onPlaybackEndedCallback()
    }

    @JavascriptInterface
    fun onError(message: String, code: Int) {
        onErrorCallback(message, code)
    }

    @JavascriptInterface
    fun onDurationChanged(durationMs: Long) {
        onDurationChangedCallback(durationMs)
    }

    @JavascriptInterface
    fun onCurrentPositionChanged(positionMs: Long) {
        onCurrentPositionChangedCallback(positionMs)
    }

    @JavascriptInterface
    fun onVolumeChanged(volume: Float) {
        onVolumeChangedCallback(volume)
    }

    @JavascriptInterface
    fun onSpeedChanged(speed: Float) {
        onSpeedChangedCallback(speed)
    }
}

fun readAssetFile(context: Context, fileName: String): String {
    val inputStream = context.assets.open(fileName)
    val size = inputStream.available()
    val buffer = ByteArray(size)
    inputStream.read(buffer)
    inputStream.close()
    return String(buffer, Charsets.UTF_8)
}

private object WebViewBlacklistCache {
    private var entries: Map<String, List<String>>? = null

    @Synchronized
    fun forHost(context: Context, host: String): List<String> {
        val parsed = entries ?: run {
            val json = JSONObject(readAssetFile(context, "webview_loading_blacklist.json"))
            buildMap<String, List<String>> {
                json.keys().forEach { key ->
                    val values = json.getJSONArray(key)
                    put(key, List(values.length()) { values.getString(it) })
                }
            }.also { entries = it }
        }
        return parsed[host].orEmpty()
    }
}

fun readBlacklist(context: Context, urlHost: String): List<String> =
    WebViewBlacklistCache.forHost(context, urlHost)

fun getURLHost(url: String): String {
    val uri = URI(url)
    return uri.host ?: ""
}

@Composable
fun getContext(): Context {
    return LocalContext.current
}

val blacklistGlobal = listOf(
    ".ico",
)