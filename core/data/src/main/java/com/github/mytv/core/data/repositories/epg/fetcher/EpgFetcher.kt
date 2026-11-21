package com.github.mytv.core.data.repositories.epg.fetcher

import okhttp3.ResponseBody
import java.io.InputStream

/**
 * 节目单数据获取接口
 */
interface EpgFetcher {
    /**
     * 是否支持该格式
     */
    fun isSupport(url: String, contentType: String?): Boolean

    /**
     * 获取节目单
     */
    suspend fun fetch(body: ResponseBody): InputStream

    companion object {
        // gz 必须先判：XmlEpgFetcher 是非 gz 的兜底，排在前面会把压缩源也一起吞掉
        val instances = listOf(
            XmlGzEpgFetcher(),
            XmlEpgFetcher(),
        )
    }
}