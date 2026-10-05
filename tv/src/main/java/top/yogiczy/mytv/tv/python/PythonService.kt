package top.yogiczy.mytv.tv.python

import kotlinx.serialization.Serializable

/**
 * Python 服务：由用户添加的 Python 脚本（通常是一个本地 HTTP 服务，对外提供 m3u 订阅）。
 * 脚本内容存放在 filesDir/python_services/<id>/service.py，本模型只保存元数据。
 */
@Serializable
data class PythonService(
    val id: String = "",
    val name: String = "",
    /** 是否启用（启用后应用启动时自动运行） */
    val enabled: Boolean = false,
    /** 服务监听端口，脚本默认 8767 */
    val port: Int = DEFAULT_PORT,
    /** 局域网共享：允许其他设备访问（脚本绑定 0.0.0.0，关闭时绑定 127.0.0.1） */
    val lanShare: Boolean = false,
    /** 代码来源：0=远程链接，1=本地文件 */
    val codeSource: Int = CODE_SOURCE_URL,
    /** 远程链接或本地文件路径 */
    val codeUrl: String = "",
    /** 拉取脚本使用的 User-Agent（空则用内置默认值） */
    val httpUserAgent: String = "",
    /** 拉取脚本使用的代理（http:// 或 socks5://），同时注入 HTTP(S)_PROXY 供脚本自身请求使用 */
    val httpProxy: String = "",
    /** 自动更新间隔（小时），0=不自动更新 */
    val refreshIntervalHours: Int = DEFAULT_REFRESH_HOURS,
    /** 附加启动参数（空格分隔，追加在端口/--bind 之后） */
    val extraArgs: String = "",
    /** 环境变量（每行一条 KEY=VALUE） */
    val envVars: String = "",
    /** 脚本自行退出后自动重启 */
    val autoRestart: Boolean = true,
    /** 上次成功拉取脚本的时间 */
    val lastFetchedAt: Long = 0,
    val updatedAt: Long = 0,
) {
    val isRemoteCode: Boolean get() = codeSource == CODE_SOURCE_URL

    companion object {
        const val DEFAULT_PORT = 8767
        const val CODE_SOURCE_URL = 0
        const val CODE_SOURCE_FILE = 1
        const val DEFAULT_REFRESH_HOURS = 24

        /** 内置默认 UA（部分站点会拒绝空 UA 的请求） */
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android) mytv-android"
    }
}

@Serializable
data class PythonServiceList(val value: List<PythonService>) : List<PythonService> by value

/** 代码检查结果（ast 语法检查 + 依赖探测） */
@Serializable
data class PythonCheckResult(
    val ok: Boolean = false,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val imports: List<String> = emptyList(),
    val missing: List<String> = emptyList(),
)

/** 运行时自检结果 */
@Serializable
data class PythonSelfTest(
    val version: String = "",
    val executable: String = "",
    val prefix: String = "",
    val machine: String? = null,
    val openssl: String? = null,
    val cacert: String? = null,
    val cacertExists: Boolean = false,
    val socket: Int? = null,
    val sqlite: String? = null,
    val zlib: String? = null,
    val errors: List<String> = emptyList(),
)
