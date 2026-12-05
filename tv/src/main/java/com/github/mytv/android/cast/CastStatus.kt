package com.github.mytv.android.cast

import java.util.concurrent.atomic.AtomicInteger

/**
 * 投屏接收各组件运行状态的内存登记表（进程内单例）：
 * [CastReceiverService]（服务存活 / AirPlay 承载方式）、[DlnaRenderer]、[MiracastSink]、
 * [CastV2Server] 在启停与失败点直接写入；设置页「投屏接收面板」轮询 [snapshot] 展示。
 * 只存枚举与数字（展示文案由 UI 层按语言映射），不落盘、不跨进程。
 */
object CastStatus {

    /** AirPlay 承载方式：原生组件 / 经典兼容路由（与 DLNA 同口，仅视频推送） */
    enum class AirPlayMode { OFF, NATIVE, CLASSIC }

    /** Miracast 不可用原因（UI 按语言映射文案；NONE = 正常运行或未启用） */
    enum class MiracastReason {
        NONE, NEED_API_28, NO_WIFI_DIRECT, NO_PERMISSION, WIFI_OFF,
        INIT_FAILED, WFD_IE_FAILED, GROUP_FAILED, RTSP_PORT_BUSY,
    }

    /** 前台服务存活（各组件状态以此为前提） */
    @Volatile var serviceAlive = false

    /** DLNA 接收端（DMR；经典 AirPlay 路由同端口） */
    @Volatile var dlnaRunning = false
    @Volatile var dlnaPort = 0

    /** AirPlay 承载方式与原生组件缺失标记（缺失 → 面板提示去组件页安装） */
    @Volatile var airplayMode = AirPlayMode.OFF
    @Volatile var airplayNativeMissing = false

    /** Miracast(WFD) 接收端 */
    @Volatile var miracastRunning = false
    @Volatile var miracastReason = MiracastReason.NONE

    /** Google Cast(CASTV2) 接收端 */
    @Volatile var castv2Running = false
    @Volatile var castv2Port = 0

    /** 小米米联(MiLink)接收端 */
    @Volatile var milinkRunning = false
    @Volatile var milinkPort = 0

    /** 米联镜像会话进行中（start 已收到，WFD 收流中） */
    @Volatile var milinkSessionActive = false

    /** 小米 MiPlay（妙播/米连）接收端 */
    @Volatile var miplayRunning = false
    @Volatile var miplayPort = 0

    /** MiPlay 投送会话进行中（OPEN 已收到，反向 WFD 收流中） */
    @Volatile var miplaySessionActive = false

    /** 乐播(Lelink)接收端（小米「投屏」列表靠它发现非小米设备） */
    @Volatile var lelinkRunning = false
    @Volatile var lelinkPort = 0

    /** 乐播镜像会话进行中（已收到 avcC，正在出画面） */
    @Volatile var lelinkSessionActive = false

    /** 累计接受的发送端连接数（发送端例行扫描也计入，跨服务重启累计） */
    val castv2Connections = AtomicInteger(0)

    /** UI 轮询用的瞬时快照（纯值对象，直接替换触发重组） */
    data class Snapshot(
        val serviceAlive: Boolean,
        val dlnaRunning: Boolean,
        val dlnaPort: Int,
        val airplayMode: AirPlayMode,
        val airplayNativeMissing: Boolean,
        val miracastRunning: Boolean,
        val miracastReason: MiracastReason,
        val castv2Running: Boolean,
        val castv2Port: Int,
        val castv2Connections: Int,
        val milinkRunning: Boolean,
        val milinkPort: Int,
        val milinkSessionActive: Boolean,
        val miplayRunning: Boolean,
        val miplayPort: Int,
        val miplaySessionActive: Boolean,
        val lelinkRunning: Boolean,
        val lelinkPort: Int,
        val lelinkSessionActive: Boolean,
    )

    fun snapshot(): Snapshot = Snapshot(
        serviceAlive = serviceAlive,
        dlnaRunning = dlnaRunning,
        dlnaPort = dlnaPort,
        airplayMode = airplayMode,
        airplayNativeMissing = airplayNativeMissing,
        miracastRunning = miracastRunning,
        miracastReason = miracastReason,
        castv2Running = castv2Running,
        castv2Port = castv2Port,
        castv2Connections = castv2Connections.get(),
        milinkRunning = milinkRunning,
        milinkPort = milinkPort,
        milinkSessionActive = milinkSessionActive,
        miplayRunning = miplayRunning,
        miplayPort = miplayPort,
        miplaySessionActive = miplaySessionActive,
        lelinkRunning = lelinkRunning,
        lelinkPort = lelinkPort,
        lelinkSessionActive = lelinkSessionActive,
    )

    /** 服务整体销毁（onDestroy）时统一复位；连接计数保留累计值 */
    fun reset() {
        serviceAlive = false
        dlnaRunning = false
        dlnaPort = 0
        airplayMode = AirPlayMode.OFF
        airplayNativeMissing = false
        miracastRunning = false
        miracastReason = MiracastReason.NONE
        castv2Running = false
        castv2Port = 0
        milinkRunning = false
        milinkPort = 0
        milinkSessionActive = false
        miplayRunning = false
        miplayPort = 0
        miplaySessionActive = false
        lelinkRunning = false
        lelinkPort = 0
        lelinkSessionActive = false
    }
}
