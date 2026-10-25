package com.github.mytv.core.designsystem.qrcode

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import kotlin.math.cos

class MaterialShapeRenderer {
    var animationStyle: EntryAnimationStyle
    var destRect: RectF
    var duration: Long = 0
    var initialRotation: Int = 0
    var isMotionPaused: Boolean = false
    var paint: Paint
    var skipStartProgress: Float = 0f
    private val drawable: Drawable
    var startDelay: Long = 0
    internal var colorIndex: Int = 0

    private val tempRect = Rect()
    private val tempRectF = RectF()

    companion object {
        private var springScaleCache: LinkedHashMap<Int, Float> = linkedMapOf()
        private var dampedString: DampedString = DampedString(60, 0.63f)
        fun calculateSpringScale(j: Long): Float {
            val i = (j / 16).toInt()
            if (springScaleCache.containsKey(i)) {
                return springScaleCache[i]!!
            }
            val calculatePosition = dampedString.calculatePosition(i)
            springScaleCache[i] = calculatePosition
            return calculatePosition
        }
    }

    constructor(srcImgSvg: Drawable, destRect: RectF, paint: Paint) {
        // 老系统需要独立 Drawable，避免模块间的 bounds / colorFilter 相互污染；每个 renderer 只复制一次。
        this.drawable = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            runCatching { srcImgSvg.constantState!!.newDrawable().mutate() }
                .getOrDefault(srcImgSvg)
        } else srcImgSvg
        this.destRect = destRect
        this.paint = paint
        this.animationStyle = EntryAnimationStyle.None
    }

    fun draw(
        canvas: Canvas,
        elapsedMs: Long,
        colorFilters: List<PorterDuffColorFilter> = emptyList(),
    ) {
        // Only the main-thread draw path mutates published paints/drawables.
        colorFilters.getOrNull(colorIndex)?.let { paint.colorFilter = it }
        val delay = startDelay
        if (elapsedMs < delay) return
        val adjustedMs = elapsedMs - delay
        when (animationStyle) {
            EntryAnimationStyle.None -> drawForNone(canvas, adjustedMs)
            EntryAnimationStyle.ZoomIn -> drawForZoomIn(canvas, adjustedMs)
            EntryAnimationStyle.SpringZoomIn -> drawForSpringZoomIn(canvas, adjustedMs)
            EntryAnimationStyle.RotateEmphasizedZoomIn -> drawForRotateEmphasizedZoomIn(
                canvas,
                adjustedMs
            )

            EntryAnimationStyle.EmphasizedZoomIn -> drawForEmphasizedZoomIn(canvas, adjustedMs)
        }
    }

    private fun draw(canvas: Canvas, rectF: RectF, paint: Paint) {
        canvas.withRotation(initialRotation * 90.0f, rectF.centerX(), rectF.centerY()) {
            rectF.round(tempRect)
            drawable.bounds = tempRect
            drawable.colorFilter = paint.colorFilter
            drawable.draw(this)
        }
    }

    private fun drawForNone(canvas: Canvas, j: Long) {
        draw(canvas, destRect, paint)
    }

    private fun drawForZoomIn(canvas: Canvas, j: Long) {
        val j2 = duration
        val f = if (j2 > 0) j2.toFloat() else 1000f
        val f2 = j.toFloat()
        if (f2 / f < skipStartProgress) {
            return
        }
        if (f2 <= f) {
            val cos = (cos(((f2 - 1000.0f) / 1000.0f) * 3.1415927f) + 1.0f) / 2.0f
            tempRectF.set(
                destRect.centerX() - ((destRect.width() / 2.0f) * cos),
                destRect.centerY() - ((destRect.height() / 2.0f) * cos),
                destRect.centerX() + ((destRect.width() / 2.0f) * cos),
                destRect.centerY() + ((destRect.height() / 2.0f) * cos)
            )
            draw(canvas, tempRectF, paint)
        } else {
            drawForNone(canvas, j)
        }
    }

    private fun drawForEmphasizedZoomIn(canvas: Canvas, j: Long) {
        val j2 = duration
        val f = if (j2 > 0) j2.toFloat() else 1000f
        val f2 = j.toFloat()
        if (f2 <= f) {
            val interpolation = EmphasizedInterpolator.getInterpolation(f2 / f)
            tempRectF.set(
                destRect.centerX() - ((destRect.width() / 2.0f) * interpolation),
                destRect.centerY() - ((destRect.height() / 2.0f) * interpolation),
                destRect.centerX() + ((destRect.width() / 2.0f) * interpolation),
                destRect.centerY() + ((destRect.height() / 2.0f) * interpolation)
            )
            draw(canvas, tempRectF, paint)
        } else {
            drawForNone(canvas, j)
        }
    }

    private fun drawForSpringZoomIn(canvas: Canvas, j: Long) {
        if (j <= 1500) {
            val springScale = calculateSpringScale(j)
            tempRectF.set(
                destRect.centerX() - ((destRect.width() / 2.0f) * springScale),
                destRect.centerY() - ((destRect.height() / 2.0f) * springScale),
                destRect.centerX() + ((destRect.width() / 2.0f) * springScale),
                destRect.centerY() + ((destRect.height() / 2.0f) * springScale)
            )
            draw(canvas, tempRectF, paint)
        } else {
            drawForNone(canvas, j)
        }
    }

    private fun drawForRotateEmphasizedZoomIn(canvas: Canvas, j: Long) {
        canvas.withSave {
            val j2 = duration
            val f = if (j2 > 0) j2.toFloat() else 1000f
            val f2 = j.toFloat()
            var f3 = ((f2 - f) * 360.0f) / 4410.0f
            if (f2 <= f) {
                val interpolation = EmphasizedInterpolator.getInterpolation(f2 / f)
                tempRectF.set(
                    destRect.centerX() - ((destRect.width() / 2.0f) * interpolation),
                    destRect.centerY() - ((destRect.height() / 2.0f) * interpolation),
                    destRect.centerX() + ((destRect.width() / 2.0f) * interpolation),
                    destRect.centerY() + ((destRect.height() / 2.0f) * interpolation)
                )
                rotate(
                    (interpolation * 180.0f) + f3,
                    destRect.centerX(),
                    destRect.centerY()
                )
                draw(this, tempRectF, paint)
            } else {
                if (isMotionPaused) {
                    f3 = 0.0f
                }
                rotate(f3, destRect.centerX(), destRect.centerY())
                draw(this, destRect, paint)
            }
        }
    }
}