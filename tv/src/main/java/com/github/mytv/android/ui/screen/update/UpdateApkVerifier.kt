package com.github.mytv.android.ui.screen.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.github.mytv.android.R
import com.github.mytv.core.data.entities.git.GitRelease
import java.io.File
import java.security.MessageDigest

object UpdateApkVerifier {

    private val sha256Pattern = Regex("^[0-9a-fA-F]{64}$")

    fun verify(context: Context, apkFile: File, release: GitRelease) {
        if (!apkFile.isFile) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_invalid_package))
        }

        val expectedSha256 = release.sha256
            .trim()
            .let { digest -> digest.substringAfter(':', missingDelimiterValue = digest) }
            .lowercase()
        if (!sha256Pattern.matches(expectedSha256)) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_sha256_missing))
        }

        if (release.apkSize > 0 && apkFile.length() != release.apkSize) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_size_failed))
        }

        val actualSha256 = sha256(apkFile)
        if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_sha256_failed))
        }

        val flags = packageInfoFlags()
        val archive = try {
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } catch (e: Exception) {
            throw IllegalStateException(
                context.getString(R.string.ui_update_verify_invalid_package),
                e,
            )
        } ?: throw IllegalStateException(context.getString(R.string.ui_update_verify_invalid_package))

        if (archive.packageName != context.packageName) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_package_mismatch))
        }

        val current = try {
            context.packageManager.getPackageInfo(context.packageName, flags)
        } catch (e: Exception) {
            throw IllegalStateException(
                context.getString(R.string.ui_update_verify_invalid_package),
                e,
            )
        }

        if (versionCode(archive) <= versionCode(current)) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_version_not_newer))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val minSdk = archive.applicationInfo?.minSdkVersion ?: 0
            if (minSdk > Build.VERSION.SDK_INT) {
                throw IllegalStateException(context.getString(R.string.ui_update_verify_min_sdk))
            }
        }

        if (!signaturesMatch(current, archive)) {
            throw IllegalStateException(context.getString(R.string.ui_update_verify_signature_mismatch))
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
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
}
