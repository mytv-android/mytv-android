/*
 * JNI entry points for the vendored UxPlay AirPlay receiver core (cast-native/libplay).
 *
 * Stage B: full wiring —
 *   - all raop_callbacks_t callbacks implemented and upcalled to
 *     AirPlayNative.Listener (Java 侧在 native 线程收到回调，helper 负责按需
 *     AttachCurrentThread / DetachCurrentThread)；
 *   - dnssd stub 的 TXT 记录（raop / airplay 两条）经 getRaopTxt / getAirPlayTxt
 *     以 Map<String,String> 暴露，mDNS 广播由 Kotlin 侧 MdnsResponder 负责；
 *   - 端口来源：libplay 只有一个 RTSP/HTTP 服务端口（raop_start_httpd 绑定，
 *     raop_set_port 写回），uxplay.cpp 的 register_dnssd() 用同一个 raop_port
 *     同时注册 _raop._tcp 与 _airplay._tcp（airplay_port = raop_port），
 *     故 getAirPlayPort() 与 getRaopPort() 返回同一个实际绑定端口（raop_get_port）。
 *
 * Lifecycle mirrors uxplay.cpp's startup order:
 *   raop_init(&cbs) -> raop_set_log_callback -> raop_init2(nohold=1, device_id, "")
 *   -> [start:] dnssd_init + features(同 uxplay start_dnssd，HLS 与 h265 镜像均开启)
 *   -> raop_set_plist("hls", 1) -> raop_get_port/raop_start_httpd/raop_set_port
 *   -> raop_set_dnssd(发布配对公钥 pk) -> dnssd_register_raop/airplay(生成 TXT)
 *   -> [stop:] raop_destroy + dnssd_destroy
 * (libplay has no raop_start(); the RTSP/HTTP server is started by raop_start_httpd,
 *  RTP servers are created per-connection from the RTSP handlers.)
 *
 * Callback semantics (raop.h / raop_rtp_mirror.c / raop_rtp.c / http_handlers.h 实证):
 *   - video_process: data 为 Annex-B 字节流（libplay 把客户端的 4 字节长度前缀
 *     原地改写成 00 00 00 01 起始码），一帧回调可能含多个 NAL（nal_count）；
 *     首帧前必有一次 video_report_size（宽高来自 type-0x01 未加密包）。
 *     SPS(7)/PPS(8) 会被 libplay 拼在首个视频帧前面，这里就地扫出用于 csd；
 *     h265（features bit42 开启后客户端可发）首帧前是 VPS/SPS/PPS（NAL type 32/33/34），
 *     按同一约定扫出整块作 HEVC csd-0。
 *     每帧的 data->ntp_time_local 是 libplay 换算到本机时钟的采集时刻
 *     （CLOCK_REALTIME，纳秒，raop_ntp.c 实证），上抛为 PTS（µs）；0 = 不可用。
 *   - audio_process: data 为 ALAC(ct=2)/AAC-ELD(ct=8)/AAC-LC(ct=4)/PCM(ct=1) 帧，
 *     格式经 audio_get_format(cls, ct, spf, usingScreen, isMedia, audioFormat)
 *     预先告知（SETUP plist 值，无 RTSP fmtp 字符串可用）。
 *     回调同样带 NTP 时间戳，但 AudioTrack 走 write 自然节奏（隐式主时钟），
 *     PTS 不上抛，由视频侧按 AudioTrack 缓冲时延补偿对齐（CastMirrorActivity）。
 *   - audio_set_volume: 参数为 dB（[-144,0]，-144 = mute），不是 0-30 线性值。
 *
 * AirPlay 视频推送（HLS）控制（http_handlers.h 实证：POST /scrub?position=、/rate?value=
 * 直调 on_video_scrub/on_video_rate；GET /playback-info 经 on_video_acquire_playback_info
 * 同步取回播放状态；POST /stop 直调 on_video_stop）：
 *   - scrub/rate 原样上抛 Kotlin（CastReceiverService 转发播放器进程），同时在 C 侧维护
 *     会话位置/速率的锚点估计，供 playback_info 回填（时长无法获知，恒 0 占位）。
 *   - raop_handle_eos（uxplay video_eos_watch_callback 同款触发点：媒体播放器结束）需要
 *     播放器侧反馈；Kotlin 经 AirPlayNative.notifyEos() 调用，须有活跃 HLS 会话才生效
 *     （g_hls_session_active 守卫，避免误伤镜像会话与空 current_video 断言）。
 */

#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <pthread.h>
#include <android/log.h>

#include "raop.h"
#include "logger.h"
#include "dnssd.h"

#define TAG "AirPlayNative"

/* ---------------- 全局状态 ---------------- */

static JavaVM *g_vm = NULL;

/* stop() 删全局引用与仍在飞行的回调之间存在竞态：upcall 一律持 g_lock 取
 * listener 引用，stop() 持 g_lock 置空并释放（Kotlin 侧回调全部非阻塞） */
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

static jobject g_listener_ref = NULL;      /* AirPlayNative.Listener 全局引用 */
static struct {
    jmethodID onVideoStart;                /* (II[B[BZ)V */
    jmethodID onVideoData;                 /* ([BJ)V */
    jmethodID onVideoFlush;                /* ()V */
    jmethodID onVideoStop;                 /* ()V */
    jmethodID onAudioStart;                /* (Ljava/lang/String;)V */
    jmethodID onAudioData;                 /* ([BI)V */
    jmethodID onAudioFlush;                /* ()V */
    jmethodID onAudioSetVolume;            /* (F)V */
    jmethodID onAudioStop;                 /* ()V */
    jmethodID onPlay;                      /* (Ljava/lang/String;Ljava/lang/String;F)V */
    jmethodID onVideoScrub;                /* (F)V */
    jmethodID onVideoRate;                 /* (F)V */
    jmethodID onLog;                       /* (ILjava/lang/String;)V */
} g_mid;

