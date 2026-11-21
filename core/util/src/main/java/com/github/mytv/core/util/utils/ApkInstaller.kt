package com.github.mytv.core.util.utils

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

object ApkInstaller {

    private const val TAG = "ApkInstaller"
    private const val MIME_APK = "application/vnd.android.package-archive"
    private const val INSTALL_RESULT_ACTION = "com.github.mytv.core.util.action.INSTALL_RESULT"

    /**
     * 授权页跳转次数上限。授权页打得开、但固件根本不认这个开关时，
     * 「回前台重试安装 → 再跳授权页」会无限循环，超限后直接转手动安装。
     */
    private const val MAX_PERMISSION_PAGE_ATTEMPTS = 2
    private var permissionPageAttempts = 0

    /** PackageInstaller 结果回传用的动态接收器，同一时刻只保留一个。 */
    private var installResultReceiver: BroadcastReceiver? = null

    /**
     * 唤起系统安装器。小米电视等部分 ROM 没有为 content:// 的 ACTION_VIEW 注册安装器，
     * startActivity 会直接抛 ActivityNotFoundException，因此按
     * ACTION_VIEW → ACTION_INSTALL_PACKAGE → PackageInstaller 会话依次尝试，
     * 全部不可用时引导去系统设置页。
     *
     * 这里刻意不判断 PackageManager.canRequestPackageInstalls()：部分定制 ROM（尤其是电视盒子）
     * 恒返回 false，但系统安装器完全可用，用它做前置门槛会把能装的更新判成不能装。
     *
     * @param allowAnyPackage 网页面板推送的任意 APK 都允许安装；应用内更新保持 false
     * @param onInstallUnavailable 三级安装入口全部起不来时回调，调用方可据此在回前台时重试一次
     */
    @SuppressLint("SetWorldReadable")
    fun installApk(
        context: Context,
        originalApkPath: String,
        allowAnyPackage: Boolean = false,
        onInstallUnavailable: () -> Unit = {},
    ) {
        val sourceFile = File(originalApkPath)
        if (!sourceFile.exists()) {
            Log.e(TAG, "Source APK not found: $originalApkPath")
            return
        }

        // 将 APK 复制到 files/apk/latest.apk
        val targetDir = File(context.filesDir, "apk").apply { mkdirs() }
        val targetApk = File(targetDir, sourceFile.name).apply {
            writeBytes(sourceFile.readBytes())
            // 兼容 Android 6 安装失败问题：安装器是另一个进程，APK 和它所在的目录都要对它可读可进入
            setReadable(true, false)
            targetDir.setReadable(true, false)
            targetDir.setExecutable(true, false)
        }

        Log.d(TAG, "Copied APK to: ${targetApk.absolutePath}")

        packageRejectReason(context, targetApk, allowAnyPackage)?.let { reason ->
            Log.w(TAG, "拒绝安装：$reason")
            onMain(context) {
                Toast.makeText(context.applicationContext, reason, Toast.LENGTH_LONG).show()
            }
            return
        }

        val apkUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.FileProvider",
                    targetApk
                )
            } catch (e: Exception) {
                Log.w(TAG, "无法生成 APK 的 content URI", e)
                null
            }
        } else {
            Uri.fromFile(targetApk)
        }

        if (apkUri != null) {
            if (startInstallerActivity(context, Intent.ACTION_VIEW, apkUri)) return
            if (startInstallerActivity(context, Intent.ACTION_INSTALL_PACKAGE, apkUri)) return
            if (commitInstallSession(context, targetApk)) return
        }

        Log.w(TAG, "系统没有可用的 APK 安装入口")
        onMain(context) {
            Toast.makeText(
                context.applicationContext,
                "系统没有可用的安装器，请在设置中允许安装未知应用后重试",
                Toast.LENGTH_LONG,
            ).show()
            onInstallUnavailable()
            requestInstallPermission(context, targetApk.absolutePath)
        }
    }

    /** 用隐式 Action 唤起系统安装器；没有任何 Activity 能承接时返回 false。 */
    private fun startInstallerActivity(context: Context, action: String, apkUri: Uri): Boolean = try {
        val intent = Intent(action).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            setDataAndType(apkUri, MIME_APK)
            // 部分 ROM 的安装器只读 clipData 不读 setData，漏了这一条会静默失败或报权限错误
            clipData = ClipData.newRawUri("", apkUri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "$action 没有可响应的系统安装器", e)
        false
    } catch (e: Exception) {
        Log.w(TAG, "$action 唤起安装器失败", e)
        false
    }

    /**
     * 安装前核对包名与版本号，防止应用内更新装错包 / 降级。
     *
     * 解析不出信息时返回 null 放行：部分 ROM 的 getPackageArchiveInfo 对合法 APK 也返回 null，
     * 不能因为核验不到就拦住正常更新。
     */
    @Suppress("DEPRECATION")
    private fun packageRejectReason(
        context: Context,
        apkFile: File,
        allowAnyPackage: Boolean,
    ): String? {
        val archive = try {
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } catch (e: Exception) {
            Log.w(TAG, "解析安装包信息失败", e)
            null
        } ?: return null

        val isSelf = archive.packageName == context.packageName
        if (!isSelf) {
            if (allowAnyPackage) return null
            return "安装包（${archive.packageName}）与本应用不匹配，已取消安装"
        }

        val archiveVersionCode =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archive.longVersionCode
            else archive.versionCode.toLong()

        val installedVersionCode = try {
            context.packageManager.getPackageInfo(context.packageName, 0).let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode
                else it.versionCode.toLong()
            }
        } catch (e: Exception) {
            Log.w(TAG, "读取已安装版本号失败", e)
            -1L
        }

        if (installedVersionCode >= 0 && archiveVersionCode < installedVersionCode) {
            return "安装包版本（$archiveVersionCode）低于已安装版本（$installedVersionCode），已取消安装"
        }
        return null
    }

    /**
     * 走系统 PackageInstaller 会话安装，不依赖安装器 Activity 的 IntentFilter：
     * 即使 ROM 没注册 ACTION_VIEW 安装入口，也能由系统安装服务接管。
     */
    private fun commitInstallSession(context: Context, apkFile: File): Boolean {
        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        return try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apkFile.inputStream().use { input ->
                    session.openWrite("update.apk", 0, apkFile.length()).use { output ->
                        input.copyTo(output)
                        // Session.fsync 需要 API 24，低版本用 flush
                        output.flush()
                    }
                }
                registerInstallResultReceiver(context)
                session.commit(installResultSender(context, sessionId))
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "PackageInstaller 会话安装失败", e)
            if (sessionId >= 0) {
                try {
                    installer.abandonSession(sessionId)
                } catch (ignored: Exception) {
                }
            }
            false
        }
    }

    private fun installResultSender(context: Context, sessionId: Int): IntentSender {
        val intent = Intent(INSTALL_RESULT_ACTION).setPackage(context.packageName)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // 系统安装服务要把状态写回这个 Intent，必须可变
            flags = flags or PendingIntent.FLAG_MUTABLE
        }
        return PendingIntent.getBroadcast(context, sessionId, intent, flags).intentSender
    }

    private fun registerInstallResultReceiver(context: Context) {
        if (installResultReceiver != null) return
        val appContext = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    // 部分 ROM 把安装确认界面交给调用方拉起，最终结果仍会回到这里，先不注销
                    val confirm = confirmIntentOf(intent)
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        try {
                            ctx.startActivity(confirm)
                        } catch (e: Exception) {
                            Log.w(TAG, "拉起安装确认界面失败", e)
                        }
                    }
                    return
                }
                unregisterInstallResultReceiver(ctx)
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val text = if (status == PackageInstaller.STATUS_SUCCESS) {
                    "更新包已安装"
                } else {
                    "安装失败${if (message.isNullOrBlank()) "" else ": $message"}"
                }
                Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
            }
        }
        installResultReceiver = receiver
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(INSTALL_RESULT_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun unregisterInstallResultReceiver(context: Context) {
        val receiver = installResultReceiver ?: return
        installResultReceiver = null
        try {
            context.applicationContext.unregisterReceiver(receiver)
        } catch (e: Exception) {
            Log.w(TAG, "注销安装结果监听失败", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmIntentOf(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    /** installApk 可能从 HTTP 上传线程进来，Toast/设置页跳转统一回到主线程。 */
    private fun onMain(context: Context, block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else Handler(Looper.getMainLooper()).post(block)
    }

    /**
     * 打开「安装未知应用」授权页。电视盒子上这一页经常缺失，按
     * 带包名 → 不带包名 → 应用详情页 逐级降级；跳转次数有上限，
     * 超限（或三级都打不开）时把 APK 导出到外部目录，让用户手动安装。
     */
    fun requestInstallPermission(context: Context, apkPath: String? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        if (permissionPageAttempts >= MAX_PERMISSION_PAGE_ATTEMPTS) {
            Log.w(TAG, "授权页跳转已达上限，转手动安装")
            exportApkForManualInstall(context, apkPath)
            return
        }
        permissionPageAttempts++

        val candidates = listOf(
            // 部分 ROM 只认带包名的页面
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
            },
            // 部分 ROM 只提供全局页面
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            // 兜底：应用详情页里也有「安装未知应用」开关
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
        )

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w(TAG, "打不开安装授权设置页", e)
            }
        }

        exportApkForManualInstall(context, apkPath)
    }

    /** 最后退路：把 APK 复制到外部可访问目录并给出完整路径，交给文件管理器/U 盘安装。 */
    private fun exportApkForManualInstall(context: Context, apkPath: String?) {
        val exportedPath = exportApkPath(context, apkPath)
        val text = if (exportedPath != null) {
            "无法打开安装授权设置，安装包已导出到：$exportedPath，请用文件管理器打开该文件完成安装"
        } else {
            "无法打开安装授权设置，且安装包导出失败，请重启应用后重试"
        }
        Log.w(TAG, text)
        onMain(context) {
            Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 优先放公共 Downloads（文件管理器/U 盘都看得到），失败再退回应用自己的外部文件目录。
     * Android 11+ 未授予「管理全部文件」时公共目录不可写，此时只能给出应用目录路径。
     */
    @Suppress("DEPRECATION")
    private fun exportApkPath(context: Context, apkPath: String?): String? {
        val source = apkPath?.let(::File)?.takeIf { it.exists() } ?: return null
        val targets = listOfNotNull(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            context.getExternalFilesDir(null),
        )
        for (dir in targets) {
            try {
                if (!dir.exists() && !dir.mkdirs()) continue
                return File(dir, source.name)
                    .apply { writeBytes(source.readBytes()) }
                    .absolutePath
            } catch (e: Exception) {
                Log.w(TAG, "导出到 ${dir.absolutePath} 失败", e)
            }
        }
        return null
    }
}
