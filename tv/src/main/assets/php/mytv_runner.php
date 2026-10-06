<?php
/**
 * mytv_runner.php — mytv「服务」功能里 PHP 脚本的每请求入口。
 *
 * 由 C 包装层（libmytv_php.so）以 php_execute_script 执行；应用侧把本文件从 APK assets
 * 释放到运行环境目录，再为每个服务生成 bootstrap（request.php）：
 *
 *     <?php
 *     $GLOBALS['MYTV_SVC_DIR'] = '<服务目录>';
 *     require '<运行环境目录>/mytv_runner.php';
 *
 * 本文件职责：
 *   1. 读取应用写入的 request.json / request.body，填充 $_GET/$_POST/$_COOKIE/$_SERVER，
 *      使用户脚本按标准 Web 语义运行（与 nginx/php -S 下的单文件脚本一致）；
 *   2. 在输出缓冲中 include 用户脚本 service.php，捕获响应体；
 *   3. 汇总 http_response_code() / headers_list() / 响应体，向标准输出打印一条
 *      完整的原始 HTTP/1.1 响应——C 层捕获后由 Kotlin 解析回给请求方。
 *
 * 契约（文档同步）：脚本即单文件 Web 程序；输出即响应体；header()/http_response_code()
 * 生效；curl/openssl/json/mbstring 等内置。php://input 可用；multipart 上传不支持。
 */

$mytv_svc = isset($GLOBALS['MYTV_SVC_DIR']) ? (string) $GLOBALS['MYTV_SVC_DIR'] : '';
if ($mytv_svc === '' || !is_dir($mytv_svc)) {
    echo "HTTP/1.1 500 Internal Server Error\r\nContent-Type: text/plain; charset=utf-8\r\n"
        . "Connection: close\r\n\r\nmytv_runner: MYTV_SVC_DIR missing";
    return;
}

@ini_set('display_errors', '0');
@ini_set('error_log', $mytv_svc . '/service.log');

$mytv_meta = array();
$mytv_meta_path = $mytv_svc . '/request.json';
if (is_file($mytv_meta_path)) {
    $mytv_decoded = json_decode((string) @file_get_contents($mytv_meta_path), true);
    if (is_array($mytv_decoded)) {
        $mytv_meta = $mytv_decoded;
    }
}

$mytv_body = '';
$mytv_body_path = $mytv_svc . '/request.body';
if (is_file($mytv_body_path)) {
    $mytv_body = (string) @file_get_contents($mytv_body_path);
}

$mytv_headers = isset($mytv_meta['headers']) && is_array($mytv_meta['headers'])
    ? $mytv_meta['headers'] : array();
$mytv_method = isset($mytv_meta['method']) ? strtoupper((string) $mytv_meta['method']) : 'GET';
$mytv_uri = isset($mytv_meta['uri']) ? (string) $mytv_meta['uri'] : '/';
$mytv_query = isset($mytv_meta['query']) ? (string) $mytv_meta['query'] : '';
$mytv_content_type = isset($mytv_headers['Content-Type']) ? (string) $mytv_headers['Content-Type'] : '';
$mytv_port = isset($mytv_meta['serverPort']) ? (string) $mytv_meta['serverPort'] : '';

/* ---- 超全局 ---- */

$_SERVER = array(
    'REQUEST_METHOD' => $mytv_method,
    'REQUEST_URI' => $mytv_uri,
    'QUERY_STRING' => $mytv_query,
    'SERVER_NAME' => '127.0.0.1',
    'SERVER_ADDR' => '127.0.0.1',
    'SERVER_PORT' => $mytv_port,
    'REMOTE_ADDR' => isset($mytv_meta['remoteAddr']) ? (string) $mytv_meta['remoteAddr'] : '127.0.0.1',
    'DOCUMENT_ROOT' => $mytv_svc,
    'SCRIPT_FILENAME' => $mytv_svc . '/service.php',
    'SCRIPT_NAME' => '/service.php',
    'PHP_SELF' => '/service.php',
    'REQUEST_TIME' => time(),
    'REQUEST_TIME_FLOAT' => microtime(true),
);

$mytv_host = isset($mytv_headers['Host']) ? (string) $mytv_headers['Host'] : ('127.0.0.1:' . $mytv_port);
$_SERVER['HTTP_HOST'] = $mytv_host;
$_SERVER['SERVER_NAME'] = $mytv_host;

