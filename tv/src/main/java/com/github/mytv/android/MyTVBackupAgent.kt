package com.github.mytv.android

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.content.SharedPreferences
import android.os.ParcelFileDescriptor
import android.util.Log
import com.github.mytv.core.data.utils.SP
import com.github.mytv.android.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 自定义备份代理
 * 
 * 用于处理应用数据的备份和恢复操作。
 * 支持键值对备份和完整文件备份两种模式。
 * 
 * 文档参考: https://developer.android.com/identity/data/backup?hl=zh-cn
 */
class MyTVBackupAgent : BackupAgent() {

    companion object {
        private const val TAG = "MyTVBackupAgent"
        
        // 数据类型标记
        private const val TYPE_STRING = 1
        private const val TYPE_STRING_SET = 2
        private const val TYPE_INT = 3
        private const val TYPE_LONG = 4
        private const val TYPE_FLOAT = 5
        private const val TYPE_BOOLEAN = 6
        
        /**
         * 备份数据版本号
         * 使用应用版本号（VERSION_CODE），用于兼容性检查
         * 当应用版本升级后，可以判断备份数据是否需要迁移
         */
        private val BACKUP_VERSION: Int
            get() = BuildConfig.VERSION_CODE
    }

    /**
     * 当系统执行键值对备份时调用
     * 用于备份少量关键数据（如用户设置）
     */
    override fun onBackup(
        oldState: ParcelFileDescriptor?,
        data: BackupDataOutput?,
        newState: ParcelFileDescriptor?
    ) {
        Log.d(TAG, "onBackup: 开始键值对备份")
        
        try {
            // 检查用户是否启用了备份
            val sp = SP.getInstance(applicationContext)
            val backupEnabled = sp.getBoolean("APP_BACKUP_ENABLE", true)
            
            if (!backupEnabled) {
                Log.d(TAG, "onBackup: 用户已禁用备份，跳过备份操作")
                // 仍然需要记录新状态以避免重复调用
                newState?.let {
                    FileOutputStream(it.fileDescriptor).use { fos ->
                        fos.write(BACKUP_VERSION)
                    }
                }
                return
            }
            
            val allPrefs = sp.all
            
            Log.d(TAG, "onBackup: 共有 ${allPrefs.size} 个设置项需要备份")
            
            // 写入备份数据
            data?.apply {
                // 遍历所有 SharedPreferences 数据
                for ((key, value) in allPrefs) {
                    try {
                        val bytes = encodePreferenceValue(value)
                        if (bytes != null) {
                            writeEntityHeader(key, bytes.size)
                            writeEntityData(bytes, bytes.size)
                            Log.d(TAG, "onBackup: 备份 $key = $value (${bytes.size} bytes)")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "onBackup: 跳过无法备份的键 $key", e)
                    }
                }
            }
            
            // 记录新状态
            newState?.let {
                FileOutputStream(it.fileDescriptor).use { fos ->
                    fos.write(BACKUP_VERSION)
                }
            }
            
            Log.d(TAG, "onBackup: 键值对备份完成")
        } catch (e: Exception) {
            Log.e(TAG, "onBackup: 键值对备份失败", e)
        }
    }

    /**
     * 当系统执行完整文件备份时调用
     * Android 6.0+ 自动备份模式
     */
    override fun onFullBackup(data: FullBackupDataOutput?) {
        Log.d(TAG, "onFullBackup: 开始完整备份")
        
        try {
            // 检查用户是否启用了备份
            val sp = SP.getInstance(applicationContext)
            val backupEnabled = sp.getBoolean("APP_BACKUP_ENABLE", true)
            
            if (!backupEnabled) {
                Log.d(TAG, "onFullBackup: 用户已禁用备份，跳过备份操作")
                return
            }
            
            // 调用父类方法执行默认备份逻辑
            // 实际备份的文件由 backup_rules.xml 和 data_extraction_rules.xml 定义
            super.onFullBackup(data)
            
            Log.d(TAG, "onFullBackup: 完整备份完成")
        } catch (e: Exception) {
            Log.e(TAG, "onFullBackup: 完整备份失败", e)
        }
    }

