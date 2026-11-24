package com.github.mytv.android

import android.content.Context
import android.content.Intent
import android.os.Build
import android.system.Os
import android.widget.Toast
import androidx.annotation.Nullable
import androidx.core.app.JobIntentService
import com.tencent.smtt.sdk.QbSdk

import com.github.mytv.core.data.network.GithubReleaseDownloader
import com.github.mytv.core.data.utils.Logger
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Properties
import android.os.Handler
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
     * 初始化 X5 内核。
     *
     * x5offline flavor 链的是 libs/tbs_online（SDK 4.3.0.386，与内置内核同代），它的
     * [QbSdk.preinstallStaticTbs] 直接抛 IllegalStateException——那个方法只属于
     * libs/tbs_offline 的「staticwithdownload」包。所以这里不调它，改为自己把随 APK
     * 下发的 libtbs.*.so 铺成 TBS 要的内核目录，再初始化。
     */
    private fun initX5() {
        if (Build.VERSION.SDK_INT > 34) {
            log.i("Android 版本大于 14，跳过 X5 内核初始化")
            return
        }
        // 离线版优先用随 APK 下发的内核；只有它确实铺不成时才落到下面的远程内核兜底。
        if (installBundledCore()) {
            log.i("静态内置 TBS 内核就绪，初始化 X5 环境")
            QbSdk.initX5Environment(applicationContext, cb)
            return
        }
        log.w("静态内置 TBS 内核不可用，改走远程内核")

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
                // 加载本地 TBS 内核。installLocalTbsCore 是 tbs_online 的真实公开方法，
                // 直接调即可；以前走反射是因为链的是 libs/tbs_offline，那个包里没有这个方法，
                // 反射必然 NoSuchMethodException，等于下载完什么都没装。
                QbSdk.reset(applicationContext)
                QbSdk.installLocalTbsCore(applicationContext, code, apkPath)
                log.i("installLocalTbsCore invoked: code=$code, path=$apkPath")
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

    /**
     * 把随 APK 下发的 libtbs.*.so 铺成 TBS 能直接加载的内核目录。
     *
     * TBS 自己的安装器（`com.tencent.smtt.utils.b.g` + FilenameFilter `libtbs\.(.*)\.so`）
     * 只在 `ApplicationInfo.nativeLibraryDir` 里找 libtbs.*.so，再 `ln -s` 成
     * `<tbsDir>/core_share/<去掉 libtbs. 前缀和 .so 后缀后的名字>`。这里照抄这个布局：
     * 平台已把这些 so 解压到 nativeLibraryDir（x5offline 开了 useLegacyPackaging），
     * 我们只做链接，不再让 TBS 去 exec ln——那条路还带 7 次上限，失败几次后就永久装不上。
     */
    private fun installBundledCore(): Boolean {
        val nativeLibDir = applicationInfo.nativeLibraryDir
        if (nativeLibDir.isNullOrEmpty()) {
            log.e("nativeLibraryDir 为空，无法安装内置 X5 内核")
            return false
        }
        val cores = File(nativeLibDir).listFiles { _, name ->
            name.startsWith("libtbs.") && name.endsWith(".so")
        }
        if (cores.isNullOrEmpty()) {
            log.e("$nativeLibDir 下没有 libtbs.*.so，无法安装内置 X5 内核")
            return false
        }

        // getTbsFolderDir 是 tbs_online 的公开方法：64 位进程返回 tbs_64，否则 tbs，
        // 与内核加载时读的目录严格一致，别自己拼。
        val tbsDir = runCatching { QbSdk.getTbsFolderDir(applicationContext) }
            .getOrNull() ?: getDir("tbs", 0)
        val shareDir = File(tbsDir, "core_share")
        if (!shareDir.isDirectory && !shareDir.mkdirs()) {
            log.e("创建内核目录失败: ${shareDir.absolutePath}")
            return false
        }

        var linked = 0
        for (core in cores) {
            // libtbs.libmttwebview.so.so -> libmttwebview.so
            val destName = core.name.removePrefix("libtbs.").removeSuffix(".so")
            val dest = File(shareDir, destName)
            // 每次启动都会跑一遍，已经指对了就跳过；应用升级后 nativeLibraryDir 变版本号，
            // 旧链接会悬空，exists() 跟随链接返回 false，自然会重建。
            if (dest.exists() && dest.length() == core.length()) {
                linked++
                continue
            }
            runCatching { dest.delete() }
            val ok = runCatching {
                Os.symlink(core.absolutePath, dest.absolutePath)
                true
            }.getOrElse {
                // 个别 ROM 不让建符号链接，退回真拷贝。
                runCatching { core.copyTo(dest, overwrite = true); true }.getOrDefault(false)
            }
            if (ok) linked++ else log.e("链接内核文件失败: ${core.name}")
        }
        if (linked == 0) {
            log.e("内核文件一个都没铺成功")
            return false
        }

        for (name in REQUIRED_CORE_FILES) {
            if (!File(shareDir, name).exists()) {
                log.e("内置内核缺少 $name")
                return false
            }
        }
        verifyCoreMd5(shareDir)
        log.i("内置 TBS 内核已铺好: ${shareDir.absolutePath}（$linked/${cores.size} 个文件）")
        return true
    }

    /**
     * 内核自带 md5 清单（APK 里的 libtbs.1.so，铺开后就是 core_share/1），核对一遍，
     * 坏包在起播前就报出来，别等到 WebView 里莫名崩了才查。
     */
    private fun verifyCoreMd5(shareDir: File) {
        val manifest = File(shareDir, "1")
        if (!manifest.exists()) {
            log.w("内核未带 md5 清单，跳过校验")
            return
        }
        val props = Properties()
        val loaded = runCatching {
            FileInputStream(manifest).use { props.load(it) }
        }.isSuccess
        if (!loaded) {
            log.w("读取内核 md5 清单失败，跳过校验")
            return
        }
        val digest = MessageDigest.getInstance("MD5")
        var bad = 0
        val names = props.propertyNames()
        while (names.hasMoreElements()) {
            val name = names.nextElement() as? String ?: continue
            val file = File(shareDir, name)
            if (!file.exists()) {
                log.e("内核缺文件: $name")
                bad++
                continue
            }
            val actual = runCatching {
                FileInputStream(file).use { input ->
                    digest.reset()
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                    }
                    digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                }
            }.getOrNull()
            if (actual != null && actual != props.getProperty(name)) {
                log.e("内核文件 md5 不符: $name（期望 ${props.getProperty(name)}，实际 $actual）")
                bad++
            }
        }
        if (bad > 0) {
            log.e("内核 md5 校验有 $bad 处不符，X5 可能起不来")
        } else {
            log.i("内核 md5 校验通过（${props.size} 个文件）")
        }
    }

    private fun runOnUiThread(action: () -> Unit) {
        val mainHandler = Handler(applicationContext.mainLooper)
        mainHandler.post(action)
    }

    companion object {
        private val TAG = X5CorePreLoadService::class.java.simpleName

        /** 缺这两个文件，QbSdk 初始化时直接判失败，没必要再往下走。 */
        private val REQUIRED_CORE_FILES = listOf("tbs.conf", "tbs_sdk_extension_dex.jar")

        /**
         * 启动服务的便捷方法
         */
        fun enqueueWork(context: Context, intent: Intent) {
            enqueueWork(context, X5CorePreLoadService::class.java, JOB_ID, intent)
        }
        private const val JOB_ID = 1001
    }
}
