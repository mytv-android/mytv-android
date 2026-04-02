package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.view.SurfaceView
import android.view.TextureView
import java.net.URLEncoder
import androidx.media3.common.text.Cue
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import androidx.lifecycle.viewModelScope
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.utils.JSEngine
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.util.utils.humanizeAudioChannels
import top.yogiczy.mytv.core.util.utils.humanizeBitrate
import top.yogiczy.mytv.core.util.utils.humanizeLanguage
import top.yogiczy.mytv.core.util.utils.filterBlankValues
import top.yogiczy.mytv.core.util.utils.nullIfBlank
import top.yogiczy.mytv.core.util.utils.toHeaders
import top.yogiczy.mytv.tv.ui.utils.Configs
import kotlin.math.roundToInt
import kotlin.math.min
import top.yogiczy.mytv.core.data.utils.Logger

abstract class VideoPlayer(
    private val coroutineScope: CoroutineScope,
) {
    protected var metadata = Metadata()
    protected var line: ChannelLine? = null
    private val logger = Logger.create("VideoPlayer")
    
    // 动态m3u8相关
    protected var dynamicM3u8Job: Job? = null
    protected var dynamicM3u8JsCode: String? = null
    protected var dynamicM3u8JsData: String? = null
    protected val dynamicM3u8FilePath: String = "${Globals.cacheDir.absolutePath}/js_dynamic.m3u8"
    protected val dynamicM3u8RefreshInterval: Long = 2000L // 2秒刷新间隔

    protected val onCuesListeners = mutableListOf<(ImmutableList<Cue>) -> Unit>()

    protected fun triggerCues(cues: ImmutableList<Cue>) {
        coroutineScope.launch(Dispatchers.Main) {
            onCuesListeners.forEach { it(cues) }
        }
    }

    public open fun onCues(listener: (ImmutableList<Cue>) -> Unit) {
        onCuesListeners.add(listener)
    }

    open fun initialize() {
        clearAllListeners()
    }

    open fun release() {
        clearAllListeners()
    }
    
    suspend fun getPlayableData(): ExtractedPlayData? {
        line?.let { line ->
            var uri = line.playableUrl
            var headers = buildMap {
                putAll(Configs.videoPlayerHeaders.toHeaders())
                line.httpReferrer.nullIfBlank()?.let { put("Referer", it) }
                line.httpOrigin.nullIfBlank()?.let { put("Origin", it) }
                line.httpCookie.nullIfBlank()?.let { put("Cookie", it) }
                (line.httpUserAgent.nullIfBlank() ?: Configs.videoPlayerUserAgent.nullIfBlank())
                    ?.let { put("User-Agent", it) }
            }.filterBlankValues()
                
            if (line.hybridType == ChannelLine.HybridType.StalkerPortal) {
                val streamCmd = uri
                val portalUrl = line.httpReferrer ?: ""
                val mac = line.httpCookie ?: ""
                val token = line.httpOrigin ?: ""
                val streamId = line.licenseKey?.toString() ?: ""
                headers = headers - "Origin" - "Cookie" - "Referer"
                headers = headers + mapOf(
                    "Cookie" to "mac=$mac;stb_lang=en;timezone=${java.util.TimeZone.getDefault().id}",
                    "Authorization" to "Bearer ${token}"
                )
                if (portalUrl.isNotEmpty() && mac.isNotEmpty()) {
                    val createLinkUrl = "${portalUrl}/portal.php?type=itv&action=create_link&cmd=${java.net.URLEncoder.encode(streamCmd, "UTF-8")}&JsHttpRequest=1-xml"

                    try {
                        val responseBody = createLinkUrl.request(Globals.context, { builder ->
                                builder.addHeader("User-Agent", "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3")
                                builder.addHeader("Cookie", "mac=$mac;stb_lang=en;timezone=${java.util.TimeZone.getDefault().id}")
                                builder.addHeader("Referer", "${portalUrl}/stalker_portal/c/index.html")
                                builder.addHeader("Authorization", "Bearer ${token}")
                                builder.addHeader("X-User-Agent", "Model: MAG250; Link: WiFi")
                                builder.addHeader("Host", java.net.URL(portalUrl).host)
                            }) { body -> body.string() }

                        if (!(responseBody.isNullOrBlank())) {
                            val json = Globals.json.parseToJsonElement(responseBody!!).jsonObject
                            val js = json["js"]?.jsonObject
                            var returnedCmd = js?.get("cmd")?.jsonPrimitive?.content 
                            returnedCmd?.let {
                                var returnedCmd = it
                                val ffmpegRegex = Regex("""(?i)^ffmpeg\s*(.*)""")
                                val match = ffmpegRegex.find(returnedCmd)
                                if (match != null) {
                                    returnedCmd = match.groupValues[1].trim()
                                }
                                if (!returnedCmd.isNullOrBlank()) {
                                    if (returnedCmd.contains("play_token=")) {
                                        val playToken = returnedCmd.substringAfter("play_token=").substringBefore("&")
                                        uri = when {
                                            returnedCmd.startsWith("http") && "live.php" in returnedCmd ->
                                                "${returnedCmd.substringBefore("live.php")}live.php?mac=${mac}&stream=${streamId}&extension=ts&play_token=${playToken}"
                                            uri.startsWith("http") && "live.php" in uri ->
                                                "${returnedCmd.substringBefore("live.php")}live.php?mac=${mac}&stream=${streamId}&play_token=${playToken}"
                                            else ->
                                                "${portalUrl}/play/live.php?mac=${mac}&stream=${streamId}&extension=ts&play_token=${playToken}"
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        triggerError(PlaybackException("Stalker Portal create_link failed: ${e.message}", 10096))
                        logger.e("Stalker Portal create_link failed: ${e.message}", e)
                        return null
                    }
                }
            }
            else if (line.hybridType == ChannelLine.HybridType.JavaScript) {
                var sdata = ""
                uri.split("?").let { parts ->
                    if (parts.size > 1) {
                        uri = parts[0]
                        sdata = parts[1]
                    }
                }
                // 解析JavaScript链接
                val jsCode = try {
                    withContext(Dispatchers.IO) {
                        uri.request(Globals.context, { builder ->
                            headers.forEach { (key, value) ->
                                builder.addHeader(key, value)
                            }
                            builder
                        }) { body ->
                            body.string()
                        }
                    } ?: ""
                }catch (e: Exception) {
                    triggerError(PlaybackException("Failed to fetch JavaScript code: ${e.message}", 10086))
                    logger.e("Failed to fetch JavaScript code: ${e.message}", e)
                    return null
                }
                if (jsCode.isBlank()) {
                    triggerError(PlaybackException("JavaScript code is empty", 10087))
                    logger.e("JavaScript code is empty")
                    return null
                }
                try {
                    val playData = withContext(Dispatchers.IO) {
                        val jsonStr = JSEngine().executeJSString(jsCode, sdata).trim()
                        val json = Globals.json.parseToJsonElement(jsonStr).jsonObject
                        val error = json.get("error")?.jsonPrimitive?.content
                        if (error != null) {
                            throw Exception("$error")
                        }
                        
                        // 判断返回的是URL还是m3u8文本
                        val m3u8Content = json["m3u8"]?.jsonPrimitive?.content
                        if (!m3u8Content.isNullOrBlank()) {
                            // 返回的是m3u8文本，写入固定文件
                            logger.i("JS返回m3u8文本内容，写入固定文件: $dynamicM3u8FilePath")
                            val file = java.io.File(dynamicM3u8FilePath)
                            file.writeText(m3u8Content)
                            
                            // 启动动态m3u8刷新任务
                            startDynamicM3u8Refresh(jsCode, sdata)
                            
                            ExtractedPlayData(
                                url = file.absolutePath,
                                headers = headers.filterBlankValues(),
                                m3u8Content = m3u8Content,
                                jsCode = jsCode,
                                jsData = sdata,
                                isDynamicM3u8 = true
                            )
                        } else {
                            // 返回的是URL
                            val url = json["url"]?.jsonPrimitive?.content
                            if (url.isNullOrBlank()) {
                                throw Exception("JS返回结果缺少url或m3u8字段")
                            }
                            val headersMap = parseReturnedHeaders(json["headers"])
                            ExtractedPlayData(
                                url = url,
                                headers = (headers + headersMap).filterBlankValues(),
                                isDynamicM3u8 = false
                            )
                        }
                    }
                    return playData
                } catch (e: Exception) { 
                    triggerError(PlaybackException("JavaScript execution failed: ${e.message}", 10088))
                    logger.e("JavaScript execution failed: ${e.message}", e)
                    return null
                }
            }
            if (uri.contains("@")) {
                val userInfo = uri.substringAfter("://").substringBefore("@")
                if (userInfo.contains(":")) {
                    val credentials = userInfo.split(":")
                    val auth = android.util.Base64.encodeToString(
                        "${credentials[0]}:${credentials[1]}".toByteArray(),
                        android.util.Base64.NO_WRAP
                    )
                    headers = headers + mapOf("Authorization" to "Basic $auth")
                }
                uri = uri.replace("://$userInfo@", "://")
            }
            if(Configs.videoPlayerExtractHeaderFromLink){
                val regex = Regex("""([^=]+)=(?:"([^"]*)"|([^|]*))""")
                val groups = uri.split("|")
                var flag_firstvaildgroup = false
                if (groups.size > 1 && regex.find(groups[1]) != null) {
                    uri = groups[0]
                    headers = (headers + groups.drop(1).mapNotNull {
                        val match = regex.find(it)
                        if (match != null) {
                            val key = match.groupValues[1]
                            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
                            key to value
                        } else {
                            null
                        }
                    }.toMap()).filterBlankValues()
                }
            }
            return ExtractedPlayData(url = uri, headers = headers.filterBlankValues())
        }
        return null
    }

    fun getAvailableMemory(context: Context): Int {
        val runtime = Runtime.getRuntime()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val sysAvailMemory = memoryInfo.availMem
        val maxMemory = runtime.maxMemory()
        val allocMemory = runtime.totalMemory()
        val freeMemory = runtime.freeMemory()
        val appAvailMemory = maxMemory - allocMemory + freeMemory
        return (min(sysAvailMemory, appAvailMemory) * 0.95f).toInt() // 返回可用内存的95%
    }

    /**
     * 解析有效的代理地址
     * 优先级: 代理规则列表匹配 > 订阅源的全局代理 > 设置的全局代理
     */
    protected fun resolveEffectiveProxy(url: String): String? {
        // 1. 尝试正则匹配代理规则列表
        for (rule in Configs.videoPlayerProxyRuleList.list) {
            try {
                if (Regex(rule.pattern).containsMatchIn(url)) {
                    return rule.proxy.ifBlank { null }
                }
            } catch (_: Exception) {
                // 忽略无效的正则
            }
        }
        
        // 2. 订阅源的全局代理
        val iptvSourceProxy = Configs.iptvSourceCurrent.httpProxy
        if (!iptvSourceProxy.isNullOrBlank()) {
            return iptvSourceProxy
        }
        
        // 3. 回退全局代理
        return Configs.videoPlayerProxy.ifBlank { null }
    }

    open fun prepare(line: ChannelLine){
        this.line = line
        // 停止之前的动态m3u8刷新任务
        stopDynamicM3u8Refresh()
    }

    abstract fun play()

    abstract fun pause()

    abstract fun seekTo(position: Long)

    abstract fun setVolume(volume: Float)

    abstract fun getVolume(): Float

    abstract fun setSpeed(speed: Float)

    abstract fun getSpeed(): Float

    open fun stop() {
        loadTimeoutJob?.cancel()
        interruptJob?.cancel()
        currentPosition = 0L
        // 停止动态m3u8刷新任务
        stopDynamicM3u8Refresh()
    }

    abstract fun selectVideoTrack(track: Metadata.Video?)

    abstract fun selectAudioTrack(track: Metadata.Audio?)

    abstract fun selectSubtitleTrack(track: Metadata.Subtitle?)

    abstract fun setVideoSurfaceView(surfaceView: SurfaceView)

    abstract fun setVideoTextureView(textureView: TextureView)

    abstract fun setSubtitleSurfaceView(surfaceView: SurfaceView)

    abstract fun setSubtitleTextureView(textureView: TextureView)

    abstract fun setSurfaceFrameRate(frameRate: Float)

    private var loadTimeoutJob: Job? = null
    private var interruptJob: Job? = null
    private var currentPosition = 0L

    private val onResolutionListeners = mutableListOf<(width: Int, height: Int) -> Unit>()
    private val onErrorListeners = mutableListOf<(error: PlaybackException?) -> Unit>()
    private val onReadyListeners = mutableListOf<() -> Unit>()
    private val onBufferingListeners = mutableListOf<(buffering: Boolean) -> Unit>()
    private val onPreparedListeners = mutableListOf<() -> Unit>()
    private val onIsPlayingChanged = mutableListOf<(isPlaying: Boolean) -> Unit>()
    private val onDurationChanged = mutableListOf<(duration: Long) -> Unit>()
    private val onCurrentPositionChanged = mutableListOf<(position: Long) -> Unit>()
    private val onMetadataListeners = mutableListOf<(metadata: Metadata) -> Unit>()
    private val onInterruptListeners = mutableListOf<() -> Unit>()
    private val onPlaybackEndedListeners = mutableListOf<() -> Unit>()

    private fun clearAllListeners() {
        onResolutionListeners.clear()
        onErrorListeners.clear()
        onReadyListeners.clear()
        onBufferingListeners.clear()
        onPreparedListeners.clear()
        onIsPlayingChanged.clear()
        onDurationChanged.clear()
        onCurrentPositionChanged.clear()
        onMetadataListeners.clear()
        onInterruptListeners.clear()
        onPlaybackEndedListeners.clear()
    }

    protected fun triggerResolution(width: Int, height: Int) {
        coroutineScope.launch(Dispatchers.Main) {
            onResolutionListeners.forEach { it(width, height) }
        }
    }

    protected fun triggerError(error: PlaybackException?) {
        coroutineScope.launch(Dispatchers.Main) {
            onErrorListeners.forEach { it(error) }
            if (error != PlaybackException.LOAD_TIMEOUT) {
                loadTimeoutJob?.cancel()
                loadTimeoutJob = null
            }
        }
    }

    protected fun triggerReady() {
        coroutineScope.launch(Dispatchers.Main) {
            onReadyListeners.forEach { it() }
            loadTimeoutJob?.cancel()
        }
    }

    protected fun triggerBuffering(buffering: Boolean) {
        coroutineScope.launch(Dispatchers.Main) {
            onBufferingListeners.forEach { it(buffering) }
        }
    }

    protected fun triggerPrepared() {
        coroutineScope.launch(Dispatchers.Main) {
            onPreparedListeners.forEach { it() }
            loadTimeoutJob?.cancel()
            loadTimeoutJob = launch {
                delay(Configs.videoPlayerLoadTimeout)
                triggerError(PlaybackException.LOAD_TIMEOUT)
            }
            interruptJob?.cancel()
            interruptJob = null
            metadata = Metadata()
        }
    }

    protected fun triggerSurfaceFrameRate(frameRate: Float) {
        coroutineScope.launch(Dispatchers.Main) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && frameRate > 0) {
                setSurfaceFrameRate(frameRate)
            }
        }
    }

    protected fun triggerIsPlayingChanged(isPlaying: Boolean) {
        coroutineScope.launch(Dispatchers.Main) {
            onIsPlayingChanged.forEach { it(isPlaying) }
        }
    }

    protected fun triggerDuration(duration: Long) {
        coroutineScope.launch(Dispatchers.Main) {
            onDurationChanged.forEach { it(duration) }
        }
    }

    protected fun triggerMetadata(metadata: Metadata) {
        coroutineScope.launch(Dispatchers.Main) {
            onMetadataListeners.forEach { it(metadata) }
            triggerSurfaceFrameRate(metadata.video?.frameRate ?: -1f)
        }
    }

    protected fun triggerCurrentPosition(position: Long) {
        coroutineScope.launch(Dispatchers.Main) {
            if (currentPosition != position) {
                interruptJob?.cancel()
                interruptJob = launch {
                    delay(Configs.videoPlayerLoadTimeout)
                    onInterruptListeners.forEach { it() }
                }
            }
            currentPosition = position
            onCurrentPositionChanged.forEach { it(position) }
        }
    }

    protected fun triggerPlaybackEnded() {
        coroutineScope.launch(Dispatchers.Main) {
            loadTimeoutJob?.cancel()
            interruptJob?.cancel()
            interruptJob = null
            onPlaybackEndedListeners.forEach { it() }
        }
    }

    fun onResolution(listener: (width: Int, height: Int) -> Unit) {
        onResolutionListeners.add(listener)
    }

    fun onError(listener: (error: PlaybackException?) -> Unit) {
        onErrorListeners.add(listener)
    }

    fun onReady(listener: () -> Unit) {
        onReadyListeners.add(listener)
    }

    fun onBuffering(listener: (buffering: Boolean) -> Unit) {
        onBufferingListeners.add(listener)
    }

    fun onPrepared(listener: () -> Unit) {
        onPreparedListeners.add(listener)
    }

    fun onIsPlayingChanged(listener: (isPlaying: Boolean) -> Unit) {
        onIsPlayingChanged.add(listener)
    }

    fun onDurationChanged(listener: (duration: Long) -> Unit) {
        onDurationChanged.add(listener)
    }

    fun onCurrentPositionChanged(listener: (position: Long) -> Unit) {
        onCurrentPositionChanged.add(listener)
    }

    fun onMetadata(listener: (metadata: Metadata) -> Unit) {
        onMetadataListeners.add(listener)
    }

    fun onInterrupt(listener: () -> Unit) {
        onInterruptListeners.add(listener)
    }

    fun onPlaybackEnded(listener: () -> Unit) {
        onPlaybackEndedListeners.add(listener)
    }

    data class PlaybackException(val errorCodeName: String, val errorCode: Int) :
        Exception(errorCodeName) {
        companion object {
            val UNSUPPORTED_TYPE = PlaybackException("ERROR_UNSUPPORTED_TYPE", 10002)
            val LOAD_TIMEOUT = PlaybackException("ERROR_LOAD_TIMEOUT", 10003)
        }
    }

    /**
     * 启动动态m3u8刷新任务
     * 定时请求JS生成新的m3u8内容并写入固定文件
     */
    protected fun startDynamicM3u8Refresh(jsCode: String, jsData: String) {
        dynamicM3u8JsCode = jsCode
        dynamicM3u8JsData = jsData
        
        // 先写入初始m3u8内容
        refreshDynamicM3u8Content()
        
        // 启动定时刷新任务
        dynamicM3u8Job?.cancel()
        dynamicM3u8Job = coroutineScope.launch {
            while (true) {
                delay(dynamicM3u8RefreshInterval)
                refreshDynamicM3u8Content()
            }
        }
        logger.i("启动动态m3u8刷新任务，间隔${dynamicM3u8RefreshInterval}ms")
    }
    
    /**
     * 停止动态m3u8刷新任务
     */
    protected fun stopDynamicM3u8Refresh() {
        dynamicM3u8Job?.cancel()
        dynamicM3u8Job = null
        dynamicM3u8JsCode = null
        dynamicM3u8JsData = null
        logger.i("停止动态m3u8刷新任务")
    }
    
    /**
     * 刷新动态m3u8内容
     * 调用JS生成新的m3u8内容并写入固定文件
     */
    private fun refreshDynamicM3u8Content() {
        val jsCode = dynamicM3u8JsCode
        val jsData = dynamicM3u8JsData
        
        if (jsCode == null || jsData == null) {
            logger.e("无法刷新动态m3u8：JS代码或数据为空")
            return
        }
        
        coroutineScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val jsonStr = JSEngine().executeJSString(jsCode, jsData).trim()
                    val json = Globals.json.parseToJsonElement(jsonStr).jsonObject
                    
                    val m3u8Content = json["m3u8"]?.jsonPrimitive?.content
                    if (!m3u8Content.isNullOrBlank()) {
                        // 写入固定文件
                        val file = java.io.File(dynamicM3u8FilePath)
                        file.writeText(m3u8Content)
                    } else {
                        logger.e("JS返回结果缺少m3u8字段")
                    }
                }
            } catch (e: Exception) {
                logger.e("刷新动态m3u8内容失败: ${e.message}", e)
            }
        }
    }

    private fun parseReturnedHeaders(headersElement: JsonElement?): Map<String, String> {
        val parsedHeaders = when (headersElement) {
            is JsonObject -> headersElement.entries.mapNotNull { (key, value) ->
                value.jsonPrimitive.contentOrNull?.let { key to it }
            }.toMap()

            is JsonPrimitive -> parseReturnedHeadersText(headersElement.contentOrNull)

            else -> emptyMap()
        }
        return parsedHeaders.filterBlankValues()
    }

    private fun parseReturnedHeadersText(headersText: String?): Map<String, String> {
        if (headersText.isNullOrBlank()) {
            return emptyMap()
        }

        val trimmedText = headersText.trim()
        if (trimmedText.startsWith("{") && trimmedText.endsWith("}")) {
            val jsonHeaders = runCatching {
                Globals.json.parseToJsonElement(trimmedText).jsonObject
            }.getOrNull()
            if (jsonHeaders != null) {
                return jsonHeaders.entries.mapNotNull { (key, value) ->
                    value.jsonPrimitive.contentOrNull?.let { key to it }
                }.toMap().filterBlankValues()
            }
        }

        return trimmedText.lineSequence()
            .mapNotNull { line ->
                val index = line.indexOf(":")
                if (index > 0) line.substring(0, index) to line.substring(index + 1) else null
            }
            .toMap()
            .filterBlankValues()
    }

    /** 元数据 */
    data class Metadata(
        val video: Video? = null,
        val audio: Audio? = null,
        val subtitle: Subtitle? = null,
        val videoTracks: List<Video> = emptyList(),
        val audioTracks: List<Audio> = emptyList(),
        val subtitleTracks: List<Subtitle> = emptyList(),
    ) {
        data class Video(
            val index: Int? = null,
            val isSelected: Boolean? = null,
            val width: Int? = null,
            val height: Int? = null,
            val color: String? = null,
            val frameRate: Float? = null,
            val bitrate: Int? = null,
            val mimeType: String? = null,
            val decoder: String? = null,
            val language: String? = null
        ) {
            override fun equals(other: Any?): Boolean {
                if (other !is Video) return false

                return width == other.width && height == other.height && frameRate == other.frameRate && bitrate == other.bitrate && mimeType == other.mimeType && language == other.language
            }

            override fun hashCode(): Int {
                var result = width ?: 0
                result = 31 * result + (height ?: 0)
                result = 31 * result + (frameRate?.hashCode() ?: 0)
                result = 31 * result + (bitrate ?: 0)
                result = 31 * result + (mimeType?.hashCode() ?: 0)
                return result
            }

            val shortLabel: String
                get() = listOfNotNull(
                    "${width.toString()}x${height.toString()}",
                    frameRate?.takeIf { it > 0 }?.let { "${it.roundToInt()}fps" },
                    bitrate?.takeIf { nnBitrate -> nnBitrate > 0 }?.humanizeBitrate(),
                    language?.humanizeLanguage(),
                )
                    .joinToString(", ")
        }

        data class Audio(
            val index: Int? = null,
            val isSelected: Boolean? = null,
            val channels: Int? = null,
            val channelsLabel: String? = null,
            val sampleRate: Int? = null,
            val bitrate: Int? = null,
            val mimeType: String? = null,
            val language: String? = null,
            val decoder: String? = null,
        ) {
            override fun equals(other: Any?): Boolean {
                if (other !is Audio) return false

                return channels == other.channels && sampleRate == other.sampleRate && bitrate == other.bitrate && mimeType == other.mimeType && language == other.language
            }

            override fun hashCode(): Int {
                var result = channels ?: 0
                result = 31 * result + (sampleRate ?: 0)
                result = 31 * result + (bitrate ?: 0)
                result = 31 * result + (mimeType?.hashCode() ?: 0)
                result = 31 * result + (language?.hashCode() ?: 0)
                return result
            }

            val shortLabel: String
                get() = listOfNotNull(
                    channelsLabel ?: channels?.humanizeAudioChannels(),
                    bitrate?.takeIf { nnBitrate -> nnBitrate > 0 }?.humanizeBitrate(),
                    language?.humanizeLanguage(),
                )
                    .joinToString(", ")
        }

        data class Subtitle(
            val index: Int? = null,
            val isSelected: Boolean? = null,
            val bitrate: Int? = null,
            val mimeType: String? = null,
            val language: String? = null,
        ) {
            override fun equals(other: Any?): Boolean {
                if (other !is Subtitle) return false

                return bitrate == other.bitrate && mimeType == other.mimeType && language == other.language
            }

            override fun hashCode(): Int {
                var result = (bitrate ?: 0)
                result = 31 * result + (mimeType?.hashCode() ?: 0)
                result = 31 * result + (language?.hashCode() ?: 0)
                return result
            }

            val shortLabel: String
                get() = listOfNotNull(
                    language?.humanizeLanguage(),
                )
                    .joinToString(", ")
        }
    }
}

/**
 * 提取的播放数据
 * @param url 播放URL（如果是m3u8文本，则为临时文件路径）
 * @param headers 请求头
 * @param m3u8Content m3u8文本内容（如果JS返回的是m3u8而非URL）
 * @param jsCode JavaScript代码（用于后续刷新m3u8片段）
 * @param jsData JavaScript数据参数
 * @param isDynamicM3u8 是否为动态m3u8（需要定期刷新）
 */
data class ExtractedPlayData(
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val m3u8Content: String? = null,
    val jsCode: String? = null,
    val jsData: String? = null,
    val isDynamicM3u8: Boolean = false,
)