package com.tvbus.engine

import android.content.Context

/**
 * tvbus P2P 引擎的 JNI 桥。
 *
 * 只包 `libtvcore.so` 实际导出的方法（15 个 native 符号里除 `stop2`/`getVersion`/`getPlayPort`
 * 外的 12 个，那三个的签名没有可参考的落地实现，宁可不声明也不能猜错——猜错就是
 * UnsatisfiedLinkError 或直接崩）。上游老版本 SDK 的 setAuthUrl/setUsername/setPassword/
 * setDomainSuffix/setMKBroker 在当前 .so 里已经没有了，provider 参数统一走 [setOption]。
 *
 * 类名与包名不能改：native 符号是 `Java_com_tvbus_engine_TVCore_*`。
 */
class TVCore(private val soPath: String) {

    private val handle: Long

    init {
        // 引擎在 filesDir/tvbus_libs/<abi>/ 下，loadLibrary 找不到，只能按绝对路径加载。
        // NativeLibraryManager 装载组件时已经 load 过同一个文件，重复 load 同一个路径是无害的。
        System.load(soPath)
        handle = initialise()
        // 引擎返回 0/-1 都算初始化失败，继续往下调必崩
        if (handle == 0L || handle == -1L) {
            throw IllegalStateException("TVBus initialise failed: $handle")
        }
    }

    /** 服务端口；0 表示让引擎自己选 */
    fun setServPort(port: Int) = setServPort(handle, port)

    /** 本地 HLS 服务端口，引擎在这个端口上吐 `http://127.0.0.1:<port>/<chid>/index.m3u8` */
    fun setPlayPort(port: Int) = setPlayPort(handle, port)

    fun setRunningMode(mode: Int) = setRunningMode(handle, mode)

    fun setListener(listener: Listener) = setListener(handle, listener)

    /** provider 私有源的可选参数，key/value 由源描述符给出，不猜 */
    fun setOption(key: String, value: String) = setOption(handle, key, value)

    fun init(context: Context): Int = init(handle, context)

    /** 引擎主循环，会一直阻塞；必须在独立线程调用 */
    fun run(): Int = run(handle)

    fun start(url: String) = start(handle, url)

    /** 私有频道带 access code 起播 */
    fun start(url: String, accessCode: String) = start2(handle, url, accessCode)

    fun stop() = stop(handle)

    fun quit() = quit(handle)

    private external fun initialise(): Long

    private external fun init(handle: Long, context: Context): Int

    private external fun run(handle: Long): Int

    private external fun start(handle: Long, url: String)

    private external fun start2(handle: Long, url: String, accessCode: String)

    private external fun stop(handle: Long)

    private external fun quit(handle: Long)

    private external fun setListener(handle: Long, listener: Listener)

    private external fun setServPort(handle: Long, port: Int)

    private external fun setPlayPort(handle: Long, port: Int)

    private external fun setRunningMode(handle: Long, mode: Int)

    private external fun setOption(handle: Long, key: String, value: String)
}
