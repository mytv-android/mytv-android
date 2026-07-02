package top.yogiczy.mytv.tv.ui.screensold.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout 
import com.tencent.smtt.sdk.WebSettings
import com.tencent.smtt.sdk.WebView
import com.tencent.smtt.sdk.WebViewClient
import com.tencent.smtt.sdk.CookieManager
import com.tencent.smtt.export.external.interfaces.WebResourceRequest
import com.tencent.smtt.export.external.interfaces.WebResourceResponse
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
import androidx.compose.ui.viewinterop.AndroidView
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreenCover
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.WebViewVideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerDisplayMode
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.webview.components.WebViewPlaceholder
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.core.data.utils.Logger
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewScreen_X5(
    modifier: Modifier = Modifier,
    lineProvider: () -> ChannelLine = { ChannelLine() },
    showMetadataProvider: () -> Boolean = { false },
    isReplayProvider: () -> Boolean = { false },
    state: VideoPlayerState = rememberVideoPlayerState(),
    closeTempChannelScreen: () -> Unit = { },
    onSelect:() -> Unit = {},
    onLongSelect:() -> Unit = {},
) {
    state.triggerInit()
    val line = lineProvider()
    val url = line.playableUrl
    val httpUserAgent = line.httpUserAgent ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36 Edg/126.0.0.0"
    var placeholderVisible by remember { mutableStateOf(true) }
    var placeholderMessage by remember { mutableStateOf("正在加载...") }
    val logger = remember { Logger.create("WebViewScreen_X5") }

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
    val WEBVIEW_TAG = "myWebViewTag"
    val backgroundArgb = MaterialTheme.colorScheme.background.toArgb()

    val webViewPlayer = state.instance as WebViewVideoPlayer

    var webViewRef by remember { mutableStateOf<MyWebView_X5?>(null) }

    Box(modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            modifier = Modifier
                .align(Alignment.Center)
                .then(displayModeModifier),
            factory = {
                FrameLayout(it).apply {
                    addView(
                        MyWebView_X5(it).apply {
                            webViewRef = this
                            tag = WEBVIEW_TAG
                            webViewPlayer.setX5WebView(this)
                            setLayerType(View.LAYER_TYPE_HARDWARE, null)
                            webViewClient = MyClient_X5(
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
                            getSettings().setDefaultTextEncodingName("UTF-8")
                            getSettings().setJavaScriptEnabled(true)
                            getSettings().setUseWideViewPort(true)
                            getSettings().setLoadWithOverviewMode(true)
                            getSettings().setDomStorageEnabled(true)
                            getSettings().setLoadsImagesAutomatically(false)
                            getSettings().setBlockNetworkImage(true)
                            if(!url.startsWith("https://passer-by.com/browser")){
                                getSettings().setUserAgentString(httpUserAgent)
                            }
                            getSettings().setCacheMode(WebSettings.LOAD_DEFAULT)
                            getSettings().setJavaScriptCanOpenWindowsAutomatically(true)
                            getSettings().setSupportZoom(false)
                            getSettings().setDisplayZoomControls(false)
                            getSettings().setBuiltInZoomControls(false)
                            getSettings().setMixedContentMode(0)
                            getSettings().setMediaPlaybackRequiresUserGesture(false)
                            // getSettings().isHorizontalScrollBarEnabled =(alse
                            // getSettings().isVerticalScrollBarEnabled (false
                            clipToOutline = true
                            isClickable = false
                            isFocusable = false
                            isLongClickable = false
                            isFocusableInTouchMode = false
                            getView().setOnLongClickListener { 
                                onLongSelect()
                                true
                            }
                            getView().setOnClickListener{
                                onSelect()
                                true
                            } 
                            getView().setOnTouchListener { _, event ->
                                if (event.action == MotionEvent.ACTION_MOVE) {
                                    onSelect()
                                    return@setOnTouchListener true
                                }else {
                                    return@setOnTouchListener false
                                }
                            }
                            addJavascriptInterface(
                                webViewPlayer.jsInterface.also { jsIf ->
                                    jsIf.onCloseTempChannelScreen = { closeTempChannelScreen() }
                                    jsIf.onUpdatePlaceholderVisible = onUpdatePlaceholderVisible
                                    jsIf.onLogCallback = { message, level -> onLog(logger, message, level) }
                                }, "Android"
                            )
                        }
                    )
                }
            },
            update = { frameLayout ->
                val webView = frameLayout.findViewWithTag<WebView>(WEBVIEW_TAG)
                if (webView != null && webView.url != url) webView.loadUrl(url)
            },
        )

        DisposableEffect(Unit) {
            onDispose {
                webViewPlayer.setX5WebView(null)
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

class MyClient_X5(
    private val onPageStarted: () -> Unit,
    private val onPageFinished: () -> Unit,
    private val blacklist: List<String> = emptyList(),
    private val backgroundArgb: Int,
) : WebViewClient() {
    private val logger = Logger.create("WebViewClient_X5")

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

class MyWebView_X5(context: Context) : WebView(context) {
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean {
        return false
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return false
    }
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        return false
    }

}

private fun MyWebView_X5.releaseForCompose() {
    runCatching { stopLoading() }
    runCatching { loadUrl("about:blank") }
    runCatching { clearHistory() }
    runCatching { (parent as? ViewGroup)?.removeView(this) }
    runCatching { destroy() }
}
