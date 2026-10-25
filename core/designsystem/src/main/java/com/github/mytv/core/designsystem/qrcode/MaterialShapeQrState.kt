package com.github.mytv.core.designsystem.qrcode

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.appcompat.content.res.AppCompatResources
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.google.zxing.qrcode.encoder.QRCode
import com.github.mytv.core.designsystem.R
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

internal class MaterialShapeQrBuilder(
    private val arrayOf1x1Shapes: List<Drawable>,
    private val arrayOf1x1SemiCircleShapes: List<Drawable>,
    private val arrayOf2x2Shapes: List<Drawable>,
    private val arrayOf3x3Shapes: List<Drawable>,
    private val arrayOf7x7Shapes: List<Drawable>,
    private val arrayOfHorizontalBarShapes: List<Drawable>,
    private val arrayOfHorizontalHalfCapsuleBarShapes: List<Drawable>,
    private val arrayOfVerticalBarShapes: List<Drawable>,
    private val arrayOfFinderPatternCenterShapes: List<Drawable>,
    private val screenMin: Int,
    private val checkActive: () -> Unit,
) {
    val finderPatternShapeList = mutableListOf<MaterialShapeRenderer>()
    val dataModuleShapeList = mutableListOf<MaterialShapeRenderer>()
    val backgroundModuleShapeList = mutableListOf<MaterialShapeRenderer>()
    private var hasCreated = emptyArray<BooleanArray>()
    private var finderPatternCenterShapeIndex = 0
    lateinit var qrcode: QRCode
        private set
    private var qrcodeSize = 0
    private var qrcodeLineCount = 0
    private var moduleSize = 29

    // Color roles, not ARGB values: geometry never captures a particular theme.
    private val foregroundColorPrimary = 0
    private val foregroundColorAccent = 2
    private val mainForegroundColorArray = intArrayOf(0, 1)
    private val mainBackgroundColorArray = intArrayOf(3, 4, 5)

    fun randomSquare(shapeSize: Int): Drawable {
        return when (shapeSize) {
            1 -> arrayOf1x1Shapes.random()
            2 -> arrayOf2x2Shapes.random()
            3 -> arrayOf3x3Shapes.random()
            7 -> arrayOf7x7Shapes.first()
            else -> throw IllegalArgumentException("Unsupported square shape: $shapeSize")
        }
    }

    fun randomHorizontalBar(barWidth: Int): Drawable {
        return arrayOfHorizontalBarShapes[barWidth - 2]
    }

    fun randomHorizontalHalfCapsuleBar(barWidth: Int): Drawable {
        return arrayOfHorizontalHalfCapsuleBarShapes[barWidth - 2]
    }

    fun randomVerticalBar(barHeight: Int): Drawable {
        return arrayOfVerticalBarShapes[barHeight - 2]
    }

    fun getSemiCircle(): Drawable {
        return arrayOf1x1SemiCircleShapes.first()
    }

    fun nextFinderPatternCenter(): Drawable {
        val vectorDrawableArr = arrayOfFinderPatternCenterShapes
        val index = finderPatternCenterShapeIndex
        finderPatternCenterShapeIndex = index + 1
        return vectorDrawableArr[index % vectorDrawableArr.size]
    }

    fun randomRotationForSquareShape(): Int {
        return Random.nextInt() % 4
    }

    fun randomForegroundColor(width: Int, height: Int): Int {
        if (height == 1) {
            val probs = listOf(0.2f, 0.04f, 0.01f, 0.0f)
            val prob = probs.getOrNull(width - 1) ?: 0f
            if (Random.nextFloat() <= prob) return foregroundColorAccent
        }
        return mainForegroundColorArray.random()
    }

    fun randomBackgroundColor(): Int {
        return mainBackgroundColorArray.random()
    }

    fun calculateRatioToCenter(x: Int, y: Int, width: Int, height: Int): Float {
        val halfLineCount = qrcodeLineCount / 2.0f
        val dx = (x + (width / 2.0f)) - halfLineCount
        val dy = (y + (height / 2.0f)) - halfLineCount
        val distance = sqrt((dx * dx) + (dy * dy))
        val maxDistance = 1.414f * halfLineCount
        return distance / maxDistance
    }

    fun calculateStartDelay(x: Int, y: Int, width: Int, height: Int): Long {
        val base = (calculateRatioToCenter(x, y, width, height) * 1000f).toLong()
        val extra = if (width == 1 && height == 1) 0L else Random.Default.nextLong(400L)
        return base + extra
    }

    fun markAsCreated(x: Int, y: Int, width: Int, height: Int) {
        for (dx in 0 until width) {
            for (dy in 0 until height) {
                hasCreated[x + dx][y + dy] = true
            }
        }
    }

    fun isForeground(x: Int, y: Int): Boolean {
        return (qrcode.matrix.get(x, y).toInt() and 15) == 1
    }

    fun updateContent(
        content: String,
        errorCorrectionLevel: ErrorCorrectionLevel = ErrorCorrectionLevel.L,
    ): MaterialShapeQrGraph {
        checkActive()
        qrcode = Encoder.encode(content, errorCorrectionLevel, null)
        checkActive()
        qrcodeLineCount = qrcode.matrix.width

        // 计算 moduleSize（模块尺寸），上限 29
        val candidate =
            ceil(screenMin.toDouble() / qrcodeLineCount.toDouble()).toInt()
        moduleSize = min(candidate, 29)

        // 计算最终位图尺寸
        qrcodeSize = moduleSize * qrcodeLineCount

        hasCreated = Array(qrcodeLineCount) { BooleanArray(qrcodeLineCount) }

        // 清空渲染器列表
        finderPatternShapeList.clear()
        dataModuleShapeList.clear()
        backgroundModuleShapeList.clear()

        val colorForFinderPattern = foregroundColorPrimary

        // 创建 3 个 finder patterns（左上、右上、左下）
        createRendererForShape(
            0, 0, 7, 7,
            finderPatternShapeList, randomSquare(7), colorForFinderPattern
        ) { renderer ->
            renderer.animationStyle = EntryAnimationStyle.EmphasizedZoomIn
            renderer.startDelay = 833
            renderer.duration = 834
        }
        createRendererForShape(
            qrcodeLineCount - 7, 0, 7, 7,
            finderPatternShapeList, randomSquare(7), colorForFinderPattern
        ) { renderer ->
            renderer.animationStyle = EntryAnimationStyle.EmphasizedZoomIn
            renderer.startDelay = 833
            renderer.duration = 834
        }
        createRendererForShape(
            0, qrcodeLineCount - 7, 7, 7,
            finderPatternShapeList, randomSquare(7), colorForFinderPattern
        ) { renderer ->
            renderer.animationStyle = EntryAnimationStyle.EmphasizedZoomIn
            renderer.startDelay = 833
            renderer.duration = 834
        }

        finderPatternCenterShapeIndex = 0

        // Finder pattern centers (3x3 centers inside finder)
        createRendererForShape(
            2, 2, 3, 3,
            finderPatternShapeList, nextFinderPatternCenter(), colorForFinderPattern
        ) { renderer ->
            renderer.animationStyle = EntryAnimationStyle.RotateEmphasizedZoomIn
            renderer.startDelay = 1167
            renderer.duration = 1667
        }
        createRendererForShape(
            qrcodeLineCount - 5, 2, 3, 3,
            finderPatternShapeList, nextFinderPatternCenter(), colorForFinderPattern
        ) { renderer ->
            renderer.animationStyle = EntryAnimationStyle.RotateEmphasizedZoomIn
            renderer.startDelay = 1167
            renderer.duration = 1667
        }
        createRendererForShape(
            2, qrcodeLineCount - 5, 3, 3,
            finderPatternShapeList, nextFinderPatternCenter(), colorForFinderPattern
        ) { renderer ->
            renderer.animationStyle = EntryAnimationStyle.RotateEmphasizedZoomIn
            renderer.startDelay = 1167
            renderer.duration = 1667
        }

        // 扫描并创建不同尺寸的前景/背景形状
        searchAndCreateLargeSquareShapes(3, dataModuleShapeList)
        searchAndCreateLargeSquareShapes(2, dataModuleShapeList)
        searchAndCreateHorizontalBars(4, dataModuleShapeList)
        searchAndCreateBars(3, dataModuleShapeList)
        searchAndCreateBars(2, dataModuleShapeList)
        searchAndCreateSmallForegroundSquareShapes(dataModuleShapeList)
        searchAndCreateSmallBackgroundSquareShapes(backgroundModuleShapeList)
        return MaterialShapeQrGraph(
            qrcodeLineCount, qrcodeSize, moduleSize,
            finderPatternShapeList.toList(), dataModuleShapeList.toList(),
            backgroundModuleShapeList.toList(),
        )
    }


    fun createRendererForShape(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        list: MutableList<MaterialShapeRenderer>,
        vectorDrawable: Drawable,
        foregroundColor: Int,
        rendererConfigs: (MaterialShapeRenderer) -> Unit
    ) {
        val rectF = RectF(
            (x * moduleSize).toFloat(),
            (y * moduleSize).toFloat(),
            ((x + width) * moduleSize).toFloat(),
            ((y + height) * moduleSize).toFloat()
        )
        val paint = Paint()
        val materialShapeRenderer = MaterialShapeRenderer(vectorDrawable, rectF, paint)
        materialShapeRenderer.colorIndex = foregroundColor
        materialShapeRenderer.startDelay = calculateStartDelay(x, y, width, height)
        rendererConfigs(materialShapeRenderer)
        list.add(materialShapeRenderer)
        markAsCreated(x, y, width, height)
    }

    fun createRendererForShape(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        list: MutableList<MaterialShapeRenderer>,
        vectorDrawable: Drawable,
        rendererConfigs: (MaterialShapeRenderer) -> Unit
    ) {
        createRendererForShape(
            x = x,
            y = y,
            width = width,
            height = height,
            list = list,
            vectorDrawable = vectorDrawable,
            foregroundColor = randomForegroundColor(width, height),
            rendererConfigs = rendererConfigs
        )
    }

    fun createSingleVerticalBar(
        x: Int,
        y: Int,
        height: Int,
        list: MutableList<MaterialShapeRenderer>
    ) {
        createRendererForShape(
            x = x,
            y = y,
            width = 1,
            height = height,
            list = list,
            vectorDrawable = randomVerticalBar(height)
        ) { renderer: MaterialShapeRenderer ->
            renderer.animationStyle = EntryAnimationStyle.SpringZoomIn
            renderer.startDelay = calculateStartDelay(x, y, 1, height)
        }
    }

    fun createHorizontalBar(
        x: Int,
        y: Int,
        width: Int,
        list: MutableList<MaterialShapeRenderer>
    ) {
        if (width > 4) {
            throw IllegalArgumentException("barLen must be <= 4")
        }
        if (width <= 2 || (width == 3 && Random.Default.nextFloat() < 0.5f)) {
            createRendererForShape(
                x, y, width, 1, list, randomHorizontalBar(width)
            ) { renderer ->
                renderer.animationStyle = EntryAnimationStyle.SpringZoomIn
                renderer.startDelay = calculateStartDelay(x, y, width, 1)
            }
            return
        }
        if (Random.Default.nextFloat() > 0.5f) {
            createRendererForShape(
                x, y, 1, 1, list, getSemiCircle()
            ) { renderer ->
                renderer.animationStyle = EntryAnimationStyle.SpringZoomIn
                renderer.startDelay = calculateStartDelay(x, y, 1, 1)
                renderer.skipStartProgress = 0.3f
            }
            val longWidth = width - 1
            createRendererForShape(
                x + 1, y, longWidth, 1, list, randomHorizontalHalfCapsuleBar(longWidth)
            ) { renderer ->
                renderer.animationStyle = EntryAnimationStyle.SpringZoomIn
                renderer.startDelay = calculateStartDelay(x + 1, y, width - 1, 1)
            }
        } else {
            val longWidth = width - 1
            createRendererForShape(
                x, y, longWidth, 1, list, randomHorizontalHalfCapsuleBar(longWidth)
            ) { renderer ->
                renderer.initialRotation = 2
                renderer.animationStyle = EntryAnimationStyle.SpringZoomIn
                renderer.startDelay = calculateStartDelay(x, y, width - 1, 1)
            }
            createRendererForShape(
                (x + width) - 1, y, 1, 1, list, getSemiCircle(), randomForegroundColor(1, 1)
            ) { renderer ->
                renderer.initialRotation = 2
                renderer.animationStyle = EntryAnimationStyle.SpringZoomIn
                renderer.startDelay = calculateStartDelay((x + y) - 1, width, 1, 1)
                renderer.skipStartProgress = 0.3f
            }
        }
    }

    fun tryFindingHorizontalBar(
        startX: Int,
        startY: Int,
        width: Int,
        list: MutableList<MaterialShapeRenderer>
    ) {
        if (width > 4) throw IllegalArgumentException("barLen must be <= 4")
        val endX = startX + width
        val n = qrcodeLineCount
        if (endX > n || startY + 1 > n) return
        for (k in 0 until width) {
            val x = startX + k
            if (hasCreated[x][startY] || !isForeground(x, startY)) return
        }
        createHorizontalBar(startX, startY, width, list)
    }

    fun tryFindingVerticalBar(
        startX: Int,
        startY: Int,
        height: Int,
        list: MutableList<MaterialShapeRenderer>
    ) {
        val endY = startY + height
        val n = qrcodeLineCount
        if (endY > n || startX + 1 > n) return

        for (dy in 0 until height) {
            val y = startY + dy
            if (!isForeground(startX, y) || hasCreated[startX][y]) return
        }

        createSingleVerticalBar(startX, startY, height, list)
    }

    fun searchAndCreateSmallBackgroundSquareShapes(list: MutableList<MaterialShapeRenderer>) {
        for (y in 0 until qrcodeLineCount) {
            checkActive()
            for (x in 0 until qrcodeLineCount) {
                // 如果已经创建或是前景则跳过；否则为背景模块创建 1x1 方形渲染器
                if (!hasCreated[x][y] && !isForeground(x, y)) {
                    createRendererForShape(
                        x, y, 1, 1, list, randomSquare(1)
                    ) { renderer ->
                        renderer.startDelay = calculateStartDelay(x, y, 1, 1)
                        renderer.animationStyle = EntryAnimationStyle.EmphasizedZoomIn
                        renderer.startDelay =
                            83 + (1250 * calculateRatioToCenter(x, y, 1, 1)).toLong()
                        renderer.skipStartProgress = 0.3f
                        renderer.colorIndex = randomBackgroundColor()
                    }
                }
            }
        }
    }

    fun searchAndCreateSmallForegroundSquareShapes(list: MutableList<MaterialShapeRenderer>) {
        for (y in 0 until qrcodeLineCount) {
            checkActive()
            for (x in 0 until qrcodeLineCount) {
                if (!hasCreated[x][y] && isForeground(x, y)) {
                    createRendererForShape(
                        x, y, 1, 1, list, randomSquare(1)
                    ) { renderer ->
                        renderer.animationStyle = EntryAnimationStyle.ZoomIn
                        renderer.startDelay = calculateStartDelay(x, y, 1, 1)
                        renderer.skipStartProgress = 0.3f
                    }
                }
            }
        }
    }

    fun searchAndCreateLargeSquareShapes(
        len: Int,
        list: MutableList<MaterialShapeRenderer>
    ) {
        val max = (qrcodeLineCount - len) + 1
        for (y in 0 until max) {
            checkActive()
            for (x in 0 until max) {
                if (!hasCreated[x][y] && isForeground(x, y)) {
                    var ok = true
                    for (dy in 0 until len) {
                        for (dx in 0 until len) {
                            val nx = x + dx
                            val ny = y + dy
                            if (hasCreated[nx][ny] || !isForeground(nx, ny)) {
                                ok = false
                                break
                            }
                        }
                        if (!ok) break
                    }
                    if (ok) {
                        createRendererForShape(
                            x, y, len, len, list, randomSquare(len)
                        ) { renderer ->
                            renderer.animationStyle = EntryAnimationStyle.SpringZoomIn
                            renderer.startDelay = calculateStartDelay(x, y, len, len)
                            renderer.initialRotation = randomRotationForSquareShape()
                        }
                    }
                }
            }
        }
    }

    fun searchAndCreateBars(len: Int, list: MutableList<MaterialShapeRenderer>) {
        val funcs: List<(Int, Int, Int, MutableList<MaterialShapeRenderer>) -> Unit> =
            listOf(
                { x, y, l, lst -> tryFindingHorizontalBar(x, y, l, lst) },
                { x, y, l, lst -> tryFindingVerticalBar(x, y, l, lst) }
            )
        val reversed = funcs.reversed()
        val n = qrcodeLineCount
        for (y in 0 until n) {
            checkActive()
            for (x in 0 until n) {
                if (!hasCreated[x][y] && isForeground(x, y)) {
                    val order = if (Random.Default.nextFloat() < 0.5f) funcs else reversed
                    for (f in order) f(x, y, len, list)
                }
            }
        }
    }

    fun searchAndCreateHorizontalBars(len: Int, list: MutableList<MaterialShapeRenderer>) {
        if (len > 4) throw IllegalArgumentException("barLen must be <= 4")
        for (y in 0 until qrcodeLineCount) {
            checkActive()
            val maxX = (qrcodeLineCount - len) + 1
            for (x in 0 until maxX) {
                if (!hasCreated[x][y] && isForeground(x, y)) {
                    var ok = true
                    for (dx in 1 until len) {
                        val nx = x + dx
                        if (hasCreated[nx][y] || !isForeground(nx, y)) {
                            ok = false
                            break
                        }
                    }
                    if (ok) {
                        createHorizontalBar(x, y, len, list)
                    }
                }
            }
        }
    }
}