static raop_t *g_raop = NULL;
static dnssd_t *g_dnssd = NULL;
static char *g_device_id = NULL;           /* "AA:BB:CC:DD:EE:FF"，同 DlnaRenderer 的 SP key */

static int g_open_conns = 0;               /* httpd 连接计数（conn_init/destroy 配对） */
static int g_video_w = 0, g_video_h = 0;   /* video_report_size 记录，onVideoStart 用 */
static int g_video_started = 0;            /* 本连接是否已发过 onVideoStart */

/* ---- AirPlay 视频推送（HLS）会话状态：playback_info 回填与 EOS 守卫 ----
 * libplay 不解析 HLS 内容拿不到时长，位置只能由锚点 + 速率外推：
 * 锚点 = 最近一次 on_video_play（start_position）/ on_video_scrub / on_video_rate
 * 时刻的已知位置，之后按 g_hls_rate 线性外推（uxplay 的播放器状态等价物）。 */
static int g_hls_session_active = 0;       /* 有活跃的视频推送会话（on_video_play 置位） */
static float g_hls_position = 0.0f;        /* 锚点位置（秒） */
static uint64_t g_hls_position_at = 0;     /* 锚点时刻（get_local_time()，CLOCK_REALTIME ns） */
static float g_hls_rate = 1.0f;            /* 最近一次 on_video_rate（0 暂停 / 1 播放） */

/* ---------------- JNI attach / upcall helpers ---------------- */

static JNIEnv *jni_attach(int *attached)
{
    *attached = 0;
    JNIEnv *env = NULL;
    if ((*g_vm)->GetEnv(g_vm, (void **) &env, JNI_VERSION_1_6) == JNI_OK) {
        return env;
    }
    if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) == JNI_OK) {
        *attached = 1;
        return env;
    }
    return NULL;
}

static void jni_detach(JNIEnv *env, int attached)
{
    (void) env;
    if (attached) {
        (*g_vm)->DetachCurrentThread(g_vm);
    }
}

/* 以下 upcall 都要求 g_listener_ref 非空（init 之后才可能被回调），全程持 g_lock */

static void upcall_void0(jmethodID mid)
{
    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (!ref) { pthread_mutex_unlock(&g_lock); return; }
    int attached;
    JNIEnv *env = jni_attach(&attached);
    if (env) {
        (*env)->CallVoidMethod(env, ref, mid);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        jni_detach(env, attached);
    }
    pthread_mutex_unlock(&g_lock);
}

static void upcall_void_str1(jmethodID mid, const char *s)
{
    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (!ref) { pthread_mutex_unlock(&g_lock); return; }
    int attached;
    JNIEnv *env = jni_attach(&attached);
    if (env) {
        jstring js = (*env)->NewStringUTF(env, s ? s : "");
        (*env)->CallVoidMethod(env, ref, mid, js);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        jni_detach(env, attached);
    }
    pthread_mutex_unlock(&g_lock);
}

static void upcall_void_str2_float(jmethodID mid, const char *a, const char *b, float v)
{
    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (!ref) { pthread_mutex_unlock(&g_lock); return; }
    int attached;
    JNIEnv *env = jni_attach(&attached);
    if (env) {
        jstring ja = (*env)->NewStringUTF(env, a ? a : "");
        jstring jb = (*env)->NewStringUTF(env, b ? b : "");
        (*env)->CallVoidMethod(env, ref, mid, ja, jb, v);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        jni_detach(env, attached);
    }
    pthread_mutex_unlock(&g_lock);
}

static void upcall_void_float(jmethodID mid, float v)
{
    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (!ref) { pthread_mutex_unlock(&g_lock); return; }
    int attached;
    JNIEnv *env = jni_attach(&attached);
    if (env) {
        (*env)->CallVoidMethod(env, ref, mid, v);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        jni_detach(env, attached);
    }
    pthread_mutex_unlock(&g_lock);
}

static void upcall_void_bytes_int(jmethodID mid, const unsigned char *data, int len, jint extra)
{
    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (!ref) { pthread_mutex_unlock(&g_lock); return; }
    int attached;
    JNIEnv *env = jni_attach(&attached);
    if (env) {
        jbyteArray arr = (*env)->NewByteArray(env, len);
        if (arr) {
            (*env)->SetByteArrayRegion(env, arr, 0, len, (const jbyte *) data);
            (*env)->CallVoidMethod(env, ref, mid, arr, extra);
            (*env)->DeleteLocalRef(env, arr);
        }
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        jni_detach(env, attached);
    }
    pthread_mutex_unlock(&g_lock);
}

static void upcall_void_bytes_long(jmethodID mid, const unsigned char *data, int len, jlong extra)
{
    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (!ref) { pthread_mutex_unlock(&g_lock); return; }
    int attached;
    JNIEnv *env = jni_attach(&attached);
    if (env) {
        jbyteArray arr = (*env)->NewByteArray(env, len);
        if (arr) {
            (*env)->SetByteArrayRegion(env, arr, 0, len, (const jbyte *) data);
            (*env)->CallVoidMethod(env, ref, mid, arr, extra);
            (*env)->DeleteLocalRef(env, arr);
        }
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        jni_detach(env, attached);
    }
    pthread_mutex_unlock(&g_lock);
}

static void upcall_video_start(int w, int h, const unsigned char *sps, int sps_len,
                               const unsigned char *pps, int pps_len, jboolean is_h265)
{
    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (!ref) { pthread_mutex_unlock(&g_lock); return; }
    int attached;
    JNIEnv *env = jni_attach(&attached);
    if (env) {
        jbyteArray jsps = (*env)->NewByteArray(env, sps_len);
        jbyteArray jpps = (*env)->NewByteArray(env, pps_len);
        if (jsps && jpps) {
            (*env)->SetByteArrayRegion(env, jsps, 0, sps_len, (const jbyte *) sps);
            (*env)->SetByteArrayRegion(env, jpps, 0, pps_len, (const jbyte *) pps);
            (*env)->CallVoidMethod(env, ref, g_mid.onVideoStart, (jint) w, (jint) h, jsps, jpps,
                                   is_h265);
        }
        if (jsps) (*env)->DeleteLocalRef(env, jsps);
        if (jpps) (*env)->DeleteLocalRef(env, jpps);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        jni_detach(env, attached);
    }
    pthread_mutex_unlock(&g_lock);
}

