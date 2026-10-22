package com.github.mytv.core.data.repositories

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.utils.Globals
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 用于将数据缓存至本地
 */
abstract class FileCacheRepository(
    private val fileName: String,
    private val isFullPath: Boolean = false,
    protected val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val versioned: Boolean = false,
) {
    init {
        getCacheFile().parentFile?.let {
            if (!it.exists()) it.mkdirs()
        }
    }

    protected var lastReadVersion: CacheVersion? = null
        private set

    /** 私有缓存的写入代次；同长度、同时间戳的刷新也不能复用旧预览。 */
    @kotlinx.serialization.Serializable
    data class CacheVersion(val revision: String, val length: Long, val modifiedAt: Long)

    companion object {
        private val refreshLocks = ConcurrentHashMap<String, Mutex>()
    }

    protected fun getCacheFile() =
        if (isFullPath) File(fileName) else File(Globals.cacheDir, fileName)

    protected suspend fun <T> withCacheLock(block: suspend () -> T): T = withContext(ioDispatcher) {
        val lockFile = File("${getCacheFile().absolutePath}.lock")
        val lock = refreshLocks.getOrPut(lockFile.absolutePath) { Mutex() }
        lock.withLock {
            lockFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            RandomAccessFile(lockFile, "rw").channel.use { channel ->
                val fileLock = channel.lock()
                try {
                    currentCoroutineContext().ensureActive()
                    block()
                } finally {
                    fileLock.release()
                }
            }
        }
    }

    /** 只在 withCacheLock 内读取/更新版本；原始外部文件不签发可复用版本。 */
    protected fun cacheVersion(): CacheVersion? {
        if (!versioned || isFullPath) return null
        return runCatching {
            val file = getCacheFile()
            if (!file.isFile || file.length() == 0L) return null
            val revision = File("${file.absolutePath}.revision").readText()
            UUID.fromString(revision) // 缺失或损坏的优化凭据只禁用复用，不影响普通加载。
            CacheVersion(revision, file.length(), file.lastModified())
        }.getOrNull()
    }

    protected fun invalidateCacheVersion() {
        if (!versioned || isFullPath) return
        // 独立版本文件，不能重新打开/关闭正持有 POSIX 锁的同一文件描述符。
        // 先成功写代次再改内容；写失败走原缓存回退，不能改变内容后仍沿用旧代次。
        File("${getCacheFile().absolutePath}.revision").writeText(UUID.randomUUID().toString())
    }

    protected suspend fun getCacheData(): String? = withContext(ioDispatcher) {
        val file = getCacheFile()
        if (file.exists()) file.readText()
        else null
    }

    protected suspend fun cacheExists(timeout: Long = -1): Boolean = withContext(ioDispatcher) {
        val file = getCacheFile()
        file.exists() && (timeout < 0 || System.currentTimeMillis() - file.lastModified() < timeout)
    }

    protected suspend fun getCacheInputStream(): InputStream? = withContext(ioDispatcher) {
        val file = getCacheFile()
        if (file.exists()) file.inputStream()
        else null
    }

    private suspend fun <T> withDataLock(block: suspend () -> T): T =
        if (versioned && !isFullPath) withCacheLock(block) else withContext(ioDispatcher) { block() }

    protected suspend fun setCacheData(data: String) = withDataLock {
        invalidateCacheVersion()
        getCacheFile().writeText(data)
    }

    protected suspend fun setCacheInputStream(data: InputStream) = withContext(ioDispatcher) {
        val file = getCacheFile()
        val tempPrefix = file.name.takeIf { it.length >= 3 } ?: "cache"
        val tempFile = File.createTempFile(tempPrefix, ".tmp", file.absoluteFile.parentFile)
        try {
            data.use { input -> tempFile.outputStream().use { output -> input.copyTo(output) } }
            currentCoroutineContext().ensureActive()
            if (!tempFile.renameTo(file)) {
                if (file.exists()) file.delete()
                check(tempFile.renameTo(file)) { "Failed to replace cache file: ${file.absolutePath}" }
            }
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    protected suspend fun getOrRefreshInputStream(
        cacheTime: Long,
        refreshOp: suspend () -> InputStream
    ): InputStream {
        return getOrRefreshInputStream(
            { lastModified, _ -> System.currentTimeMillis() - lastModified >= cacheTime },
            refreshOp,
        )
    }

    protected suspend fun getOrRefreshInputStream(
        isExpired: (lastModified: Long, cacheData: InputStream?) -> Boolean,
        refreshOp: suspend () -> InputStream,
    ): InputStream {
        var opened: InputStream? = null
        return try {
            readOrRefreshCache(isExpired, refreshOp) { stream, _ ->
                opened = stream
                stream
            }
        } catch (ex: Throwable) {
            // 包括 withContext 向调用方交付流时的取消；成功返回后由旧调用方 use 关闭。
            runCatching { opened?.close() }
            throw ex
        }
    }

    /** 预览需要在同一把跨进程锁内读取内容和版本；旧流式调用仍可返回打开的流。 */
    protected suspend fun <T> readOrRefreshCache(
        isExpired: (lastModified: Long, cacheData: InputStream?) -> Boolean,
        refreshOp: suspend () -> InputStream,
        forceRefresh: Boolean = false,
        read: suspend (InputStream, CacheVersion?) -> T,
    ): T {
        val requestStartedAt = System.currentTimeMillis()
        return withCacheLock {
            val file = getCacheFile()
            val data = getCacheInputStream()
            val needsRefresh = try {
                val refreshedSinceRequest =
                    file.exists() && file.length() > 0L && file.lastModified() >= requestStartedAt
                forceRefresh || (!refreshedSinceRequest && isExpired(file.lastModified(), data)) ||
                    data == null || file.length() == 0L
            } finally {
                data?.close()
            }
            if (needsRefresh) {
                // 即使刷新失败并回退旧文件，也使此前签发的预览失效。
                invalidateCacheVersion()
                refreshOp().use { setCacheInputStream(it) }
            }
            currentCoroutineContext().ensureActive()
            val version = cacheVersion()
            val stream = file.inputStream()
            try {
                read(stream, version)
            } catch (ex: Throwable) {
                runCatching { stream.close() }
                throw ex
            }
        }
    }

    protected suspend fun getOrRefresh(cacheTime: Long, refreshOp: suspend () -> String): String {
        return getOrRefresh(
            { lastModified, _ -> System.currentTimeMillis() - lastModified >= cacheTime },
            refreshOp,
        )
    }

    protected suspend fun getOrRefresh(
        isExpired: (lastModified: Long, cacheData: String?) -> Boolean,
        refreshOp: suspend () -> String,
    ): String = withDataLock {
        lastReadVersion = null
        var data = getCacheData()
        val cachedData = data
        var usedFallback = false

        if (isExpired(getCacheFile().lastModified(), data)) {
            data = null
        }

        if (data.isNullOrBlank()) {
            try {
                invalidateCacheVersion()
                data = refreshOp()
                currentCoroutineContext().ensureActive()
                getCacheFile().writeText(data)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (!cachedData.isNullOrBlank()) {
                    usedFallback = true
                    data = cachedData
                } else {
                    throw ex
                }
            }
        }

        if (!usedFallback) lastReadVersion = cacheVersion()
        data
    }

    open suspend fun clearCache() = withDataLock {
        try {
            invalidateCacheVersion()
            getCacheFile().delete()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }

    fun lastModified(): Long {
        return getCacheFile().lastModified()
    }
}
