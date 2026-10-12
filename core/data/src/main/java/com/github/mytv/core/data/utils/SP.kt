package com.github.mytv.core.data.utils

import android.content.Context
import android.content.SharedPreferences

object SP {
    private val log = Logger.create("SP")
    private const val SP_NAME = "mytv-android"
    private const val SP_MODE = Context.MODE_PRIVATE

    private lateinit var backend: SPBackend

    /**
     * 直接拿 SharedPreferences，仅供主进程消费方使用（BackupAgent / BootReceiver）。
     * 跨进程访问请走 [SP] 自身 API。
     */
    fun getInstance(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, SP_MODE)

    fun init(context: Context) {
        val app = context.applicationContext
        backend = if (ProcessUtil.isMainProcess(app)) {
            DirectSPBackend(app.getSharedPreferences(SP_NAME, SP_MODE), app)
        } else {
            RemoteSPBackend(app).also { it.preload() }
        }
    }

    private fun <T> safe(key: String, default: T, op: () -> T): T {
        check(::backend.isInitialized) { "SP.init(context) must be called before reading preferences" }
        return try {
            op()
        } catch (ex: Exception) {
            log.e("SP", ex)
            runCatching { backend.remove(key) }
            default
        }
    }

    fun getString(key: String, defValue: String): String =
        safe(key, defValue) { backend.getString(key, defValue) ?: defValue }

    fun putString(key: String, value: String) =
        runCatching { backend.putString(key, value) }.getOrElse {}

    fun getStringSet(key: String, defValue: Set<String>): Set<String> =
        safe(key, defValue) { backend.getStringSet(key, defValue) ?: defValue }

    fun putStringSet(key: String, value: Set<String>) =
        runCatching { backend.putStringSet(key, value) }.getOrElse {}

    fun getInt(key: String, defValue: Int): Int =
        safe(key, defValue) { backend.getInt(key, defValue) }

    fun putInt(key: String, value: Int) =
        runCatching { backend.putInt(key, value) }.getOrElse {}

    fun getLong(key: String, defValue: Long): Long =
        safe(key, defValue) { backend.getLong(key, defValue) }

    fun putLong(key: String, value: Long) =
        runCatching { backend.putLong(key, value) }.getOrElse {}

    fun getFloat(key: String, defValue: Float): Float =
        safe(key, defValue) { backend.getFloat(key, defValue) }

    fun putFloat(key: String, value: Float) =
        runCatching { backend.putFloat(key, value) }.getOrElse {}

    fun getBoolean(key: String, defValue: Boolean): Boolean =
        safe(key, defValue) { backend.getBoolean(key, defValue) }

    fun putBoolean(key: String, value: Boolean) =
        runCatching { backend.putBoolean(key, value) }.getOrElse {}

    fun contains(key: String) = runCatching { backend.contains(key) }.getOrDefault(false)

    fun remove(key: String) = runCatching { backend.remove(key) }.getOrElse {}
    fun clear() = runCatching { backend.clear() }.getOrElse {}

    /**
     * 设置 SP 变更回调。
     * 主进程接收本进程写入（网页面板 / HttpServer / 深链等）以及其他进程经 [SPContentProvider] 的写入，
     * 非主进程接收跨进程写入。
     */
    fun setOnRemoteChangeListener(listener: ((changedKey: String?) -> Unit)?) {
        when (val b = backend) {
            is RemoteSPBackend -> b.onRemoteChange = listener
            is DirectSPBackend -> b.onChange = listener
        }
    }

    /**
     * [SPContentProvider] 代其他进程（如 `:player`）写入后调用。主进程没有注册 ContentObserver，
     * 不转发的话主进程的缓存状态（如首页收藏）要等进程重启才更新。
     */
    internal fun dispatchProviderWrite(changedKey: String?) {
        if (::backend.isInitialized) (backend as? DirectSPBackend)?.dispatchChange(changedKey)
    }

    /** 强制 RemoteSPBackend 清空缓存，下次读取时从 ContentProvider 重新拉取。仅非主进程有效。 */
    fun invalidateRemoteCache() {
        if (::backend.isInitialized && backend is RemoteSPBackend) {
            (backend as RemoteSPBackend).invalidateCache()
        }
    }
}
