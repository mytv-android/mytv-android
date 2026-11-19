package com.github.mytv.core.data.repositories.epg.fetcher

import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.network.DownloadProxy

/**
 * 节目单请求使用的代理：与订阅源抓取一致，优先级为
 * 代理规则列表 > 订阅源代理（[EpgSource.httpProxy]，仅「跟随订阅源」时有值）> 全局代理。
 */
internal fun resolveEpgProxy(url: String, source: EpgSource): String? =
    DownloadProxy.resolve(url, source.httpProxy).proxyUri
