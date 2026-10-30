package com.github.mytv.android.utlis

import android.content.Context
import android.net.ConnectivityManager
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Loggable
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 本机局域网 IPv4：Wi-Fi / 以太网优先，其余网卡只作兜底。
 *
 * 一台设备可能同时有多个 IPv4：电视开着 Wi-Fi Direct 时 p2p0 会拿到 192.168.49.1 之类
 * 与家庭局域网不同网段的地址，USB/蓝牙共享网络、蜂窝、VPN/TUN 也各有地址。
 * 只有 Wi-Fi / 以太网那个是手机所在局域网能访问的，所以按网卡优先级取，
 * 前面的网卡没有可用 IPv4 时才退到后面的（如只有 USB 共享网络上着网时 usb0 才是唯一入口）。
 *
 * 之后再看当前活动网络：Android 只让未绑定 Network 的 socket 走默认网络，
 * 多网口设备上展示非默认网卡的地址时手机 SYN 能到设备、回包却出不到那张卡。
 * 169.254.x.x 是链路本地地址，手机按它访问不到，只在没有别的地址时兜底。
 */
object LanIp : Loggable("LanIp") {

    private const val DEFAULT_IP = "127.0.0.1"

    fun get(): String {
        val interfaces = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        }.onFailure { log.w("枚举网卡失败: ${it.message}") }.getOrDefault(emptyList())

        val lanAddresses = mutableListOf<Inet4Address>()
        val otherAddresses = mutableListOf<Inet4Address>()
        for (intf in interfaces) {
            if (!intf.isUp || intf.isLoopback) continue
            for (addr in intf.inetAddresses.toList()) {
                if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                (if (isLanInterface(intf.name)) lanAddresses else otherAddresses).add(addr)
            }
        }

        val addresses = lanAddresses + otherAddresses
        return addresses.firstOrNull { !it.isLinkLocalAddress }?.hostAddress
            ?: activeNetworkIpv4()
            ?: addresses.firstOrNull()?.hostAddress
            ?: DEFAULT_IP
    }

    /** Wi-Fi / 以太网网卡：手机所在局域网的入口。其余（p2p、usb/rndis、rmnet、tun…）都排在后面 */
    private fun isLanInterface(name: String): Boolean =
        name.startsWith("wlan") || name.startsWith("eth")

    private fun activeNetworkIpv4(): String? = runCatching {
        val cm = Globals.context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching null
        val network = cm.activeNetwork ?: return@runCatching null
        cm.getLinkProperties(network)?.linkAddresses
            ?.firstOrNull {
                val addr = it.address
                addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress
            }
            ?.address
            ?.hostAddress
    }.getOrNull()
}