    /**
     * 当系统执行键值对恢复时调用
     */
    override fun onRestore(
        data: BackupDataInput?,
        appVersionCode: Int,
        newState: ParcelFileDescriptor?
    ) {
        Log.d(TAG, "onRestore: 开始键值对恢复, appVersionCode=$appVersionCode")
        
        try {
            // 获取 SharedPreferences 实例
            val sp = SP.getInstance(applicationContext)
            
            // 检查用户是否启用了备份
            val backupEnabled = sp.getBoolean("APP_BACKUP_ENABLE", true)
            
            if (!backupEnabled) {
                Log.d(TAG, "onRestore: 用户已禁用备份，跳过恢复操作")
                // 记录状态以避免重复调用
                newState?.let {
                    FileOutputStream(it.fileDescriptor).use { fos ->
                        fos.write(BACKUP_VERSION)
                    }
                }
                return
            }
            
            val editor = sp.edit()
            var restoredCount = 0
            
            while (data?.readNextHeader() == true) {
                val key = data.key
                val dataSize = data.dataSize
                
                try {
                    val bytes = ByteArray(dataSize)
                    data.readEntityData(bytes, 0, dataSize)
                    
                    val value = decodePreferenceValue(bytes)
                    if (value != null) {
                        // 根据类型写入 SharedPreferences
                        when (value) {
                            is String -> editor.putString(key, value)
                            is Set<*> -> @Suppress("UNCHECKED_CAST")
                            (value as? Set<String>)?.let { editor.putStringSet(key, it) }
                            is Int -> editor.putInt(key, value)
                            is Long -> editor.putLong(key, value)
                            is Float -> editor.putFloat(key, value)
                            is Boolean -> editor.putBoolean(key, value)
                        }
                        restoredCount++
                        Log.d(TAG, "onRestore: 恢复 $key = $value")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "onRestore: 跳过无法恢复的键 $key", e)
                    data.skipEntityData()
                }
            }
            
            // 提交所有更改
            editor.apply()
            
            // 记录恢复后的状态
            newState?.let {
                FileOutputStream(it.fileDescriptor).use { fos ->
                    fos.write(BACKUP_VERSION)
                }
            }
            
            Log.d(TAG, "onRestore: 键值对恢复完成, 共恢复 $restoredCount 个设置项")
        } catch (e: Exception) {
            Log.e(TAG, "onRestore: 键值对恢复失败", e)
        }
    }

    /**
     * 当系统执行完整文件恢复时调用
     * Android 6.0+ 自动备份模式
     */
    override fun onRestoreFile(
        data: ParcelFileDescriptor?,
        size: Long,
        destination: File?,
        type: Int,
        mode: Long,
        mtime: Long
    ) {
        Log.d(TAG, "onRestoreFile: 恢复文件 ${destination?.absolutePath}, size=$size")
        
        try {
            // 检查用户是否启用了备份
            val sp = SP.getInstance(applicationContext)
            val backupEnabled = sp.getBoolean("APP_BACKUP_ENABLE", true)
            
            if (!backupEnabled) {
                Log.d(TAG, "onRestoreFile: 用户已禁用备份，跳过文件恢复")
                return
            }
            
            // 调用父类方法执行默认恢复逻辑
            super.onRestoreFile(data, size, destination, type, mode, mtime)
            
            Log.d(TAG, "onRestoreFile: 文件恢复完成")
        } catch (e: Exception) {
            Log.e(TAG, "onRestoreFile: 文件恢复失败", e)
        }
    }

