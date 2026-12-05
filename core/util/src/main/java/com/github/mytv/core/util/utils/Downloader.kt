package com.github.mytv.core.util.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

object Downloader {
    suspend fun downloadTo(
        url: String,
        filePath: String,
        onProgressCb: ((Int) -> Unit)?,
    ): Long = withContext(Dispatchers.IO) {
        val client = OkHttpClient()
        val request = Request.Builder().url(url).build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Exception("下载文件失败: ${response.code}")
                val body = response.body ?: throw Exception("下载文件失败: 空响应")
                val expectedBytes = body.contentLength()
                val file = File(filePath)
                file.parentFile?.mkdirs()
                var totalBytesRead = 0L
                var lastProgress = -1

                body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            totalBytesRead += read

                            if (expectedBytes > 0) {
                                val progress = (totalBytesRead * 100 / expectedBytes)
                                    .toInt()
                                    .coerceIn(0, 99)
                                if (progress != lastProgress) {
                                    lastProgress = progress
                                    onProgressCb?.invoke(progress)
                                }
                            }
                        }
                    }
                }

                if (expectedBytes >= 0 && totalBytesRead != expectedBytes) {
                    throw Exception("下载文件不完整")
                }
                onProgressCb?.invoke(100)
                totalBytesRead
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            throw Exception("下载文件失败，请检查网络连接", ex)
        }
    }
}
