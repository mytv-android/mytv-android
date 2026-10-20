package com.github.mytv.android.cast

import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * 投屏中枢：UI 只面对它。
 * 聚合 DLNA（[DlnaCastSender]）、AirPlay（[AirPlaySender]）与 Google Cast
 * （[CastSender]）三个发送端的设备列表 / 当前目标 / 状态，控制命令按设备协议分发。
 */
object CastCenter {

    private val log = Logger.create("CastCenter")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 三个发送端合并的设备列表（DLNA、AirPlay、Google Cast 依次，各段内按名称排序；同名不同协议都保留） */
    val devices: StateFlow<List<CastDevice>> =
        combine(DlnaCastSender.devices, AirPlaySender.devices, CastSender.devices) { dlna, airplay, cast ->
            dlna + airplay + cast
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** 当前投屏目标（三个发送端互斥使用，取非空者） */
    val activeDevice: StateFlow<CastDevice?> =
        combine(DlnaCastSender.activeDevice, AirPlaySender.activeDevice, CastSender.activeDevice) { dlna, airplay, cast ->
            cast ?: airplay ?: dlna
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 投屏状态：任一发送端非 IDLE 取该值，否则 IDLE */
    val state: StateFlow<CastState> =
        combine(DlnaCastSender.state, AirPlaySender.state, CastSender.state) { dlna, airplay, cast ->
            if (dlna != CastState.IDLE) dlna else if (airplay != CastState.IDLE) airplay else cast
        }.stateIn(scope, SharingStarted.Eagerly, CastState.IDLE)

    /** 同时开始三个协议的设备扫描（各自幂等） */
    fun startScan() {
        DlnaCastSender.startScan()
        AirPlaySender.startScan()
        CastSender.startScan()
    }

    /** 停止三个协议的扫描并清空设备列表 */
    fun stopScan() {
        DlnaCastSender.stopScan()
        AirPlaySender.stopScan()
        CastSender.stopScan()
    }

    /** 投屏：按设备协议分发到对应发送端 */
    suspend fun cast(device: CastDevice, url: String, title: String) {
        log.i("投屏分发: ${device.name} (${device.protocol})")
        when (device.protocol) {
            CastProtocol.DLNA -> DlnaCastSender.cast(device, url, title)
            CastProtocol.AIRPLAY -> AirPlaySender.cast(device, url, title)
            CastProtocol.GOOGLE_CAST -> CastSender.cast(device, url, title)
        }
    }

    /** 断开投屏：三个发送端都断（各自幂等，只有持有目标的那个会下发 Stop） */
    suspend fun disconnect() {
        DlnaCastSender.disconnect()
        AirPlaySender.disconnect()
        CastSender.disconnect()
    }
}
