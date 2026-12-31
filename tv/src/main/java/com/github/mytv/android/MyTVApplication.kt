package com.github.mytv.android

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import android.webkit.WebView
import androidx.core.content.ContextCompat
import androidx.work.Configuration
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
import com.github.mytv.core.data.AppData
import com.github.mytv.android.widget.HomeWidgetRefreshReceiver
import com.github.mytv.core.data.utils.ProcessUtil
import kotlin.system.exitProcess
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class MyTVApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider, InvocationHandler {

    companion object {
        /**
         * 进程跑在设备加密（DE）存储上下文时，CE 里的数据与 WorkManager 都不可用。
         * 此时只跳过依赖 WorkManager 的小部件更新/调度，进程继续正常运行。
         */
        var isDeviceProtectedContext: Boolean = false
            private set
    }

    // 关闭了 WorkManager 的自动初始化（见 AndroidManifest），配置由这里提供：
    // Glance 小部件更新调用 WorkManager.getInstance() 时按需初始化。
    // work-runtime 2.7.1 的 Provider 在这个工具链下暴露为 getWorkManagerConfiguration()，
    // Kotlin 的 val 覆盖不了它，必须实现成函数。
    override fun getWorkManagerConfiguration(): Configuration =
        Configuration.Builder().build()

    private var originalPM: Any? = null
    private lateinit var realPackageName: String
    private var targetPackageName: String = ""

    // Coil 网络层共用一个 OkHttpClient。之前每次请求 new 一个 client，连接池/线程池都各自独立，
    // 列表滚动时 keep-alive 失效，TLS 反复握手，磁盘 miss 的延迟会被放大。
    private val sharedOkHttp: OkHttpClient by lazy { OkHttpClient() }

    override fun onCreate() {
        super.onCreate()

        // DE 上下文里 WorkManager 无法初始化：不结束进程，只跳过依赖它的部分。
        isDeviceProtectedContext =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isDeviceProtectedStorage
        if (isDeviceProtectedContext) {
            Log.w("myTV", "设备加密存储（DE）上下文：跳过 WorkManager 相关的小部件更新与调度")
        }

        okhttp3.OkHttp.initialize(this)

        targetPackageName = generatePackageName()

        // 进程隔离后，:player 进程不重复注册 BootReceiver 之类只属于主进程的组件。
        // AppData/UnsafeTrustManager/Coil 仍要跑（播放器自己读 SP、HTTPS）。
        // crashHandle 在所有进程注册，确保 :player 崩溃也能跳转 CrashHandlerActivity 而非静默回到 MainActivity。
        val isMain = ProcessUtil.isMainProcess(applicationContext)
        if (!isMain && ProcessUtil.currentProcessName(applicationContext)?.endsWith(":player") == true) {
            OfflineLogos.start(this)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !isMain) {
            WebView.setDataDirectorySuffix(ProcessUtil.currentProcessName(applicationContext)?.substringAfter(':') ?: "player")
        }
        crashHandle()
        // QuickJSLoader.init() 已下沉到 JSEngine.createContext() 的 by lazy，
        // 没有 JS 解析需求的频道源不再付出 native .so 加载开销。
        // Configs 的 SpState 在首次访问时读取 SP，因此必须先初始化 backend，避免缓存默认值。
        AppData.init(applicationContext)

        if (isMain) {
            if (!isDeviceProtectedContext) {
                ContextCompat.registerReceiver(
                    this,
                    HomeWidgetRefreshReceiver(),
                    IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }
            // ChannelAlias 默认映射表可由网页面板/云同步覆盖，在此把当前配置注入到 core:data。
            // ChannelAlias.defaultAlias 延迟加载，首次使用前注入即可生效。
            com.github.mytv.core.data.utils.ChannelAlias.configuredDefaultAlias =
                com.github.mytv.android.ui.utils.Configs.iptvChannelNameAlias
            // 频道预览并行抓帧数由 tv 模块的 Configs 驱动，core/util 不能反向依赖 tv，
            // 故在此注入读取器并按当前配置初始化限流器。
            com.github.mytv.core.util.utils.M3u8AnalysisUtil.parallelCountProvider =
                { com.github.mytv.android.ui.utils.Configs.channelPreviewParallelCount }
            com.github.mytv.core.util.utils.M3u8AnalysisUtil.lazyRenderProvider = {
                com.github.mytv.core.util.utils.M3u8AnalysisUtil.LazyRenderConfig(
                    enabled = com.github.mytv.android.ui.utils.Configs.uiLazyRender,
                    batchSize = com.github.mytv.android.ui.utils.Configs.uiLazyRenderParallelCount,
                    intervalMs = com.github.mytv.android.ui.utils.Configs.uiLazyRenderInterval,
                )
            }
            com.github.mytv.core.util.utils.M3u8AnalysisUtil.updateParallelCount()
            // 用户选了 X5 内核时，应用一启动就排预加载：内核就绪需要时间（离线版首次还要
            // 安装内置内核），等进直播页再装必然赶不上，会被判定「X5不可用」退回系统内核。
            // 服务跑在主进程，安装结果落在磁盘上，:player 进程读 canLoadX5 同样看得到。
            if (com.github.mytv.android.ui.utils.Configs.webViewCore ==
                com.github.mytv.android.ui.utils.Configs.WebViewCore.X5
            ) {
                X5CorePreLoadService.enqueueWork(
                    applicationContext,
                    Intent(applicationContext, X5CorePreLoadService::class.java),
                )
            }
            // 通知渠道 ID 已随包名更名（top.yogiczy.mytv.tv.* → com.github.mytv.android.*），
            // 删除旧渠道以免残留在系统通知设置里；重复调用幂等，不存在的渠道是空操作。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager =
                    getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.deleteNotificationChannel("top.yogiczy.mytv.tv.httpserver")
                notificationManager.deleteNotificationChannel("top.yogiczy.mytv.tv.backgroundplay")
                notificationManager.deleteNotificationChannel("top.yogiczy.mytv.tv.SharJeck.openai")
            }
        }

        // Clear logs on app startup for fresh session
        com.github.mytv.core.data.utils.Logger.clearHistory()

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
                // All Coil images share the same bounded cache.
                MemoryCache.Builder()
                    .maxSizeBytes(8L * 1024L * 1024L)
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

    private fun crashHandle() {
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            throwable.printStackTrace()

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
