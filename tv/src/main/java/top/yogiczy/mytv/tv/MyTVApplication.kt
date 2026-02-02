package top.yogiczy.mytv.tv

import android.app.Application
import android.content.Intent
import android.content.Context
import android.os.Looper
import android.util.Log
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.PlatformContext
import coil3.svg.SvgDecoder
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.util.DebugLogger
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okio.Path.Companion.toOkioPath
import okhttp3.OkHttpClient
import io.sentry.Hint
import io.sentry.ProfileLifecycle
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import io.sentry.SentryOptions.TracesSamplerCallback
import top.yogiczy.mytv.core.data.AppData
import top.yogiczy.mytv.core.data.utils.Globals
import kotlin.system.exitProcess
import com.whl.quickjs.android.QuickJSLoader
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class MyTVApplication : Application(), SingletonImageLoader.Factory, InvocationHandler {

    private var originalPM: Any? = null
    private lateinit var realPackageName: String
    private var targetPackageName: String = ""

    override fun onCreate() {
        super.onCreate()

        targetPackageName = generatePackageName()
        initSentry()
        crashHandle()
        QuickJSLoader.init()
        AppData.init(applicationContext)
        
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
        // 检查主线程调用栈是否包含 Chromium 的 BuildInfo 相关方法
        val stack = Looper.getMainLooper().thread.stackTrace
        for (trace in stack) {
            if (trace.className.equals("org.chromium.base.BuildInfo", ignoreCase = true)) {
                val m = trace.methodName
                // 判断当前调用是否来自 Chromium（BuildInfo 类的方法）
                // 在部分旧版是 getAll 或 getPackageName 在较新版本是 <init>
                if (m.equals("getAll", true) || m.equals("getPackageName", true) || m.equals("<init>", true)) {
                    return targetPackageName
                }
            }
        }
        // 默认返回默认包名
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
            .logger(DebugLogger())
            .components {
                add(SvgDecoder.Factory())
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = {
                            OkHttpClient()
                        }
                    )
                )
            }
            .crossfade(true)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(this, 0.25)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(1024 * 1024 * 100)
                    .build()
            }
            .build()
    }

    private fun initSentry() {
        SentryAndroid.init(this) { options ->
            options.environment = BuildConfig.BUILD_TYPE
            options.dsn = BuildConfig.SENTRY_DSN
            // options.tracesSampleRate = 1.0
            options.tracesSampler = TracesSamplerCallback { context ->
                if (context.transactionContext.isForNextAppStart) {
                // These refer to app start (if app start profiling is enabled), and are important - take a big sample
                    return@TracesSamplerCallback 1.0
                }
                val ctx = context.customSamplingContext
                if (ctx != null) {
                    when (ctx.get("ActivityName")) {
                        "CrashHandlerActivity" -> {
                            1.0
                        }
                        "MainActivity" -> {
                            0.5
                        }
                        else -> {
                            0.5
                        }
                    }
                } else {
                    0.5
                }
            }
            options.sessionReplay.onErrorSampleRate = 1.0
            options.sessionReplay.sessionSampleRate = 0.1
            options.profileSessionSampleRate = 0.5
            options.profileLifecycle = ProfileLifecycle.TRACE
            // Enable profiling on app start. The app start profile will be stopped automatically when the app start root span finishes
            options.isStartProfilerOnAppStart = true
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
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            throwable.printStackTrace()
            Sentry.captureException(throwable)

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
