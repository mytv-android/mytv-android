package com.github.mytv.android.js

import com.github.mytv.core.data.utils.Globals
import java.io.File

/**
 * JS 运行时：使用内置 QuickJS（quickjs-android，随 APK 分发，无需下载），
 * 与 Python/PHP 的「下载运行时」模式不同，这里只提供目录布局与就绪状态。
 */
object JsRuntimeManager {
    const val VERSION = "quickjs-android 3.2.3"

    /** JS 服务脚本与日志目录，独立于运行时（内置，不存在删除运行时的概念） */
    fun servicesDir(): File = File(Globals.fileDir, "js_services")

    fun serviceDir(serviceId: String): File = File(servicesDir(), serviceId)

    fun serviceScriptFile(serviceId: String): File = File(serviceDir(serviceId), "service.js")

    /** 宿主侧持久化存储（host.storage），JSON 对象文件 */
    fun serviceStorageFile(serviceId: String): File = File(serviceDir(serviceId), "storage.json")

    fun serviceLogFile(serviceId: String): File = File(serviceDir(serviceId), "service.log")

    fun serviceStateFile(serviceId: String): File = File(serviceDir(serviceId), "state.json")

    fun ensureServiceDir(serviceId: String): File =
        serviceDir(serviceId).apply { mkdirs() }

    fun isDeviceSupported(): Boolean = true

    fun isReady(): Boolean = true

    sealed class State {
        data object Ready : State()
        data object Unsupported : State()
    }

    fun checkStatus(): State = if (isDeviceSupported()) State.Ready else State.Unsupported
}
