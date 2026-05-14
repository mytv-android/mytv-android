package top.yogiczy.mytv.core.data.utils

import android.util.Log
import androidx.compose.runtime.Composable
import kotlinx.serialization.Serializable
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

        val history: List<HistoryItem>
            get() = synchronized(historyLock) { _history.toList() }

        fun addHistoryItem(item: HistoryItem) {
            synchronized(historyLock) {
                _history.addLast(item)
                while (_history.size > Constants.LOG_HISTORY_MAX_SIZE) {
                    _history.removeFirst()
                }
            }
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