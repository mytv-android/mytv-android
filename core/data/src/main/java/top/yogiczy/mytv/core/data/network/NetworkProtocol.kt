package top.yogiczy.mytv.core.data.network

import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource

/**
 * 网络订阅源协议（FTP / SMB / WebDAV），区别于普通 HTTP(S) 网络源
 */
enum class NetworkProtocol {
    FTP,
    SMB,
    WEBDAV,
}

/**
 * 网络协议连接参数
 *
 * @param path scheme 之后的路径，SMB 第一个路径段为共享名
 * @param query url 查询参数
 */
data class NetworkEndpoint(
    val protocol: NetworkProtocol,
    /** 是否使用 TLS（FTPS / WebDAV over HTTPS） */
    val tls: Boolean,
    val host: String,
    val port: Int,
    val userName: String? = null,
    val password: String? = null,
    /** SMB 域（WORKGROUP 或域名） */
    val domain: String? = null,
    val path: String = "",
    val query: String = "",
    /** 原始地址，仅用于日志 */
    val originalUrl: String = "",
)

/**
 * 解析网络协议订阅源的连接参数；返回 null 表示走普通 HTTP(S) 请求
 *
 * 账号密码取值顺序：url 中附带的 user:pass@（Scheme 鉴权自动识别）> 订阅源字段
 */
fun IptvSource.resolveNetworkEndpoint(): NetworkEndpoint? {
    if (sourceType != 0) return null
    val resolved = resolveNetworkProtocol(protocol, url) ?: return null
    val parts = parseNetworkUrl(url) ?: return null

    var user = parts.userName?.takeIf { it.isNotBlank() }
    var pass = parts.password?.takeIf { it.isNotBlank() }
    if (user == null) user = userName?.takeIf { it.isNotBlank() }
    if (pass == null) pass = password?.takeIf { it.isNotBlank() }

    // SMB 账号支持 domain\user 与 user@domain 两种写法
    val smbAccount = if (resolved.protocol == NetworkProtocol.SMB) splitSmbAccount(user) else user to null

    return NetworkEndpoint(
        protocol = resolved.protocol,
        tls = resolved.tls,
        host = parts.host,
        port = port?.takeIf { it in 1..65535 } ?: parts.port
            ?: defaultPort(resolved.protocol, resolved.tls),
        userName = if (resolved.protocol == NetworkProtocol.SMB) smbAccount.first else user,
        password = pass,
        domain = smbAccount.second,
        path = parts.path,
        query = parts.query,
        originalUrl = url,
    )
}

/** 解析生效协议：protocol 字段（网页面板显式指定）优先于 url scheme */
private fun resolveNetworkProtocol(protocol: String?, url: String): ResolvedProtocol? {
    val scheme = schemeOf(url)
    return when (protocol?.trim()?.lowercase()) {
        "ftp" -> ResolvedProtocol(NetworkProtocol.FTP, scheme == "ftps")
        "ftps" -> ResolvedProtocol(NetworkProtocol.FTP, true)
        "smb", "smb2", "cifs" -> ResolvedProtocol(NetworkProtocol.SMB, false)
        "webdav", "dav" -> ResolvedProtocol(NetworkProtocol.WEBDAV, scheme == "https" || scheme == "webdavs")
        "webdavs", "davs" -> ResolvedProtocol(NetworkProtocol.WEBDAV, true)
        // 不填 / auto / http：仍按 url scheme 识别，http(s) 返回 null（普通请求）
        else -> when (scheme) {
            "ftp" -> ResolvedProtocol(NetworkProtocol.FTP, false)
            "ftps" -> ResolvedProtocol(NetworkProtocol.FTP, true)
            "smb", "smb2", "cifs" -> ResolvedProtocol(NetworkProtocol.SMB, false)
            "webdav", "dav" -> ResolvedProtocol(NetworkProtocol.WEBDAV, false)
            "webdavs", "davs" -> ResolvedProtocol(NetworkProtocol.WEBDAV, true)
            else -> null
        }
    }
}

private data class ResolvedProtocol(val protocol: NetworkProtocol, val tls: Boolean)

