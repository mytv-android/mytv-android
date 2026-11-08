package com.github.mytv.android.ui.utils

import android.Manifest
import android.app.Activity
import android.content.Context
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

                // 部分定制 ROM（尤其是电视盒子）该接口恒返回 false，但安装器其实可用，
                // 所以不能断言「一定没授予」，只提示状态未刷新。
                if (!hasPermission) {
                    Snackbar.show(
                        "安装未知应用 状态未刷新，若已开启开关请直接重试更新",
                        type = SnackbarType.ERROR,
                    )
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
                // 电视盒子上这一页经常缺失：带包名 → 不带包名 → 应用详情页逐级降级
                runCatching {
                    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    launcher.launch(intent)
                }.onFailure {
                    runCatching {
                        launcher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
                    }.onFailure {
                        runCatching {
                            launcher.launch(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                            )
                        }.onFailure {
                            Snackbar.show(
                                "无法找到对应的设置项，请手动授予 应用内安装其他应用 权限。",
                                type = SnackbarType.ERROR,
                            )
                        }
                    }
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

/**
 * Android 17（API 37）本地网络保护是否适用于本应用：只有 API 37+ 且 targetSdk ≥ 37 才需要。
 * targetSdk ≤ 36 时 INTERNET 隐式授予本地网络访问，此时申请会被系统直接拒绝，故不能申请。
 */
fun isLocalNetworkPermissionRequired(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 37 && context.applicationInfo.targetSdkVersion >= 37

/** 本地网络访问是否已就绪（不需要时视为已就绪） */
fun hasLocalNetworkPermission(context: Context): Boolean =
    !isLocalNetworkPermissionRequired(context) ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) ==
        PackageManager.PERMISSION_GRANTED

@Composable
fun rememberLocalNetworkPermission(): Pair<Boolean, () -> Unit> {

    val context = LocalContext.current

    var hasPermission by remember { mutableStateOf(true) }
    // 是否已弹过系统对话框：弹过之后系统不再展示（拒绝/不再询问、或在设置里撤销过），只能转设置页
    var requested by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted

        if (!granted) {
            Snackbar.show("未授予 本地网络访问 权限", type = SnackbarType.ERROR)
        }
    }

    fun requestPermission() {
        if (hasPermission || !isLocalNetworkPermissionRequired(context)) return

        val activity = context as? Activity
        if (requested && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_LOCAL_NETWORK)
        ) {
            openAppDetailsSettings(context)
            return
        }
        requested = true
        launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    LaunchedEffect(Unit) {
        hasPermission = hasLocalNetworkPermission(context)
    }

    return Pair(hasPermission, ::requestPermission)
}

/** 权限被系统拒绝后转应用详情设置页，让用户手动授予（系统不再弹窗时的唯一入口） */
private fun openAppDetailsSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", context.packageName, null))
        )
    }.onFailure {
        Snackbar.show("无法找到对应的设置项，请手动授予 本地网络访问 权限", type = SnackbarType.ERROR)
    }
}
