package com.github.mytv.core.util.utils

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import com.github.mytv.core.util.R
import java.io.File

object ApkInstaller {

    private const val TAG = "ApkInstaller"
    const val ACTION_INSTALL_STATUS = "com.github.mytv.core.util.action.INSTALL_STATUS"

    private const val MAX_PERMISSION_PAGE_ATTEMPTS = 2
    private var permissionPageAttempts = 0

    sealed interface InstallStartResult {
        data object Started : InstallStartResult
        data object PermissionRequired : InstallStartResult
        data class Failed(val message: String) : InstallStartResult
    }

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** 只有 Android 12+ 且本应用已经是目标包的 installer of record 时，才有机会静默更新。 */
    fun silentInstallExpected(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(context.packageName)
        }
        return installer == context.packageName
    }

    /**
     * 使用系统 PackageInstaller 会话安装 APK。APK 直接写入 session，不经过 FileProvider。
     *
     * @return Started 表示会话已提交，最终结果由 [ApkInstallStatusReceiver] 回调；
     * PermissionRequired 表示需要先授予「安装未知应用」权限。
     */
    fun installApk(
        context: Context,
        originalApkPath: String,
        allowAnyPackage: Boolean = false,
    ): InstallStartResult {
        val sourceFile = File(originalApkPath)
        if (!sourceFile.isFile) {
            return InstallStartResult.Failed(context.getString(R.string.apk_install_error_missing))
        }

        packageRejectReason(context, sourceFile, allowAnyPackage)?.let { reason ->
            Log.w(TAG, "拒绝安装：$reason")
            return InstallStartResult.Failed(reason)
        }

        if (!canInstallPackages(context)) {
            return InstallStartResult.PermissionRequired
        }

        return commitInstallSession(
            context = context,
            apkFile = sourceFile,
            targetPackageName = if (allowAnyPackage) null else context.packageName,
        )
    }

    /** 安装前核对包名、版本号、minSdk 与签名，防止应用内更新装错包、降级或签名冲突。 */
    @Suppress("DEPRECATION")
    private fun packageRejectReason(
        context: Context,
        apkFile: File,
        allowAnyPackage: Boolean,
    ): String? {
        val flags = packageInfoFlags()
        val archive = try {
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } catch (e: Exception) {
            Log.w(TAG, "解析安装包信息失败", e)
            null
        } ?: return context.getString(R.string.apk_install_error_invalid_package)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val minSdk = archive.applicationInfo?.minSdkVersion ?: 0
            if (minSdk > Build.VERSION.SDK_INT) {
                return context.getString(R.string.apk_install_error_min_sdk)
            }
        }

        if (archive.packageName != context.packageName) {
            return if (allowAnyPackage) {
                null
            } else {
                context.getString(R.string.apk_install_error_package_mismatch)
            }
        }

        val current = try {
            context.packageManager.getPackageInfo(context.packageName, flags)
        } catch (e: Exception) {
            Log.w(TAG, "读取已安装版本信息失败", e)
            return context.getString(R.string.apk_install_error_invalid_package)
        }

        if (versionCode(archive) <= versionCode(current)) {
            return context.getString(R.string.apk_install_error_version_not_newer)
        }

        if (!signaturesMatch(current, archive)) {
            return context.getString(R.string.apk_install_error_signature_mismatch)
        }

        return null
    }

    @Suppress("DEPRECATION")
    private fun packageInfoFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

    @Suppress("DEPRECATION")
    private fun versionCode(packageInfo: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            packageInfo.versionCode.toLong()
        }

    @Suppress("DEPRECATION")
    private fun signaturesMatch(current: PackageInfo, archive: PackageInfo): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val currentSigning = current.signingInfo ?: return false
            val archiveSigning = archive.signingInfo ?: return false
            val currentSigners = currentSigning.apkContentsSigners
            val archiveSigners = archiveSigning.apkContentsSigners
            currentSigners.size == archiveSigners.size &&
                archiveSigners.all { archiveSigner ->
                    currentSigners.any { it == archiveSigner }
                }
        } else {
            val currentSigners = current.signatures ?: return false
            val archiveSigners = archive.signatures ?: return false
            currentSigners.size == archiveSigners.size &&
                archiveSigners.all { archiveSigner ->
                    currentSigners.any { it == archiveSigner }
                }
        }

    private fun commitInstallSession(
        context: Context,
        apkFile: File,
        targetPackageName: String?,
    ): InstallStartResult {
        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        var committed = false
        return try {
            installer.mySessions.forEach { session ->
                runCatching { installer.abandonSession(session.sessionId) }
            }

            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            ).apply {
                targetPackageName?.let { setAppPackageName(it) }
                setSize(apkFile.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setInstallReason(PackageManager.INSTALL_REASON_USER)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
                }
            }

            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apkFile.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apkFile.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            session.fsync(output)
                        } else {
                            output.flush()
                        }
                    }
                }

                val resultIntent = Intent(context, ApkInstallStatusReceiver::class.java)
                    .setAction(ACTION_INSTALL_STATUS)
                var flags = PendingIntent.FLAG_UPDATE_CURRENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    flags = flags or PendingIntent.FLAG_MUTABLE
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    resultIntent,
                    flags,
                )
                ApkInstallStatus.publish(context, ApkInstallState.Installing)
                session.commit(pendingIntent.intentSender)
                committed = true
            }

            InstallStartResult.Started
        } catch (e: Exception) {
            Log.w(TAG, "PackageInstaller 会话异常", e)
            if (committed) {
                // commit 后会话归系统所有，关闭异常不能再 abandon 或覆盖最终回调状态。
                InstallStartResult.Started
            } else {
                if (sessionId >= 0) {
                    runCatching { installer.abandonSession(sessionId) }
                }
                val message = context.getString(
                    R.string.apk_install_error_session_failed,
                    e.message ?: context.getString(R.string.apk_install_error_unknown),
                )
                ApkInstallStatus.publish(context, ApkInstallState.Failed(message))
                InstallStartResult.Failed(message)
            }
        }
    }

    /**
     * 打开「安装未知应用」授权页。电视盒子上这一页经常缺失，按
     * 带包名 → 不带包名 → 应用详情页逐级降级；跳转次数有上限，
     * 超限（或三级都打不开）时把 APK 导出到外部目录，让用户手动安装。
     */
    fun requestInstallPermission(context: Context, apkPath: String? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (canInstallPackages(context)) {
            permissionPageAttempts = 0
            return
        }

        if (permissionPageAttempts >= MAX_PERMISSION_PAGE_ATTEMPTS) {
            Log.w(TAG, "授权页跳转已达上限，转手动安装")
            exportApkForManualInstall(context, apkPath)
            return
        }
        permissionPageAttempts++

        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
            },
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            },
        )

        for (intent in candidates) {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w(TAG, "打不开安装授权设置页", e)
            }
        }

        exportApkForManualInstall(context, apkPath)
    }

    private fun exportApkForManualInstall(context: Context, apkPath: String?) {
        val exportedPath = exportApkPath(context, apkPath)
        val text = if (exportedPath != null) {
            context.getString(R.string.apk_install_exported, exportedPath)
        } else {
            context.getString(R.string.apk_install_export_failed)
        }
        Log.w(TAG, text)
        onMain(context) {
            Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
        }
    }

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
                return File(dir, source.name).apply {
                    source.inputStream().use { input ->
                        outputStream().use { output -> input.copyTo(output) }
                    }
                }.absolutePath
            } catch (e: Exception) {
                Log.w(TAG, "导出到 ${dir.absolutePath} 失败", e)
            }
        }
        return null
    }

    private fun onMain(context: Context, block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else Handler(Looper.getMainLooper()).post(block)
    }
}
