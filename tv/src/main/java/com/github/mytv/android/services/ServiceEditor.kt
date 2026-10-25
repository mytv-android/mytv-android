package com.github.mytv.android.services

import com.github.mytv.android.python.PythonService
import com.github.mytv.android.python.PythonServiceList
import com.github.mytv.android.ui.utils.Configs
import java.io.File

/**
 * 保存服务（新增或编辑）的公共逻辑，网页面板（/api/python/service/save）与应用内编辑共用：
 * 校验、生成 id、端口冲突检查、按代码来源准备脚本、写入配置并重启/停止服务。
 */
object ServiceEditor {

    /**
     * 保存请求。可空字段为 null 表示「沿用已保存的值」（面板请求里没带该字段时的语义）；
     * [port] 为 null 时取该语言的默认端口。
     */
    data class Request(
        val id: String = "",
        val name: String = "",
        val language: String? = null,
        val port: Int? = null,
        val enabled: Boolean? = null,
        val lanShare: Boolean? = null,
        val codeSource: Int? = null,
        val codeUrl: String? = null,
        /** 本次推送的脚本内容，空串表示不更新脚本 */
        val code: String = "",
        val httpUserAgent: String? = null,
        val httpProxy: String? = null,
        val refreshIntervalHours: Int? = null,
        val extraArgs: String? = null,
        val envVars: String? = null,
        val autoRestart: Boolean? = null,
    )

    /** 校验失败，文案直接展示给用户 */
    class SaveException(message: String) : Exception(message)

    /** 保存并返回服务 id；校验或拉取脚本失败时抛 [SaveException] */
    suspend fun save(request: Request): String {
        val rawId = request.id.trim()
        val existing = Configs.pythonServiceList.firstOrNull { it.id == rawId }
        val language = (request.language ?: existing?.language ?: PythonService.LANGUAGE_PYTHON)
            .trim().ifBlank { PythonService.LANGUAGE_PYTHON }
        if (language !in listOf(PythonService.LANGUAGE_PYTHON, PythonService.LANGUAGE_PHP, PythonService.LANGUAGE_JS)) {
            throw SaveException("脚本语言不合法")
        }
        val id = rawId.ifBlank {
            (when (language) {
                PythonService.LANGUAGE_PHP -> "php_"
                PythonService.LANGUAGE_JS -> "js_"
                else -> "py_"
            }) + java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        }
        val name = request.name.trim()
        if (name.isBlank()) {
            throw SaveException("服务名称不能为空")
        }

        val defaultPort = when (language) {
            PythonService.LANGUAGE_PHP -> PythonService.DEFAULT_PORT_PHP
            PythonService.LANGUAGE_JS -> PythonService.DEFAULT_PORT_JS
            else -> PythonService.DEFAULT_PORT
        }
        val port = request.port ?: defaultPort
        if (port !in 1..65535) {
            throw SaveException("端口不合法")
        }

        val conflict = Configs.pythonServiceList.firstOrNull {
            it.id != id && it.enabled && it.port == port
        }
        if (conflict != null) {
            throw SaveException("端口 $port 已被服务「${conflict.name}」占用")
        }

        val code = request.code
        val lanShare = request.lanShare ?: existing?.lanShare ?: false
        val enabled = request.enabled ?: existing?.enabled ?: false
        val codeSource = request.codeSource ?: existing?.codeSource ?: PythonService.CODE_SOURCE_URL
        if (codeSource !in listOf(
                PythonService.CODE_SOURCE_URL,
                PythonService.CODE_SOURCE_FILE,
                PythonService.CODE_SOURCE_UPLOAD,
            )
        ) {
            throw SaveException("代码来源不合法")
        }
        val codeUrl = request.codeUrl?.trim() ?: existing?.codeUrl ?: ""
        val httpUserAgent = request.httpUserAgent?.trim() ?: existing?.httpUserAgent ?: ""
        val httpProxy = request.httpProxy?.trim() ?: existing?.httpProxy ?: ""
        val refreshIntervalHours = request.refreshIntervalHours?.coerceAtLeast(0)
            ?: existing?.refreshIntervalHours ?: PythonService.DEFAULT_REFRESH_HOURS
        val extraArgs = request.extraArgs?.trim() ?: existing?.extraArgs ?: ""
        val envVars = request.envVars?.trim() ?: existing?.envVars ?: ""
        val autoRestart = request.autoRestart ?: existing?.autoRestart ?: true

        var service = PythonService(
            id = id,
            name = name,
            enabled = enabled,
            language = language,
            port = port,
            lanShare = lanShare,
            codeSource = codeSource,
            codeUrl = codeUrl,
            httpUserAgent = httpUserAgent,
            httpProxy = httpProxy,
            refreshIntervalHours = refreshIntervalHours,
            extraArgs = extraArgs,
            envVars = envVars,
            autoRestart = autoRestart,
            lastFetchedAt = existing?.lastFetchedAt ?: 0L,
            updatedAt = System.currentTimeMillis(),
        )

        when {
            // 本地上传/直接填写：脚本随本次保存写入服务目录；未重新推送时沿用已保存脚本
            codeSource == PythonService.CODE_SOURCE_UPLOAD -> {
                if (code.isNotBlank()) {
                    ServiceRegistry.writeScript(service, code)
                } else if (ServiceRegistry.readScript(id) == null) {
                    throw SaveException("请上传脚本文件或粘贴脚本代码")
                }
            }
            // 本地文件：设备上的路径必须存在；面板也可直接回传内容
            codeSource == PythonService.CODE_SOURCE_FILE -> {
                if (code.isNotBlank()) {
                    ServiceRegistry.writeScript(service, code)
                } else {
                    if (codeUrl.isBlank()) {
                        throw SaveException("请填写本地脚本文件路径")
                    }
                    if (!File(codeUrl).isFile) {
                        throw SaveException("本地脚本文件不存在")
                    }
                }
            }
            // 远程链接：新建或换链时先拉取一次，失败再提示（之后由后台自动更新）
            code.isNotBlank() -> ServiceRegistry.writeScript(service, code)
            codeUrl.isBlank() -> throw SaveException("请填写远程链接")
            existing == null || existing.codeUrl != codeUrl -> {
                ServiceRegistry.refreshCode(service, force = true).onFailure {
                    throw SaveException("拉取脚本失败：${it.message}")
                }
                service = service.copy(lastFetchedAt = System.currentTimeMillis())
            }
        }

        Configs.pythonServiceList =
            PythonServiceList(Configs.pythonServiceList.filter { it.id != id } + service)

        if (enabled) {
            ServiceRegistry.restart(service) { refreshed ->
                Configs.pythonServiceList = PythonServiceList(
                    Configs.pythonServiceList.map { if (it.id == refreshed.id) refreshed else it }
                )
            }
        } else {
            ServiceRegistry.stop(id)
        }

        return id
    }

    /** 立即拉取/同步脚本（不受更新间隔限制），记录拉取时间；脚本有变化时重启服务 */
    suspend fun refresh(service: PythonService): Result<Boolean> =
        ServiceRegistry.refreshCode(service, force = true).onSuccess { changed ->
            Configs.pythonServiceList = PythonServiceList(
                Configs.pythonServiceList.map {
                    if (it.id == service.id) it.copy(lastFetchedAt = System.currentTimeMillis()) else it
                }
            )
            if (changed) {
                ServiceRegistry.restart(service) { refreshed ->
                    Configs.pythonServiceList = PythonServiceList(
                        Configs.pythonServiceList.map { if (it.id == refreshed.id) refreshed else it }
                    )
                }
            }
        }
}
