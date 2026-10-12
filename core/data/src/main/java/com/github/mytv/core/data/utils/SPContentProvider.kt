package com.github.mytv.core.data.utils

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * SP 跨进程网关。
 *
 * 仅暴露 `call()`：`query/insert/update/delete` 一律返回空，避免被其它进程误用。
 * 写入后通过 `notifyChange(uri/<key>)` 通知所有进程，外部进程的 [RemoteSPBackend] 据此失效本地缓存。
 */
class SPContentProvider : ContentProvider() {

    private lateinit var sp: SharedPreferences

    override fun onCreate(): Boolean {
        sp = context!!.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        return when (method) {
            METHOD_GET_ALL -> snapshot()
            METHOD_PUT -> {
                if (arg.isNullOrEmpty() || extras == null) return null
                putValue(arg, extras)
                notifyKey(arg)
                null
            }
            METHOD_REMOVE -> {
                if (arg.isNullOrEmpty()) return null
                sp.edit().remove(arg).apply()
                notifyKey(arg)
                null
            }
            METHOD_CONTAINS -> {
                if (arg.isNullOrEmpty()) return Bundle().apply { putBoolean(KEY_VALUE, false) }
                Bundle().apply { putBoolean(KEY_VALUE, sp.contains(arg)) }
            }
            METHOD_CLEAR -> {
                sp.edit().clear().apply()
                notifyAllKeys()
                null
            }
            else -> null
        }
    }

    private fun putValue(key: String, extras: Bundle) {
        val editor = sp.edit()
        when (extras.getString(KEY_TYPE)) {
            TYPE_STRING -> editor.putString(key, extras.getString(KEY_VALUE))
            TYPE_INT -> editor.putInt(key, extras.getInt(KEY_VALUE))
            TYPE_LONG -> editor.putLong(key, extras.getLong(KEY_VALUE))
            TYPE_FLOAT -> editor.putFloat(key, extras.getFloat(KEY_VALUE))
            TYPE_BOOLEAN -> editor.putBoolean(key, extras.getBoolean(KEY_VALUE))
            TYPE_STRING_SET -> editor.putStringSet(
                key,
                extras.getStringArrayList(KEY_VALUE)?.toSet(),
            )
        }
        editor.apply()
    }

    private fun snapshot(): Bundle {
        val bundle = Bundle()
        for ((k, v) in sp.all) {
            when (v) {
                is String -> bundle.putString(k, v)
                is Int -> bundle.putInt(k, v)
                is Long -> bundle.putLong(k, v)
                is Float -> bundle.putFloat(k, v)
                is Boolean -> bundle.putBoolean(k, v)
                is Set<*> -> bundle.putStringArrayList(
                    k,
                    ArrayList(v.filterIsInstance<String>()),
                )
            }
        }
        return bundle
    }

    private fun notifyKey(key: String) {
        // 本 provider 运行在主进程：其他进程靠下面的 notifyChange，主进程自己要直接转发
        SP.dispatchProviderWrite(key)
        val ctx = context ?: return
        val uri = Uri.parse("content://${ctx.applicationContext.packageName}$AUTHORITY_SUFFIX/$key")
        ctx.contentResolver.notifyChange(uri, null)
    }

    private fun notifyAllKeys() {
        SP.dispatchProviderWrite(null)
        val ctx = context ?: return
        val uri = Uri.parse("content://${ctx.applicationContext.packageName}$AUTHORITY_SUFFIX")
        ctx.contentResolver.notifyChange(uri, null)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        const val SP_NAME = "mytv-android"
        const val AUTHORITY_SUFFIX = ".sp"

        const val METHOD_GET_ALL = "getAll"
        const val METHOD_PUT = "put"
        const val METHOD_REMOVE = "remove"
        const val METHOD_CONTAINS = "contains"
        const val METHOD_CLEAR = "clear"

        const val KEY_VALUE = "value"
        const val KEY_TYPE = "type"

        const val TYPE_STRING = "String"
        const val TYPE_INT = "Int"
        const val TYPE_LONG = "Long"
        const val TYPE_FLOAT = "Float"
        const val TYPE_BOOLEAN = "Boolean"
        const val TYPE_STRING_SET = "StringSet"
    }
}
