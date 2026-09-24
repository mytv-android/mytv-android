package top.yogiczy.mytv.core.data.network

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.utils.Logger
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/**
 * SMB 订阅源获取（基于 smbj，支持 SMB2/SMB3 与 NTLM 认证）
 *
 * 地址格式：smb://user:pass@host:445/共享名/目录/sub.m3u
 * 第一个路径段必须是共享名，共享内路径按 Windows 反斜杠处理
 * 未填写账号密码时按匿名会话访问
 */
object SmbClient {

    private val log = Logger.create("SmbClient")

    suspend fun fetchText(endpoint: NetworkEndpoint): String = withContext(Dispatchers.IO) {
        val segments = endpoint.path.split('/', '\\').map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.isEmpty()) throw java.io.IOException("SMB 地址缺少共享名：${endpoint.originalUrl}")
        val shareName = segments.first()
        val filePath = segments.drop(1).joinToString("\\")
        if (filePath.isEmpty()) throw java.io.IOException("SMB 地址缺少文件路径：${endpoint.originalUrl}")

        val config = SmbConfig.builder()
            .withTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .withSoTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        val user = endpoint.userName
        val authentication = if (user.isNullOrBlank()) {
            AuthenticationContext.anonymous()
        } else {
            AuthenticationContext(
                user,
                endpoint.password?.toCharArray() ?: charArrayOf(),
                endpoint.domain,
            )
        }

        SMBClient(config).use { client ->
            client.connect(endpoint.host, endpoint.port).use { connection ->
                connection.authenticate(authentication).use { session ->
                    val share = session.connectShare(shareName) as? DiskShare
                        ?: throw java.io.IOException("SMB 共享不是磁盘共享：$shareName")
                    share.use {
                        it.openFile(
                            filePath,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            EnumSet.noneOf(FileAttributes::class.java),
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            EnumSet.noneOf(SMB2CreateOptions::class.java),
                        ).use { file ->
                            val content = file.inputStream.use { input -> input.readBytesBounded() }
                            log.i("SMB 获取完成（${endpoint.originalUrl}）：${content.size}字节")
                            content.toString(Charsets.UTF_8)
                        }
                    }
                }
            }
        }
    }

    private const val CONNECT_TIMEOUT_SECONDS = 20L
    private const val READ_TIMEOUT_SECONDS = 30L
}
