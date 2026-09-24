package top.yogiczy.mytv.core.data.network

import top.yogiczy.mytv.core.data.utils.Logger
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket

/**
 * 极简 FTP 客户端：仅实现订阅源文件读取所需命令（USER/PASS/TYPE I/PASV/EPSV/RETR/QUIT）
 *
 * - 明文 FTP
 * - FTPS：端口 990 按隐式 TLS，其余走显式 AUTH TLS + PBSZ 0 + PROT P（数据通道同样加密）
 * - RETR 走 PASV，服务器不支持时回退 EPSV
 */
internal class FtpClient(
    private val endpoint: NetworkEndpoint,
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
) : Closeable {

    private val log = Logger.create("FtpClient")

    private var controlSocket: Socket? = null
    private var controlInput: InputStream? = null
    private var controlOutput: java.io.OutputStream? = null

    /** 建立控制连接、登录并设置二进制模式 */
    fun connectAndLogin(): FtpClient {
        if (endpoint.host.isBlank()) throw IOException("FTP 地址缺少主机名")

        val plain = Socket().apply {
            connect(InetSocketAddress(endpoint.host, endpoint.port), connectTimeoutMs)
            soTimeout = readTimeoutMs
        }
        // 隐式 FTPS：端口 990 时连接建立即 TLS；其余 tls 场景走显式 AUTH TLS 升级
        val implicitTls = endpoint.tls && endpoint.port == 990
        val socket = if (implicitTls) wrapTls(plain) else plain
        controlSocket = socket
        controlInput = socket.getInputStream().buffered()
        controlOutput = socket.getOutputStream()

        readReplyCode()
        if (endpoint.tls && !implicitTls) startTls()
        login()
        sendCommand("TYPE I")
        readReplyCode()
        return this
    }

    private fun wrapTls(plain: Socket): SSLSocket {
        return (TrustAllSSLSocketFactory.sslSocketFactory
            .createSocket(plain, endpoint.host, plain.port, true) as SSLSocket)
            .also { it.startHandshake() }
    }

    private fun startTls() {
        sendCommand("AUTH TLS")
        readReplyCode()
        val sslSocket = wrapTls(controlSocket!!)
        sslSocket.soTimeout = readTimeoutMs
        controlSocket = sslSocket
        controlInput = sslSocket.getInputStream().buffered()
        controlOutput = sslSocket.getOutputStream()
        // 数据通道同样加密（PBSZ 0 + PROT P），否则 RETR 会走明文连接
        sendCommand("PBSZ 0")
        readReplyCode()
        sendCommand("PROT P")
        readReplyCode()
        log.d("FTP TLS 握手成功（${endpoint.host}）")
    }

    private fun login() {
        val user = endpoint.userName?.takeIf { it.isNotBlank() } ?: "anonymous"
        val pass = endpoint.password?.takeIf { it.isNotBlank() } ?: "mytv@android"

        sendCommand("USER $user")
        // 331 表示需要密码；部分服务器 USER 后直接 230
        if (readReplyCode() == 331) {
            sendCommand("PASS $pass")
            readReplyCode()
        }
        log.d("FTP 登录成功（${endpoint.userName ?: "anonymous"}@${endpoint.host}）")
    }

    /** 读取远端文件内容 */
    fun retrieve(path: String): ByteArray {
        val remotePath = path.trim().ifEmpty { "/" }
        val dataSocket = openDataConnection()
        sendCommand("RETR $remotePath")
        // 125/150 表示即将打开数据连接，1xx/2xx 均视为开始传输
        readReplyCode()
        val bytes = dataSocket.use { it.getInputStream().readBytesBounded() }
        // 传输完成后控制连接返回 226
        readReplyCode()
        log.i("FTP 下载完成（${endpoint.originalUrl}）：${bytes.size}字节")
        return bytes
    }

    /** PASV 优先，失败回退 EPSV */
    private fun openDataConnection(): Socket {
        return try {
            openPassiveDataConnection()
        } catch (pasvEx: Exception) {
            log.d("PASV 失败（${pasvEx.message}），尝试 EPSV")
            openEpsvDataConnection()
        }
    }

    private fun openPassiveDataConnection(): Socket {
        sendCommand("PASV")
        val reply = readReply()
        val values = Regex("\\(([^)]*)\\)").find(reply)?.groupValues?.get(1)
            ?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
        if (values == null || values.size != 6 || values.any { it !in 0..255 }) {
            throw IOException("PASV 响应解析失败: $reply")
        }
        val host = values.take(4).joinToString(".")
        val port = values[4] * 256 + values[5]
        return openDataSocket(host, port)
    }

    private fun openEpsvDataConnection(): Socket {
        sendCommand("EPSV")
        val reply = readReply()
        val port = Regex("\\(([^)]*)\\)").find(reply)?.groupValues?.get(1)
            ?.split("|")?.getOrNull(3)?.trim()?.toIntOrNull()
            ?: throw IOException("EPSV 响应解析失败: $reply")
        return openDataSocket(endpoint.host, port)
    }

    private fun openDataSocket(host: String, port: Int): Socket {
        if (port !in 1..65535) throw IOException("数据连接端口非法: $port")
        val plain = Socket().apply {
            connect(InetSocketAddress(host, port), connectTimeoutMs)
            soTimeout = readTimeoutMs
        }
        return if (endpoint.tls) wrapTls(plain) else plain
    }

    private var lastReply: String = ""

    private fun sendCommand(command: String) {
        val output = controlOutput ?: throw IOException("FTP 控制连接未建立")
        output.write("$command\r\n".toByteArray(Charsets.UTF_8))
        output.flush()
        log.d("FTP > $command")
    }

    /** 发送命令并读取完整响应（含多行响应），4xx/5xx 抛异常 */
    private fun readReplyCode(): Int {
        val input = controlInput ?: throw IOException("FTP 控制连接未建立")
        val lines = mutableListOf<String>()
        var code = -1
        while (true) {
            val line = input.readLine() ?: throw IOException("FTP 控制连接已关闭")
            lines.add(line)
            if (code < 0) {
                if (line.length < 3) throw IOException("FTP 响应格式错误: $line")
                code = line.substring(0, 3).toIntOrNull()
                    ?: throw IOException("FTP 响应格式错误: $line")
                // 第 4 位为 '-' 表示多行响应，直到出现 "xxx " 结束
                if (line.length == 3 || line[3] != '-') break
            } else if (line.length > 3 && line.take(3) == code.toString() && line[3] == ' ') {
                break
            }
        }
        lastReply = lines.joinToString("\n")
        log.d("FTP < $code ${lines.lastOrNull()?.substring(4).orEmpty()}")
        if (code >= 400) throw IOException("FTP 命令失败($code): ${lines.lastOrNull().orEmpty()}")
        return code
    }

    /** 读取供解析用的完整响应文本 */
    private fun readReply(): String {
        readReplyCode()
        return lastReply
    }

    override fun close() {
        runCatching {
            if (controlSocket?.isConnected == true) {
                controlOutput?.write("QUIT\r\n".toByteArray(Charsets.UTF_8))
                controlOutput?.flush()
            }
        }
        runCatching { controlOutput?.close() }
        runCatching { controlInput?.close() }
        runCatching { controlSocket?.close() }
        controlOutput = null
        controlInput = null
        controlSocket = null
    }
}

/** 按行读取（\r\n 结束），连接关闭时返回 null */
private fun InputStream.readLine(): String? {
    val builder = StringBuilder()
    while (true) {
        val byte = read()
        if (byte < 0) return if (builder.isEmpty()) null else builder.toString()
        if (byte == '\n'.code) return builder.toString().removeSuffix("\r")
        builder.append(byte.toChar())
    }
}
