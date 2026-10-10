package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream

class TeeDataSource(
    private val upstream: DataSource,
    private val onSegmentComplete: (ByteArray) -> Unit,
) : DataSource {

    private val buffer = ByteArrayOutputStream(64 * 1024)

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        buffer.reset()
        return upstream.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytesRead = upstream.read(buffer, offset, length)
        if (bytesRead > 0) {
            try {
                this.buffer.write(buffer, offset, bytesRead)
            } catch (_: Exception) {
                // Tee failure should not affect playback
            }
        }
        return bytesRead
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        upstream.responseHeaders

    override fun close() {
        val bytes = buffer.toByteArray()
        if (bytes.isNotEmpty()) {
            try {
                onSegmentComplete(bytes)
            } catch (_: Exception) {
                // Callback failure should not affect playback
            }
        }
        buffer.reset()
        upstream.close()
    }
}
