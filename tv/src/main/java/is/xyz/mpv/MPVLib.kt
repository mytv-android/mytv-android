package `is`.xyz.mpv

import android.content.Context
import android.graphics.Bitmap
import android.view.Surface

// Wrapper for the native libmpv/libplayer libraries. The libraries themselves are
// distributed as an on-demand component and loaded by NativeLibraryManager; the
// package and class names are fixed by the JNI entry points in libplayer.so.
//
// Each instance owns its own native mpv_handle, so several players can coexist the
// same way Media3/IJK/VLC players do.
class MPVLib private constructor(private val handle: Long) {

    fun init() { init(handle) }
    fun destroy() { destroy(handle) }
    fun attachSurface(surface: Surface) { attachSurface(handle, surface) }
    fun detachSurface() { detachSurface(handle) }

    fun command(cmd: Array<out String>) { command(handle, cmd) }

    fun setOptionString(name: String, value: String): Int = setOptionString(handle, name, value)

    fun grabThumbnail(dimension: Int): Bitmap? = grabThumbnail(handle, dimension)

    fun getPropertyInt(property: String): Int? = getPropertyInt(handle, property)
    fun setPropertyInt(property: String, value: Int) { setPropertyInt(handle, property, value) }
    fun getPropertyDouble(property: String): Double? = getPropertyDouble(handle, property)
    fun setPropertyDouble(property: String, value: Double) { setPropertyDouble(handle, property, value) }
    fun getPropertyBoolean(property: String): Boolean? = getPropertyBoolean(handle, property)
    fun setPropertyBoolean(property: String, value: Boolean) { setPropertyBoolean(handle, property, value) }
    fun getPropertyString(property: String): String? = getPropertyString(handle, property)
    fun setPropertyString(property: String, value: String) { setPropertyString(handle, property, value) }

    fun observeProperty(property: String, format: Int) { observeProperty(handle, property, format) }

    // JNI 入口：libplayer.so 的原生函数签名都是 (env, obj, jlong handle, ...)，
    // handle 必须作为第一个参数显式传进去；不带它时原生侧会把下一个参数（或寄存器
    // 里的残值）当成 handle，查不到会话后 init 走 die() → exit(1)，进程崩溃。
    private external fun init(handle: Long)
    private external fun destroy(handle: Long)
    private external fun attachSurface(handle: Long, surface: Surface)
    private external fun detachSurface(handle: Long)

    private external fun command(handle: Long, cmd: Array<out String>)

    private external fun setOptionString(handle: Long, name: String, value: String): Int

    private external fun grabThumbnail(handle: Long, dimension: Int): Bitmap?

    private external fun getPropertyInt(handle: Long, property: String): Int?
    private external fun setPropertyInt(handle: Long, property: String, value: Int)
    private external fun getPropertyDouble(handle: Long, property: String): Double?
    private external fun setPropertyDouble(handle: Long, property: String, value: Double)
    private external fun getPropertyBoolean(handle: Long, property: String): Boolean?
    private external fun setPropertyBoolean(handle: Long, property: String, value: Boolean)
    private external fun getPropertyString(handle: Long, property: String): String?
    private external fun setPropertyString(handle: Long, property: String, value: String)

    private external fun observeProperty(handle: Long, property: String, format: Int)

