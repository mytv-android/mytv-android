package com.github.mytv.android.ui.screen.components

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.decode.DataSource
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import com.github.mytv.android.ui.screen.settings.categories.loadBitmapFromModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ThemeImageRequestTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun image(width: Int, height: Int): String {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(Color.RED)
            ByteArrayOutputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                Base64.encodeToString(it.toByteArray(), Base64.DEFAULT)
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun bundledSizeStaysSmallAndBase64WhitespaceAndDataUriRemainSupported() = runBlocking {
        val encoded = image(5, 5)
        for (model in listOf(encoded, "data:image/png;base64,$encoded")) {
            val request = themeImageRequest(context, model)
                .size(1920, 1080).scale(Scale.FILL).allowHardware(false).build()
            val loader = SingletonImageLoader.get(context)
            val first = loader.execute(request) as SuccessResult
            val bitmap = first.image.toBitmap()
            assertEquals(5, bitmap.width)
            assertEquals(5, bitmap.height)
            assertEquals(Color.RED, bitmap.getPixel(2, 2))
            val second = loader.execute(request) as SuccessResult
            assertEquals(DataSource.MEMORY_CACHE, second.dataSource)
            assertFalse(bitmap.isRecycled)
        }
    }

    @Test
    fun paletteIsBoundedAndCannotPoisonPreviewOrFourKDisplayCache() = runBlocking {
        val model = image(3840, 2160)
        val palette = requireNotNull(loadBitmapFromModel(model, context))
        assertTrue(palette.width <= 128 && palette.height <= 128)
        val loader = SingletonImageLoader.get(context)
        val preview = loader.execute(
            themeImageRequest(context, model).size(320, 180).scale(Scale.FILL)
                .allowHardware(false).build()
        ) as SuccessResult
        assertTrue(preview.image.width <= 320 && preview.image.height <= 180)
        val display = loader.execute(
            themeImageRequest(context, model).size(3840, 2160).scale(Scale.FILL)
                .maxBitmapSize(Size(4096, 4096)).allowHardware(false).build()
        ) as SuccessResult
        assertEquals(3840, display.image.width)
        assertEquals(2160, display.image.height)
        assertFalse(palette.isRecycled)
    }
}