/* ---------------- libplay 日志 → logcat + onLog ---------------- */

static void airplay_log_cb(void *cls, int level, const char *message)
{
    (void) cls;
    int prio;
    switch (level) {
    case LOGGER_EMERG:
    case LOGGER_ALERT:
    case LOGGER_CRIT:
        prio = ANDROID_LOG_FATAL;
        break;
    case LOGGER_ERR:
        prio = ANDROID_LOG_ERROR;
        break;
    case LOGGER_WARNING:
        prio = ANDROID_LOG_WARN;
        break;
    case LOGGER_NOTICE:
    case LOGGER_INFO:
        prio = ANDROID_LOG_INFO;
        break;
    default:
        prio = ANDROID_LOG_DEBUG;
        break;
    }
    __android_log_print(prio, TAG, "%s", message);

    pthread_mutex_lock(&g_lock);
    jobject ref = g_listener_ref;
    if (ref && g_mid.onLog) {
        int attached;
        JNIEnv *env = jni_attach(&attached);
        if (env) {
            jstring js = (*env)->NewStringUTF(env, message ? message : "");
            (*env)->CallVoidMethod(env, ref, g_mid.onLog, (jint) level, js);
            (*env)->DeleteLocalRef(env, js);
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
            jni_detach(env, attached);
        }
    }
    pthread_mutex_unlock(&g_lock);
}

/* ---------------- 参数集扫描（Annex-B，含 4 字节起始码返回） ---------------- */

/* 在 Annex-B 缓冲里找 NAL type 7(SPS)/8(PPS)，返回 0 表示两者都找到 */
static int extract_sps_pps(const unsigned char *data, int len,
                           const unsigned char **sps, int *sps_len,
                           const unsigned char **pps, int *pps_len)
{
    *sps = NULL;
    *pps = NULL;
    int i = 0;
    while (i + 5 <= len) {
        if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 0 && data[i + 3] == 1) {
            int nal_off = i + 4;
            int type = data[nal_off] & 0x1f;
            int j = nal_off;
            while (j + 3 < len) {
                if (data[j] == 0 && data[j + 1] == 0 &&
                    (data[j + 2] == 1 || (data[j + 2] == 0 && data[j + 3] == 1))) {
                    break;
                }
                j++;
            }
            int end = (j + 3 < len) ? j : len;
            if (type == 7 && !*sps) {
                *sps = data + i;
                *sps_len = end - i;
            } else if (type == 8 && !*pps) {
                *pps = data + i;
                *pps_len = end - i;
            }
            i = end;
        } else {
            i++;
        }
        if (*sps && *pps) return 0;
    }
    return -1;
}

/* h265 镜像首帧：libplay 把 VPS/SPS/PPS（各带 4 字节起始码，raop_rtp_mirror.c 的
 * sps_pps 组装实证）拼在最前。MediaCodec HEVC 约定 csd-0 = VPS+SPS+PPS 连续区，
 * 故从帧头连续扫参数集 NAL（HEVC NAL 头 2 字节，type = (byte0 >> 1) & 0x3F；
 * VPS=32 SPS=33 PPS=34），到首个非参数集 NAL 止整块返回 *ps1，*ps2 置空。
 * 返回 0 表示扫到参数集。 */
static int extract_vps_sps_pps(const unsigned char *data, int len,
                               const unsigned char **ps1, int *ps1_len,
                               const unsigned char **ps2, int *ps2_len)
{
    *ps1 = NULL;
    *ps2 = NULL;
    *ps1_len = 0;
    *ps2_len = 0;
    int i = 0;
    int found = 0;
    while (i + 6 <= len) { /* 起始码 4 + HEVC NAL 头 2 */
        if (data[i] != 0 || data[i + 1] != 0 || data[i + 2] != 0 || data[i + 3] != 1) {
            return found ? 0 : -1; /* 首个 NAL 必须紧跟帧头（libplay 组装保证） */
        }
        int nal_off = i + 4;
        int type = (data[nal_off] >> 1) & 0x3f;
        if (type != 32 && type != 33 && type != 34) {
            break;
        }
        int j = nal_off;
        while (j + 4 <= len) {
            if (data[j] == 0 && data[j + 1] == 0 && data[j + 2] == 0 && data[j + 3] == 1) {
                break;
            }
            j++;
        }
        i = (j + 4 <= len) ? j : len;
        found = 1;
        if (i >= len) break;
    }
    if (!found) return -1;
    *ps1 = data;
    *ps1_len = i;
    return 0;
}

/* 按 codec 取参数集：h264 走 SPS/PPS 各自独立（csd-0/csd-1），h265 整块（csd-0） */
static int extract_params(int is_h265, const unsigned char *data, int len,
                          const unsigned char **ps1, int *ps1_len,
                          const unsigned char **ps2, int *ps2_len)
{
    if (is_h265) {
        return extract_vps_sps_pps(data, len, ps1, ps1_len, ps2, ps2_len);
    }
    return extract_sps_pps(data, len, ps1, ps1_len, ps2, ps2_len);
}

/* ---------------- raop_callbacks_t 实现（对照 uxplay.cpp server callbacks） ---------------- */

static void cb_conn_init(void *cls)
{
    (void) cls;
    g_open_conns++;
    __android_log_print(ANDROID_LOG_DEBUG, TAG, "conn_init: open connections = %d", g_open_conns);
}

