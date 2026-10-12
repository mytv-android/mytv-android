package com.github.mytv.core.data.utils

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * SP 后端抽象：主进程走 [DirectSPBackend]，其他进程走 [RemoteSPBackend]。
 *
 * [SP] 对外的 API 通过 backend 分发，调用方无感知。
 */
internal interface SPBackend {
    fun preload() {}
    fun getString(key: String, def: String?): String?
    fun putString(key: String, value: String?)
    fun getStringSet(key: String, def: Set<String>?): Set<String>?
    fun putStringSet(key: String, value: Set<String>?)
    fun getInt(key: String, def: Int): Int
    fun putInt(key: String, value: Int)
    fun getLong(key: String, def: Long): Long
    fun putLong(key: String, value: Long)
    fun getFloat(key: String, def: Float): Float
    fun putFloat(key: String, value: Float)
    fun getBoolean(key: String, def: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun contains(key: String): Boolean
    fun remove(key: String)
    fun clear()
}

internal class DirectSPBackend(
    private val sp: SharedPreferences,
    private val context: Context,
) : SPBackend {
    private val authority =
        "${context.applicationContext.packageName}${SPContentProvider.AUTHORITY_SUFFIX}"
    private val baseUri: Uri = Uri.parse("content://$authority")
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 本进程写入后触发，供设置页等同步 Compose 缓存。 */
    var onChange: ((changedKey: String?) -> Unit)? = null

    private fun notifyKey(key: String) {
        val uri = Uri.parse("content://$authority/$key")
        context.applicationContext.contentResolver.notifyChange(uri, null)
        dispatchChange(key)
    }

    private fun notifyAllKeys() {
        context.applicationContext.contentResolver.notifyChange(baseUri, null)
        dispatchChange(null)
    }

    /** 也供 [SP.dispatchProviderWrite] 调用：其他进程经 [SPContentProvider] 的写入同样要通知本进程。 */
    fun dispatchChange(key: String?) {
        val listener = onChange ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener(key)
        } else {
            mainHandler.post { listener(key) }
        }
    }

    override fun getString(key: String, def: String?): String? = sp.getString(key, def)
    override fun putString(key: String, value: String?) {
        sp.edit().putString(key, value).apply()
        notifyKey(key)
    }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, def: Set<String>?): Set<String>? =
        sp.getStringSet(key, def)

    override fun putStringSet(key: String, value: Set<String>?) {
        sp.edit().putStringSet(key, value).apply()
        notifyKey(key)
    }

    override fun getInt(key: String, def: Int): Int = sp.getInt(key, def)
    override fun putInt(key: String, value: Int) {
        sp.edit().putInt(key, value).apply()
        notifyKey(key)
    }

    override fun getLong(key: String, def: Long): Long = sp.getLong(key, def)
    override fun putLong(key: String, value: Long) {
        sp.edit().putLong(key, value).apply()
        notifyKey(key)
    }

    override fun getFloat(key: String, def: Float): Float = sp.getFloat(key, def)
    override fun putFloat(key: String, value: Float) {
        sp.edit().putFloat(key, value).apply()
        notifyKey(key)
    }

    override fun getBoolean(key: String, def: Boolean): Boolean = sp.getBoolean(key, def)
    override fun putBoolean(key: String, value: Boolean) {
        sp.edit().putBoolean(key, value).apply()
        notifyKey(key)
    }

    override fun contains(key: String): Boolean = sp.contains(key)
    override fun remove(key: String) {
        sp.edit().remove(key).apply()
        notifyKey(key)
    }

    override fun clear() {
        sp.edit().clear().apply()
        notifyAllKeys()
    }
}

/**
 * 非主进程通过 ContentResolver.call() 走 [SPContentProvider] 读写 SP。
 *
 * 读路径：首次访问拉一次全量快照进本地 HashMap；后续命中本地。
 * 写路径：透传给 provider；同时乐观更新本地缓存以避免短时不一致。
 * 失效：ContentObserver 监听其它进程的 notifyChange，按 key（或全量）失效缓存。
 */
internal class RemoteSPBackend(context: Context) : SPBackend {
    private val resolver = context.applicationContext.contentResolver
    private val authority =
        "${context.applicationContext.packageName}${SPContentProvider.AUTHORITY_SUFFIX}"
    private val baseUri: Uri = Uri.parse("content://$authority")

    /** 当其他进程修改 SP 时触发，用于通知上层刷新缓存状态。 */
    var onRemoteChange: ((changedKey: String?) -> Unit)? = null

    @Volatile
    private var cache: HashMap<String, Any?>? = null
    private val cacheLock = Any()

    /** 强制下次读取时从 ContentProvider 重新拉取全量数据。 */
    fun invalidateCache() {
        synchronized(cacheLock) { cache = null }
    }

