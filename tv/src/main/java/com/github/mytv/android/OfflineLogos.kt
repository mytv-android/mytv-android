package com.github.mytv.android

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/** The small URL index is published once; bitmap decoding never blocks playback. */
object OfflineLogos {
    private const val TAG = "OfflineLogos"
    private const val ROOT = "standbylogos/"
    private const val LIMIT = 4 * 1024 * 1024
    private val images = ConcurrentHashMap<String, Bitmap>()
    @Volatile private var names: Map<String,String>? = null
    @Volatile private var firstHit = false

    @JvmStatic @Synchronized
    fun start(context: Context) {
        if (names != null) return
        val assets = context.applicationContext.assets
        val index = LinkedHashMap<String,String>()
        try {
            assets.open(ROOT+"index.txt").bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val split = line.indexOf('\t')
                    if (split < 1) continue
                    val id = line.substring(0,split).toInt()
                    index[line.substring(split+1)] = ROOT+id+".png"
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Local logo index unavailable", e)
            return
        }
        names = index
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val start = SystemClock.elapsedRealtime()
            var bytes = 0
            for ((key,path) in index) {
                try {
                    val bitmap = decode(assets,path) ?: continue
                    val cost = bitmap.allocationByteCount
                    if (bytes + cost > LIMIT) {
                        bitmap.recycle()
                        continue
                    }
                    images[key] = bitmap
                    bytes += cost
                } catch (_: Exception) {
                    Log.w(TAG, "Unable to decode local logo $path")
                } catch (_: OutOfMemoryError) {
                    Log.w(TAG, "Local logo preload interrupted by memory pressure")
                    break
                }
            }
            Log.i(TAG, "ready="+images.size+"/"+index.size+" bytes="+bytes+" ms="+(SystemClock.elapsedRealtime()-start))
        },"TV-logo-preload").start()
    }

    private fun decode(assets: AssetManager, path: String): Bitmap? {
        val options = BitmapFactory.Options()
        options.inScaled = false
        options.inJustDecodeBounds = true
        assets.open(path).use { BitmapFactory.decodeStream(it,null,options) }
        val w = options.outWidth
        val h = options.outHeight
        if (w <= 0 || h <= 0 || w > 2048 || h > 2048) return null
        // Measure only visible ink. Keep the original PNG intact, and prepare
        // the final drawing once on the background preload thread.
        var sample = 1
        while (maxOf(w,h) / (2*sample) >= 256) sample *= 2
        options.inSampleSize = sample
        options.inJustDecodeBounds = false
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        val raw = assets.open(path).use { BitmapFactory.decodeStream(it,null,options) } ?: return null
        return try {
            layoutLogo(raw)
        } finally {
            raw.recycle()
        }
    }

    private fun layoutLogo(raw: Bitmap): Bitmap {
        val w = raw.width
        val h = raw.height
        val pixels = IntArray(w*h)
        raw.getPixels(pixels,0,w,0,0,w,h)
        var left = w
        var right = -1
        var top = h
        var bottom = -1
        for (y in 0 until h) {
            var offset = y*w
            for (x in 0 until w) {
                if (pixels[offset++] ushr 24 < 16) continue
                left = minOf(left,x)
                right = maxOf(right,x)
                top = minOf(top,y)
                bottom = maxOf(bottom,y)
            }
        }
        if (right < left) return Bitmap.createBitmap(120,100,Bitmap.Config.ARGB_8888)
        val bw = (right-left+1).toFloat()
        val bh = (bottom-top+1).toFloat()
        // Comparable bounding areas for round, square and landscape marks.
        // Limit both axes, so very wide text and tall symbols still fit.
        val scale = minOf(112f/bw,68f/bh,kotlin.math.sqrt(5000f/(bw*bh)))
        val x = 60f - (left + bw*.5f)*scale
        val y = 50f - (top + bh*.5f)*scale
        val output = Bitmap.createBitmap(120,100,Bitmap.Config.ARGB_8888)
        val dst = android.graphics.RectF(x,y,x+w*scale,y+h*scale)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        android.graphics.Canvas(output).drawBitmap(raw,null,dst,paint)
        return output
    }

    @JvmStatic fun model(url: String): Any {
        val index = names ?: return url
        val key = if ('%' in url) Uri.decode(url) else url
        val path = index[key] ?: return url
        val image = images[key]
        if (image != null && !image.isRecycled) {
            if (!firstHit) {
                firstHit = true
                Log.i(TAG, "First channel logo served from RAM")
            }
            return image
        }
        return Uri.parse("file:///android_asset/"+path)
    }
}
