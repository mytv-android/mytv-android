package com.github.mytv.android.cast

import android.os.Build
import android.util.Log
import com.github.mytv.android.utlis.NativeLibReadOnly
import com.github.mytv.core.data.utils.Globals
import java.io.File

/**
 * AirPlay 原生接收核心（cast-native/libcastairplay.so，UxPlay libplay 移植）的 JNI 门面。
 *
 * 装载顺序：先 System.loadLibrary("castairplay")（APK 内打包场景），
 * 失败再按组件目录约定 <filesDir>/cast-airplay/<abi>/libcastairplay.so 绝对路径加载
 * （运行时下载组件，目录写法对照 NativeLibraryManager：baseDir = Globals.fileDir/<dirName>/<abi>）。
 * 产物覆盖 armeabi-v7a/arm64-v8a/x86/x86_64 四 ABI（cast-native/build.sh，libcrypto 为 API24
 * 档静态链入），在线下载安装见 [CastAirPlayRuntimeManager]。
 *
 * adb 手工验证时 push 目标（以 arm64 为例）：
 *   adb push cast-native/dist/arm64-v8a/libcastairplay.so \
 *     /data/data/com.github.mytv.android/files/cast-airplay/arm64-v8a/libcastairplay.so
 */
object AirPlayNative {

    private const val TAG = "AirPlayNative"
    private const val LIB_NAME = "castairplay"
    private const val COMPONENT_DIR = "cast-airplay"

    /**
     * 原生回调。全部在 libplay 的网络线程（httpd/RTP 线程）上回调：
     * 实现方必须非阻塞（入队/转发即可），不得直接触碰 UI。
     */
    interface Listener {
        /**
         * 镜像视频就绪。sps/pps 为含 4 字节起始码（00 00 00 01）的 NAL，
         * 可直接作为 MediaCodec csd；w/h 来自镜像协商包（video_report_size）。
         * h264：sps=SPS(csd-0)、pps=PPS(csd-1)；h265：sps=VPS+SPS+PPS 整块(csd-0)、pps 恒空。
         */
        fun onVideoStart(width: Int, height: Int, sps: ByteArray, pps: ByteArray, isH265: Boolean)

        /**
         * 一帧 Annex-B 字节流（可能含多个 NAL，起始码 00 00 00 01，可直接喂 MediaCodec）。
         * ptsUs 为该帧采集时刻换算到本机 CLOCK_REALTIME 的微秒值（libplay video_decode_struct
         * 的 ntp_time_local，与音频 NTP 同一时基）；0 表示不可用（NTP 未同步），渲染侧应退化。
         */
        fun onVideoData(data: ByteArray, ptsUs: Long)

        fun onVideoFlush()

        /** 镜像会话结束（连接断开/重置；实现方应结束镜像界面） */
        fun onVideoStop()

        /**
         * 音频流开始。fmtp 为组合串 "ct=<n>;spf=<n>;af=0x<hex>"（libplay 的 SETUP plist
         * 值，无 RTSP fmtp 原文）：ct=2 ALAC、ct=8 AAC-ELD、ct=4 AAC-LC、ct=1 PCM，
         * 采样率恒为 44100（raop_handlers.h 注释实证），spf 为每帧样本数。
         */
        fun onAudioStart(fmtp: String)

        /** 一帧音频（按 ct 为 ALAC/AAC 帧；seq 为 RTP 序号） */
        fun onAudioData(data: ByteArray, seq: Int)

        fun onAudioFlush()

        /** AirPlay dB 音量（[-144,0]，-144 为静音；线性映射见 CastMirrorActivity） */
        fun onAudioSetVolume(volumeDb: Float)

        fun onAudioStop()

        /**
         * AirPlay 视频推送（HLS 地址；标题 libplay 不提供，恒为空串）。
         * startPositionSec 为请求的起始位置（秒，POST /play 的 start-position 字段）。
         */
        fun onPlay(url: String, title: String, startPositionSec: Float)

