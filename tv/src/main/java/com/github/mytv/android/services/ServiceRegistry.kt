package com.github.mytv.android.services

import com.github.mytv.android.js.JsServiceManager
import com.github.mytv.android.php.PhpServiceManager
import com.github.mytv.android.python.PythonService
import com.github.mytv.android.python.PythonServiceManager
import com.github.mytv.android.ui.utils.Configs

/**
 * 服务按语言分发入口：面板 API 与界面通过这里操作服务，
 * 由 service.language 决定落到 [PythonServiceManager]、[PhpServiceManager] 还是 [JsServiceManager]。
 */
object ServiceRegistry {

    private fun isPhp(service: PythonService) =
        service.language == PythonService.LANGUAGE_PHP

    private fun isJs(service: PythonService) =
        service.language == PythonService.LANGUAGE_JS

    private fun languageOf(id: String): String =
        Configs.pythonServiceList.firstOrNull { it.id == id }?.language
            ?: PythonService.LANGUAGE_PYTHON

    private fun isJsId(id: String) = languageOf(id) == PythonService.LANGUAGE_JS

    private fun isPhpId(id: String) = languageOf(id) == PythonService.LANGUAGE_PHP

    fun start(service: PythonService) = when {
        isPhp(service) -> PhpServiceManager.startService(service)
        isJs(service) -> JsServiceManager.startService(service)
        else -> PythonServiceManager.startService(service)
    }

    fun restart(service: PythonService, onRefreshed: (PythonService) -> Unit = {}) = when {
        isPhp(service) -> PhpServiceManager.restartService(service, onRefreshed)
        isJs(service) -> JsServiceManager.restartService(service, onRefreshed)
        else -> PythonServiceManager.restartService(service, onRefreshed)
    }

    fun stop(id: String) = when {
        isPhpId(id) -> PhpServiceManager.stopService(id)
        isJsId(id) -> JsServiceManager.stopService(id)
        else -> PythonServiceManager.stopService(id)
    }

    /** 停止并删除服务文件；需在从 Configs 移除之前调用（语言按 id 查表） */
    fun remove(id: String) = when {
        isPhpId(id) -> PhpServiceManager.removeService(id)
        isJsId(id) -> JsServiceManager.removeService(id)
        else -> PythonServiceManager.removeService(id)
    }

    suspend fun refreshCode(service: PythonService, force: Boolean = false): Result<Boolean> = when {
        isPhp(service) -> PhpServiceManager.refreshCode(service, force)
        isJs(service) -> JsServiceManager.refreshCode(service, force)
        else -> PythonServiceManager.refreshServiceCode(service, force = force)
    }

    fun writeScript(service: PythonService, code: String) {
        when {
            isPhp(service) -> PhpServiceManager.writeScript(service.id, code)
            isJs(service) -> JsServiceManager.writeScript(service.id, code)
            else -> PythonServiceManager.writeScript(service.id, code)
        }
    }

    fun readScript(id: String): String? = when {
        isPhpId(id) -> PhpServiceManager.readScript(id)
        isJsId(id) -> JsServiceManager.readScript(id)
        else -> PythonServiceManager.readScript(id)
    }

    fun readLogTail(id: String): String = when {
        isPhpId(id) -> PhpServiceManager.readLogTail(id)
        isJsId(id) -> JsServiceManager.readLogTail(id)
        else -> PythonServiceManager.readLogTail(id)
    }

    /** 应用/服务启动时拉起所有启用项（各管理器各自按语言过滤） */
    fun startEnabled(services: List<PythonService>) {
        PythonServiceManager.startEnabledServices(services)
        PhpServiceManager.startEnabledServices(services)
        JsServiceManager.startEnabledServices(services)
    }

    fun stopAll() {
        PythonServiceManager.stopAll()
        PhpServiceManager.stopAll()
        JsServiceManager.stopAll()
    }

    /** 应用正常退出路径调用（主动退出、任务被移除、面板服务销毁）：清除运行哨兵，避免下次启动误判为崩溃循环 */
    fun markCleanExit() = PythonServiceManager.markCleanExit()

    fun startAutoRefreshLoops(
        servicesProvider: () -> List<PythonService>,
        onServiceUpdated: (PythonService) -> Unit,
    ) {
        PythonServiceManager.startAutoRefreshLoop(servicesProvider, onServiceUpdated)
        PhpServiceManager.startAutoRefreshLoop(servicesProvider, onServiceUpdated)
        JsServiceManager.startAutoRefreshLoop(servicesProvider, onServiceUpdated)
    }
}
