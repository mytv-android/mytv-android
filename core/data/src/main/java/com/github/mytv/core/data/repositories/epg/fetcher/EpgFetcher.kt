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
        // gz 先判：XmlEpgFetcher 也认 text，压缩源的地址带 .gz 时必须先被 XmlGzEpgFetcher 认走
        val instances = listOf(
            XmlGzEpgFetcher(),
            XmlEpgFetcher(),
            DefaultEpgFetcher(),
        )
    }
}