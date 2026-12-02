package com.github.mytv.android.ui.screensold.videoplayer.fusion

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.android.ui.utils.FusionCalibrationRequest
import com.github.mytv.core.data.entities.channel.ChannelFusion
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 频道页交给播放页的校准请求（`:player` 进程内）。PlayerActivity 从 Intent 取出放这里：
 * 冷启动时 MainContentState 初始化直接取走（不先起播上次的台），播放器已在前台时由 MainContent 接。
 * 不走 SP：跨进程 SP 缓存与 Activity 重建有时序竞争（同 CastPlayBridge）。
 */
object FusionCalibrationBridge {
    var request: FusionCalibrationRequest? by mutableStateOf(null)
        private set

    fun request(request: FusionCalibrationRequest) {
        this.request = request
    }

    fun consume(): FusionCalibrationRequest? = request.also { request = null }
}

/**
 * 校准页的状态：偏移、自动对齐、这一轮有没有对齐成功过。只管这次播放的运行时偏移，
 * 写回存储由 MainContentState 保存时做。声音会话换台重建时由校准页重新 [attach]。
 */
@Stable
class FusionCalibrationState(
    /** 正在校准的融合频道：新建的草稿、换了来源的或已保存的；保存时以它为底 */
    val fusion: ChannelFusion,
    /** 新建（临时模式）：保存 = 新增，返回回到选声音；否则保存 = 按 id 覆盖 */
    val isNew: Boolean,
    /** 播的不是存储里那份（新建、换了来源）：保存时用 [fusion] 本身，不取存储里的 */
    val isDraft: Boolean,
    /** 从频道页进来（播放器为它而开）：返回、保存后关掉播放器回频道页；播放中从快捷操作进来的只关页 */
    val fromPage: Boolean,
    /** 进页时的运行时偏移：已保存模式不保存返回时恢复它 */
    val entryOffsetMs: Int,
) {
    /** 当前偏移（毫秒），正 = 声音延后 */
    var offsetMs by mutableIntStateOf(entryOffsetMs.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS))
        private set

    /** 自动对齐进行中 */
    var autoRunning by mutableStateOf(false)
        private set

    /** 最近一次自动对齐的结果（提示行用）；手动调过偏移后清掉 */
    var autoResult by mutableStateOf<FusionAlignResult?>(null)
        private set

    /** 这一轮自动对齐找到过：保存时 autoAligned = true，播放中开始复测 */
    var alignedThisRound = false
        private set

    /** 手动按过 ◀ / ▶：这一轮不再自动对齐（新建进页那一次也不再补） */
    private var manualAdjusted = false
    private var autoTried = false
    private var requestToken = 0
    private var session: FusionAudioSession? = null

    /** 声音会话就绪或重建（换线路、画面一路出错重开）：开始取波形，把当前偏移施加上去，对齐中的重新请求 */
    fun attach(session: FusionAudioSession) {
        this.session = session
        session.startCapture()
        if (session.audioOffsetMs != offsetMs) session.setAudioOffset(offsetMs)
        when {
            autoRunning -> launchAutoAlign(session)
            // 新建时进页先自动对齐一次
            isNew && !autoTried && !manualAdjusted -> startAutoAlign()
        }
    }

    /** 校准页关掉或会话被换掉：停止取波形 */
    fun detach(session: FusionAudioSession) {
        session.stopCapture()
        if (this.session === session) this.session = null
    }

    /** 遥控器 ◀ / ▶、竖屏 −/＋：手动调过，这一轮不再自动改 */
    fun adjustBy(deltaMs: Int) = setManual(offsetMs + deltaMs)

    /** 竖屏滑块 */
    fun setManual(ms: Int) {
        manualAdjusted = true
        cancelAutoAlign()
        autoResult = null
        applyOffset(ms)
    }

    /** 按钮「自动对齐」或新建进页：能对时才发起（不能对的按钮置灰） */
    fun startAutoAlign() {
        autoTried = true
        val current = session ?: return
        if (current.alignStatus is FusionAlignStatus.Unavailable) return
        autoRunning = true
        autoResult = null
        launchAutoAlign(current)
    }

    /** 不保存返回：运行时偏移回到进页时 */
    fun restoreEntryOffset() {
        cancelAutoAlign()
        session?.setAudioOffset(entryOffsetMs)
    }

    /** 校准页关闭：取消进行中的自动对齐，免得结果晚到又改了偏移 */
    fun close() = cancelAutoAlign()

    private fun launchAutoAlign(target: FusionAudioSession) {
        val token = ++requestToken
        target.requestAutoAlign { result ->
            if (token != requestToken || target !== session) return@requestAutoAlign
            autoRunning = false
            autoResult = result
            if (result is FusionAlignStatus.Found) {
                alignedThisRound = true
                applyOffset(result.offsetMs)
            }
        }
    }

    private fun cancelAutoAlign() {
        if (!autoRunning) return
        requestToken++
        autoRunning = false
        session?.cancelAutoAlign()
    }

    private fun applyOffset(ms: Int) {
        offsetMs = ms.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        session?.setAudioOffset(offsetMs)
    }

    companion object {
        /** 偏移范围 ±30 秒 */
        const val MAX_OFFSET_MS = 30_000
    }
}

/** 校准页的数值规则（纯函数，单测覆盖） */
object FusionCalibrationMath {
    /** 按住加速：第 0–7 次每次 0.1 秒，8–19 次 0.5 秒，之后 1 秒 */
    fun holdStepMs(repeat: Int): Int = when {
        repeat < 8 -> 100
        repeat < 20 -> 500
        else -> 1_000
    }

    /** 偏移的方向：正 = 声音延后，负 = 声音提前，四舍五入到 0.1 秒后为 0 算不偏移 */
    enum class Direction { LATER, EARLIER, NONE }

    fun direction(offsetMs: Int): Direction {
        val tenths = (offsetMs / 100f).roundToInt()
        return when {
            tenths > 0 -> Direction.LATER
            tenths < 0 -> Direction.EARLIER
            else -> Direction.NONE
        }
    }

    /** 带符号的秒数（一位小数）：+1.2、−0.4（减号用 U+2212）、0.0 */
    fun signedSeconds(offsetMs: Int): String {
        val tenths = (offsetMs / 100f).roundToInt()
        val text = String.format(Locale.US, "%.1f", abs(tenths) / 10f)
        return when {
            tenths > 0 -> "+$text"
            tenths < 0 -> "−$text"
            else -> text
        }
    }

    /** 滑块取值落到 0.1 秒的整数倍 */
    fun snapToTenth(ms: Float): Int = (ms / 100f).roundToInt() * 100
}
