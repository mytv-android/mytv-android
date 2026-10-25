package com.github.mytv.android.ui.screensold.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout 
import com.tencent.smtt.sdk.WebChromeClient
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
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerState
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerScreenCover
import com.github.mytv.android.ui.screensold.videoplayer.player.WebViewVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.screensold.videoplayer.rememberVideoPlayerState
import com.github.mytv.android.ui.screensold.webview.components.WebViewPlaceholder
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.R
import com.github.mytv.core.data.utils.Logger
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewScreen_X5(
    modifier: Modifier = Modifier,
    lineProvider: () -> ChannelLine = { ChannelLine() },
    showMetadataProvider: () -> Boolean = { false },
    state: VideoPlayerState = rememberVideoPlayerState(),
    closeTempChannelScreen: () -> Unit = { },
    onSelect:() -> Unit = {},
    onLongSelect:() -> Unit = {},
) {
    state.triggerInit()
    val line = lineProvider()
    val url = line.playableUrl
    val httpUserAgent = line.httpUserAgent ?: webViewPresetUserAgent(Configs.webViewUaPreset) ?: WEBVIEW_UA_DEFAULT
    // 加载风格：0=正常显示网页，1/2 时隐藏网页本体，仅显示加载百分比或黑屏
    val loadingStyle = Configs.webViewLoadingStyle
    val hideWebPage = loadingStyle != WEBVIEW_LOADING_STYLE_NORMAL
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
    val urlHost = remember(url) { getURLHost(url) }
    val context = getContext()
    val blacklist = remember(context, urlHost) { readBlacklist(context, urlHost) }
    val WEBVIEW_TAG = "myWebViewTag"
    val backgroundArgb = MaterialTheme.colorScheme.background.toArgb()

    val webViewPlayer = state.instance as WebViewVideoPlayer

    var webViewRef by remember { mutableStateOf<MyWebView_X5?>(null) }

    // 加载阶段隐藏网页本体；脚本报告取到流后（placeholderVisible=false）恢复显示，视频本身仍渲染在 WebView 内
    val pageAlpha = if (hideWebPage && placeholderVisible) 0f else 1f

    Box(modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            modifier = Modifier
                .align(Alignment.Center)
                .then(displayModeModifier),
            factory = { context ->
                FrameLayout(context).apply {
                    addView(
                        MyWebView_X5(context).apply {
                            webViewRef = this
                            tag = WEBVIEW_TAG
                            webViewPlayer.setX5WebView(this)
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
                            // 只显示百分比时，用页面加载进度刷新提示文案
                            setWebChromeClient(
                                MyChromeClient_X5(
                                    onProgressChanged = { progress ->
                                        if (loadingStyle == WEBVIEW_LOADING_STYLE_PERCENT) {
                                            placeholderMessage = context.getString(
                                                R.string.ui_webview_loading_percent,
                                                progress,
                                            )
                                        }
                                    },
                                )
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
                            // 网页缩放：0=自适应（宽视口+概览模式）；1/2/3 分别按 100%/75%/50% 初始缩放，
                            // 此时关闭宽视口与概览模式，避免两者叠加导致缩放比例不生效。
                            // X5 的 WebSettings 没有 initialScale，需在 WebView 上设置。
                            when (Configs.webViewResolution) {
                                0 -> {
                                    getSettings().setUseWideViewPort(true)
                                    getSettings().setLoadWithOverviewMode(true)
                                }

                                else -> {
                                    getSettings().setUseWideViewPort(false)
                                    getSettings().setLoadWithOverviewMode(false)
                                    setInitialScale(
                                        when (Configs.webViewResolution) {
                                            1 -> 100
                                            2 -> 75
                                            else -> 50
                                        }
                                    )
                                }
                            }
                            getSettings().setDomStorageEnabled(true)
                            getSettings().setLoadsImagesAutomatically(Configs.webViewLoadImage)
                            getSettings().setBlockNetworkImage(!Configs.webViewLoadImage)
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
                if (webView != null) {
                    if (webView.url != url) webView.loadUrl(url)
                    if (webView.alpha != pageAlpha) webView.alpha = pageAlpha
                }
            },
        )

        DisposableEffect(Unit) {
            onDispose {
                webViewPlayer.setX5WebView(null)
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

class MyChromeClient_X5(
    private val onProgressChanged: (Int) -> Unit,
) : WebChromeClient() {
    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        onProgressChanged(newProgress)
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
