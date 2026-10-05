package top.yogiczy.mytv.tv.python

import kotlinx.serialization.Serializable

/**
 * Python 服务：由用户添加的 Python 脚本（通常是一个本地 HTTP 服务，对外提供 m3u 订阅）。
 * 脚本文件存放在 filesDir/python_runtime/services/<id>/service.py，本模型只保存元数据。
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
    /** 代码来源（远程链接，仅作记录，便于重新加载） */
    val codeUrl: String = "",
    val updatedAt: Long = 0,
) {
    companion object {
        const val DEFAULT_PORT = 8767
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
