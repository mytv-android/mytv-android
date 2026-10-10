package com.github.mytv.android.utlis

import kotlinx.serialization.Serializable
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.SP
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 备份操作的预期错误（名称非法 / 备份不存在 / 备份损坏） */
class BackupException(message: String) : Exception(message)

@Serializable
data class BackupItem(
    val name: String,
    val time: Long,
    val size: Long,
)

/**
 * 本机备份管理
 *
 * 备份为 zip，存放于 `File(Globals.fileDir, "backup")/<name>.zip`，内含：
 * - `prefs/<key>`：SharedPreferences 全部键值，沿用 MyTVBackupAgent 的类型化编码
 *   （1 字节类型标记 + 4 字节长度 + 数据）
 * - `databases/mytv-data.db`：Room 数据库文件（存在时）
 */
object BackupManager {
    /** 备份名仅允许字母、数字、点、下划线、连字符，最长 64 字符 */
    private val NAME_REGEX = Regex("^[A-Za-z0-9._-]{1,64}$")

    /** 恢复时完整读入内存，避免异常备份把内存吃满 */
    private const val MAX_ENTRIES = 4096
    private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    private const val DIR_NAME = "backup"
    private const val PREFS_PREFIX = "prefs/"
    private const val DB_ENTRY = "databases/mytv-data.db"

    // 数据类型标记，与 MyTVBackupAgent 保持一致
    private const val TYPE_STRING = 1
    private const val TYPE_STRING_SET = 2
    private const val TYPE_INT = 3
    private const val TYPE_LONG = 4
    private const val TYPE_FLOAT = 5
    private const val TYPE_BOOLEAN = 6

    private val backupDir: File
        get() = File(Globals.fileDir, DIR_NAME).apply { mkdirs() }

    private val dbFile: File
        get() = File(Globals.context.applicationContext.getDatabasePath("mytv-data.db").absolutePath)

    /** 列出全部备份，按时间倒序 */
    fun list(): List<BackupItem> {
        return backupDir.listFiles()
            ?.filter { it.isFile && it.extension == "zip" }
            ?.map { BackupItem(name = it.nameWithoutExtension, time = it.lastModified(), size = it.length()) }
            ?.sortedByDescending { it.time }
            ?: emptyList()
    }

    /** 新建备份，返回备份文件 */
    fun create(name: String): File {
        validateName(name)
        val file = backupFile(name)
        val prefs = SP.getInstance(Globals.context)

        ZipOutputStream(file.outputStream().buffered()).use { zos ->
            for ((key, value) in prefs.all) {
                val bytes = encodePreferenceValue(value) ?: continue
                zos.putNextEntry(ZipEntry("$PREFS_PREFIX$key"))
                zos.write(bytes)
                zos.closeEntry()
            }

            if (dbFile.exists()) {
                zos.putNextEntry(ZipEntry(DB_ENTRY))
                dbFile.inputStream().buffered().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }

        return file
    }

    /**
     * 恢复备份
     *
     * 先把压缩包完整读入内存并校验，损坏的备份直接拒绝且不会触碰现有数据；
     * 校验通过后再写入 SharedPreferences 与数据库文件，重启应用后完全生效。
     */
    fun restore(name: String) {
        validateName(name)
        val file = backupFile(name)
        if (!file.exists()) throw BackupException("备份不存在")

        // 1、完整读入内存
        val entries = LinkedHashMap<String, ByteArray>()
        var totalBytes = 0L
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val bytes = zis.readBytes()
                    totalBytes += bytes.size
                    if (entries.size >= MAX_ENTRIES || totalBytes > MAX_TOTAL_BYTES) {
                        throw BackupException("备份内容超出限制")
                    }
                    entries[entry.name] = bytes
                }
                entry = zis.nextEntry
            }
        }

        // 2、校验并解码 SharedPreferences 条目
        val prefs = LinkedHashMap<String, Any>()
        for ((entryName, bytes) in entries) {
            if (!entryName.startsWith(PREFS_PREFIX)) continue
            val value = decodePreferenceValue(bytes) ?: throw BackupException("备份数据损坏：${entryName.removePrefix(PREFS_PREFIX)}")
            prefs[entryName.removePrefix(PREFS_PREFIX)] = value
        }

        // 3、写入 SharedPreferences（批量提交）
        val editor = SP.getInstance(Globals.context).edit()
        for ((key, value) in prefs) {
            when (value) {
                is String -> editor.putString(key, value)
                is Set<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    editor.putStringSet(key, value as Set<String>)
                }
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Boolean -> editor.putBoolean(key, value)
            }
        }
        editor.apply()

        // 4、覆盖数据库文件，并清理 WAL / SHM，避免旧日志覆盖恢复的数据
        entries[DB_ENTRY]?.let { bytes ->
            dbFile.parentFile?.mkdirs()
            dbFile.writeBytes(bytes)
            File(dbFile.path + "-wal").delete()
            File(dbFile.path + "-shm").delete()
        }
    }

    /** 删除备份 */
    fun delete(name: String) {
        validateName(name)
        val file = backupFile(name)
        if (!file.exists()) throw BackupException("备份不存在")
        if (!file.delete()) throw BackupException("删除备份失败")
    }

    private fun backupFile(name: String) = File(backupDir, "$name.zip")

    private fun validateName(name: String) {
        if (!NAME_REGEX.matches(name)) {
            throw BackupException("备份名称仅允许字母、数字、点、下划线、连字符，最长 64 字符")
        }
    }

    // 编码偏好设置值到字节数组，格式与 MyTVBackupAgent 一致：
    // [类型标记(1字节)] + [长度(4字节)] + [数据]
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
            DataInputStream(bytes.inputStream()).use { dis ->
                when (val type = dis.readByte().toInt()) {
                    TYPE_STRING -> {
                        val length = dis.readInt()
                        if (length < 0 || length > bytes.size) return null
                        val strBytes = ByteArray(length)
                        dis.readFully(strBytes)
                        String(strBytes, Charsets.UTF_8)
                    }
                    TYPE_STRING_SET -> {
                        val count = dis.readInt()
                        if (count < 0) return null
                        val stringSet = mutableSetOf<String>()
                        repeat(count) {
                            val length = dis.readInt()
                            if (length < 0 || length > bytes.size) return null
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
                    else -> null
                }
            }
        } catch (e: Exception) {
            null
        }
    }
}
