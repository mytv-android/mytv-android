package com.tvbus.engine

/**
 * tvbus 引擎回调。
 *
 * 接口名与六个方法的签名由 `libtvcore.so` 的 JNI 符号固定（native 侧按
 * `com/tvbus/engine/Listener` + `(Ljava/lang/String;)V` 查找），改成别的名字或签名回调就收不到。
 * 全部回调都来自引擎线程，不要在这里做阻塞操作。
 */
interface Listener {
    fun onInited(result: String)
    fun onStart(result: String)
    fun onPrepared(result: String)
    fun onInfo(result: String)
    fun onStop(result: String)
    fun onQuit(result: String)
}