        /** iPhone 拖进度（POST /scrub?position=<秒>）；无活跃推送会话时实现方可忽略 */
        fun onVideoScrub(positionSec: Float)

        /** iPhone 暂停/恢复（POST /rate?value=，0 暂停 / 1 播放，uxplay 同款语义） */
        fun onVideoRate(rate: Float)

        /** libplay 日志（level 为 LOGGER_* 0-8；同时已打到 logcat） */
        fun onLog(level: Int, message: String)
    }

    @Volatile
    private var loaded = false

    /** 库是否已成功加载（init/start 前置条件） */
    fun isLoaded(): Boolean = loaded

    /**
     * 幂等加载。成功返回 true；两条路径都失败打日志返回 false（调用方应回退 DLNA-only 接收）。
     */
    fun ensureLoaded(): Boolean {
        if (loaded) return true
        loaded = try {
            System.loadLibrary(LIB_NAME)
            Log.i(TAG, "loaded $LIB_NAME from APK library path")
            true
        } catch (e: UnsatisfiedLinkError) {
            loadFromComponentDir(e)
        } catch (e: SecurityException) {
            loadFromComponentDir(e)
        }
        return loaded
    }

    private fun loadFromComponentDir(firstError: Throwable): Boolean {
        val base = try {
            Globals.fileDir
        } catch (e: Throwable) {
            Log.w(TAG, "Globals.fileDir unavailable, cannot probe component dir (${e.message})")
            return false
        }
        for (abi in Build.SUPPORTED_ABIS.orEmpty()) {
            val so = File(File(base, "$COMPONENT_DIR/$abi"), "lib$LIB_NAME.so")
            if (!so.exists()) continue
            return try {
                // Android 17 起 System.load 的文件必须只读，否则 UnsatisfiedLinkError
                NativeLibReadOnly.mark(so)
                System.load(so.absolutePath)
                Log.i(TAG, "loaded $LIB_NAME from component dir: $so")
                true
            } catch (e: Throwable) {
                Log.e(TAG, "failed to load ${so.absolutePath}: ${e.message}", e)
                false
            }
        }
        Log.w(TAG, "lib$LIB_NAME.so not found in APK or $COMPONENT_DIR/<abi>/ (first error: $firstError)")
        return false
    }

    /**
     * 初始化原生核心。deviceId 与 DlnaRenderer 的 SP key CAST_AIRPLAY_DEVICEID 同值
     * （libplay 从 device_id 派生确定性配对密钥，也作为 dnssd hw_addr）。
     * 返回 0 成功，负值为失败码（-2 raop_init、-3 raop_init2，见 jni_bridge.c）。
     */
    external fun init(deviceId: String, listener: Listener): Int

    /** 绑定 httpd 端口、生成 TXT 记录（此后 get*Txt/get*Port 才有值） */
    external fun start()

    /** 停止并销毁（与 init 对称；listener 全局引用一并释放） */
    external fun stop()

    /**
     * 结束 AirPlay 视频推送（HLS）会话：播放器侧退出（用户退出播放页/切台回主界面）时调用，
     * 触发 libplay 的 raop_handle_eos 让 iPhone 端正确收尾（对应 uxplay 媒体播放器 EOS 通知）。
     * 无活跃推送会话时为空操作，可安全重复调用。
     */
    external fun notifyEos()

    /** _airplay._tcp 的 TXT 记录（dnssd_stub 生成；未 start 返回空 Map） */
    external fun getAirPlayTxt(): MutableMap<String, String>

    /** _raop._tcp 的 TXT 记录（同上） */
    external fun getRaopTxt(): MutableMap<String, String>

    /**
     * _airplay._tcp 实际端口。libplay 只有单一 RTSP/HTTP 服务端口，
     * uxplay.cpp 用同一端口注册两个服务（airplay_port = raop_port），
     * 故与 [getRaopPort] 返回值相同；未 start 返回 0。
     */
    external fun getAirPlayPort(): Int

    /** _raop._tcp 实际端口（同 [getAirPlayPort]） */
    external fun getRaopPort(): Int
}