    /**
     * 恢复操作完成后调用
     * 可以在这里执行一些清理或初始化操作
     */
    override fun onRestoreFinished() {
        Log.d(TAG, "onRestoreFinished: 恢复完成")
        
        // 可以在这里重新初始化一些数据
        // 例如重新加载 SharedPreferences
        try {
            SP.init(applicationContext)
        } catch (e: Exception) {
            Log.e(TAG, "onRestoreFinished: 重新初始化失败", e)
        }
    }

    // 编码偏好设置值到字节数组
    // 格式: [类型标记(1字节)] + [数据内容]
    private fun encodePreferenceValue(value: Any?): ByteArray? {
        if (value == null) return null
        
        return when (value) {
            is String -> {
                val strBytes = value.toByteArray(Charsets.UTF_8)
                ByteArrayOutputStream().use { baos ->
                    DataOutputStream(baos).use { dos ->
                        dos.writeByte(TYPE_STRING)
                        dos.writeInt(strBytes.size)
                        dos.write(strBytes)
                    }
                    baos.toByteArray()
                }
            }
            is Set<*> -> {
                @Suppress("UNCHECKED_CAST")
                val stringSet = value as? Set<String> ?: return null
                ByteArrayOutputStream().use { baos ->
                    DataOutputStream(baos).use { dos ->
                        dos.writeByte(TYPE_STRING_SET)
                        dos.writeInt(stringSet.size)
                        stringSet.forEach { item ->
                            val itemBytes = item.toByteArray(Charsets.UTF_8)
                            dos.writeInt(itemBytes.size)
                            dos.write(itemBytes)
                        }
                    }
                    baos.toByteArray()
                }
            }
            is Int -> {
                ByteArrayOutputStream().use { baos ->
                    DataOutputStream(baos).use { dos ->
                        dos.writeByte(TYPE_INT)
                        dos.writeInt(value)
                    }
                    baos.toByteArray()
                }
            }
            is Long -> {
                ByteArrayOutputStream().use { baos ->
                    DataOutputStream(baos).use { dos ->
                        dos.writeByte(TYPE_LONG)
                        dos.writeLong(value)
                    }
                    baos.toByteArray()
                }
            }
            is Float -> {
                ByteArrayOutputStream().use { baos ->
                    DataOutputStream(baos).use { dos ->
                        dos.writeByte(TYPE_FLOAT)
                        dos.writeFloat(value)
                    }
                    baos.toByteArray()
                }
            }
            is Boolean -> {
                ByteArrayOutputStream().use { baos ->
                    DataOutputStream(baos).use { dos ->
                        dos.writeByte(TYPE_BOOLEAN)
                        dos.writeBoolean(value)
                    }
                    baos.toByteArray()
                }
            }
            else -> null
        }
    }

    // 从字节数组解码偏好设置值
    private fun decodePreferenceValue(bytes: ByteArray): Any? {
        if (bytes.isEmpty()) return null
        
        return try {
            java.io.DataInputStream(bytes.inputStream()).use { dis ->
                when (val type = dis.readByte().toInt()) {
                    TYPE_STRING -> {
                        val length = dis.readInt()
                        val strBytes = ByteArray(length)
                        dis.readFully(strBytes)
                        String(strBytes, Charsets.UTF_8)
                    }
                    TYPE_STRING_SET -> {
                        val count = dis.readInt()
                        val stringSet = mutableSetOf<String>()
                        repeat(count) {
                            val length = dis.readInt()
                            val itemBytes = ByteArray(length)
                            dis.readFully(itemBytes)
                            stringSet.add(String(itemBytes, Charsets.UTF_8))
                        }
                        stringSet
                    }
                    TYPE_INT -> dis.readInt()
                    TYPE_LONG -> dis.readLong()
                    TYPE_FLOAT -> dis.readFloat()
                    TYPE_BOOLEAN -> dis.readBoolean()
                    else -> {
                        Log.w(TAG, "decodePreferenceValue: 未知类型 $type")
                        null
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "decodePreferenceValue: 解码失败", e)
            null
        }
    }
}