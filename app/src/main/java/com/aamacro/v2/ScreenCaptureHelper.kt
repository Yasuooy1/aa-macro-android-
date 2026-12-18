package com.aamacro.v2

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

class ScreenCaptureHelper(private val context: Context) {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    var width = 0
        private set
    var height = 0
        private set
    var screenWidth = 0
        private set
    var screenHeight = 0
        private set
    private var density = 0

    @Volatile
    private var lastFrame: Bitmap? = null

    fun start(resultCode: Int, data: Intent): Boolean {
        stop()
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mgr.getMediaProjection(resultCode, data) ?: return false

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stop()
            }
        }, Handler(Looper.getMainLooper()))

        mediaProjection = projection
        ensureDisplayMatchesScreen()
        return true
    }

    /** ปรับขนาด VirtualDisplay ด้วย resize() + setSurface() รองรับ Android 14/15 เมื่อหมุนเป็นแนวนอน */
    @Synchronized
    private fun ensureDisplayMatchesScreen() {
        val proj = mediaProjection ?: return
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val curW = metrics.widthPixels
        val curH = metrics.heightPixels
        val curD = metrics.densityDpi
        screenWidth = curW
        screenHeight = curH
        // คงความคมชัดขั้นต่ำด้านสั้น ~720px (เช่น OPPO A56 1600x720 คงไว้เต็มชัดให้ OCR อ่านปุ่ม Replay ได้เป๊ะ; จอ 1080p/1440p ย่อลงเหลือ ~720p ประหยัด RAM)
        val shortSide = minOf(curW, curH)
        val scale = if (shortSide > 720) 720f / shortSide.toFloat() else 1f
        val capW = (curW * scale).toInt().coerceAtLeast(360)
        val capH = (curH * scale).toInt().coerceAtLeast(360)

        if (capW == width && capH == height && virtualDisplay != null && imageReader != null) {
            return
        }

        width = capW
        height = capH
        density = (curD * scale).toInt().coerceAtLeast(120)

        val oldReader = imageReader
        val newReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = newReader
        lastFrame?.recycle()
        lastFrame = null

        val vd = virtualDisplay
        if (vd == null) {
            virtualDisplay = proj.createVirtualDisplay(
                "AAMacroCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                newReader.surface,
                null,
                null
            )
        } else {
            vd.resize(width, height, density)
            vd.surface = newReader.surface
        }
        try { oldReader?.close() } catch (_: Exception) {}
    }

    @Synchronized
    fun captureBitmap(): Bitmap? {
        if (mediaProjection == null) return null
        ensureDisplayMatchesScreen()
        val reader = imageReader ?: return null
        var image = reader.acquireLatestImage()
        if (image == null && lastFrame == null) {
            // รอเฟรมแรกหลังเปิด/หมุนหน้าจอเข้าเกม Roblox (สูงสุด ~300ms)
            for (i in 0 until 6) {
                try { Thread.sleep(50L) } catch (_: Exception) { break }
                image = reader.acquireLatestImage()
                if (image != null) break
            }
        }
        if (image != null) {
            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width
                val fullBmp = Bitmap.createBitmap(
                    width + rowPadding / pixelStride,
                    height,
                    Bitmap.Config.ARGB_8888
                )
                fullBmp.copyPixelsFromBuffer(buffer)
                val clean = if (rowPadding == 0) {
                    fullBmp
                } else {
                    val cropped = Bitmap.createBitmap(fullBmp, 0, 0, width, height)
                    fullBmp.recycle()
                    cropped
                }
                lastFrame?.recycle()
                lastFrame = clean
            } catch (_: Exception) {
                // fallback to lastFrame
            } finally {
                image.close()
            }
        }
        val cached = lastFrame ?: return null
        return if (!cached.isRecycled) cached.copy(Bitmap.Config.ARGB_8888, false) else null
    }

    @Synchronized
    fun stop() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { mediaProjection?.stop() } catch (_: Exception) {}
        lastFrame?.recycle()
        lastFrame = null
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        width = 0
        height = 0
    }
}
