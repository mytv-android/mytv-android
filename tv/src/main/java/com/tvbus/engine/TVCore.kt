package com.tvbus.engine

import android.content.Context

/**
 * tvbus P2P 引擎的 JNI 桥。
 *
 * 类名与包名不能改：native 符号是 `Java_com_tvbus_engine_TVCore_*`。
 *
 * 两套引擎的符号集不一样，声明时按"多的那套"来，调用方负责降级：
 * - 公开 SDK（0.6.51，内置分发）15 个 native 符号，**没有** [setAuthUrl]/[setUsername]/
 *   [setPassword]/[setMKBroker]/[setDomainSuffix]——调它们是 `UnsatisfiedLinkError`，
 *   由 `TvbusEngine.applyOptional` 包在 try 里只记日志。
 * - provider 引擎（ytv9x 的 `tvbus.so`）29 个符号，上面五个都有。
 *
 * 签名是逐个反汇编核过的（ARM32 AAPCS：`push {8}` + `sub sp,#0x10` 后读 `[sp,#0x30]`
 * 就是入口栈上第一个参数）：五个 setter 与 [setOption] 都只读预期数量的栈参数，
 * `setServPort`/`setPlayPort`/`setRunningMode` 读 16/32 位整型，`run`/`stop`/`quit`
 * 是 `mov r0, r2` 尾调内部函数（只吃 handle）。**猜错签名不是抛异常，是直接崩**，
 * 所以这里没有声明 `stop2`/`getVersion`/`getPlayPort`/`description`/`diagnose`/
 *   `err2String`/`setSockPath`/`getSockPath`/`setTCPOnly`/`setTotalConns`/
 *   `setInboundConns`/`setUrl`——没有需要它们的场景，不为了"包全"而猜。
 *
 * [init] 的 Context：公开 SDK 的 `init` 吃 4 个参数（带 Context），provider 引擎的只吃 3 个
 * （反汇编确认它从不读入口栈），多传的这个参数被忽略，两套都能用同一个声明。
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

    /**
     * 以下五个只有 provider 引擎才有（公开 SDK 把这些 JNI 符号砍了）。
     * 调不到会抛 UnsatisfiedLinkError，由调用方 [com.github.mytv.android.ui.screensold.videoplayer.player.tvbus.TvbusEngine]
     * 包在 try 里降级，所以这里照实声明、不做存在性判断。
     */
    fun setAuthUrl(url: String) = setAuthUrl(handle, url)

    fun setUsername(name: String) = setUsername(handle, name)

    fun setPassword(pass: String) = setPassword(handle, pass)

    fun setMKBroker(broker: String) = setMKBroker(handle, broker)

    fun setDomainSuffix(domain: String) = setDomainSuffix(handle, domain)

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

    private external fun setAuthUrl(handle: Long, url: String)

    private external fun setUsername(handle: Long, name: String)

    private external fun setPassword(handle: Long, pass: String)

    private external fun setMKBroker(handle: Long, broker: String)

    private external fun setDomainSuffix(handle: Long, domain: String)
}