static void cb_conn_destroy(void *cls)
{
    (void) cls;
    g_open_conns--;
    __android_log_print(ANDROID_LOG_DEBUG, TAG, "conn_destroy: open connections = %d", g_open_conns);
    if (g_open_conns <= 0) {
        g_open_conns = 0;
        g_video_started = 0;
        /* uxplay: 最后一条连接断开时 audio_renderer_stop()；镜像窗口由 video_reset 关 */
        upcall_void0(g_mid.onAudioStop);
        upcall_void0(g_mid.onVideoStop);
    }
}

static void cb_conn_feedback(void *cls)
{
    (void) cls; /* 客户端心跳，Android 侧无需处理 */
}

static void cb_conn_reset(void *cls, int reason)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "conn_reset: reason = %d", reason);
    g_video_started = 0;
    upcall_void0(g_mid.onAudioStop);
    upcall_void0(g_mid.onVideoStop);
}

static void cb_audio_process(void *cls, raop_ntp_t *ntp, audio_decode_struct *data)
{
    (void) cls;
    (void) ntp;
    /* data->data 由调用方在返回后释放，必须在回调内拷贝进 Java 数组 */
    upcall_void_bytes_int(g_mid.onAudioData, data->data, data->data_len, (jint) data->seqnum);
}

static void cb_audio_flush(void *cls)
{
    (void) cls;
    upcall_void0(g_mid.onAudioFlush);
}

static void cb_audio_set_volume(void *cls, float volume)
{
    (void) cls;
    /* volume 为 AirPlay dB 音量 [-144,0]（-144 = mute），线性映射在 Kotlin 侧做 */
    upcall_void_float(g_mid.onAudioSetVolume, volume);
}

static double cb_audio_set_client_volume(void *cls)
{
    (void) cls;
    return 0.0; /* 初始 0 dB = 满音量（uxplay initial_volume 默认 0.0） */
}

static void cb_audio_get_format(void *cls, unsigned char *ct, unsigned short *spf,
                                bool *usingScreen, bool *isMedia, uint64_t *audioFormat)
{
    (void) cls;
    (void) usingScreen;
    (void) isMedia;
    __android_log_print(ANDROID_LOG_INFO, TAG,
                        "audio_get_format: ct=%d spf=%d audioFormat=0x%llx",
                        (int) *ct, (int) *spf, (unsigned long long) *audioFormat);
    /* libplay 无 RTSP fmtp 字符串可用（SETUP plist 只有 ct/spf/audioFormat），
     * 以 "ct=..;spf=..;af=0x.." 组合串上抛，Kotlin 按 ct 取常量 codec 配置 */
    char fmtp[64];
    snprintf(fmtp, sizeof(fmtp), "ct=%d;spf=%d;af=0x%llx",
             (int) *ct, (int) *spf, (unsigned long long) *audioFormat);
    upcall_void_str1(g_mid.onAudioStart, fmtp);
}

static void cb_audio_set_metadata(void *cls, const void *buffer, int buflen)
{
    (void) cls;
    (void) buffer;
    (void) buflen; /* DMAP 元数据暂不上抛（阶段 B 未接 UI） */
}

static void cb_audio_set_coverart(void *cls, const void *buffer, int buflen)
{
    (void) cls;
    (void) buffer;
    (void) buflen;
}

static void cb_audio_stop_coverart_rendering(void *cls)
{
    (void) cls;
}

static void cb_audio_remote_control_id(void *cls, const char *dacp_id, const char *active_remote_header)
{
    (void) cls;
    (void) dacp_id;
    (void) active_remote_header;
}

static void cb_audio_set_progress(void *cls, uint32_t *start, uint32_t *curr, uint32_t *end)
{
    (void) cls;
    (void) start;
    (void) curr;
    (void) end;
}

static void cb_video_process(void *cls, raop_ntp_t *ntp, video_decode_struct *data)
{
    (void) cls;
    (void) ntp;
    if (!g_video_started) {
        const unsigned char *ps1;
        const unsigned char *ps2;
        int ps1_len, ps2_len;
        if (extract_params(data->is_h265, data->data, data->data_len,
                           &ps1, &ps1_len, &ps2, &ps2_len) == 0) {
            upcall_video_start(g_video_w, g_video_h, ps1, ps1_len, ps2, ps2_len,
                               data->is_h265 ? JNI_TRUE : JNI_FALSE);
            g_video_started = 1;
        }
    }
    /* ntp_time_local 为 libplay 换算到本机 CLOCK_REALTIME 的采集时刻（ns）→ µs 上抛；
     * 0 表示不可用（NTP 未同步），Kotlin 侧退化为到达时刻。
     * data->data 由调用方在返回后释放，必须在回调内拷贝进 Java 数组 */
    upcall_void_bytes_long(g_mid.onVideoData, data->data, data->data_len,
                           (jlong) (data->ntp_time_local / 1000ULL));
}

static void cb_video_pause(void *cls)
{
    (void) cls; /* MediaCodec surface 解码无 pause 概念，忽略 */
}

static void cb_video_resume(void *cls)
{
    (void) cls;
}

static void cb_video_flush(void *cls)
{
    (void) cls;
    upcall_void0(g_mid.onVideoFlush);
}

static void cb_video_report_size(void *cls, float *width_source, float *height_source,
                                 float *width, float *height)
{
    (void) cls;
    /* type-0x01 包里的宽高（uxplay：值实为整数的 float）；不改写，只记录 */
    g_video_w = (int) (*width_source + 0.5f);
    g_video_h = (int) (*height_source + 0.5f);
    __android_log_print(ANDROID_LOG_INFO, TAG, "video_report_size: %dx%d (requested %gx%g)",
                        g_video_w, g_video_h, *width, *height);
}

static void cb_mirror_video_activity(void *cls, double *txusage)
{
    (void) cls;
    (void) txusage;
}