    companion object {
        /** Native handle 由 JNI 分配；事件回调会带回同一个值。 */
        @JvmStatic
        private external fun nativeCreate(appctx: Context): Long

        fun create(appctx: Context): MPVLib = MPVLib(nativeCreate(appctx))

        private val observers = mutableListOf<Pair<Long, EventObserver>>()

        /** 注册订阅方，只接收 [lib] 这个会话的事件。 */
        @JvmStatic
        fun addObserver(lib: MPVLib, o: EventObserver) {
            synchronized(observers) {
                observers.add(lib.handle to o)
            }
        }

        @JvmStatic
        fun removeObserver(o: EventObserver) {
            synchronized(observers) {
                observers.removeAll { it.second === o }
            }
        }

        private inline fun dispatch(handle: Long, block: (EventObserver) -> Unit) {
            val targets = synchronized(observers) {
                observers.filter { it.first == handle }.map { it.second }
            }
            for (o in targets) block(o)
        }

        @JvmStatic
        fun eventProperty(handle: Long, property: String) = dispatch(handle) { it.eventProperty(property) }
        @JvmStatic
        fun eventProperty(handle: Long, property: String, value: Long) = dispatch(handle) { it.eventProperty(property, value) }
        @JvmStatic
        fun eventProperty(handle: Long, property: String, value: Boolean) = dispatch(handle) { it.eventProperty(property, value) }
        @JvmStatic
        fun eventProperty(handle: Long, property: String, value: Double) = dispatch(handle) { it.eventProperty(property, value) }
        @JvmStatic
        fun eventProperty(handle: Long, property: String, value: String) = dispatch(handle) { it.eventProperty(property, value) }
        @JvmStatic
        fun event(handle: Long, eventId: Int) = dispatch(handle) { it.event(eventId) }

        private val logObservers = mutableListOf<Pair<Long, LogObserver>>()

        @JvmStatic
        fun addLogObserver(lib: MPVLib, o: LogObserver) {
            synchronized(logObservers) {
                logObservers.add(lib.handle to o)
            }
        }

        @JvmStatic
        fun removeLogObserver(o: LogObserver) {
            synchronized(logObservers) {
                logObservers.removeAll { it.second === o }
            }
        }

        @JvmStatic
        fun logMessage(handle: Long, prefix: String, level: Int, text: String) {
            val targets = synchronized(logObservers) {
                logObservers.filter { it.first == handle }.map { it.second }
            }
            for (o in targets) o.logMessage(prefix, level, text)
        }
    }

    interface EventObserver {
        fun eventProperty(property: String)
        fun eventProperty(property: String, value: Long)
        fun eventProperty(property: String, value: Boolean)
        fun eventProperty(property: String, value: String)
        fun eventProperty(property: String, value: Double)
        fun event(eventId: Int)
    }

    interface LogObserver {
        fun logMessage(prefix: String, level: Int, text: String)
    }

    object MpvFormat {
        const val MPV_FORMAT_NONE: Int = 0
        const val MPV_FORMAT_STRING: Int = 1
        const val MPV_FORMAT_OSD_STRING: Int = 2
        const val MPV_FORMAT_FLAG: Int = 3
        const val MPV_FORMAT_INT64: Int = 4
        const val MPV_FORMAT_DOUBLE: Int = 5
        const val MPV_FORMAT_NODE: Int = 6
        const val MPV_FORMAT_NODE_ARRAY: Int = 7
        const val MPV_FORMAT_NODE_MAP: Int = 8
        const val MPV_FORMAT_BYTE_ARRAY: Int = 9
    }

    object MpvEvent {
        const val MPV_EVENT_NONE: Int = 0
        const val MPV_EVENT_SHUTDOWN: Int = 1
        const val MPV_EVENT_LOG_MESSAGE: Int = 2
        const val MPV_EVENT_GET_PROPERTY_REPLY: Int = 3
        const val MPV_EVENT_SET_PROPERTY_REPLY: Int = 4
        const val MPV_EVENT_COMMAND_REPLY: Int = 5
        const val MPV_EVENT_START_FILE: Int = 6
        const val MPV_EVENT_END_FILE: Int = 7
        const val MPV_EVENT_FILE_LOADED: Int = 8
        @Deprecated("")
        const val MPV_EVENT_IDLE: Int = 11
        @Deprecated("")
        const val MPV_EVENT_TICK: Int = 14
        const val MPV_EVENT_CLIENT_MESSAGE: Int = 16
        const val MPV_EVENT_VIDEO_RECONFIG: Int = 17
        const val MPV_EVENT_AUDIO_RECONFIG: Int = 18
        const val MPV_EVENT_SEEK: Int = 20
        const val MPV_EVENT_PLAYBACK_RESTART: Int = 21
        const val MPV_EVENT_PROPERTY_CHANGE: Int = 22
        const val MPV_EVENT_QUEUE_OVERFLOW: Int = 24
        const val MPV_EVENT_HOOK: Int = 25
    }

    object MpvLogLevel {
        const val MPV_LOG_LEVEL_NONE: Int = 0
        const val MPV_LOG_LEVEL_FATAL: Int = 10
        const val MPV_LOG_LEVEL_ERROR: Int = 20
        const val MPV_LOG_LEVEL_WARN: Int = 30
        const val MPV_LOG_LEVEL_INFO: Int = 40
        const val MPV_LOG_LEVEL_V: Int = 50
        const val MPV_LOG_LEVEL_DEBUG: Int = 60
        const val MPV_LOG_LEVEL_TRACE: Int = 70
    }
}
