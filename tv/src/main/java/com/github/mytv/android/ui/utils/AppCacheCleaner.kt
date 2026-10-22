package com.github.mytv.android.ui.utils

import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.repositories.epg.EpgRepository
import com.github.mytv.core.data.repositories.iptv.IptvRepository
import com.github.mytv.core.data.utils.Globals

object AppCacheCleaner {

    suspend fun clearAllCaches() = withContext(Dispatchers.IO) {
        // 订阅目录保留锁文件，逐项失效版本；不能 unlink 另一进程仍持有的锁。
        IptvRepository.clearAllCache()
        Globals.cacheDir.listFiles()?.filter { it.name != IptvSource.cacheDir.name }
            ?.forEach { it.deleteRecursively() }
        SingletonImageLoader.get(Globals.context).memoryCache?.clear()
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
}