static void cb_report_client_request(void *cls, char *deviceid, char *model, char *name, bool *admit)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "connection request from %s (%s) deviceID = %s",
                        name ? name : "?", model ? model : "?", deviceid ? deviceid : "?");
    *admit = true;
}

static void cb_display_pin(void *cls, char *pin)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_WARN, TAG, "display_pin requested (pin_pw=0 should not reach here): %s",
                        pin ? pin : "?");
}

static void cb_register_client(void *cls, const char *device_id, const char *pk_str, const char *name)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "registered client %s deviceID = %s",
                        name ? name : "?", device_id ? device_id : "?");
    (void) pk_str;
}

static bool cb_check_register(void *cls, const char *pk_str)
{
    (void) cls;
    (void) pk_str;
    return true; /* 不维护注册名单，一律放行（uxplay 未开 -reg 时同行为） */
}

static const char *cb_passwd(void *cls, int *len)
{
    (void) cls;
    *len = 0; /* pin_pw = 0：无密码 */
    return NULL;
}

static void cb_export_dacp(void *cls, const char *active_remote, const char *dacp_id)
{
    (void) cls;
    (void) active_remote;
    (void) dacp_id;
}

static int cb_video_set_codec(void *cls, video_codec_t codec)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "video_set_codec: %d (0=h264, 2=h265)", (int) codec);
    /* 两种 codec 一律接受（h265 支持：features bit42 + 这里放行，uxplay video_set_codec 同款） */
    return 0;
}

/* ---- HLS 会话状态辅助（锚点 + 速率外推当前位置） ---- */

static void hls_session_begin(float start_position)
{
    g_hls_session_active = 1;
    g_hls_position = start_position;
    g_hls_position_at = get_local_time();
    g_hls_rate = 1.0f;
}

static void hls_session_end(void)
{
    g_hls_session_active = 0;
    g_hls_position = 0.0f;
    g_hls_position_at = 0;
    g_hls_rate = 1.0f;
}

static double hls_position_estimate(uint64_t now)
{
    if (!g_hls_position_at) {
        return (double) g_hls_position;
    }
    double elapsed = (double) (now - g_hls_position_at) / 1e9;
    return (double) g_hls_position + elapsed * (double) g_hls_rate;
}

static void cb_video_reset(void *cls, reset_type_t type)
{
    (void) cls;
    const char *name = "?";
    switch (type) {
    case RESET_TYPE_NOHOLD: name = "NOHOLD"; break;
    case RESET_TYPE_RTP_SHUTDOWN: name = "RTP_SHUTDOWN"; break;
    case RESET_TYPE_HLS_SHUTDOWN: name = "HLS_SHUTDOWN"; break;
    case RESET_TYPE_HLS_EOS: name = "HLS_EOS"; break;
    case RESET_TYPE_RTP_TO_HLS_TEARDOWN: name = "RTP_TO_HLS_TEARDOWN"; break;
    case RESET_TYPE_ON_VIDEO_PLAY: name = "ON_VIDEO_PLAY"; break;
    }
    __android_log_print(ANDROID_LOG_INFO, TAG, "video_reset: %s", name);
    if (type != RESET_TYPE_ON_VIDEO_PLAY) {
        g_video_started = 0;
        hls_session_end();
        upcall_void0(g_mid.onAudioStop);
        upcall_void0(g_mid.onVideoStop);
    }
}

/* AirPlay 视频推送（HLS）：location 为播放地址；libplay 不提供标题，传空由 Kotlin 侧回退 */
static void cb_on_video_play(void *cls, const char *location, const float start_position)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "on_video_play: %s (start %.3f)",
                        location ? location : "?", start_position);
    hls_session_begin(start_position);
    upcall_void_str2_float(g_mid.onPlay, location ? location : "", "", start_position);
}

static void cb_on_video_scrub(void *cls, const float position)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "on_video_scrub: %.3f", position);
    if (g_hls_session_active) {
        g_hls_position = position;
        g_hls_position_at = get_local_time();
    }
    upcall_void_float(g_mid.onVideoScrub, position);
}

static void cb_on_video_rate(void *cls, const float rate)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "on_video_rate: %.3f", rate);
    if (g_hls_session_active) {
        /* 速率变化前先冻结当前位置为锚点，再以新速率继续外推 */
        g_hls_position = (float) hls_position_estimate(get_local_time());
        g_hls_position_at = get_local_time();
        g_hls_rate = rate;
    }
    upcall_void_float(g_mid.onVideoRate, rate);
}

static void cb_on_video_stop(void *cls)
{
    (void) cls;
    __android_log_print(ANDROID_LOG_INFO, TAG, "on_video_stop");
    hls_session_end();
    /* HLS 推送停止：停掉镜像渲染（若有）；PlayerActivity 的停止由用户/Kotlin 侧处理 */
    upcall_void0(g_mid.onVideoStop);
}

static void cb_on_video_acquire_playback_info(void *cls, playback_info_t *info)
{
    (void) cls;
    info->stallcount = 0;
    info->seek_start = 0;
    info->seek_duration = 0;
    info->ready_to_play = true;
    info->playback_buffer_empty = false;
    info->playback_buffer_full = true;
    info->playback_likely_to_keep_up = true;
    info->num_loaded_time_ranges = 0;
    info->num_seekable_time_ranges = 0;
    info->loadedTimeRanges = NULL;
    info->seekableTimeRanges = NULL;
    if (g_hls_session_active) {
        /* 位置 = 锚点外推，速率 = 最近一次 on_video_rate；
         * 时长无法获知（libplay 不解析 HLS）恒 0 占位：iPhone 侧进度条不出百分比，
         * 但 position/rate 可用于其状态显示。loaded/seekable 时间区间由
         * http_handler_playback_info 按 position/duration 推导（duration=0 时为空区间）。 */
        info->duration = 0;
        info->position = (float) hls_position_estimate(get_local_time());
        info->rate = g_hls_rate;
    } else {
        /* 无活跃会话（uxplay 拿不到真实值时同款占位）：播放中、rate=1 */
        info->duration = 0;
        info->position = 0;
        info->rate = 1.0f;
    }
}

