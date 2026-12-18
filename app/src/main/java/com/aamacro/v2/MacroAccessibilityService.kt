package com.aamacro.v2

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class MacroAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MacroAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // ไม่ต้องดัก event ระบบ ใช้เฉพาะ dispatchGesture สำหรับแตะ/ปัดหน้าจอ
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    /** แตะหน้าจอ 1 ครั้งที่พิกัด (x, y) */
    suspend fun performTap(x: Float, y: Float, holdMs: Long = 55L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, holdMs.coerceAtLeast(25L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchAsync(gesture)
    }

    /** ลากจอยสติ๊กไปทิศทาง (dx, dy) อย่างรวดเร็ว (80ms) แล้วกดค้างไว้ตาม holdMs เพื่อให้ตัวละครใน Roblox เดินจริง */
    suspend fun performJoystickHold(
        startX: Float,
        startY: Float,
        dx: Float,
        dy: Float,
        holdMs: Long = 500L
    ): Boolean {
        val endX = startX + dx
        val endY = startY + dy
        val dragPath = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val dragStroke = GestureDescription.StrokeDescription(dragPath, 0L, 80L, true)
        val ok1 = dispatchAsync(GestureDescription.Builder().addStroke(dragStroke).build())
        if (!ok1) return false

        val holdPath = Path().apply {
            moveTo(endX, endY)
            lineTo(endX, endY + 1f)
        }
        val holdStroke = dragStroke.continueStroke(holdPath, 0L, holdMs.coerceIn(120L, 2500L), false)
        return dispatchAsync(GestureDescription.Builder().addStroke(holdStroke).build())
    }

    @Volatile
    private var lastShotBmp: Bitmap? = null
    @Volatile
    private var lastShotTime: Long = 0L

    /** จับภาพหน้าจอจริง (รวมเกม Roblox แนวนอน) ผ่าน Accessibility API (Android 11+) */
    suspend fun takeScreenshotBitmap(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val cached = lastShotBmp
        if (cached != null && !cached.isRecycled && (System.currentTimeMillis() - lastShotTime) < 450L) {
            return cached.copy(Bitmap.Config.ARGB_8888, false)
        }
        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val hb = screenshot.hardwareBuffer
                            val cs = screenshot.colorSpace
                            val soft = try {
                                val hw = Bitmap.wrapHardwareBuffer(hb, cs)
                                val copy = hw?.copy(Bitmap.Config.ARGB_8888, false)
                                hw?.recycle()
                                copy
                            } catch (_: Exception) {
                                null
                            } finally {
                                try { hb.close() } catch (_: Exception) {}
                            }
                            if (soft != null) {
                                val old = lastShotBmp
                                lastShotBmp = soft.copy(Bitmap.Config.ARGB_8888, false)
                                lastShotTime = System.currentTimeMillis()
                                if (old != null && !old.isRecycled) old.recycle()
                            }
                            if (cont.isActive) cont.resume(soft)
                        }

                        override fun onFailure(errorCode: Int) {
                            val fallback = lastShotBmp?.let {
                                if (!it.isRecycled) it.copy(Bitmap.Config.ARGB_8888, false) else null
                            }
                            if (cont.isActive) cont.resume(fallback)
                        }
                    }
                )
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private suspend fun dispatchAsync(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val ok = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!ok && cont.isActive) cont.resume(false)
        }
}
