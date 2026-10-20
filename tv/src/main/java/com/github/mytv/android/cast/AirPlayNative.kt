package com.github.mytv.android.cast

/**
 * AirPlay 原生接收核心（cast-native/libcastairplay.so）的 JNI 骨架。
 *
 * 阶段 A 仅供链接占位：尚无调用方，不接任何 UI/Service。
 * 阶段 B 待办：
 *  - 接运行时下载装载器，从下发目录加载 libcastairplay.so（不走 System.loadLibrary，
 *    .so 不打包进 APK），参照 PHP/Python 运行时的可选组件装载方式；
 *  - mDNS 广播（NsdManager）读取 dnssd_get_raop_txt / dnssd_get_airplay_txt 的 TXT 记录；
 *  - 音视频回调（audio_process / video_process）接到播放器/渲染层。
 */
object AirPlayNative {

    // 阶段 B：装载器就绪后在此 System.load(装载器给出的 libcastairplay.so 绝对路径)
    // init {
    //     System.load(...)
    // }

    external fun init(): Int
    external fun start()
    external fun stop()
}