static float cb_on_video_playlist_remove(void *cls)
{
    (void) cls;
    return 0.0f;
}

/* ---------------- dnssd TXT → Map<String,String> ---------------- */

/* 解析 dnssd_stub 生成的 DNS-SD 线格式 TXT：[len]["k=v"]... */
static jobject txt_to_map(JNIEnv *env, const char *txt, int len)
{
    jclass map_cls = (*env)->FindClass(env, "java/util/HashMap");
    jmethodID ctor = (*env)->GetMethodID(env, map_cls, "<init>", "()V");
    jmethodID put = (*env)->GetMethodID(env, map_cls, "put",
                                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");
    jobject map = (*env)->NewObject(env, map_cls, ctor);
    if (!map || !txt) {
        return map;
    }
    int i = 0;
    while (i < len) {
        int entry = (unsigned char) txt[i++];
        if (entry == 0 || i + entry > len) break;
        char buf[256];
        int elen = entry < (int) sizeof(buf) - 1 ? entry : (int) sizeof(buf) - 1;
        memcpy(buf, txt + i, elen);
        buf[elen] = '\0';
        jstring key, val;
        char *eq = memchr(buf, '=', (size_t) elen);
        if (eq) {
            *eq = '\0';
            key = (*env)->NewStringUTF(env, buf);
            val = (*env)->NewStringUTF(env, eq + 1);
        } else {
            key = (*env)->NewStringUTF(env, buf);
            val = (*env)->NewStringUTF(env, "");
        }
        jobject old = (*env)->CallObjectMethod(env, map, put, key, val);
        if (old) (*env)->DeleteLocalRef(env, old);
        (*env)->DeleteLocalRef(env, key);
        (*env)->DeleteLocalRef(env, val);
        i += entry;
    }
    (*env)->DeleteLocalRef(env, map_cls);
    return map;
}

/* ---------------- JNI 导出 ---------------- */

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved)
{
    (void) reserved;
    g_vm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT jint JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_init(JNIEnv *env, jobject thiz,
                                                     jstring device_id, jobject listener)
{
    (void) thiz;
    if (!g_vm) {
        (*env)->GetJavaVM(env, &g_vm);
    }
    if (g_raop) {
        /* 服务重建等场景下的重复 init：换用新监听器（方法 id 同类不变），核心保持运行 */
        pthread_mutex_lock(&g_lock);
        if (g_listener_ref) {
            (*env)->DeleteGlobalRef(env, g_listener_ref);
        }
        g_listener_ref = listener ? (*env)->NewGlobalRef(env, listener) : NULL;
        pthread_mutex_unlock(&g_lock);
        return 0;
    }
    if (!listener || !device_id) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "init: listener/deviceId must not be null");
        return -1;
    }

    /* 缓存监听器与回调 method id（init/stop 配对创建与释放） */
    jclass listener_cls = (*env)->GetObjectClass(env, listener);
    g_listener_ref = (*env)->NewGlobalRef(env, listener);
    g_mid.onVideoStart = (*env)->GetMethodID(env, listener_cls, "onVideoStart", "(II[B[BZ)V");
    g_mid.onVideoData = (*env)->GetMethodID(env, listener_cls, "onVideoData", "([BJ)V");
    g_mid.onVideoFlush = (*env)->GetMethodID(env, listener_cls, "onVideoFlush", "()V");
    g_mid.onVideoStop = (*env)->GetMethodID(env, listener_cls, "onVideoStop", "()V");
    g_mid.onAudioStart = (*env)->GetMethodID(env, listener_cls, "onAudioStart", "(Ljava/lang/String;)V");
    g_mid.onAudioData = (*env)->GetMethodID(env, listener_cls, "onAudioData", "([BI)V");
    g_mid.onAudioFlush = (*env)->GetMethodID(env, listener_cls, "onAudioFlush", "()V");
    g_mid.onAudioSetVolume = (*env)->GetMethodID(env, listener_cls, "onAudioSetVolume", "(F)V");
    g_mid.onAudioStop = (*env)->GetMethodID(env, listener_cls, "onAudioStop", "()V");
    g_mid.onPlay = (*env)->GetMethodID(env, listener_cls, "onPlay", "(Ljava/lang/String;Ljava/lang/String;F)V");
    g_mid.onVideoScrub = (*env)->GetMethodID(env, listener_cls, "onVideoScrub", "(F)V");
    g_mid.onVideoRate = (*env)->GetMethodID(env, listener_cls, "onVideoRate", "(F)V");
    g_mid.onLog = (*env)->GetMethodID(env, listener_cls, "onLog", "(ILjava/lang/String;)V");
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        __android_log_print(ANDROID_LOG_ERROR, TAG, "init: AirPlayNative.Listener method lookup failed");
        (*env)->DeleteGlobalRef(env, g_listener_ref);
        g_listener_ref = NULL;
        return -1;
    }
    (*env)->DeleteLocalRef(env, listener_cls);

    const char *id_chars = (*env)->GetStringUTFChars(env, device_id, NULL);
    free(g_device_id);
    g_device_id = strdup(id_chars ? id_chars : "");
    (*env)->ReleaseStringUTFChars(env, device_id, id_chars);

    /* 全量回调注册（对照 uxplay.cpp start_raop_server；audio_process/video_process/
     * conn_reset/video_reset/on_video_* 等在 libplay 内无空指针保护，必须全部非空） */
    raop_callbacks_t callbacks;
    memset(&callbacks, 0, sizeof(callbacks));
    callbacks.cls = NULL;
    callbacks.conn_init = cb_conn_init;
    callbacks.conn_destroy = cb_conn_destroy;
    callbacks.conn_reset = cb_conn_reset;
    callbacks.conn_feedback = cb_conn_feedback;
    callbacks.audio_process = cb_audio_process;
    callbacks.video_process = cb_video_process;
    callbacks.video_pause = cb_video_pause;
    callbacks.video_resume = cb_video_resume;
    callbacks.audio_flush = cb_audio_flush;
    callbacks.video_flush = cb_video_flush;
    callbacks.audio_set_client_volume = cb_audio_set_client_volume;
    callbacks.audio_set_volume = cb_audio_set_volume;
    callbacks.audio_set_metadata = cb_audio_set_metadata;
    callbacks.audio_set_coverart = cb_audio_set_coverart;
    callbacks.audio_stop_coverart_rendering = cb_audio_stop_coverart_rendering;
    callbacks.audio_remote_control_id = cb_audio_remote_control_id;
    callbacks.audio_set_progress = cb_audio_set_progress;
    callbacks.audio_get_format = cb_audio_get_format;
    callbacks.video_report_size = cb_video_report_size;
    callbacks.mirror_video_activity = cb_mirror_video_activity;
    callbacks.report_client_request = cb_report_client_request;
    callbacks.display_pin = cb_display_pin;
    callbacks.register_client = cb_register_client;
    callbacks.check_register = cb_check_register;
    callbacks.passwd = cb_passwd;
    callbacks.export_dacp = cb_export_dacp;
    callbacks.video_reset = cb_video_reset;
    callbacks.video_set_codec = cb_video_set_codec;
    callbacks.on_video_play = cb_on_video_play;
    callbacks.on_video_scrub = cb_on_video_scrub;
    callbacks.on_video_rate = cb_on_video_rate;
    callbacks.on_video_stop = cb_on_video_stop;
    callbacks.on_video_acquire_playback_info = cb_on_video_acquire_playback_info;
    callbacks.on_video_playlist_remove = cb_on_video_playlist_remove;

    raop_t *raop = raop_init(&callbacks);
    if (!raop) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "raop_init failed");
        (*env)->DeleteGlobalRef(env, g_listener_ref);
        g_listener_ref = NULL;
        return -2;
    }
    raop_set_log_callback(raop, airplay_log_cb, NULL);
    raop_set_log_level(raop, LOGGER_INFO);

    /* keyfile = "" -> libplay 从 device_id 派生确定性 Ed25519 密钥
     * (pairing.c pairing_init_generate 的 "insecure persistent keypair" 路径) */
    if (raop_init2(raop, /*nohold*/ 1, g_device_id, "") != 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "raop_init2 failed");
        raop_destroy(raop);
        (*env)->DeleteGlobalRef(env, g_listener_ref);
        g_listener_ref = NULL;
        return -3;
    }

    g_raop = raop;
    g_open_conns = 0;
    g_video_started = 0;
    g_video_w = 0;
    g_video_h = 0;
    hls_session_end();
    return 0;
}

