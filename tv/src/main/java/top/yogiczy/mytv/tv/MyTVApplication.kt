package top.yogiczy.mytv.tv

import android.app.Application
import android.content.Intent
import android.content.Context
import android.os.Build
import android.util.Log
import android.webkit.WebView
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.PlatformContext
import coil3.svg.SvgDecoder
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.util.Logger
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okio.Path.Companion.toOkioPath
import okhttp3.OkHttpClient
import io.sentry.Hint
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import top.yogiczy.mytv.core.data.AppData
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.ProcessUtil
import kotlin.system.exitProcess
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class MyTVApplication : Application(), SingletonImageLoader.Factory, InvocationHandler {

    private var originalPM: Any? = null
    private lateinit var realPackageName: String
    private var targetPackageName: String = ""

    // Coil 网络层共用一个 OkHttpClient。之前每次请求 new 一个 client，连接池/线程池都各自独立，
    // 列表滚动时 keep-alive 失效，TLS 反复握手，磁盘 miss 的延迟会被放大。
    private val sharedOkHttp: OkHttpClient by lazy { OkHttpClient() }

    override fun onCreate() {
        super.onCreate()

        okhttp3.OkHttp.initialize(this)

        targetPackageName = generatePackageName()

        // 进程隔离后，:player 进程不需要 Sentry session（避免与主进程二次崩溃 race）；
        // 也不重启 BootReceiver 之类的主进程注册。AppData/UnsafeTrustManager/Coil 仍要跑（播放器自己读 SP、HTTPS）。
        // crashHandle 在所有进程注册，确保 :player 崩溃也能跳转 CrashHandlerActivity 而非静默回到 MainActivity。
        val isMain = ProcessUtil.isMainProcess(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !isMain) {
            WebView.setDataDirectorySuffix(ProcessUtil.currentProcessName(applicationContext)?.substringAfter(':') ?: "player")
        }
        if (isMain) {
            initSentry()
        }
        crashHandle()
        // QuickJSLoader.init() 已下沉到 JSEngine.createContext() 的 by lazy，
        // 没有 JS 解析需求的频道源不再付出 native .so 加载开销。
        // Configs 的 SpState 在首次访问时读取 SP，因此必须先初始化 backend，避免缓存默认值。
        AppData.init(applicationContext)

        if (isMain) {
            // ChannelAlias 默认映射表可由网页面板/云同步覆盖，在此把当前配置注入到 core:data。
            // ChannelAlias.defaultAlias 延迟加载，首次使用前注入即可生效。
            top.yogiczy.mytv.core.data.utils.ChannelAlias.configuredDefaultAlias =
                top.yogiczy.mytv.tv.ui.utils.Configs.iptvChannelNameAlias
            // 频道预览并行抓帧数由 tv 模块的 Configs 驱动，core/util 不能反向依赖 tv，
            // 故在此注入读取器并按当前配置初始化限流器。
            top.yogiczy.mytv.core.util.utils.M3u8AnalysisUtil.parallelCountProvider =
                { top.yogiczy.mytv.tv.ui.utils.Configs.channelPreviewParallelCount }
            top.yogiczy.mytv.core.util.utils.M3u8AnalysisUtil.lazyRenderProvider = {
                top.yogiczy.mytv.core.util.utils.M3u8AnalysisUtil.LazyRenderConfig(
                    enabled = top.yogiczy.mytv.tv.ui.utils.Configs.uiLazyRender,
                    batchSize = top.yogiczy.mytv.tv.ui.utils.Configs.uiLazyRenderParallelCount,
                    intervalMs = top.yogiczy.mytv.tv.ui.utils.Configs.uiLazyRenderInterval,
                )
            }
            top.yogiczy.mytv.core.util.utils.M3u8AnalysisUtil.updateParallelCount()
        }

        // Clear logs on app startup for fresh session
        top.yogiczy.mytv.core.data.utils.Logger.clearHistory()

        UnsafeTrustManager.enableUnsafeTrustManager()
    }

    private fun generatePackageName(): String {
        return "com.android.browser"
    }

    private fun initLogcat() {
        try{
            Runtime.getRuntime().exec("logcat -c")
        } catch (e: Exception) {
        }
    }

    override fun getPackageName(): String {
        // 用当前线程的 Throwable 取栈比 Looper.getMainLooper().thread.stackTrace 快很多（后者会跨线程 dump 整个主线程），
        // 且只需检查最近若干帧即可判定是否来自 Chromium 内部调用。
        val stack = Throwable().stackTrace
        val limit = minOf(stack.size, 15)
        for (i in 0 until limit) {
            val trace = stack[i]
            if (trace.className.equals("org.chromium.base.BuildInfo", ignoreCase = true)) {
                val m = trace.methodName
                if (m.equals("getAll", true) || m.equals("getPackageName", true) || m.equals("<init>", true)) {
                    return targetPackageName
                }
            }
        }
        return super.getPackageName()
    }

    override fun attachBaseContext(base: Context) {
        realPackageName = base.packageName
        hookPackageManager(base)
        super.attachBaseContext(base)
    }

    private fun hookPackageManager(context: Context) {
        try {
            // 获取ActivityThread实例
            val activityThread = Class.forName("android.app.ActivityThread")
                .getMethod("currentActivityThread")
                .invoke(null)

            // 获取原始IPackageManager
            val sPackageManagerField = Class.forName("android.app.ActivityThread")
                .getDeclaredField("sPackageManager")
                .apply { isAccessible = true }
            
            originalPM = sPackageManagerField.get(activityThread)

            // 创建代理并替换
            val proxy = createProxy()
            sPackageManagerField.set(activityThread, proxy)

            // 替换Context中的mPM
            context.packageManager.apply {
                javaClass.getDeclaredField("mPM")
                    .apply { isAccessible = true }
                    .set(this, proxy)
            }

            Log.d("PackageHook", "Hook成功: 拦截${targetPackageName}请求")
        } catch (e: Exception) {
            Log.e("PackageHook", "Hook失败: ${e.message}")
            e.printStackTrace()
        }
    }

    private fun createProxy(): Any {
        return Proxy.newProxyInstance(
            Class.forName("android.content.pm.IPackageManager").classLoader,
            arrayOf(Class.forName("android.content.pm.IPackageManager")),
            this
        )
    }

    override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
        // 检查是否有参数，并且第一个参数是 targetPackageName
        if (args?.isNotEmpty() == true && args[0] == targetPackageName) {
            // 修改 args 的第一个参数为 realPackageName（自身包名）
            val modifiedArgs = args as Array<Any>
            modifiedArgs[0] = realPackageName
            // 仍然调用原始方法 originalPM，并返回结果
            return method.invoke(originalPM, *modifiedArgs)
        }
        // 否则正常调用原始方法
        return method.invoke(originalPM, *(args ?: emptyArray()))
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader(this).newBuilder()
            .components {
                add(SvgDecoder.Factory())
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { sharedOkHttp }
                    )
                )
            }
            // crossfade 在列表里会让每张图额外多一帧动画驱动，TV 列表关闭收益明显。
            .crossfade(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                // TV 场景以频道台标为主，单张最大估计100KB；内存缓存500张，足够覆盖任何频道列表。
                // 之前 maxSizePercent 0.25 在 1GB TV 上限到 256MB，会随浏览不断增长占满 PSS。
                MemoryCache.Builder()
                    .maxSizeBytes(1024L * 100L * 500L)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(1024L * 100L * 1000L)
                    .build()
            }
            .build()
    }

    private fun initSentry() {
        SentryAndroid.init(this) { options ->
            options.environment = BuildConfig.BUILD_TYPE
            options.dsn = BuildConfig.SENTRY_DSN

            // 仅保留：崩溃/ANR 自动捕获 + Release Health（Sessions）用于 DAU 统计。
            // 关闭以下高频/低价值数据通道：
            // - Performance traces（每次启动/导航都上报性能数据）
            // - Session Replay（屏幕录制，流量大、隐私敏感）
            // - Continuous Profiling（采样栈数据）
            options.tracesSampleRate = 0.0
            options.sessionReplay.sessionSampleRate = 0.0
            options.sessionReplay.onErrorSampleRate = 0.0
            options.profileSessionSampleRate = 0.0
            options.isStartProfilerOnAppStart = false

            // Auto Session Tracking 默认开启，是 DAU/MAU 来源；显式写明避免后续误关。
            options.isEnableAutoSessionTracking = true

            options.beforeSend =
                SentryOptions.BeforeSendCallback { event: SentryEvent, _: Hint ->
                    if (event.level == null) event.level = SentryLevel.FATAL

                    if (BuildConfig.DEBUG) return@BeforeSendCallback null
                    if (SentryLevel.ERROR != event.level && SentryLevel.FATAL != event.level) return@BeforeSendCallback null
                    if (event.exceptions?.any { ex -> ex.type?.contains("Http") == true } == true) return@BeforeSendCallback null

                    event
                }
        }

        @Suppress("UnstableApiUsage")
        Sentry.withScope { scope ->
            Globals.deviceId = scope.options.distinctId ?: ""
        }
    }

    private fun crashHandle() {
        val isMain = ProcessUtil.isMainProcess(applicationContext)
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            throwable.printStackTrace()
            if (isMain) Sentry.captureException(throwable)

            val intent = Intent(this, CrashHandlerActivity::class.java).apply {
                putExtra("error_message", throwable.message)
                putExtra("error_stacktrace", throwable.stackTraceToString())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            startActivity(intent)

            android.os.Process.killProcess(android.os.Process.myPid())
            exitProcess(1)
        }
    }
}
