package com.github.mytv.android.utlis

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.github.mytv.core.data.utils.Globals
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 系统信息快照（关于页「系统信息」栏位）
 */
data class SystemInfoSnapshot(
    /** 系统版本，如 Android 13 */
    val systemVersion: String,
    /** 设备品牌 */
    val brand: String,
    /** 设备型号 */
    val model: String,
    /** SDK 版本号 */
    val sdk: Int,
    /** 网络名（WiFi SSID / 以太网 / 其他） */
    val networkName: String,
    /** 网络类型（WIFI / 以太网 / 蜂窝网络 / 无网络） */
    val networkType: String,
    /** 网络状态（已连接 / 未连接） */
    val networkStatus: String,
    /** 本机 IPv4 地址 */
    val ipAddress: String,
)

/**
 * 系统信息读取。所有字段均为防御性读取，异常时回退到占位值，不抛异常。
 */
object SystemInfo {

    fun snapshot(context: Context = Globals.context): SystemInfoSnapshot {
        val brand = BuildFields.brand
        val model = BuildFields.model
        val systemVersion = "Android ${BuildFields.release}"
        val sdk = BuildFields.sdkInt

        var networkName = "未知"
        var networkType = "无网络"
        var networkStatus = "未连接"
        var ipAddress = localIpAddress()

        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching
            val network = cm.activeNetwork ?: return@runCatching
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching

            networkType = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "蜂窝网络"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "其他"
            }
            networkStatus =
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "已连接"
                else "已连接（未验证）"
            networkName = when (networkType) {
                "WIFI" -> runCatching { wifiSsid(context) }.getOrNull() ?: "WIFI"
                "以太网" -> "以太网"
                else -> networkType
            }

            // 优先用当前活动网络的链路地址，拿不到时回退接口枚举
            runCatching {
                cm.getLinkProperties(network)?.linkAddresses
                    ?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
                    ?.address?.hostAddress
            }.getOrNull()?.let { ipAddress = it }
        }

        return SystemInfoSnapshot(
            systemVersion = systemVersion,
            brand = brand,
            model = model,
            sdk = sdk,
            networkName = networkName,
            networkType = networkType,
            networkStatus = networkStatus,
            ipAddress = ipAddress,
        )
    }

    @Suppress("DEPRECATION")
    private fun wifiSsid(context: Context): String? {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            ?: return null
        val ssid = wm.connectionInfo?.ssid?.trim('"') ?: return null
        if (ssid.isBlank() || ssid == "<unknown ssid>" || ssid == "0x") return null
        return ssid
    }

    private fun localIpAddress(): String {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull() ?: "127.0.0.1"
    }

    /**
     * Build 字段单独包一层，便于单元外静态检查与异常回退
     */
    private object BuildFields {
        val brand: String get() = runCatching { android.os.Build.BRAND }.getOrDefault("未知")
        val model: String get() = runCatching { android.os.Build.MODEL }.getOrDefault("未知")
        val release: String get() = runCatching { android.os.Build.VERSION.RELEASE }.getOrDefault("未知")
        val sdkInt: Int get() = runCatching { android.os.Build.VERSION.SDK_INT }.getOrDefault(0)
    }
}