JNIEXPORT void JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_start(JNIEnv *env, jobject thiz)
{
    (void) env;
    (void) thiz;
    if (!g_raop) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "start called before init");
        return;
    }
    if (g_dnssd) {
        return; /* 已启动 */
    }

    /* ---- dnssd：hw_addr 从 device_id 解析，features 对照 uxplay start_dnssd ---- */
    unsigned char hw_addr[6] = {0};
    int hw_len = 0;
    if (g_device_id) {
        int hi = 0;
        for (const char *p = g_device_id; *p && hw_len < 6; p++) {
            int v;
            if (*p >= '0' && *p <= '9') v = *p - '0';
            else if (*p >= 'a' && *p <= 'f') v = *p - 'a' + 10;
            else if (*p >= 'A' && *p <= 'F') v = *p - 'A' + 10;
            else continue;
            if (hi) {
                hw_addr[hw_len] |= (unsigned char) v;
                hw_len++;
                hi = 0;
            } else {
                hw_addr[hw_len] = (unsigned char) (v << 4);
                hi = 1;
            }
        }
        if (hw_len < 6) {
            __android_log_print(ANDROID_LOG_WARN, TAG,
                                "device_id not a MAC (%s), using zero hw_addr", g_device_id);
            hw_len = 6;
        }
    }

    int dnssd_error = 0;
    g_dnssd = dnssd_init("mytv", (int) strlen("mytv"), (const char *) hw_addr, hw_len,
                         &dnssd_error, /*pin_pw*/ 0);
    if (!g_dnssd || dnssd_error) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "dnssd_init failed: %d", dnssd_error);
        if (g_dnssd) {
            dnssd_destroy(g_dnssd);
            g_dnssd = NULL;
        }
        return;
    }

    /* feature 位照抄 uxplay start_dnssd 的默认设置（含其末尾的覆盖项）：
     * hls_support = 1（AirPlay 视频推送 /play 需要 bit0+bit4），
     * h265_support = 1（bit42 SupportsScreenMultiCodec，uxplay -h265 同款开关，
     * 客户端据此发送 HEVC 镜像；libplay 的 raop_set_plist 无 h265 项——uxplay.cpp
     * 实证只设 dnssd 位，编码协商走 video_set_codec 回调），setup_legacy_pairing = 0 */
    dnssd_set_airplay_features(g_dnssd,  0, 0);
    dnssd_set_airplay_features(g_dnssd,  1, 1);
    dnssd_set_airplay_features(g_dnssd,  2, 1);
    dnssd_set_airplay_features(g_dnssd,  3, 0);
    dnssd_set_airplay_features(g_dnssd,  4, 0);
    dnssd_set_airplay_features(g_dnssd,  5, 1);
    dnssd_set_airplay_features(g_dnssd,  6, 1);
    dnssd_set_airplay_features(g_dnssd,  7, 1);
    dnssd_set_airplay_features(g_dnssd,  8, 0);
    dnssd_set_airplay_features(g_dnssd,  9, 1);
    dnssd_set_airplay_features(g_dnssd, 10, 1);
    dnssd_set_airplay_features(g_dnssd, 11, 1);
    dnssd_set_airplay_features(g_dnssd, 12, 1);
    dnssd_set_airplay_features(g_dnssd, 13, 1);
    dnssd_set_airplay_features(g_dnssd, 14, 1);
    dnssd_set_airplay_features(g_dnssd, 15, 1);
    dnssd_set_airplay_features(g_dnssd, 16, 1);
    dnssd_set_airplay_features(g_dnssd, 17, 1);
    dnssd_set_airplay_features(g_dnssd, 18, 1);
    dnssd_set_airplay_features(g_dnssd, 19, 1);
    dnssd_set_airplay_features(g_dnssd, 20, 1);
    dnssd_set_airplay_features(g_dnssd, 21, 1);
    dnssd_set_airplay_features(g_dnssd, 22, 1);
    dnssd_set_airplay_features(g_dnssd, 23, 0);
    dnssd_set_airplay_features(g_dnssd, 24, 0);
    dnssd_set_airplay_features(g_dnssd, 25, 1);
    dnssd_set_airplay_features(g_dnssd, 26, 0);
    dnssd_set_airplay_features(g_dnssd, 27, 1);
    dnssd_set_airplay_features(g_dnssd, 28, 1);
    dnssd_set_airplay_features(g_dnssd, 29, 0);
    dnssd_set_airplay_features(g_dnssd, 30, 1);
    dnssd_set_airplay_features(g_dnssd, 31, 0);
    dnssd_set_airplay_features(g_dnssd, 0, 1);  /* hls: AirPlay video supported */
    dnssd_set_airplay_features(g_dnssd, 4, 1);  /* hls: HTTP Live Streaming */
    dnssd_set_airplay_features(g_dnssd, 42, 1); /* h265 镜像（SupportsScreenMultiCodec） */
    dnssd_set_airplay_features(g_dnssd, 27, 0); /* AirPlay2 配对协议（非 legacy） */

    raop_set_plist(g_raop, "hls", 1);

    /* ---- 端口绑定（uxplay 顺序：get_port -> start_httpd -> set_port） ----
     * raop->port 默认 0 → httpd 绑定系统临时端口并经 getsockname 回写实际值；
     * httpd_start 成功返回 1（0=已在运行，负值=错误），故判失败须用 < 0。 */
    unsigned short port = raop_get_port(g_raop);
    if (raop_start_httpd(g_raop, &port) < 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "raop_start_httpd failed");
        dnssd_destroy(g_dnssd);
        g_dnssd = NULL;
        return;
    }
    raop_set_port(g_raop, port);
    __android_log_print(ANDROID_LOG_INFO, TAG, "airplay httpd listening on port %u", (unsigned) port);

    /* raop_set_dnssd 把配对公钥写进 dnssd（TXT 的 pk 项），须在 register 前调用 */
    raop_set_dnssd(g_raop, g_dnssd);

    /* TXT 生成（uxplay register_dnssd：_raop 与 _airplay 用同一端口 airplay_port = raop_port） */
    if (dnssd_register_raop(g_dnssd, port) != 0 ||
        dnssd_register_airplay(g_dnssd, port) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "dnssd TXT registration failed");
    }
}