private fun defaultPort(protocol: NetworkProtocol, tls: Boolean): Int = when (protocol) {
    NetworkProtocol.FTP -> if (tls) 990 else 21
    NetworkProtocol.SMB -> 445
    NetworkProtocol.WEBDAV -> if (tls) 443 else 80
}

/** url scheme，无 scheme 时返回空串 */
private fun schemeOf(url: String): String {
    val idx = url.indexOf("://")
    return if (idx <= 0) "" else url.substring(0, idx).trim().lowercase()
}

private data class NetworkUrlParts(
    val host: String,
    val port: Int?,
    val userName: String?,
    val password: String?,
    val path: String,
    val query: String,
)

/**
 * 解析 scheme://user:pass@host:port/path?query，
 * 省略 scheme 时同样按 http 风格解析（协议由 protocol 字段决定）
 */
private fun parseNetworkUrl(raw: String): NetworkUrlParts? {
    val url = raw.trim()
    var rest = url
    val idx = url.indexOf("://")
    if (idx > 0 && url.substring(0, idx).trim().all { it.isLetterOrDigit() || it in "+-." }) {
        rest = url.substring(idx + 3)
    }

    var userInfo: String? = null
    val atIdx = rest.lastIndexOf('@')
    if (atIdx >= 0) {
        userInfo = rest.substring(0, atIdx)
        rest = rest.substring(atIdx + 1)
    }

    val slashIdx = rest.indexOf('/')
    val authority = if (slashIdx >= 0) rest.substring(0, slashIdx) else rest
    val pathAndQuery = if (slashIdx >= 0) rest.substring(slashIdx) else ""
    val query = pathAndQuery.substringAfter('?', "")

    if (authority.isBlank()) return null

    val host: String
    val port: Int?
    if (authority.startsWith("[")) {
        val closeIdx = authority.indexOf(']')
        if (closeIdx < 0) return null
        host = authority.substring(1, closeIdx)
        port = authority.substringAfter(':', "").toIntOrNull()
    } else {
        val colonIdx = authority.lastIndexOf(':')
        if (colonIdx > 0 && authority.substring(colonIdx + 1).all { it.isDigit() }) {
            host = authority.substring(0, colonIdx)
            port = authority.substring(colonIdx + 1).toIntOrNull()
        } else {
            host = authority
            port = null
        }
    }
    if (host.isBlank()) return null

    val userName = userInfo?.substringBefore(':')?.takeIf { it.isNotEmpty() }
    val password = userInfo?.takeIf { it.contains(':') }?.substringAfter(':')

    return NetworkUrlParts(
        host = host,
        port = port?.takeIf { it in 1..65535 },
        userName = userName,
        password = password,
        path = decodePath(pathAndQuery.substringBefore('?')),
        query = query,
    )
}

/** SMB 账号拆分：domain\user、user@domain、user */
private fun splitSmbAccount(user: String?): Pair<String?, String?> {
    if (user.isNullOrBlank()) return null to null
    if (user.contains('\\')) {
        return user.substringAfterLast('\\').takeIf { it.isNotBlank() } to
            user.substringBeforeLast('\\').takeIf { it.isNotBlank() }
    }
    if (user.contains('@')) {
        return user.substringBefore('@').takeIf { it.isNotBlank() } to
            user.substringAfterLast('@').takeIf { it.isNotBlank() }
    }
    return user to null
}

/** 只解码 %XX，保留 '+' 与 '/' 原义（FTP/SMB 路径中 '+' 是合法字符） */
internal fun decodePath(path: String): String {
    if (!path.contains('%')) return path
    return runCatching {
        java.net.URLDecoder.decode(path.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(path)
}

/** 拼接为 http(s) 地址（WebDAV 用） */
internal fun NetworkEndpoint.toHttpUrl(): String {
    val scheme = if (tls) "https" else "http"
    val encodedPath = path.split('/').joinToString("/") {
        if (it.isEmpty()) "" else java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")
    }.ifEmpty { "/" }
    return buildString {
        append(scheme).append("://")
        append(if (host.contains(':')) "[$host]" else host)
        if (port != if (tls) 443 else 80) append(":").append(port)
        append(encodedPath)
        if (query.isNotEmpty()) append("?").append(query)
    }
}
