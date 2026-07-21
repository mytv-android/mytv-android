package top.yogiczy.mytv.tv.ui.utils

import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.core.data.utils.Globals

object AppCacheCleaner {

    suspend fun clearAllCaches() = withContext(Dispatchers.IO) {
        Globals.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        SingletonImageLoader.get(Globals.context).memoryCache?.clear()
    }

    suspend fun clearCurrentSourceCaches(
        iptvSource: IptvSource,
        epgSource: EpgSource,
    ) {
        IptvRepository(iptvSource).clearCache()
        EpgRepository(epgSource).clearCache()
        clearCoilCaches()
    }

    private suspend fun clearCoilCaches() = withContext(Dispatchers.IO) {
        val imageLoader = SingletonImageLoader.get(Globals.context)
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
    }
}