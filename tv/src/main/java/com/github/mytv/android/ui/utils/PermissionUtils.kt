package com.github.mytv.android.ui.utils

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarType

@Composable
fun rememberCanRequestPackageInstallsPermission(): Pair<Boolean, () -> Unit> {

    val context = LocalContext.current

    var hasPermission by remember { mutableStateOf(false) }

    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                hasPermission = context.packageManager.canRequestPackageInstalls()

                if (!hasPermission) {
                    Snackbar.show("未授予 应用内安装其他应用 权限", type = SnackbarType.ERROR)
                }
            }
        }

    fun requestPermission() {
        if (hasPermission) return

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            hasPermission = true
        } else {
            hasPermission = context.packageManager.canRequestPackageInstalls()

            if (!hasPermission) {
                runCatching {
                    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    launcher.launch(intent)
                }.onFailure {
                    Snackbar.show(
                        "无法找到对应的设置项，请手动授予 应用内安装其他应用 权限。",
                        type = SnackbarType.ERROR,
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) true
        else context.packageManager.canRequestPackageInstalls()
    }

    return Pair(hasPermission, ::requestPermission)
}

@Composable
fun rememberReadExternalStoragePermission(): Pair<Boolean, () -> Unit> {

    val context = LocalContext.current

    var hasPermission by remember { mutableStateOf(false) }

    val storagePermissions = remember {
        arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
    }

    fun currentState(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            storagePermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        } else true
    }

    val launcherAfterR =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                hasPermission = Environment.isExternalStorageManager()

                if (!hasPermission) {
                    Snackbar.show("未授予 管理全部文件 权限", type = SnackbarType.ERROR)
                }
            }
        }

    val launcherAfterM = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        hasPermission = currentState()

        if (!hasPermission) {
            Snackbar.show("未授予 读取/写入外部存储 权限", type = SnackbarType.ERROR)
        }
    }

    fun requestPermission() {
        if (hasPermission) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val intent =
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                launcherAfterR.launch(intent)
            }.onFailure {
                // 部分 ROM 不提供按包名的入口，退回通用的「所有文件访问」设置页
                runCatching {
                    launcherAfterR.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }.onFailure {
                    Snackbar.show(
                        "无法找到对应的设置项，请手动授予 管理全部文件 权限",
                        type = SnackbarType.ERROR,
                    )
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            launcherAfterM.launch(storagePermissions)
        } else {
            hasPermission = true
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = currentState()
    }

    return Pair(hasPermission, ::requestPermission)
}

@Composable
fun rememberNotificationPermission(): Pair<Boolean, () -> Unit> {

    val context = LocalContext.current

    var hasPermission by remember { mutableStateOf(false) }

    val checkGranted = { NotificationManagerCompat.from(context).areNotificationsEnabled() }

    val launcherAfterT = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        hasPermission = checkGranted()

        if (!hasPermission) {
            Snackbar.show("未授予 通知 权限", type = SnackbarType.ERROR)
        }
    }

    val launcherSettings = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        hasPermission = checkGranted()
    }

    fun requestPermission() {
        if (hasPermission) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            launcherAfterT.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                launcherSettings.launch(intent)
            }.onFailure {
                Snackbar.show(
                    "无法找到对应的设置项，请手动授予 通知 权限",
                    type = SnackbarType.ERROR,
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = checkGranted()
    }

    return Pair(hasPermission, ::requestPermission)
}

@Composable
fun rememberReadPhoneStatePermission(): Pair<Boolean, () -> Unit> {

    val context = LocalContext.current

    var hasPermission by remember { mutableStateOf(false) }

    val checkGranted = {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    val launcherAfterM = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        hasPermission = checkGranted()

        if (!hasPermission) {
            Snackbar.show("未授予 读取电话状态 权限", type = SnackbarType.ERROR)
        }
    }

    fun requestPermission() {
        if (hasPermission) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            launcherAfterM.launch(Manifest.permission.READ_PHONE_STATE)
        } else {
            hasPermission = true
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) checkGranted() else true
    }

    return Pair(hasPermission, ::requestPermission)
}

@Composable
fun rememberOverlayPermission(): Pair<Boolean, () -> Unit> {

    val context = LocalContext.current

    var hasPermission by remember { mutableStateOf(false) }

    val checkGranted = { Settings.canDrawOverlays(context) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasPermission = checkGranted()

        if (!hasPermission) {
            Snackbar.show("未授予 显示在其他应用上层 权限", type = SnackbarType.ERROR)
        }
    }

    fun requestPermission() {
        if (hasPermission) return

        runCatching {
            // 带包名的入口只在部分 ROM 上提供，失败退回通用的悬浮窗管理页
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                .setData(Uri.parse("package:${context.packageName}"))
            launcher.launch(intent)
        }.onFailure {
            runCatching {
                launcher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            }.onFailure {
                Snackbar.show(
                    "无法找到对应的设置项，请手动授予 显示在其他应用上层 权限",
                    type = SnackbarType.ERROR,
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = checkGranted()
    }

    return Pair(hasPermission, ::requestPermission)
}

@Composable
fun rememberNearbyWifiDevicesPermission(): Pair<Boolean, () -> Unit> {

    val context = LocalContext.current

    var hasPermission by remember { mutableStateOf(false) }

    // API 33+ 用 NEARBY_WIFI_DEVICES；API 23-32 的 Wi-Fi Direct（P2P）操作按系统要求走定位权限
    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            emptyArray()
        }

    fun currentState(): Boolean {
        val permissions = requiredPermissions()
        if (permissions.isEmpty()) return true
        return permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        hasPermission = currentState()

        if (!hasPermission) {
            Snackbar.show("未授予 附近设备/Wi-Fi 直连 权限", type = SnackbarType.ERROR)
        }
    }

    fun requestPermission() {
        if (hasPermission) return

        val permissions = requiredPermissions()
        if (permissions.isEmpty()) {
            hasPermission = true
        } else {
            launcher.launch(permissions)
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = currentState()
    }

    return Pair(hasPermission, ::requestPermission)
}