internal fun createMaterialShapeQrBuilder(
    context: Context,
    checkActive: () -> Unit = {},
): MaterialShapeQrBuilder {
    // Never reuse drawables from a published graph on the worker thread.
    val arrayOf1x1Shapes = run {
        listOf(
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s1_circle)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s1_drop)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s1_square)!!.mutate()
        )
    }
    val arrayOf1x1SemiCircleShapes = run {
        listOf(AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s1_semi_circle)!!.mutate())
    }
    val arrayOf2x2Shapes = run {
        listOf(
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s2_circle)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s2_clover)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s2_hexagonal)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s2_meteroid)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s2_wiggle_star)!!.mutate()
        )
    }
    val arrayOf3x3Shapes = run {
        listOf(
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_circle)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_clover)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_hexagonal)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_meteroid)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_wiggle_star)!!.mutate()
        )
    }
    val arrayOf7x7Shapes = run {
        listOf(AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s7_ring)!!.mutate())
    }
    val arrayOfHorizontalBarShapes = run {
        listOf(
            AppCompatResources.getDrawable(context, R.drawable.qrcode_hor_bar_s2_capsule)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_hor_bar_s3_capsule)!!.mutate()
        )
    }
    val arrayOfHorizontalHalfCapsuleBarShapes = run {
        listOf(
            AppCompatResources.getDrawable(context, R.drawable.qrcode_hor_bar_s2_half_capsule)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_hor_bar_s3_half_capsule)!!.mutate()
        )
    }
    val arrayOfVerticalBarShapes = run {
        listOf(
            AppCompatResources.getDrawable(context, R.drawable.qrcode_ver_bar_s2_capsule)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_ver_bar_s3_capsule)!!.mutate()
        )
    }
    val arrayOfFinderPatternCenterShapes = run {
        listOf(
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_hexagonal)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_meteroid)!!.mutate(),
            AppCompatResources.getDrawable(context, R.drawable.qrcode_square_s3_wiggle_star)!!.mutate()
        ).shuffled()
    }
    val metrics = context.resources.displayMetrics
    return MaterialShapeQrBuilder(
        arrayOf1x1Shapes = arrayOf1x1Shapes,
        arrayOf1x1SemiCircleShapes = arrayOf1x1SemiCircleShapes,
        arrayOf2x2Shapes = arrayOf2x2Shapes,
        arrayOf3x3Shapes = arrayOf3x3Shapes,
        arrayOf7x7Shapes = arrayOf7x7Shapes,
        arrayOfHorizontalBarShapes = arrayOfHorizontalBarShapes,
        arrayOfHorizontalHalfCapsuleBarShapes = arrayOfHorizontalHalfCapsuleBarShapes,
        arrayOfVerticalBarShapes = arrayOfVerticalBarShapes,
        arrayOfFinderPatternCenterShapes = arrayOfFinderPatternCenterShapes,
        screenMin = min(metrics.widthPixels, metrics.heightPixels).coerceIn(1, 1200),
        checkActive = checkActive,
    )
}
