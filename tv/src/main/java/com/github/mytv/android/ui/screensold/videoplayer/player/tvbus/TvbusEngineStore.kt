package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import com.github.mytv.core.data.network.GithubReleaseDownloader
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * provider 引擎的下载与缓存。
 *
 * 与 [com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent] 那套按 ABI
 * 选包不一样：provider 配置里给的是一个确切的 `.so` 地址（ytv9x 那套只有 armeabi-v7a），
 * 没有 ABI 概念，也不带可信 sha256。所以按 URL 哈希做缓存键，下过一次就复用，
 * 不校验哈希——校验需要一个我们拿不到的可信值，编一个只会误杀。
 */
internal object TvbusEngineStore {

    private val log = Logger.create("TvbusEngineStore")

    private val dir: File get() = File(Globals.fileDir, "tvbus/engines")

    /** 取引擎文件：命中缓存直接返回，否则下载后返回 */
    suspend fun obtain(url: String): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val target = File(dir, "${sha256(url)}.so")
        if (target.exists() && target.length() > 0) {
            log.i("引擎命中缓存: ${target.name} (${target.length()} B)")
            return@withContext target
        }
        val tmp = File(dir, "${target.name}.download")
        try {
            GithubReleaseDownloader.download(url, tmp)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            log.i("引擎下载完成: ${target.name} (${target.length()} B)")
            target
        } finally {
            tmp.delete()
        }
    }

    private fun sha256(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }
}
