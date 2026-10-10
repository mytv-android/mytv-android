package com.github.mytv.android.utlis

import android.net.Uri
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.iptvsource.IptvSource

/**
 * 外部深链解析。支持以下形式：
 * - `nanotv://play?url=<媒体地址>&title=&user-agent=&referer=` → 直接播放
 * - `https://play.aptv.app/<媒体地址>` → 直接播放（媒体地址可编码或不编码）
 * - `mytv://play?url=<媒体地址>&user-agent=&referer=&origin=&cookie=&title=` → 直接播放（ChannelLine 可用字段）
 * - `mytv://add?url=<订阅源地址>&name=&user-agent=&proxy=&transform-js=` → 添加订阅源（IptvSource 可用字段）
 */
object DeepLinkHandler {

    sealed interface Action {
        data class Play(val channel: Channel) : Action
        data class AddSource(val source: IptvSource) : Action
    }

    fun parse(uri: Uri?, dataString: String?): Action? {
        uri ?: return null
        return when {
            uri.scheme == "nanotv" && uri.host == "play" -> parsePlay(uri)
            uri.scheme == "mytv" && uri.host == "play" -> parsePlay(uri)
            uri.scheme == "mytv" && uri.host == "add" -> parseAdd(uri)
            uri.scheme == "https" && uri.host == "play.aptv.app" -> parseAptv(dataString)
            else -> null
        }
    }

    private fun parsePlay(uri: Uri): Action? {
        val url = uri.getQueryParameter("url")?.takeIf { it.isNotBlank() } ?: return null
        val title = uri.queryParam("title") ?: uri.queryParam("name")
        return Action.Play(buildChannel(url, title, uri))
    }

    private fun parseAdd(uri: Uri): Action? {
        val url = uri.getQueryParameter("url")?.takeIf { it.isNotBlank() } ?: return null
        val name = uri.queryParam("name") ?: Uri.parse(url).host?.takeIf { it.isNotBlank() } ?: url
        return Action.AddSource(
            IptvSource(
                name = name,
                url = url,
                sourceType = 0,
                httpUserAgent = uri.queryParam("user-agent", "useragent", "ua"),
                httpProxy = uri.queryParam("proxy"),
                transformJs = uri.queryParam("transform-js"),
            )
        )
    }

    /**
     * aptv 链接的媒体地址在 path 里且可能携带自身的 query（如 `?token=1`），
     * 不能用 Uri.getQueryParameter 解析，直接截取 host 之后的完整原始字符串。
     * 未编码形式原样使用；编码形式（%xx）整体解码一次。
     */
    private fun parseAptv(dataString: String?): Action? {
        val prefix = "https://play.aptv.app/"
        val raw = dataString
            ?.takeIf { it.startsWith(prefix) }
            ?.removePrefix(prefix)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val url = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(raw)) raw
        else Uri.decode(raw)
        return Action.Play(buildChannel(url, null, null))
    }

    private fun buildChannel(url: String, title: String?, uri: Uri?): Channel {
        val name = title?.takeIf { it.isNotBlank() }
            ?: Uri.parse(url).host?.takeIf { it.isNotBlank() }
            ?: url
        val line = ChannelLine(
            url = url,
            httpUserAgent = uri.queryParam("user-agent", "useragent", "ua"),
            httpReferrer = uri.queryParam("referer", "referrer"),
            httpOrigin = uri.queryParam("origin"),
            httpCookie = uri.queryParam("cookie"),
        )
        return Channel(
            name = name,
            standardName = name,
            lineList = ChannelLineList(listOf(line)),
            index = -1,
        )
    }

    private fun Uri?.queryParam(vararg keys: String): String? {
        this ?: return null
        return keys.firstNotNullOfOrNull { getQueryParameter(it) }?.takeIf { it.isNotBlank() }
    }
}
