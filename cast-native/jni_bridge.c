/*
 * JNI entry points for the vendored UxPlay AirPlay receiver core (cast-native/libplay).
 * Stage A: lifecycle wiring only (init / start / stop). Rendering callbacks, mDNS
 * advertisement (NsdManager), audio/video callbacks and pairing-verification UI are
 * wired in Stage B; until then callbacks are zeroed (libplay treats them as optional
 * where possible) and nothing advertises the service, so no RTSP client can reach it.
 *
 * Lifecycle mirrors uxplay.cpp's startup order:
 *   raop_init(&cbs) -> raop_set_log_callback -> raop_init2(nohold, device_id, keyfile)
 *   -> [start:] raop_start_httpd(raop, &port) -> raop_set_port(raop, port)
 *   -> [stop:]  raop_destroy(raop)
 * (libplay has no raop_start(); the RTSP/HTTP server is started by raop_start_httpd,
 *  RTP servers are created per-connection from the RTSP handlers.)
 */

#include <jni.h>
#include <string.h>
#include <android/log.h>

#include "raop.h"
#include "logger.h"

#define TAG "AirPlayNative"

static raop_t *g_raop = NULL;
static unsigned short g_port = 0;

/* forward libplay log messages to logcat; logger_log() asserts a callback is set,
 * so this must be installed right after raop_init() (uxplay.cpp does the same) */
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
}

JNIEXPORT jint JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_init(JNIEnv *env, jobject thiz)
{
    (void) env;
    (void) thiz;

    if (g_raop) {
        return 0;
    }

    /* TODO(Stage B): real raop_callbacks_t (audio_process/video_process/conn_*, ...) */
    raop_callbacks_t callbacks;
    memset(&callbacks, 0, sizeof(callbacks));

    raop_t *raop = raop_init(&callbacks);
    if (!raop) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "raop_init failed");
        return -1;
    }
    raop_set_log_callback(raop, airplay_log_cb, NULL);
    raop_set_log_level(raop, LOGGER_INFO);

    /* TODO(Stage B): pass real device_id (MAC) from Java via parameters.
     * keyfile = "" -> deterministic Ed25519 keypair derived from device_id
     * (pairing.c ed25519_key_generate "insecure persistent keypair" path). */
    if (raop_init2(raop, /*nohold*/ 1, "mytv-cast", "") != 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "raop_init2 failed");
        raop_destroy(raop);
        return -2;
    }

    g_raop = raop;
    g_port = 0;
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

    /* bind the RTSP/HTTP server on an ephemeral port (uxplay.cpp order: get_port,
     * start_httpd, set_port). TODO(Stage B): report g_port back to Kotlin for
     * _raop._tcp / _airplay._tcp registration via NsdManager (dnssd_stub.c
     * TXT records are fetched through dnssd_get_raop_txt / dnssd_get_airplay_txt,
     * after raop_set_dnssd() has published the pairing key). */
    unsigned short port = raop_get_port(g_raop);
    if (raop_start_httpd(g_raop, &port) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "raop_start_httpd failed");
        return;
    }
    raop_set_port(g_raop, port);
    g_port = port;
    __android_log_print(ANDROID_LOG_INFO, TAG, "airplay httpd listening on port %u", (unsigned) port);
}

JNIEXPORT void JNICALL
Java_com_github_mytv_android_cast_AirPlayNative_stop(JNIEnv *env, jobject thiz)
{
    (void) env;
    (void) thiz;

    if (g_raop) {
        /* raop_destroy stops the httpd, tears down pairing state and cleans up */
        raop_destroy(g_raop);
        g_raop = NULL;
        g_port = 0;
    }
}
