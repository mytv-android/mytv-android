package top.yogiczy.mytv.core.data.repositories

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.File
import java.io.InputStream

/**
 * 用于将数据缓存至本地
 */
abstract class FileCacheRepository(
    private val fileName: String,
    private val isFullPath: Boolean = false,
) {
    init {
        getCacheFile().parentFile?.let {
            if (!it.exists()) it.mkdirs()
        }
    }

    protected fun getCacheFile() =
        if (isFullPath) File(fileName) else File(Globals.cacheDir, fileName)

    protected suspend fun getCacheData(): String? = withContext(Dispatchers.IO) {
        val file = getCacheFile()
        if (file.exists()) file.readText()
        else null
    }

    protected suspend fun cacheExists(timeout: Long = -1): Boolean = withContext(Dispatchers.IO) {
        val file = getCacheFile()
        file.exists() && (timeout < 0 || System.currentTimeMillis() - file.lastModified() < timeout)
    }

    protected suspend fun getCacheInputStream(): InputStream? = withContext(Dispatchers.IO) {
        val file = getCacheFile()
        if (file.exists()) file.inputStream()
        else null
    }

    protected suspend fun setCacheData(data: String) = withContext(Dispatchers.IO) {
        val file = getCacheFile()
        file.writeText(data)
    }

    protected suspend fun setCacheInputStream(data: InputStream) = withContext(Dispatchers.IO) {
        val file = getCacheFile()
        val tempPrefix = file.name.takeIf { it.length >= 3 } ?: "cache"
        val tempFile = File.createTempFile(tempPrefix, ".tmp", file.absoluteFile.parentFile)
        try {
            data.use { input -> tempFile.outputStream().use { output -> input.copyTo(output) } }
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
    ) = withContext(Dispatchers.IO) {
        var data = getCacheInputStream()

        if (isExpired(getCacheFile().lastModified(), data)) {
            data = null
        }

        if (data == null || getCacheFile().length() == 0L) {
            setCacheInputStream(refreshOp())
        }

        getCacheInputStream()!!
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
    ): String {
        var data = getCacheData()
        val cachedData = data

        if (isExpired(getCacheFile().lastModified(), data)) {
            data = null
        }

        if (data.isNullOrBlank()) {
            try {
                data = refreshOp()
                setCacheData(data)
            } catch (ex: Exception) {
                if (!cachedData.isNullOrBlank()) {
                    data = cachedData
                } else {
                    throw ex
                }
            }
        }

        return data
    }

    open suspend fun clearCache() = withContext(Dispatchers.IO) {
        try {
            getCacheFile().delete()
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }

    fun lastModified(): Long {
        return getCacheFile().lastModified()
    }
}