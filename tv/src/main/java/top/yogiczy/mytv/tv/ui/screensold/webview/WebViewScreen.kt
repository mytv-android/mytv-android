package top.yogiczy.mytv.tv.ui.screensold.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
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
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreenCover
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.WebViewVideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.webview.components.WebViewPlaceholder
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.BuildConfig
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
    isReplayProvider: () -> Boolean = { false },
    state: VideoPlayerState = rememberVideoPlayerState(),
    closeTempChannelScreen: () -> Unit = { },
) {
    state.triggerInit()
    if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
    val line = lineProvider()
    val url = line.playableUrl
    val httpUserAgent = line.httpUserAgent ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36 Edg/126.0.0.0"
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
    val urlHost = getURLHost(url)
    val blacklist = readBlacklist(getContext(), urlHost)
    val backgroundArgb = MaterialTheme.colorScheme.background.toArgb()

    val webViewPlayer = state.instance as WebViewVideoPlayer

    var webViewRef by remember { mutableStateOf<MyWebView?>(null) }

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
            factory = {
                MyWebView(it).apply {
                    webViewRef = this
                    webViewPlayer.setSystemWebView(this)
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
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
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = false
                    settings.blockNetworkImage = true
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
            },
        )

        DisposableEffect(Unit) {
            onDispose {
                webViewPlayer.setSystemWebView(null)
                webViewRef?.releaseForCompose()
                webViewRef = null
            }
        }

        Visibility({ placeholderVisible }) {
            WebViewPlaceholder(message = placeholderMessage)
        }
        VideoPlayerScreenCover(
            showMetadataProvider = showMetadataProvider,
            isReplayProvider = isReplayProvider,
            metadataProvider = state::metadata,
            errorProvider = state::error,
        )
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

fun readBlacklist(context: Context, urlHost: String): List<String> {
    val jsonString = readAssetFile(context, "webview_loading_blacklist.json")
    val jsonObject = JSONObject(jsonString)
    val items = mutableListOf<String>()
    jsonObject.keys().forEach { key ->
        if (key == urlHost) {
            val list = jsonObject.getJSONArray(key)
            for (i in 0 until list.length()) {
                items.add(list.getString(i))
            }
        }
    }
    return items
}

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