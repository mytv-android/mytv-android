package com.github.mytv.android.cast

/**
 * 镜像画面黑边学习器：乐播等发送端把手机屏幕等比缩放进接收端声明的画布（stream.xml
 * 1920×1080）再编码，四周黑边是码流的一部分；这里从解码画面的方形缩略采样里学出
 * 手机屏幕在画布中的矩形，供渲染层放大裁掉黑边。
 *
 * 规则照 nubia-link-linux 的 VideoCropDetector（ffmpeg cropdetect + 方向记忆）：
 * - 每轴只去掉两侧共同的黑边（取较小一侧），手机状态栏/标题栏偏暗不会被裁；
 *   黑边不足该轴 3% 或剩余内容不足 15% 视为无黑边。
 * - 首次学习/方向切换须内容铺满画布长轴 90% 以上，且连续 [STABLE_SAMPLES] 次同向（取并集），
 *   暗页面里的一小块亮色不会被当成整屏。
 * - 学到后同方向不再收缩（暗页面、带黑边的视频不改变屏幕边界），只在更亮的页面
 *   露出更大范围时外扩；横竖两个方向各自记忆。
 *
 * 仅主线程使用。[size] 为方形采样边长（采样把画布非等比缩放进 size×size，坐标即画布比例）。
 */
internal class MirrorPaddingDetector(
    private val frameWidth: Int,
    private val frameHeight: Int,
    private val size: Int,
) {
    /** 当前内容矩形（采样坐标，含端点：左、上、右、下）；null = 尚未学到，整幅显示 */
    private var current: IntArray? = null
    private var portraitSaved: IntArray? = null
    private var landscapeSaved: IntArray? = null
    private var pending: IntArray? = null
    private var stable = 0

    val calibrated: Boolean get() = current != null

    /** 内容矩形的画布比例坐标（左、上、右、下，0..1）；未学到返回 null */
    fun bounds(): FloatArray? = current?.let {
        val s = size.toFloat()
        floatArrayOf(it[0] / s, it[1] / s, (it[2] + 1) / s, (it[3] + 1) / s)
    }

    /** 喂一帧 ARGB 采样（size×size，行优先）；内容矩形有变化返回 true */
    fun feed(pixels: IntArray): Boolean {
        var x1 = size
        var x2 = -1
        var y1 = size
        var y2 = -1
        for (y in 0 until size) {
            val row = y * size
            for (x in 0 until size) {
                val p = pixels[row + x]
                val luma = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                if (luma > BLACK_LIMIT) {
                    if (x < x1) x1 = x
                    if (x > x2) x2 = x
                    if (y < y1) y1 = y
                    if (y > y2) y2 = y
                }
            }
        }
        // 全黑帧说明不了屏幕边界，保留已学到的
        if (x2 < 0) {
            resetPending()
            return false
        }
        val horizontal = padding(x1, x2)
        val vertical = padding(y1, y2)
        val candidate = intArrayOf(horizontal, vertical, size - 1 - horizontal, size - 1 - vertical)
        val portrait = isPortrait(candidate)

        val learned = current
        if (learned != null && portrait == isPortrait(learned)) {
            resetPending()
            if (contains(learned, candidate)) return false
            val grown = union(learned, candidate)
            current = grown
            save(portrait, grown)
            return true
        }

        // 首次学习或方向切换：内容须铺满画布长轴的绝大部分
        val span = if (portrait) y2 - y1 + 1 else x2 - x1 + 1
        if (span < size * LONG_AXIS_SPAN) {
            resetPending()
            return false
        }
        val previous = pending
        if (previous == null || isPortrait(previous) != portrait) {
            pending = candidate
            stable = 1
        } else {
            pending = union(previous, candidate)
            stable++
        }
        if (stable < STABLE_SAMPLES) return false
        val accumulated = pending ?: return false
        val saved = if (portrait) portraitSaved else landscapeSaved
        val result = if (saved != null) union(saved, accumulated) else accumulated
        save(portrait, result)
        current = result
        resetPending()
        return true
    }

    private fun resetPending() {
        pending = null
        stable = 0
    }

    private fun padding(first: Int, last: Int): Int {
        val border = minOf(first, size - last - 1)
        return if (border >= size * MIN_BORDER && last - first + 1 >= size * MIN_CONTENT) border else 0
    }

    /** 按画布实际像素比例判断竖向（采样是方形，需换算回画布宽高） */
    private fun isPortrait(rect: IntArray): Boolean =
        (rect[3] - rect[1] + 1).toLong() * frameHeight > (rect[2] - rect[0] + 1).toLong() * frameWidth

    private fun save(portrait: Boolean, rect: IntArray) {
        if (portrait) portraitSaved = rect else landscapeSaved = rect
    }

    private fun contains(outer: IntArray, inner: IntArray): Boolean =
        inner[0] >= outer[0] && inner[1] >= outer[1] && inner[2] <= outer[2] && inner[3] <= outer[3]

    private fun union(a: IntArray, b: IntArray): IntArray = intArrayOf(
        minOf(a[0], b[0]),
        minOf(a[1], b[1]),
        maxOf(a[2], b[2]),
        maxOf(a[3], b[3]),
    )

    private companion object {
        /** 亮度高于此值算画面内容（黑边解码后近 0，压缩噪声远低于此） */
        const val BLACK_LIMIT = 24
        const val MIN_BORDER = 0.03f
        const val MIN_CONTENT = 0.15f
        const val LONG_AXIS_SPAN = 0.9f
        const val STABLE_SAMPLES = 4
    }
}