    init {
        resolver.registerContentObserver(
            baseUri,
            true,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    synchronized(cacheLock) {
                        // Always invalidate the entire cache to guarantee consistency.
                        // Per-key remove caused a race: a local callPut() optimistically sets
                        // cache[key], then this async callback removes it, and the next
                        // ensureCache() finds a non-null cache missing that key and returns
                        // the stale/default value instead of re-fetching from the provider.
                        cache = null
                    }
                    val changedKey = uri?.lastPathSegment?.let {
                        if (it == authority) null else it
                    }
                    onRemoteChange?.invoke(changedKey)
                }
            },
        )
    }

    override fun preload() {
        ensureCache()
    }

    private fun ensureCache(): HashMap<String, Any?> {
        synchronized(cacheLock) {
            cache?.let { return it }
            val snapshot = runCatching {
                resolver.call(baseUri, SPContentProvider.METHOD_GET_ALL, null, null)
            }.getOrNull() ?: Bundle()
            val map = HashMap<String, Any?>()
            for (k in snapshot.keySet()) {
                @Suppress("DEPRECATION")
                map[k] = snapshot.get(k)
            }
            cache = map
            return map
        }
    }

    private fun callPut(key: String, extras: Bundle, optimistic: Any?) {
        // 缓存里已经是这个值就不再写：每次写都是同步跨进程调用，写完各进程缓存还会整份失效重拉。
        // 典型是进直播时按上次播放恢复频道，会把没变的上次播放、历史、线路原样写回一遍。
        synchronized(cacheLock) {
            val current = cache
            if (current != null && current.containsKey(key) && sameValue(current[key], optimistic)) return
        }
        runCatching { resolver.call(baseUri, SPContentProvider.METHOD_PUT, key, extras) }
        synchronized(cacheLock) { cache?.set(key, optimistic) }
    }

    /** 快照里的字符串集合是 ArrayList，乐观写入的是 Set，按集合比较。 */
    private fun sameValue(cached: Any?, value: Any?): Boolean =
        if (cached is Collection<*> && value is Collection<*>) cached.toSet() == value.toSet()
        else cached == value

    override fun getString(key: String, def: String?): String? =
        ensureCache()[key] as? String ?: def

    override fun putString(key: String, value: String?) {
        val extras = Bundle().apply {
            putString(SPContentProvider.KEY_TYPE, SPContentProvider.TYPE_STRING)
            putString(SPContentProvider.KEY_VALUE, value)
        }
        callPut(key, extras, value)
    }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, def: Set<String>?): Set<String>? {
        val v = ensureCache()[key] ?: return def
        return when (v) {
            is Set<*> -> v.filterIsInstance<String>().toSet()
            is ArrayList<*> -> v.filterIsInstance<String>().toSet()
            else -> def
        }
    }

    override fun putStringSet(key: String, value: Set<String>?) {
        val extras = Bundle().apply {
            putString(SPContentProvider.KEY_TYPE, SPContentProvider.TYPE_STRING_SET)
            putStringArrayList(SPContentProvider.KEY_VALUE, value?.let { ArrayList(it) })
        }
        callPut(key, extras, value)
    }

    override fun getInt(key: String, def: Int): Int = (ensureCache()[key] as? Int) ?: def
    override fun putInt(key: String, value: Int) {
        val extras = Bundle().apply {
            putString(SPContentProvider.KEY_TYPE, SPContentProvider.TYPE_INT)
            putInt(SPContentProvider.KEY_VALUE, value)
        }
        callPut(key, extras, value)
    }

    override fun getLong(key: String, def: Long): Long = (ensureCache()[key] as? Long) ?: def
    override fun putLong(key: String, value: Long) {
        val extras = Bundle().apply {
            putString(SPContentProvider.KEY_TYPE, SPContentProvider.TYPE_LONG)
            putLong(SPContentProvider.KEY_VALUE, value)
        }
        callPut(key, extras, value)
    }

    override fun getFloat(key: String, def: Float): Float = (ensureCache()[key] as? Float) ?: def
    override fun putFloat(key: String, value: Float) {
        val extras = Bundle().apply {
            putString(SPContentProvider.KEY_TYPE, SPContentProvider.TYPE_FLOAT)
            putFloat(SPContentProvider.KEY_VALUE, value)
        }
        callPut(key, extras, value)
    }

    override fun getBoolean(key: String, def: Boolean): Boolean =
        (ensureCache()[key] as? Boolean) ?: def

    override fun putBoolean(key: String, value: Boolean) {
        val extras = Bundle().apply {
            putString(SPContentProvider.KEY_TYPE, SPContentProvider.TYPE_BOOLEAN)
            putBoolean(SPContentProvider.KEY_VALUE, value)
        }
        callPut(key, extras, value)
    }

    override fun contains(key: String): Boolean = ensureCache().containsKey(key)

    override fun remove(key: String) {
        runCatching { resolver.call(baseUri, SPContentProvider.METHOD_REMOVE, key, null) }
        synchronized(cacheLock) { cache?.remove(key) }
    }

    override fun clear() {
        runCatching { resolver.call(baseUri, SPContentProvider.METHOD_CLEAR, null, null) }
        synchronized(cacheLock) { cache?.clear() }
    }
}
