/*
 * mytv_php_wrapper.c — mytv 应用的进程内 PHP 运行包装层（embed SAPI）
 *
 * 由 CI 交叉编译为单文件 libmytv_php.so（libphp.a + 依赖整体链入，见 build.sh），
 * 应用侧 JNA 加载。每 HTTP 请求由 mytv_php_run() 跑一次完整请求周期：
 *
 *   mytv_php_init()          进程内一次：设 PHPRC -> php_embed_init -> 关掉 init 自带的请求
 *   mytv_php_run()           每请求：设置 request_info -> php_request_startup ->
 *                            php_execute_script(bootstrap) -> php_request_shutdown
 *   mytv_php_output()        取本次执行捕获的 stdout（bootstrap/runner 输出即原始 HTTP 响应）
 *   mytv_php_shutdown()      进程结束时才调用；embed 全 shutdown 后不能再 init（NativePHP 实测）
 *
 * 关键约定（与 php-src 8.4 核对）：
 * - php_execute_script 不自带请求周期，startup/shutdown 由本层管理（mod_php 模式）。
 * - SG(request_info) 的字符串字段由 SAPI 方持有：本层 strdup 并在下一次 run 时释放；
 *   php_request_shutdown 不会碰它们（SAPI.c sapi_deactivate_* 只处理 auth/content_type_dup 等）。
 * - 请求体经 SG(request_info).request_body 内存流注入，content_type 保持 NULL
 *   （与 NativePHP 相同）——php://input 可读，且跳过 PHP 自带的 read_post 解析路径。
 * - php_embed_init 的 HARDCODED_INI 会把 html_errors/register_argc_argv/implicit_flush/
 *   output_buffering/max_execution_time/max_input_time 六个值强制覆盖 ini 文件，属预期。
 * - 单执行器线程（NTS 构建），本层再带互斥锁兜底。
 */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include <signal.h>
#include <android/log.h>

#include <php.h>
#include <php_embed.h>
#include <php_main.h>
#include <SAPI.h>
#include <zend_stream.h>

#define LOG_TAG "MytvPhp"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

/* 导出给 JNA 的符号必须显式默认可见（编译时整体用 -fvisibility=hidden 隐藏 libphp 符号） */
#define MYTV_EXPORT __attribute__((visibility("default")))

#define CAPTURE_CHUNK (256 * 1024)
#define CAPTURE_MAX (32 * 1024 * 1024)
#define BODY_MAX (8 * 1024 * 1024)

/* 返回码（mytv_php_run） */
#define MYTV_OK 0
#define MYTV_E_NOT_INIT 1
#define MYTV_E_STARTUP 2
#define MYTV_E_BAILOUT 3
#define MYTV_E_EXEC 4
#define MYTV_E_OVERFLOW 5

static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_initialized = 0;
static int g_broken = 0;

/* ---------------- 输出捕获 ---------------- */

typedef struct {
    char *data;
    size_t len;
    size_t cap;
    int overflow;
} capture_t;

static capture_t g_capture;

static void capture_reset(void) {
    if (!g_capture.data) {
        g_capture.data = (char *) malloc(CAPTURE_CHUNK);
        g_capture.cap = g_capture.data ? CAPTURE_CHUNK : 0;
    }
    g_capture.len = 0;
    g_capture.overflow = 0;
}

static size_t capture_append(const char *str, size_t n) {
    if (g_capture.overflow || !g_capture.data) return n;
    if (g_capture.len + n > CAPTURE_MAX) {
        g_capture.overflow = 1;
        return n;
    }
    if (g_capture.len + n + 1 > g_capture.cap) {
        size_t new_cap = g_capture.cap;
        while (new_cap < g_capture.len + n + 1) new_cap += CAPTURE_CHUNK;
        char *grown = (char *) realloc(g_capture.data, new_cap);
        if (!grown) {
            g_capture.overflow = 1;
            return n;
        }
        g_capture.data = grown;
        g_capture.cap = new_cap;
    }
    memcpy(g_capture.data + g_capture.len, str, n);
    g_capture.len += n;
    g_capture.data[g_capture.len] = '\0';
    return n;
}

/* ub_write 覆写：PHP 的一切标准输出经此进入捕获缓冲 */
static size_t php_capture_write(const char *str, size_t str_length) {
    return capture_append(str, str_length);
}

/* ---------------- request_info 字符串（本层持有） ---------------- */

static char *g_method = NULL;
static char *g_uri = NULL;
static char *g_query = NULL;

static void owned_strings_free(void) {
    free(g_method); g_method = NULL;
    free(g_uri); g_uri = NULL;
    free(g_query); g_query = NULL;
}

/* ---------------- 请求体内存流 ---------------- */

static php_stream *read_body_stream(const char *path, size_t *out_len) {
    *out_len = 0;
    if (!path || !path[0]) return NULL;

    FILE *f = fopen(path, "rb");
    if (!f) return NULL;

    fseek(f, 0, SEEK_END);
    long size = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (size <= 0 || size > BODY_MAX) {
        fclose(f);
        return NULL;
    }

    char *buf = (char *) malloc((size_t) size);
    if (!buf) {
        fclose(f);
        return NULL;
    }
    size_t got = fread(buf, 1, (size_t) size, f);
    fclose(f);
    if (got != (size_t) size) {
        free(buf);
        return NULL;
    }

    php_stream *stream = php_stream_memory_create(TEMP_STREAM_DEFAULT);
    if (!stream) {
        free(buf);
        return NULL;
    }
    if (php_stream_write(stream, buf, got) != got) {
        php_stream_close(stream);
        free(buf);
        return NULL;
    }
    php_stream_seek(stream, 0, SEEK_SET);
    free(buf);
    *out_len = got;
    return stream;
}

