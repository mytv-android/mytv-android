package com.github.mytv.android

import android.content.Context
import android.content.Intent
import androidx.annotation.Nullable
import androidx.core.app.JobIntentService
import com.tencent.smtt.sdk.QbSdk
import com.tencent.smtt.sdk.TbsListener;

import com.github.mytv.core.data.network.GithubReleaseDownloader
import com.github.mytv.core.data.utils.Logger
import java.io.File
import java.util.concurrent.Executors
import android.os.Build
import android.widget.Toast
import com.github.mytv.android.R


class X5CorePreLoadService : JobIntentService() {
    private val log = Logger.create("X5CorePreLoadService")
    private val cb = object : QbSdk.PreInitCallback {
        override fun onViewInitFinished(success: Boolean) {
            // 初始化完成回调
            val result = if (success) {
                this@X5CorePreLoadService.getString(R.string.ui_x5_core_preload_success)
            } else {
                this@X5CorePreLoadService.getString(R.string.ui_x5_core_preload_failure)
            }
            Toast.makeText(this@X5CorePreLoadService, result, Toast.LENGTH_LONG).show()
            log.i("$TAG onViewInitFinished: $success")
        }

        override fun onCoreInitFinished() {
        }
    }
    override fun onHandleWork(@Nullable intent: Intent) {
        initX5()
    }

    /**
     * 初始化 X5 内核
     */
    private fun initX5() {
        if (Build.VERSION.SDK_INT > 34) {
            log.i("Android 版本大于 14，跳过 X5 内核初始化")
            return
        }
        // 静态内置内核（x5offline flavor）：so 融合装好后直接初始化 X5 环境，不要再走下面的
        // 远程下载分支——离线版的意义就在于不依赖网络。在线 SDK 的 preinstallStaticTbs 会抛
        // IllegalStateException，被 catch 后照旧走下载分支。
        val staticCoreInstalled = try {
            QbSdk.preinstallStaticTbs(applicationContext)
        } catch (e: Exception) {
            log.e("加载预安装 TBS 内核失败: ${e.message}")
            false
        }
        if (staticCoreInstalled) {
            log.i("静态内置 TBS 内核就绪，初始化 X5 环境")
            QbSdk.initX5Environment(applicationContext, cb)
            return
        }
        if(QbSdk.canLoadX5(applicationContext)) {
            log.i("X5 内核已加载，跳过初始化")
            return
        }
        val apkName = "TBScore.apk"
        val apkDir = applicationContext.filesDir.absolutePath ?: run{
            log.e("获取存储目录失败")
            return
        }
        val apkPath = "$apkDir/$apkName"
        val arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val downloadUrl = when (arch) {
            "arm64-v8a" -> GithubReleaseDownloader.assetUrl("V1.0.0", "046295.tbs.apk")
            "armeabi-v7a" -> GithubReleaseDownloader.assetUrl("V1.0.0", "046238.tbs.apk")
            else -> null
        }
        val code = when (arch) {
            "arm64-v8a" -> 46295
            "armeabi-v7a" -> 46238
            else -> 0
        }
        // 镜像下载需校验内容，避免第三方代理返回错误或被篡改的 APK。
        val expectedSha = when (arch) {
            "arm64-v8a" -> "79956dc6842299a9526d597faf679bd500ef9ca1d2e58a8e7a50121bc87684d1"
            "armeabi-v7a" -> "e19dff88441bc7a9eb58dfff4d44755c0bb34da3ae897f49e5ecd8fb263a1bd2"
            else -> null
        }
        if (downloadUrl != null) {
            try {
                val file = File(apkPath)
                // 下载 APK 文件
                if(file.exists()) {
                    log.i("APK 文件已存在，跳过下载")
                }else{
                    log.i("开始下载 Core APK: $downloadUrl")
                    runOnUiThread {
                        Toast.makeText(this@X5CorePreLoadService, this@X5CorePreLoadService.getString(R.string.ui_x5_core_preload_downloading), Toast.LENGTH_LONG).show()
                    }
                    GithubReleaseDownloader.downloadBlocking(downloadUrl, file, expectedSha)
                    runOnUiThread {
                        Toast.makeText(this@X5CorePreLoadService, this@X5CorePreLoadService.getString(R.string.ui_x5_core_preload_download_success), Toast.LENGTH_SHORT).show()
                    }
                    log.i("Core APK 下载完成: $apkPath")
                }
                // 加载本地 TBS 内核
                QbSdk.reset(applicationContext)
                try {
                    val method = QbSdk::class.java.getMethod(
                        "installLocalTbsCore",
                        Context::class.java,
                        Int::class.javaPrimitiveType,
                        String::class.java
                    )
                    method.invoke(null, applicationContext, code, apkPath)
                    log.i("installLocalTbsCore invoked")
                } catch (e: NoSuchMethodException) {
                    log.i("installLocalTbsCore not found, skip.")
                }
                QbSdk.initX5Environment(applicationContext, cb)
            } catch (e: Exception) {
                log.e("Core APK 下载或加载失败: ${e.message}")
                runOnUiThread {
                    Toast.makeText(this@X5CorePreLoadService, this@X5CorePreLoadService.getString(R.string.ui_x5_core_preload_download_failure), Toast.LENGTH_LONG).show()
                }
            }
        } else {
            log.e("不支持的架构: $arch")
            runOnUiThread {
                Toast.makeText(this@X5CorePreLoadService, this@X5CorePreLoadService.getString(R.string.ui_x5_core_preload_arch_not_supported, arch), Toast.LENGTH_SHORT).show()
            }
        }
    }
    private fun runOnUiThread(action: () -> Unit) {
        val mainHandler = android.os.Handler(applicationContext.mainLooper)
        mainHandler.post(action)
    }

    companion object {
        private val TAG = X5CorePreLoadService::class.java.simpleName
        /**
         * 启动服务的便捷方法
         */
        fun enqueueWork(context: Context, intent: Intent) {
            enqueueWork(context, X5CorePreLoadService::class.java, JOB_ID, intent)
        }
        private const val JOB_ID = 1001
    }
}