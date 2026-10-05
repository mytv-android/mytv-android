"""MYTV Python 服务引导模块。

内置在 APK assets 中，安装 Python 运行时后复制到 site-packages，由 Kotlin 侧
（PythonServiceManager）在解释器初始化后导入并调用。脚本作者无需关心本模块。

职责：
- 把 stdout/stderr 按服务分别写入日志文件（脚本自建线程的输出也会归属到对应服务）
- 注册脚本创建的 socketserver 实例，支持从外部停止服务
- 记录服务就绪状态（脚本成功绑定端口时写入 state.json）
- 保护宿主进程：拦截 os._exit，避免脚本结束应用
- Code check：ast 语法检查 + 第三方依赖探测
- 证书：把 ssl 默认验证路径指向运行时自带的 cacert.pem（Android 无系统 CA 供 OpenSSL 使用）

限制（同一解释器内多服务共用）：
- sys.argv 与 os.chdir 是解释器全局状态，多服务并发启动时可能互相影响；
  Kotlin 侧按顺序启动服务以缩小窗口。脚本应使用 __file__ 定位自身目录。
- 不使用 socketserver 的脚本无法被主动停止，只能等待其自行退出。
"""

import ast
import io
import json
import os
import sys
import threading
import time
import traceback
import weakref

_SERVICES_DIR = None
_CACERT = None
_LOG_MAX_BYTES = 2 * 1024 * 1024

# 当前服务 id（线程级），由 run_service 设置，并被 _patched_start 复制到脚本新建的线程
_local = threading.local()
_servers = []  # [(service_id, weakref.ref(BaseServer))]
_lock = threading.RLock()
_streams = {}  # log_path -> file 对象


def _service_id():
    return getattr(_local, "service_id", None)


def _service_dir(sid):
    return os.path.join(_SERVICES_DIR, sid)


def _log_path(sid):
    if sid is None:
        return os.path.join(_SERVICES_DIR, "console.log")
    return os.path.join(_service_dir(sid), "service.log")


def _state_path(sid):
    return os.path.join(_service_dir(sid), "state.json")


def _write_state(sid, **fields):
    if sid is None:
        return
    try:
        os.makedirs(_service_dir(sid), exist_ok=True)
        path = _state_path(sid)
        state = {}
        if os.path.exists(path):
            try:
                with open(path, "r", encoding="utf-8") as f:
                    state = json.load(f)
            except Exception:
                state = {}
        state.update(fields)
        state["updatedAt"] = int(time.time() * 1000)
        tmp = path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(state, f, ensure_ascii=False)
        os.replace(tmp, path)
    except Exception:
        pass


