package com.github.mytv.android.mcp

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.github.mytv.android.PlayerActivity
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 主进程侧访问 `:player` 的入口。
 *
 * - 判活：`ActivityManager.runningAppProcesses` 里找 `<包名>:player`。进程不在时不发 call
 *   （否则会把 `:player` 空拉起来：冷启动 1.7–2.7 秒且没有 Activity）。
 * - 活着：`ContentProvider.call` 同步 RPC，阻塞调用放在 `Dispatchers.IO`。
 * - 没活：只读不能做；播放类命令走「startActivity + Intent extra」冷启动，再轮询状态。
 */
object PlayerRemoteClient {
    private val log = Logger.create("PlayerRemoteClient")

    private const val PLAYER_PROCESS_SUFFIX = ":player"
    private const val COLD_START_TIMEOUT_MS = 10_000L
    private const val POLL_INTERVAL_MS = 300L

    private val authority by lazy { "${Globals.context.packageName}.player.remote" }

    fun isPlayerProcessRunning(): Boolean {
        val context = Globals.context
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return try {
            val self = context.packageName + PLAYER_PROCESS_SUFFIX
            @Suppress("DEPRECATION")
            am.runningAppProcesses?.any { it.processName == self } == true
        } catch (e: Exception) {
            log.w("查询 :player 进程失败: ${e.message}")
            false
        }
    }

    /**
     * 发一次同步请求。`:player` 不在时返回 null（调用方决定下一步）。
     * 抛出的异常由调用方按「内部错误」处理。
     */
    suspend fun call(request: RemoteRequest): RemoteResponse? = withContext(Dispatchers.IO) {
        if (!isPlayerProcessRunning()) return@withContext null

        val uri = Uri.parse("content://$authority")
        val extras = android.os.Bundle().apply {
            putString(McpProtocol.KEY_JSON, McpJson.encodeToString(RemoteRequest.serializer(), request))
        }
        val bundle = runCatching {
            Globals.context.contentResolver.call(uri, request.method, null, extras)
        }.getOrElse {
            log.e("跨进程调用失败(${request.method}): ${it.message}", it)
            return@withContext RemoteResponse(ok = false, error = "internal|${it.message}")
        }
        val raw = bundle?.getString(McpProtocol.KEY_JSON) ?: run {
            log.w("跨进程调用无返回(${request.method})")
            // 有进程但 provider 还没初始化完：当作正在加载
            return@withContext RemoteResponse(ok = false, error = "not_ready|播放器加载中")
        }
        runCatching {
            McpJson.decodeFromString(RemoteResponse.serializer(), raw)
        }.getOrElse {
            log.e("跨进程返回值解析失败: ${it.message}", it)
            RemoteResponse(ok = false, error = "internal|返回值解析失败")
        }
    }

    /** 播放器没在跑：用 Intent 冷启动并带上命令。返回是否成功发起。 */
    fun coldStart(request: RemoteRequest): Boolean {
        val raw = McpJson.encodeToString(RemoteRequest.serializer(), request)
        val context = Globals.context
        val intent = PlayerActivity.intent(context).apply {
            putExtra(PlayerActivity.EXTRA_REMOTE_COMMAND, raw)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return try {
            context.startActivity(intent)
            log.i("MCP 冷启动播放器: ${request.method}")
            true
        } catch (e: Exception) {
            // Android 10+ 后台启动 Activity 需要「显示在其他应用上层」权限
            log.e("冷启动播放器失败: ${e.message}", e)
            false
        }
    }

    /**
     * 播放器进程在跑但播放页没就绪（后台播放服务占着进程、Activity 没创建）：
     * 同样用 Intent 把命令递过去，SINGLE_TOP 保证已在栈里时走 onNewIntent。
     */
    fun deliverCommand(request: RemoteRequest): Boolean = coldStart(request)

    /**
     * 冷启动后轮询状态：命令是异步消费的，等到状态变化（或超时）再回给模型。
     * [shouldStop] 拿到最新状态后判断是否已经出结果。
     */
    suspend fun awaitStatus(
        timeoutMs: Long = COLD_START_TIMEOUT_MS,
        shouldStop: (PlayerStatus) -> Boolean,
    ): PlayerStatus? {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last: PlayerStatus? = null
        while (System.currentTimeMillis() < deadline) {
            val response = call(RemoteRequest(McpProtocol.METHOD_STATUS))
            val status = response?.payload?.let { payload ->
                runCatching { McpJson.decodeFromJsonElement(PlayerStatus.serializer(), payload) }.getOrNull()
            }
            if (status != null) {
                last = status
                if (shouldStop(status)) return status
            }
            delay(POLL_INTERVAL_MS)
        }
        return last
    }

    /**
     * 命令是否已经落到播放器上。冷启动时频道表还没加载，state 先是 idle，
     * 不能算「已生效」，否则会在命令执行前就返回。
     */
    fun isSettled(status: PlayerStatus): Boolean {
        val state = status.player?.state ?: return false
        return state == "playing" || state == "paused" || state == "error"
    }
}
