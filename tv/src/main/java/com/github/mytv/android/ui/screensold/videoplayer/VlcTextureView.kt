package com.github.mytv.android.ui.screensold.videoplayer

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import com.github.mytv.core.data.utils.Logger

/**
 * libvlc 3.7.x 的 AWindow 把 TextureView 一律视为已就绪（isReady() 对非 SurfaceView
 * 恒为 true）：视频纹理先到位时状态机已置 CREATED，字幕纹理随后就绪再从绘制线程回调
 * onSurfaceCreated，就会抛 IllegalArgumentException("invalid state") 炸掉整个应用。
 * 该次回调里 native surface 已经登记成功，只跳过了状态书签（首次就绪时已置位），
 * 因此只吞掉这一个已知异常，其余异常照常抛出。
 */
class VlcTextureView(context: Context, private val label: String = "") : TextureView(context) {

    private var updateCount = 0

    override fun setSurfaceTextureListener(listener: TextureView.SurfaceTextureListener?) {
        super.setSurfaceTextureListener(listener?.let { InvalidStateGuard(it, ::onSurfaceUpdated) })
    }

    private fun onSurfaceUpdated() {
        updateCount++
        if (updateCount % 100 == 1) logger.d("$label texture frames=$updateCount")
    }

    private class InvalidStateGuard(
        private val delegate: TextureView.SurfaceTextureListener,
        private val onUpdated: () -> Unit,
    ) : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            try {
                delegate.onSurfaceTextureAvailable(surface, width, height)
            } catch (e: IllegalArgumentException) {
                if (e.message != "invalid state") throw e
                logger.w("swallowed libvlc invalid state while creating video surface", e)
            }
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            delegate.onSurfaceTextureSizeChanged(surface, width, height)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean =
            delegate.onSurfaceTextureDestroyed(surface)

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
            delegate.onSurfaceTextureUpdated(surface)
            onUpdated()
        }
    }
}

private val logger = Logger.create("VlcTextureView")