class _ServiceStream(io.TextIOBase):
    """按当前线程所属服务写入对应日志文件的文本流。"""

    encoding = "utf-8"
    errors = "replace"

    def write(self, text):
        if not isinstance(text, str):
            text = str(text)
        if not text:
            return 0
        try:
            with _lock:
                path = _log_path(_service_id())
                handle = _streams.get(path)
                if handle is None:
                    os.makedirs(os.path.dirname(path), exist_ok=True)
                    handle = open(path, "a", encoding="utf-8", errors="replace")
                    _streams[path] = handle
                handle.write(text)
                handle.flush()
                # 长期运行的服务（逐请求打日志）不能无限写满存储：超过上限时清空重来
                if handle.tell() > _LOG_MAX_BYTES:
                    handle.close()
                    handle = open(path, "w", encoding="utf-8", errors="replace")
                    handle.write("=== mytv: 日志超过 %d MB，已清空旧内容 ===\n" % (_LOG_MAX_BYTES // 1024 // 1024))
                    handle.flush()
                    _streams[path] = handle
        except Exception:
            pass
        return len(text)

    def flush(self):
        pass

    def isatty(self):
        return False


def _patch_threads():
    """脚本从服务线程派生的线程继承服务归属，日志才能落到同一文件。"""
    original_start = threading.Thread.start

    def patched_start(self):
        try:
            self._mytv_service_id = _service_id()
        except Exception:
            self._mytv_service_id = None
        return original_start(self)

    original_run = threading.Thread.run

    def patched_run(self):
        _local.service_id = getattr(self, "_mytv_service_id", None)
        return original_run(self)

    threading.Thread.start = patched_start
    threading.Thread.run = patched_run


def _patch_socketserver():
    """注册脚本创建的 socketserver，供 stop_service 关闭。"""
    import socketserver

    # BaseServer.__init__ 只有 (server_address, RequestHandlerClass)，
    # bind_and_activate 属于 TCPServer 一层，因此按 *args/**kwargs 原样转发。
    original_init = socketserver.BaseServer.__init__

    def patched_init(self, *args, **kwargs):
        original_init(self, *args, **kwargs)
        sid = _service_id()
        with _lock:
            _servers.append((sid, weakref.ref(self)))

    # 就绪状态在端口真正进入监听后写入：BaseServer.__init__ 执行时 socket 尚未创建
    original_activate = socketserver.TCPServer.server_activate

    def patched_activate(self):
        original_activate(self)
        sid = _service_id()
        if sid is not None:
            try:
                address = self.socket.getsockname()
                _write_state(sid, ready=True, address=list(address[:2]))
            except Exception:
                _write_state(sid, ready=True)

    socketserver.BaseServer.__init__ = patched_init
    socketserver.TCPServer.server_activate = patched_activate


def _patch_os_exit():
    """脚本里的 os._exit 会直接杀掉宿主应用进程，改为抛出 SystemExit。"""

    def guarded_exit(code=0):
        raise SystemExit(code)

    os._exit = guarded_exit


def _init_ssl(cacert_path):
    """Android 没有 OpenSSL 可用的系统 CA 目录，统一指向运行时自带 cacert.pem。

    与 Chaquopy 相同思路：SSL_CERT_FILE 环境变量在 Android 上会被 bionic 的
    AT_SECURE 机制忽略，因此改为替换 SSLContext.set_default_verify_paths。
    """

    def set_default_verify_paths(self):
        self.load_verify_locations(cacert_path)

    import ssl

    ssl.SSLContext.set_default_verify_paths = set_default_verify_paths


def configure(services_dir, cacert_path, site_packages=None):
    """解释器初始化后调用一次。"""
    global _SERVICES_DIR, _CACERT
    _SERVICES_DIR = services_dir
    _CACERT = cacert_path
    os.makedirs(_SERVICES_DIR, exist_ok=True)

    # 用户包目录用 site.addsitedir 追加（并处理 .pth），不能走 PYTHONPATH——
    # 那会排在标准库之前，site-packages 里同名模块会遮蔽标准库。
    if site_packages and os.path.isdir(site_packages):
        import site

        sys.path.append(site_packages)
        site.addsitedir(site_packages)

    sys.stdout = _ServiceStream()
    sys.stderr = _ServiceStream()

    # 空字符串会拖垮 platform.platform() 等标准库调用
    if not sys.executable:
        sys.executable = "python"

    # stdout 已被替换为文件流，终端尺寸探测会反复触发 EPERM/ENOTTY 系统日志
    def _terminal_size(*args, **kwargs):
        raise OSError(25, "Inappropriate ioctl for device")  # ENOTTY

    os.get_terminal_size = _terminal_size

    _patch_threads()
    _patch_socketserver()
    _patch_os_exit()
    try:
        _init_ssl(cacert_path)
    except Exception:
        traceback.print_exc()


def run_service(sid, script_path, argv=None, cwd=None, env=None):
    """在调用线程内运行一个服务脚本（Kotlin 侧每个服务一个独立线程）。"""
    _local.service_id = sid
    os.makedirs(_service_dir(sid), exist_ok=True)

    with _lock:
        handle = _streams.pop(_log_path(sid), None)
        if handle is not None:
            try:
                handle.close()
            except Exception:
                pass
        try:
            open(_log_path(sid), "w").close()
        except Exception:
            pass
    try:
        if os.path.exists(_state_path(sid)):
            os.remove(_state_path(sid))
    except Exception:
        pass
    _write_state(sid, running=True, ready=False)

    if env:
        # 按服务注入环境变量（如 HTTP(S)_PROXY），脚本可用 os.environ 读取
        os.environ.update({str(k): str(v) for k, v in env.items()})

    sys.argv = argv if argv else [script_path]
    if cwd:
        os.chdir(cwd)
    script_dir = os.path.dirname(os.path.abspath(script_path))
    if script_dir not in sys.path:
        sys.path.insert(0, script_dir)

    print("=== mytv: 启动服务 %s ===" % os.path.basename(script_path))
    try:
        import runpy

        runpy.run_path(script_path, run_name="__main__")
        _write_state(sid, running=False, exited=True)
        print("=== mytv: 脚本正常退出 ===")
    except SystemExit as e:
        _write_state(sid, running=False, exited=True, exitCode=getattr(e, "code", 0))
        print("=== mytv: 脚本退出 (SystemExit: %s) ===" % getattr(e, "code", 0))
    except BaseException:
        text = traceback.format_exc()
        _write_state(sid, running=False, exited=True, error=text[-4000:])
        print(text)
        print("=== mytv: 脚本异常终止 ===")


def stop_service(sid):
    """请求停止服务：关闭该服务注册的 socketserver。

    shutdown() 必须等 serve_forever 循环拿到 GIL 才能真正返回，因此这里交给
    独立的辅助线程执行，避免占用 Kotlin 调用线程持有的 GIL。
    """
    with _lock:
        targets = [
            ref()
            for service_id, ref in _servers
            if service_id == sid and ref() is not None
        ]
        _servers[:] = [(s, r) for (s, r) in _servers if r() is not None]
    _write_state(sid, stopping=True)

    def stop_one(server):
        try:
            server.shutdown()
        except Exception:
            pass
        try:
            server.server_close()
        except Exception:
            pass

    for server in targets:
        threading.Thread(target=stop_one, args=(server,), daemon=True).start()
    return len(targets)


def _dump(path, payload):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False)
    os.replace(tmp, path)


def _collect_imports(tree):
    names = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            for alias in node.names:
                names.add(alias.name.split(".")[0])
        elif isinstance(node, ast.ImportFrom):
            if node.level == 0 and node.module:
                names.add(node.module.split(".")[0])
    return names


def check_code(script_path, result_path):
    """静态检查脚本：语法 + 导入依赖。结果写入 result_path（JSON）。"""
    result = {"ok": False, "errors": [], "warnings": [], "imports": [], "missing": []}
    try:
        with open(script_path, "r", encoding="utf-8", errors="replace") as f:
            source = f.read()
        tree = ast.parse(source, filename=os.path.basename(script_path))
    except SyntaxError as e:
        result["errors"].append("语法错误: 第%s行: %s" % (e.lineno, e.msg))
        _dump(result_path, result)
        return
    except Exception as e:
        result["errors"].append("无法读取或解析脚本: %s" % e)
        _dump(result_path, result)
        return

    names = _collect_imports(tree)
    result["imports"] = sorted(names)
    stdlib_names = getattr(sys, "stdlib_module_names", None)
    import importlib.util

    for name in sorted(names):
        if stdlib_names is not None and name in stdlib_names:
            continue
        try:
            if importlib.util.find_spec(name) is None:
                result["missing"].append(name)
        except Exception:
            result["missing"].append(name)
    if result["missing"]:
        result["warnings"].append(
            "缺少第三方依赖: %s（可将纯 Python 包放入 site-packages 后重试）"
            % ", ".join(result["missing"])
        )

    # Android 上不可用或易崩溃的能力，提前提示
    risky = sorted(names & {"ctypes", "multiprocessing", "signal", "fork", "subprocess"})
    if risky:
        result["warnings"].append(
            "以下模块在 Android 上受限或不可用（ctypes/多进程/信号/子进程）: %s" % ", ".join(risky)
        )

    # 停止服务依赖脚本创建 socketserver；未检测到时提示无法主动停止
    if not any(
        marker in source
        for marker in ("socketserver", "HTTPServer", "TCPServer", "serve_forever", "start_server")
    ):
        result["warnings"].append("未检测到 HTTP 服务（http.server/socketserver），该脚本将无法被主动停止")

    result["ok"] = not result["errors"]
    _dump(result_path, result)


def selftest(result_path):
    """运行时自检：供面板/设置页排查环境问题。"""
    result = {
        "version": sys.version,
        "executable": sys.executable,
        "prefix": sys.prefix,
        "machine": None,
        "openssl": None,
        "cacert": _CACERT,
        "cacertExists": os.path.exists(_CACERT or ""),
        "socket": None,
        "sqlite": None,
        "zlib": None,
        "errors": [],
    }
    try:
        import platform

        result["machine"] = platform.machine()
    except Exception as e:
        result["errors"].append("platform: %s" % e)
    try:
        import ssl

        result["openssl"] = ssl.OPENSSL_VERSION
    except Exception as e:
        result["errors"].append("ssl: %s" % e)
    try:
        import socket

        probe = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        probe.bind(("127.0.0.1", 0))
        result["socket"] = probe.getsockname()[1]
        probe.close()
    except Exception as e:
        result["errors"].append("socket: %s" % e)
    try:
        import sqlite3

        result["sqlite"] = sqlite3.sqlite_version
    except Exception as e:
        result["errors"].append("sqlite3: %s" % e)
    try:
        import zlib

        result["zlib"] = zlib.ZLIB_VERSION
    except Exception as e:
        result["errors"].append("zlib: %s" % e)
    _dump(result_path, result)
