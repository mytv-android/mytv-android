package top.yogiczy.mytv.core.data.utils

import android.util.Log
import androidx.compose.runtime.Composable
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.time.Duration
import androidx.compose.ui.graphics.vector.ImageVector
import top.yogiczy.mytv.core.designsystem.Icon.Filled

/**
 * 日志工具类
 */
class Logger private constructor(
    private val tag: String
) {
    private fun messageWithDuration(message: String, duration: Duration? = null): String {
        return if (duration != null) "$message \t [$duration]" else message
    }

    fun v(message: String, throwable: Throwable? = null, duration: Duration? = null) {
        Log.v(tag, messageWithDuration(message, duration), throwable)
        // v/d 级别不写入 history（addHistoryItem 本就会过滤掉 DEBUG），跳过 HistoryItem 对象分配以保护热路径。
    }

    fun d(message: String, throwable: Throwable? = null, duration: Duration? = null) {
        Log.d(tag, messageWithDuration(message, duration), throwable)
    }

    fun i(message: String, throwable: Throwable? = null, duration: Duration? = null) {
        val messageWithDuration = messageWithDuration(message, duration)
        Log.i(tag, messageWithDuration, throwable)
        addHistoryItem(HistoryItem(LevelType.INFO, tag, messageWithDuration, throwable?.message))
    }

    fun w(message: String, throwable: Throwable? = null, duration: Duration? = null) {
        val messageWithDuration = messageWithDuration(message, duration)
        Log.w(tag, messageWithDuration, throwable)
        addHistoryItem(HistoryItem(LevelType.WARN, tag, messageWithDuration, throwable?.message))
    }

    fun e(message: String, throwable: Throwable? = null, duration: Duration? = null) {
        val messageWithDuration = messageWithDuration(message, duration)
        Log.e(tag, messageWithDuration, throwable)
        addHistoryItem(HistoryItem(LevelType.ERROR, tag, messageWithDuration, throwable?.message))
    }

    fun wtf(message: String, throwable: Throwable? = null, duration: Duration? = null) {
        val messageWithDuration = messageWithDuration(message, duration)
        Log.wtf(tag, messageWithDuration, throwable)
        addHistoryItem(HistoryItem(LevelType.ERROR, tag, messageWithDuration, throwable?.message))
    }

    companion object {
        fun create(tag: String) = Logger(tag)

        // ArrayDeque + synchronized 替代 mutableList + takeLast：
        // - 多协程并发写不再 ConcurrentModificationException
        // - 容量满时 removeFirst 是 O(1)，避免 takeLast(N).toMutableList() 每次重新分配整个数组
        private val _history = ArrayDeque<HistoryItem>()
        private val historyLock = Any()

        /** 跨进程日志文件（每个进程写自己的 pid 文件，避免并发写冲突） */
        private val logFile by lazy {
            File(
                File(Globals.cacheDir, "logger_cross_process"),
                "history_${android.os.Process.myPid()}.jsonl"
            ).also { it.parentFile?.mkdirs() }
        }

        val history: List<HistoryItem>
            get() = synchronized(historyLock) {
                val mine = _history.toList()
                val fromOther = readCrossProcessHistory()
                // 去重：以 time+tag+message 作为唯一键
                val seen = mutableSetOf<String>()
                val result = mutableListOf<HistoryItem>()
                for (item in (mine + fromOther).sortedByDescending { it.time }) {
                    val key = "${item.time}|${item.tag}|${item.message}"
                    if (seen.add(key)) result.add(item)
                }
                result
            }

        fun addHistoryItem(item: HistoryItem) {
            synchronized(historyLock) {
                _history.addLast(item)
                while (_history.size > Constants.LOG_HISTORY_MAX_SIZE) {
                    _history.removeFirst()
                }
            }
            appendToLogFile(item)
        }

        /**
         * Clear all log history (in-memory and cross-process files).
         * Called on app startup to start with a fresh log session.
         */
        fun clearHistory() {
            synchronized(historyLock) {
                _history.clear()
            }
            // Clear cross-process log files
            try {
                val dir = logFile.parentFile
                dir?.listFiles()?.forEach { file ->
                    if (file.name.startsWith("history_")) {
                        file.delete()
                    }
                }
            } catch (_: Exception) {
                // Silently ignore file deletion errors
            }
        }

        /** 将日志追加到本进程的 jsonl 文件，供其他进程读取 */
        private fun appendToLogFile(item: HistoryItem) {
            try {
                val line = Globals.json.encodeToString(HistoryItem.serializer(), item)
                logFile.appendText("$line\n")
                // 简易裁剪：文件超过 200KB 时截断保留后半部分
                if (logFile.length() > 200_000) {
                    val lines = logFile.readLines().takeLast(Constants.LOG_HISTORY_MAX_SIZE)
                    logFile.writeText(lines.joinToString("\n", postfix = "\n"))
                }
            } catch (_: Exception) { }
        }

        /** 读取其他进程写入的日志文件（跳过本进程的 pid 文件） */
        private fun readCrossProcessHistory(): List<HistoryItem> {
            val items = mutableListOf<HistoryItem>()
            try {
                val dir = logFile.parentFile ?: return items
                val myPid = android.os.Process.myPid()
                for (file in dir.listFiles()?.filter { it.name.startsWith("history_") } ?: emptyList()) {
                    val pidStr = file.name.removePrefix("history_").removeSuffix(".jsonl")
                    if (pidStr.toIntOrNull() == myPid) continue // 跳过自己的文件
                    try {
                        val lines = file.readLines()
                        val recent = if (lines.size > Constants.LOG_HISTORY_MAX_SIZE)
                            lines.takeLast(Constants.LOG_HISTORY_MAX_SIZE) else lines
                        for (line in recent) {
                            if (line.isBlank()) continue
                            try { items.add(Globals.json.decodeFromString(HistoryItem.serializer(), line)) }
                            catch (_: Exception) { }
                        }
                    } catch (_: Exception) { }
                }
            } catch (_: Exception) { }
            return items
        }
    }

    enum class LevelType {
        DEBUG, INFO, WARN, ERROR
    }

    @Serializable
    data class HistoryItem(
        val level: LevelType,
        val tag: String,
        val message: String,
        val cause: String? = null,
        val time: Long = System.currentTimeMillis(),
    ){
        @Composable
        fun getLogIcon(): ImageVector {
            return when (level) {
                LevelType.DEBUG -> Filled.BugReport
                LevelType.INFO -> Filled.Info
                LevelType.WARN -> Filled.Warning
                LevelType.ERROR -> Filled.Error
            }
        }
    }
}

/**
 * 注入日志
 */
abstract class Loggable(private val tag: String) {
    protected val log: Logger
        get() = Logger.create(tag)
}