package com.github.mytv.android.ui.screen.components

import android.content.Context
import android.util.Base64
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.size.Precision
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.Buffer

/** Shares Coil's size-aware decoder/cache without converting a large Base64 string in composition. */
internal fun themeImageRequest(
    context: Context,
    model: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): ImageRequest.Builder {
    val inline = !model.startsWith("http", ignoreCase = true) &&
        !model.startsWith("file", ignoreCase = true)
    return ImageRequest.Builder(context)
        .apply {
            if (inline) {
                data(InlineThemeImage(model))
                fetcherFactory(InlineThemeImageFetcherFactory)
                memoryCacheKey(model)
            } else {
                data(model)
            }
        }
        // Do not upscale the bundled 5x5 backgrounds while decoding.
        .precision(Precision.INEXACT)
        .fetcherCoroutineContext(dispatcher)
        .decoderCoroutineContext(dispatcher)
}

private data class InlineThemeImage(val model: String)

private object InlineThemeImageFetcherFactory : Fetcher.Factory<InlineThemeImage> {
    override fun create(data: InlineThemeImage, options: Options, imageLoader: ImageLoader): Fetcher =
        object : Fetcher {
            override suspend fun fetch(): SourceFetchResult {
                currentCoroutineContext().ensureActive()
                val model = data.model
                val encoded = if (model.startsWith("data:image", ignoreCase = true)) {
                    model.substringAfter(',')
                } else model
                // Android DEFAULT preserves the old whitespace/unpadded Base64 support.
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                currentCoroutineContext().ensureActive()
                return SourceFetchResult(
                    source = ImageSource(Buffer().write(bytes), options.fileSystem),
                    mimeType = null,
                    dataSource = DataSource.MEMORY,
                )
            }
        }
}
