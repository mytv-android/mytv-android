package com.github.mytv.android.ui.screensold.videoplayer.player

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Window
import kotlin.math.abs
import com.github.mytv.core.data.utils.Logger

interface DisplayModeRequester {
    fun requestRefreshRate(refreshRate: Float)
    fun restoreDefault()
}

class WindowDisplayModeRequester(
    private val windowProvider: () -> Window?,
) : DisplayModeRequester {
    private val logger = Logger.create("WindowDisplayModeRequester")
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hasRequestedDisplayMode = false

    override fun requestRefreshRate(refreshRate: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        if (refreshRate < 0) return

        mainHandler.post {
            val window = windowProvider()
            if (window == null) {
                logger.w("Cannot request display mode: window is unavailable")
                return@post
            }

            if (refreshRate == 0f) {
                restoreDefault(window)
                return@post
            }

            val display = window.decorView.display
            if (display == null) {
                logger.w("Cannot request display mode: decorView display is unavailable")
                return@post
            }

            val currentMode = display.mode
            val supportedModes = display.supportedModes.toList()
            val targetMode = supportedModes
                .filter { it.hasSamePhysicalSize(currentMode) }
                .minByOrNull { abs(it.refreshRate - refreshRate) }
                ?.takeIf { abs(it.refreshRate - refreshRate) <= REFRESH_RATE_TOLERANCE_HZ }

            if (targetMode == null) {
                logger.w(
                    "Cannot request display mode: no close mode for refreshRate=$refreshRate, " +
                            "current=${currentMode.describe()}, supported=${supportedModes.describe()}"
                )
                return@post
            }

            val attrs = window.attributes
            if (attrs.preferredDisplayModeId == targetMode.modeId) {
                logger.d("Display mode already requested: ${targetMode.describe()}")
                return@post
            }

            logger.d(
                "Requesting display mode: targetRefreshRate=$refreshRate, " +
                        "mode=${targetMode.describe()}, current=${currentMode.describe()}"
            )
            attrs.preferredDisplayModeId = targetMode.modeId
            window.attributes = attrs
            hasRequestedDisplayMode = true
        }
    }

    override fun restoreDefault() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        if (!hasRequestedDisplayMode) return

        mainHandler.post {
            windowProvider()?.let { restoreDefault(it) }
        }
    }

    private fun restoreDefault(window: Window) {
        val attrs = window.attributes
        if (attrs.preferredDisplayModeId == 0) {
            hasRequestedDisplayMode = false
            return
        }

        logger.d("Restoring default display mode")
        attrs.preferredDisplayModeId = 0
        window.attributes = attrs
        hasRequestedDisplayMode = false
    }

    private fun Display.Mode.hasSamePhysicalSize(other: Display.Mode): Boolean =
        (physicalWidth == other.physicalWidth && physicalHeight == other.physicalHeight) ||
                (physicalWidth == other.physicalHeight && physicalHeight == other.physicalWidth)

    private fun Display.Mode.describe(): String =
        "id=$modeId ${physicalWidth}x${physicalHeight}@${refreshRate}Hz"

    private fun List<Display.Mode>.describe(): String =
        joinToString(prefix = "[", postfix = "]") { it.describe() }

    companion object {
        // Accept common fractional/integer TV pairs such as 59.94/60, 29.97/30, and 23.976/24.
        private const val REFRESH_RATE_TOLERANCE_HZ = 0.1f
    }
}
