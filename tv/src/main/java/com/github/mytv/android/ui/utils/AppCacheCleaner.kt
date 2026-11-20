package com.github.mytv.android.ui.utils

import androidx.annotation.StringRes
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.withContext
import com.github.mytv.android.R
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.repositories.epg.EpgRepository
import com.github.mytv.core.data.repositories.iptv.IptvRepository
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.util.utils.FsUtil
import java.io.File

/**
 * 一类可单独清除的缓存。[categorySizes] 给出各自当前占用，[clearCategory] 只清这一类，
 * [clearAllCaches] 逐类全清。除 [IPTV] 外都是整目录 / 整文件删除——订阅源缓存要按
 * [com.github.mytv.core.data.repositories.FileCacheRepository] 的版本机制逐项失效，
 * 才能保住正被别的进程持有的锁文件。
 */
enum class AppCacheCategory(@StringRes val titleRes: Int) {
    /** 台标、预览图等图片磁盘缓存 */
    IMAGE(R.string.settings_cache_image),

    /** 订阅源的频道列表缓存 */
    IPTV(R.string.settings_cache_iptv),

    /** 节目单缓存 */
    EPG(R.string.settings_cache_epg),

    /** 脚本服务（Python / PHP）的临时文件 */
    SCRIPT(R.string.settings_cache_script),

    /** 已下载的更新安装包 */
    APK(R.string.settings_cache_apk),

    /** 以上之外的临时文件 */
    OTHER(R.string.settings_cache_other),
}

object AppCacheCleaner {

    suspend fun clearAllCaches() {
        AppCacheCategory.entries.forEach { clearCategory(it) }
    }

    /** 只清某一类；调用方须自行刷新界面上的占用 */
    suspend fun clearCategory(category: AppCacheCategory) = withContext(Dispatchers.IO) {
        when (category) {
            AppCacheCategory.IMAGE -> clearCoilCaches()

            AppCacheCategory.IPTV -> IptvRepository.clearAllCache()

            AppCacheCategory.EPG -> {
                // 节目单缓存有两种落点：缓存目录根下的 epg_source_*（xml / epgb）与
                // epg_source_cache 子目录（含外部存储）；前者只能按文件删，后者走仓库接口。
                deleteCacheChildren { it.startsWith("epg_") }
                EpgRepository.clearAllCache()
                EpgList.clearCache()
            }

            AppCacheCategory.SCRIPT, AppCacheCategory.APK, AppCacheCategory.OTHER ->
                deleteCacheChildren { it.category() == category }
        }
    }

    /** 各类缓存当前占用的磁盘空间（字节）；目录不存在时为 0 */
    suspend fun categorySizes(): Map<AppCacheCategory, Long> = withContext(Dispatchers.IO) {
        val sizes = AppCacheCategory.entries.associateWith { 0L }.toMutableMap()
        Globals.cacheDir.listFiles()?.forEach { child ->
            val category = child.name.category()
            sizes[category] = (sizes[category] ?: 0L) + child.diskSize()
        }
        // 节目单源可把缓存放到外部 files 目录，与内部缓存目录分开统计
        EpgSource.externalCacheDir?.let { dir ->
            sizes[AppCacheCategory.EPG] = (sizes[AppCacheCategory.EPG] ?: 0L) + dir.diskSize()
        }
        sizes
    }

    suspend fun clearCurrentSourceCaches(
        iptvSource: IptvSource,
        epgSource: EpgSource,
    ) {
        IptvSourceLoader.clearCache(iptvSource)
        EpgRepository(epgSource).clearCache()
        clearCoilCaches()
    }

    private suspend fun clearCoilCaches() = withContext(Dispatchers.IO) {
        val imageLoader = SingletonImageLoader.get(Globals.context)
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
    }

    private suspend fun deleteCacheChildren(predicate: (String) -> Boolean) {
        Globals.cacheDir.listFiles()?.forEach { child ->
            if (predicate(child.name)) child.deleteRecursively()
        }
    }

    /** 缓存目录下的一个直接子项属于哪一类；按文件名前缀归类，未命中一律归 [AppCacheCategory.OTHER] */
    private fun String.category(): AppCacheCategory = when {
        this == COIL_DISK_CACHE_DIR_NAME -> AppCacheCategory.IMAGE
        startsWith("iptv_") -> AppCacheCategory.IPTV
        startsWith("epg_") -> AppCacheCategory.EPG
        startsWith("python_") || startsWith("php_") -> AppCacheCategory.SCRIPT
        this == UPDATE_APK_NAME || this == UPLOADED_APK_NAME -> AppCacheCategory.APK
        else -> AppCacheCategory.OTHER
    }

    private suspend fun File.diskSize(): Long =
        if (isFile) length() else FsUtil.getDirSizeFlow(this).last()

    private const val COIL_DISK_CACHE_DIR_NAME = "image_cache"
    private const val UPDATE_APK_NAME = "latest.apk"
    private const val UPLOADED_APK_NAME = "uploaded_apk.apk"
}
