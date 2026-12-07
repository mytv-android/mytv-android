package com.github.mytv.android.ui.screen.update

import android.content.Context
import android.os.Build
import com.github.mytv.android.R
import com.github.mytv.core.data.entities.git.GitRelease
import java.io.File
import java.security.MessageDigest

object UpdateApkVerifier {

    private val sha256Pattern = Regex("^[0-9a-fA-F]{64}$")

    internal fun isValidSha256(raw: String): Boolean =
        sha256Pattern.matches(raw.trim().removePrefix("sha256:"))

    /**
     * 更新包只校验发布方 SHA-256 与设备 minSdk。
     * 包名、版本号与签名由系统安装器最终裁决，避免应用层误判挡住官方更新。
     */
    fun verify(context: Context, apkFile: File, release: GitRelease) {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_invalid_package))
        }

        if (!isValidSha256(release.sha256)) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_sha256_missing))
        }
        val expectedSha256 = release.sha256.trim().removePrefix("sha256:")
        if (!sha256(apkFile).equals(expectedSha256, ignoreCase = true)) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_sha256_failed))
        }

        val archive = try {
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } catch (e: Exception) {
            throw IllegalStateException(
                context.getString(R.string.ui_update_verify_invalid_package),
                e,
            )
        } ?: throw IllegalStateException(context.getString(R.string.ui_update_verify_invalid_package))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val minSdk = archive.applicationInfo?.minSdkVersion ?: 0
            if (minSdk > Build.VERSION.SDK_INT) {
                throw IllegalStateException(context.getString(R.string.ui_update_verify_min_sdk))
            }
        }
    }

    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