foreach ($mytv_headers as $mytv_name => $mytv_value) {
    $mytv_key = 'HTTP_' . strtoupper(str_replace('-', '_', (string) $mytv_name));
    $_SERVER[$mytv_key] = (string) $mytv_value;
}
if ($mytv_content_type !== '') {
    $_SERVER['CONTENT_TYPE'] = $mytv_content_type;
}
$_SERVER['CONTENT_LENGTH'] = (string) strlen($mytv_body);

$_GET = array();
parse_str($mytv_query, $_GET);

$_POST = array();
if ($mytv_method === 'POST'
    && stripos($mytv_content_type, 'application/x-www-form-urlencoded') !== false) {
    parse_str($mytv_body, $_POST);
}

$_COOKIE = array();
if (isset($mytv_headers['Cookie'])) {
    foreach (explode(';', (string) $mytv_headers['Cookie']) as $mytv_pair) {
        $mytv_kv = explode('=', trim($mytv_pair), 2);
        if (count($mytv_kv) === 2) {
            $_COOKIE[urldecode($mytv_kv[0])] = urldecode($mytv_kv[1]);
        }
    }
}

$_REQUEST = array_merge($_GET, $_POST);
$_FILES = array();

/* ---- 执行用户脚本并组装响应 ---- */

$mytv_sent = false;
$mytv_finish = function () use (&$mytv_sent, $mytv_svc) {
    if ($mytv_sent) {
        return;
    }
    $mytv_sent = true;

    $body = '';
    while (ob_get_level() > 0) {
        $chunk = ob_get_clean();
        if ($chunk !== false) {
            $body = $chunk . $body;
        }
    }

    $status = 200;
    if (function_exists('http_response_code')) {
        $code = (int) http_response_code();
        if ($code >= 100 && $code <= 599) {
            $status = $code;
        }
    }

    $reasons = array(
        200 => 'OK', 201 => 'Created', 204 => 'No Content',
        301 => 'Moved Permanently', 302 => 'Found', 303 => 'See Other', 304 => 'Not Modified',
        307 => 'Temporary Redirect', 308 => 'Permanent Redirect',
        400 => 'Bad Request', 401 => 'Unauthorized', 403 => 'Forbidden', 404 => 'Not Found',
        405 => 'Method Not Allowed', 408 => 'Request Timeout', 410 => 'Gone', 413 => 'Payload Too Large',
        429 => 'Too Many Requests', 500 => 'Internal Server Error', 501 => 'Not Implemented',
        502 => 'Bad Gateway', 503 => 'Service Unavailable', 504 => 'Gateway Timeout',
    );
    $reason = isset($reasons[$status]) ? $reasons[$status] : '';

    $header_lines = function_exists('headers_list') ? headers_list() : array();

    $out = 'HTTP/1.1 ' . $status . ' ' . $reason . "\r\n";
    $has_type = false;
    foreach ($header_lines as $line) {
        if (stripos($line, 'Content-Type:') === 0) {
            $has_type = true;
        }
        if (stripos($line, 'Content-Length:') === 0 || stripos($line, 'Connection:') === 0) {
            continue;
        }
        $out .= $line . "\r\n";
    }
    if (!$has_type) {
        $out .= "Content-Type: text/html; charset=utf-8\r\n";
    }
    $out .= 'Content-Length: ' . strlen($body) . "\r\n";
    $out .= "Connection: close\r\n\r\n";
    $out .= $body;

    echo $out;
};

/* ob 意外被脚本留了嵌套时，ob_get_clean 逐层取用；正常路径下本层在最底。 */
ob_start();
register_shutdown_function($mytv_finish);

chdir($mytv_svc);

$mytv_entry = $mytv_svc . '/service.php';
if (!is_file($mytv_entry)) {
    http_response_code(500);
    echo 'service.php not found';
    error_log('mytv_runner: service.php missing in ' . $mytv_svc);
} else {
    try {
        include $mytv_entry;
    } catch (\Throwable $e) {
        if (!headers_sent()) {
            http_response_code(500);
        }
        error_log('mytv_runner: uncaught ' . get_class($e) . ': ' . $e->getMessage()
            . ' @ ' . $e->getFile() . ':' . $e->getLine());
        if (method_exists($e, 'getTraceAsString')) {
            error_log($e->getTraceAsString());
        }
        echo 'PHP error: ' . $e->getMessage();
    }
}

$mytv_finish();