JNIEXPORT void JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_stop(JNIEnv *env, jobject thiz)
{
    (void) env;
    (void) thiz;
    if (g_raop) {
        /* raop_destroy 停 httpd 并 join 各连接线程（httpd_stop/THREAD_JOIN 实证），
         * 返回后不会再有新回调 */
        raop_destroy(g_raop);
        g_raop = NULL;
    }
    if (g_dnssd) {
        dnssd_destroy(g_dnssd);
        g_dnssd = NULL;
    }
    pthread_mutex_lock(&g_lock);
    if (g_listener_ref) {
        (*env)->DeleteGlobalRef(env, g_listener_ref);
        g_listener_ref = NULL;
    }
    pthread_mutex_unlock(&g_lock);
    g_open_conns = 0;
    g_video_started = 0;
    hls_session_end();
}

/**
 * 结束 AirPlay 视频推送（HLS）会话：播放器侧反馈（用户退出播放页/切台）时由 Kotlin 调用，
 * 对应 uxplay 的 video_eos_watch_callback → raop_handle_eos（媒体播放器结束时通知 iPhone 端收尾）。
 * 无活跃 HLS 会话时不动作（镜像会话与空 current_video 均不受影响）。
 */
JNIEXPORT void JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_notifyEos(JNIEnv *env, jobject thiz)
{
    (void) env;
    (void) thiz;
    if (g_raop && g_hls_session_active) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "notifyEos: ending HLS push session");
        hls_session_end();
        raop_handle_eos(g_raop);
    }
}

JNIEXPORT jobject JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_getAirPlayTxt(JNIEnv *env, jobject thiz)
{
    (void) thiz;
    if (!g_dnssd) {
        return txt_to_map(env, NULL, 0);
    }
    int len = 0;
    const char *txt = dnssd_get_airplay_txt(g_dnssd, &len);
    return txt_to_map(env, txt, len);
}

JNIEXPORT jobject JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_getRaopTxt(JNIEnv *env, jobject thiz)
{
    (void) thiz;
    if (!g_dnssd) {
        return txt_to_map(env, NULL, 0);
    }
    int len = 0;
    const char *txt = dnssd_get_raop_txt(g_dnssd, &len);
    return txt_to_map(env, txt, len);
}

JNIEXPORT jint JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_getAirPlayPort(JNIEnv *env, jobject thiz)
{
    (void) env;
    (void) thiz;
    /* uxplay.cpp: airplay_port = raop_port —— _airplay._tcp 与 _raop._tcp 同端口 */
    return g_raop ? (jint) raop_get_port(g_raop) : 0;
}

JNIEXPORT jint JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_getRaopPort(JNIEnv *env, jobject thiz)
{
    (void) env;
    (void) thiz;
    return g_raop ? (jint) raop_get_port(g_raop) : 0;
}
