package com.github.mytv.android.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.DrawableCompat
import androidx.glance.unit.ColorProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import com.github.mytv.android.ui.theme.SeedColorSchemeCache
import com.github.mytv.android.ui.theme.darkScheme
import com.github.mytv.android.ui.theme.lightExpressiveScheme
import com.github.mytv.android.ui.theme.pureDarkScheme
import com.github.mytv.android.ui.theme.pureLightScheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

internal data class HomeWidgetColors(
    val card: Color,
    val inset: Color,
    val plate: Color,
    val onPlate: Color,
    val foreground: Color,
    val muted: Color,
    val primary: Color,
    val onPrimary: Color,
    val track: Color,
)

internal fun Color.provider() = ColorProvider(this)

internal fun homeWidgetColors(context: Context): HomeWidgetColors {
    val systemDark = context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val dark = when (Configs.themeMode) {
        0 -> false
        1 -> true
        else -> systemDark
    }
    val scheme = when (Configs.themeColorProvider) {
        1 -> SeedColorSchemeCache.read(Configs.themeColor, dark)
            ?: if (dark) darkScheme else lightExpressiveScheme
        2 -> if (dark) pureDarkScheme else pureLightScheme
        else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (dark) darkScheme else lightExpressiveScheme
        }
    }
    val light = scheme.surface.luminance() > 0.5f
    return HomeWidgetColors(
        card = if (light) scheme.surfaceContainerLowest else scheme.surfaceContainerHigh,
        inset = if (light) scheme.surfaceContainer else scheme.surfaceContainerHighest,
        plate = if (light) scheme.inverseSurface else scheme.surfaceContainerLowest,
        onPlate = if (light) scheme.inverseOnSurface else scheme.onSurface,
        foreground = scheme.onSurface,
        muted = scheme.onSurfaceVariant,
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        track = scheme.outlineVariant,
    )
}

internal fun homeWidgetCornerRadius(context: Context): Dp {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 24.dp
    val pixels = context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
    return (pixels / context.resources.displayMetrics.density).dp
}

internal object HomeWidgetImages {
    private val iconCache = LruCache<String, Bitmap>(24)
    private val logoSemaphore = Semaphore(4)

    suspend fun loadLogos(context: Context, channels: List<Channel>): Map<Int, Bitmap> =
        supervisorScope {
            val results = ConcurrentHashMap<Int, Bitmap>()
            val jobs = channels.distinctBy { it.hash }.map { channel ->
                launch(Dispatchers.IO) {
                    logoSemaphore.withPermit {
                        loadLogo(context, channel)?.let { results[channel.hash] = it }
                    }
                }
            }
            // 网络慢时先画已就绪的台标；其余保留频道号，下次刷新继续利用 Coil 缓存补齐。
            withTimeoutOrNull(6000L) { jobs.joinAll() }
            jobs.forEach { it.cancel() }
            results.toMap()
        }

    private suspend fun loadLogo(context: Context, channel: Channel): Bitmap? {
        if (!Configs.uiShowChannelLogo) return null
        val primary = if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
            Configs.resolveChannelLogoUrl(channel.standardName)
        } else {
            Configs.loadableChannelLogo(channel.logo)
        }
        val fallback = Configs.loadableChannelLogo(channel.logo)
        return loadBitmap(context, primary)
            ?: fallback.takeIf { it != primary }?.let { loadBitmap(context, it) }
    }

    private suspend fun loadBitmap(context: Context, model: String?): Bitmap? {
        model ?: return null
        return try {
            val request = ImageRequest.Builder(context)
                .data(if (model.startsWith("file://")) Uri.parse(model) else model)
                .size(128, 72)
                .scale(Scale.FIT)
                .maxBitmapSize(Size(128, 72))
                .allowHardware(false)
                .build()
            val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
            result?.image?.toBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    fun icon(context: Context, resource: Int, color: Color): Bitmap = synchronized(iconCache) {
        val key = "$resource:${color.toArgb()}"
        iconCache.get(key) ?: run {
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val drawable = requireNotNull(AppCompatResources.getDrawable(context, resource)).mutate()
            DrawableCompat.setTint(drawable, color.toArgb())
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(Canvas(bitmap))
            iconCache.put(key, bitmap)
            bitmap
        }
    }
}
