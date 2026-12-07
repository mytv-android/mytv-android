package com.github.mytv.android.ui.screen.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.R
import com.github.mytv.core.data.entities.git.GitRelease
import com.github.mytv.core.data.network.GithubReleaseDownloader
import com.github.mytv.core.data.repositories.git.GitRepository
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.util.utils.ApkInstallState
import com.github.mytv.core.util.utils.ApkInstallStatus
import com.github.mytv.core.util.utils.ApkInstaller
import com.github.mytv.core.util.utils.compareVersion
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class UpdateViewModel(
    debugLatestRelease: GitRelease? = null,
) : ViewModel() {
    private val log = Logger.create("UpdateViewModel")

    private var _isChecking = false

    private var _isUpdating by mutableStateOf(false)
    val isUpdating get() = _isUpdating

    private var _isUpdateAvailable by mutableStateOf(false)
    val isUpdateAvailable get() = _isUpdateAvailable

    private var _installPermissionRequired by mutableStateOf(false)
    val installPermissionRequired get() = _installPermissionRequired

    private var _latestRelease by mutableStateOf(debugLatestRelease ?: GitRelease())
    val latestRelease get() = _latestRelease

    private var downloadedApk: File? = null
    val downloadedApkPath: String?
        get() = downloadedApk?.absolutePath

    suspend fun checkUpdate(currentVersion: String, channel: String) {
        if (_isChecking) return
        if (_isUpdateAvailable) return

        try {
            log.i("开始检查更新（${channel}）...")

            _isChecking = true
            val releaseUrl = Constants.GIT_RELEASE_LATEST_URL[channel] ?: return
            _latestRelease = GitRepository().latestRelease(releaseUrl, BuildConfig.FLAVOR)
            _isUpdateAvailable = _latestRelease.version.compareVersion(currentVersion) > 0
            ApkInstallStatus.publish(Globals.context, ApkInstallState.Idle)

            log.i("最新版本: ${_latestRelease.version}")
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log.e("检查更新失败", ex)
            _latestRelease = _latestRelease.copy(description = ex.message ?: "检查更新失败")
        } finally {
            _isChecking = false
        }
    }

    suspend fun downloadAndUpdate() {
        if (!_isUpdateAvailable || _isUpdating) return

        val release = _latestRelease
        val updateDir = File(Globals.fileDir, "updates").apply { mkdirs() }
        val tempFile = File(updateDir, "latest.apk.part")
        val targetFile = File(updateDir, "latest.apk")

        try {
            log.i("开始下载更新...")
            Snackbar.show(
                Globals.context.getString(R.string.ui_update_download_started),
                leadingLoading = true,
                duration = 10_000,
                id = "downloadProcess",
            )

            _isUpdating = true
            _installPermissionRequired = false
            downloadedApk = null
            ApkInstallStatus.publish(Globals.context, ApkInstallState.Idle)

            if (!UpdateApkVerifier.isValidSha256(release.sha256)) {
                throw IllegalStateException(
                    Globals.context.getString(R.string.ui_update_verify_sha256_missing),
                )
            }
            withContext(Dispatchers.IO) {
                GithubReleaseDownloader.download(
                    assetUrl = release.downloadUrl,
                    dest = tempFile,
                    expectedSha256 = release.sha256.trim().removePrefix("sha256:"),
                ) { progress ->
                    val percent = (progress.coerceIn(0f, 1f) * 100f).toInt()
                    Snackbar.show(
                        Globals.context.getString(R.string.ui_update_downloading_progress, percent),
                        leadingLoading = true,
                        duration = 10_000,
                        id = "downloadProcess",
                    )
                }
                UpdateApkVerifier.verify(Globals.context, tempFile, release)

                if (targetFile.exists() && !targetFile.delete()) {
                    throw IllegalStateException(
                        Globals.context.getString(R.string.ui_update_prepare_failed),
                    )
                }
                if (!tempFile.renameTo(targetFile)) {
                    throw IllegalStateException(
                        Globals.context.getString(R.string.ui_update_prepare_failed),
                    )
                }
            }

            downloadedApk = targetFile
            Snackbar.show(Globals.context.getString(R.string.ui_update_download_success))
            log.i("下载并校验更新成功")

            installDownloadedUpdate()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            tempFile.delete()
            val message = ex.message ?: Globals.context.getString(R.string.ui_update_download_failed)
            Snackbar.show(message, type = SnackbarType.ERROR)
            ApkInstallStatus.publish(Globals.context, ApkInstallState.Failed(message))
            log.e("下载或校验更新失败", ex)
        } finally {
            _isUpdating = false
        }
    }

    suspend fun installDownloadedUpdate() {
        val apkFile = downloadedApk ?: return
        if (!ApkInstaller.canInstallPackages(Globals.context)) {
            _installPermissionRequired = true
            return
        }

        _installPermissionRequired = false
        val result = withContext(Dispatchers.IO) {
            ApkInstaller.installApk(Globals.context, apkFile.absolutePath)
        }
        when (result) {
            ApkInstaller.InstallStartResult.Started -> Unit
            ApkInstaller.InstallStartResult.PermissionRequired -> {
                _installPermissionRequired = true
            }

            is ApkInstaller.InstallStartResult.Failed -> {
                ApkInstallStatus.publish(Globals.context, ApkInstallState.Failed(result.message))
                Snackbar.show(result.message, type = SnackbarType.ERROR)
            }
        }
    }

    fun consumeInstallPermissionRequest() {
        _installPermissionRequired = false
    }

    fun onInstallPermissionReturned() {
        if (!ApkInstaller.canInstallPackages(Globals.context)) {
            _installPermissionRequired = false
            val message = Globals.context.getString(R.string.ui_update_install_permission_denied)
            ApkInstallStatus.publish(Globals.context, ApkInstallState.Failed(message))
            Snackbar.show(message, type = SnackbarType.ERROR)
            return
        }
        if (downloadedApk == null) {
            _installPermissionRequired = false
            val message = Globals.context.getString(R.string.ui_update_install_file_missing)
            ApkInstallStatus.publish(Globals.context, ApkInstallState.Failed(message))
            Snackbar.show(message, type = SnackbarType.ERROR)
            return
        }
        viewModelScope.launch {
            installDownloadedUpdate()
        }
    }

    override fun onCleared() {
        if (instance === this) instance = null
        super.onCleared()
    }

    companion object {
        var instance: UpdateViewModel? = null
    }
}

val updateVM: UpdateViewModel
    @Composable get() = UpdateViewModel.instance ?: viewModel<UpdateViewModel>().also {
        UpdateViewModel.instance = it
    }