/* ---------------- 生命周期 ---------------- */

/* PHPRC 指向包含 php.ini 的目录（应用侧生成 php.ini 后传入该目录） */
MYTV_EXPORT int mytv_php_init(const char *ini_dir) {
    if (g_initialized) return 0;
    if (g_broken) return -1;

    if (ini_dir && ini_dir[0]) {
        setenv("PHPRC", ini_dir, 1);
    }

    php_embed_module.ub_write = php_capture_write;
    php_embed_module.phpinfo_as_text = 1;
    php_embed_module.php_ini_ignore = 0;

    if (php_embed_init(0, NULL) != SUCCESS) {
        LOGE("php_embed_init failed");
        g_broken = 1;
        return -1;
    }

    /* php_embed_init 内部已做了一次 request_startup；立即收掉，
       使每个 HTTP 请求都拥有独立完整的 startup/execute/shutdown 周期。 */
    php_request_shutdown(NULL);

    capture_reset();
    g_initialized = 1;
    LOGI("PHP embedded initialized (%s)", PHP_VERSION);
    return 0;
}

/*
 * 执行一次请求。
 *   bootstrap_path 服务目录下的 request.php（定义 MYTV_SVC_DIR 后 require runner）
 *   method/uri/query HTTP 请求行信息
 *   body_path      原始请求体文件路径（可为 NULL）
 * 返回 MYTV_* 状态码；输出经 mytv_php_output() 读取。
 */
MYTV_EXPORT int mytv_php_run(const char *bootstrap_path,
                 const char *method,
                 const char *uri,
                 const char *query,
                 const char *body_path) {
    if (!g_initialized || g_broken) return MYTV_E_NOT_INIT;
    if (!bootstrap_path || !bootstrap_path[0]) return MYTV_E_NOT_INIT;

    pthread_mutex_lock(&g_lock);

    capture_reset();
    owned_strings_free();

    g_method = strdup(method && method[0] ? method : "GET");
    g_uri = strdup(uri && uri[0] ? uri : "/");
    g_query = (query && query[0]) ? strdup(query) : NULL;

    SG(request_info).request_method = g_method;
    SG(request_info).request_uri = g_uri;
    SG(request_info).query_string = g_query;
    SG(request_info).path_translated = NULL;
    SG(request_info).content_type = NULL;
    SG(request_info).content_length = 0;
    SG(request_info).request_body = NULL;

    size_t body_len = 0;
    php_stream *body = read_body_stream(body_path, &body_len);
    // request_body 会被 request_startup 里的 sapi_activate 清空，
    // 必须先读出、startup 之后再挂回（php://input 才能读到原始请求体）
    SG(request_info).request_body = NULL;
    SG(request_info).content_length = 0;

    SG(headers_sent) = 0;
    SG(request_info).no_headers = 0;
    SG(sapi_headers).http_response_code = 200;

    int status = MYTV_OK;

    zend_first_try {
        if (php_request_startup() != SUCCESS) {
            status = MYTV_E_STARTUP;
        } else {
            if (body) {
                SG(request_info).request_body = body;
                SG(request_info).content_length = (zend_long) body_len;
            }
            zend_file_handle fh;
            zend_stream_init_filename(&fh, bootstrap_path);
            if (!php_execute_script(&fh)) {
                status = MYTV_E_EXEC;
            }
            zend_destroy_file_handle(&fh);

            if (SG(request_info).request_body) {
                php_stream_close(SG(request_info).request_body);
                SG(request_info).request_body = NULL;
            }
            php_request_shutdown(NULL);
        }
    } zend_catch {
        status = MYTV_E_BAILOUT;
        zend_first_try {
            if (SG(request_info).request_body) {
                php_stream_close(SG(request_info).request_body);
                SG(request_info).request_body = NULL;
            }
            php_request_shutdown(NULL);
        } zend_catch {
            /* 请求收尾也崩了：解释器视为损坏，不再使用 */
            g_broken = 1;
            LOGE("interpreter broken after bailout recovery");
        } zend_end_try();
    } zend_end_try();

    if (g_capture.overflow) {
        LOGE("output capture overflow (>%d bytes)", CAPTURE_MAX);
        status = MYTV_E_OVERFLOW;
    }

    pthread_mutex_unlock(&g_lock);
    return status;
}

MYTV_EXPORT const char *mytv_php_output(void) {
    return g_capture.data ? g_capture.data : "";
}

MYTV_EXPORT unsigned long mytv_php_output_len(void) {
    return (unsigned long) g_capture.len;
}

MYTV_EXPORT const char *mytv_php_version(void) {
    return PHP_VERSION;
}

MYTV_EXPORT int mytv_php_status(void) {
    if (g_broken) return -1;
    return g_initialized ? 1 : 0;
}

/* 仅进程退出前调用；调用后不可再 init（embed 限制） */
MYTV_EXPORT void mytv_php_shutdown(void) {
    pthread_mutex_lock(&g_lock);
    if (g_initialized && !g_broken) {
        sigset_t mask, oldmask;
        sigfillset(&mask);
        pthread_sigmask(SIG_BLOCK, &mask, &oldmask);
        php_embed_shutdown();
        pthread_sigmask(SIG_SETMASK, &oldmask, NULL);
    }
    g_initialized = 0;
    owned_strings_free();
    pthread_mutex_unlock(&g_lock);
}
