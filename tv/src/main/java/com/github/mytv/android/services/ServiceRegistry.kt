package com.github.mytv.android.services

import com.github.mytv.android.php.PhpServiceManager
import com.github.mytv.android.python.PythonService
import com.github.mytv.android.python.PythonServiceManager
import com.github.mytv.android.ui.utils.Configs

/**
 * 服务按语言分发入口：面板 API 与界面通过这里操作服务，
 * 由 service.language 决定落到 [PythonServiceManager] 还是 [PhpServiceManager]。
 */
object ServiceRegistry {

    private fun isPhp(service: PythonService) =
        service.language == PythonService.LANGUAGE_PHP

    private fun languageOf(id: String): String =
        Configs.pythonServiceList.firstOrNull { it.id == id }?.language
            ?: PythonService.LANGUAGE_PYTHON

    fun start(service: PythonService) =
        if (isPhp(service)) PhpServiceManager.startService(service)
        else PythonServiceManager.startService(service)

    fun restart(service: PythonService, onRefreshed: (PythonService) -> Unit = {}) =
        if (isPhp(service)) PhpServiceManager.restartService(service, onRefreshed)
        else PythonServiceManager.restartService(service, onRefreshed)

    fun stop(id: String) =
        if (languageOf(id) == PythonService.LANGUAGE_PHP) PhpServiceManager.stopService(id)
        else PythonServiceManager.stopService(id)

    /** 停止并删除服务文件；需在从 Configs 移除之前调用（语言按 id 查表） */
    fun remove(id: String) =
        if (languageOf(id) == PythonService.LANGUAGE_PHP) PhpServiceManager.removeService(id)
        else PythonServiceManager.removeService(id)

    suspend fun refreshCode(service: PythonService, force: Boolean = false): Result<Boolean> =
        if (isPhp(service)) PhpServiceManager.refreshCode(service, force)
        else PythonServiceManager.refreshServiceCode(service, force = force)

    fun writeScript(service: PythonService, code: String) {
        if (isPhp(service)) PhpServiceManager.writeScript(service.id, code)
        else PythonServiceManager.writeScript(service.id, code)
    }

    fun readScript(id: String): String? =
        if (languageOf(id) == PythonService.LANGUAGE_PHP) PhpServiceManager.readScript(id)
        else PythonServiceManager.readScript(id)

    fun readLogTail(id: String): String =
        if (languageOf(id) == PythonService.LANGUAGE_PHP) PhpServiceManager.readLogTail(id)
        else PythonServiceManager.readLogTail(id)

    /** 应用/服务启动时拉起所有启用项（两个管理器各自按语言过滤） */
    fun startEnabled(services: List<PythonService>) {
        PythonServiceManager.startEnabledServices(services)
        PhpServiceManager.startEnabledServices(services)
    }

    fun stopAll() {
        PythonServiceManager.stopAll()
        PhpServiceManager.stopAll()
    }

    /** 应用正常退出路径调用（主动退出、任务被移除、面板服务销毁）：清除运行哨兵，避免下次启动误判为崩溃循环 */
    fun markCleanExit() = PythonServiceManager.markCleanExit()

    fun startAutoRefreshLoops(
        servicesProvider: () -> List<PythonService>,
        onServiceUpdated: (PythonService) -> Unit,
    ) {
        PythonServiceManager.startAutoRefreshLoop(servicesProvider, onServiceUpdated)
        PhpServiceManager.startAutoRefreshLoop(servicesProvider, onServiceUpdated)
    }
}
