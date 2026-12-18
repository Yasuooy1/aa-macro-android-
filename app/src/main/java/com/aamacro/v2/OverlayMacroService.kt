package com.aamacro.v2

import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.text.InputType
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OverlayMacroService : Service() {

    companion object {
        const val ACTION_START = "com.aamacro.v2.START"
        const val ACTION_STOP = "com.aamacro.v2.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL_ID = "aa_macro_channel"
    }

    private lateinit var wm: WindowManager
    private lateinit var capture: ScreenCaptureHelper
    private lateinit var ocr: OcrDetector
    private lateinit var settings: MacroSettings
    private lateinit var profile: MacroProfile

    private val errorHandler = CoroutineExceptionHandler { _, e ->
        setStatus("⚠️ พักระบบชั่วคราว (${e.javaClass.simpleName})")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + errorHandler)
    private var playJob: Job? = null
    private var isPlaying = false
    private var isRecording = false
    private var recordLastTime = 0L
    private var markersVisible = true
    private var lastTapTime = 0L

    // Overlay views
    private var hudView: View? = null
    private var recordOverlayView: View? = null
    private var hudStatusText: TextView? = null
    private var hudStatsText: TextView? = null
    private var hudDropText: TextView? = null
    private var hudExtraRow: LinearLayout? = null
    private var btnPlayToggle: TextView? = null
    private var btnRecToggle: TextView? = null
    private var btnCollapse: TextView? = null
    private var hudCollapsed = false
    private val markerViews = mutableListOf<View>()
    private var joyView: View? = null
    private var editPopupView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        capture = ScreenCaptureHelper(this)
        ocr = OcrDetector()
        settings = MacroStorage.loadSettings(this)
        profile = MacroStorage.loadProfile(this, settings.activeProfile)
        startForegroundNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        settings = MacroStorage.loadSettings(this)
        profile = MacroStorage.loadProfile(this, settings.activeProfile)

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, -1) ?: -1
        val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode != -1 && resultData != null) {
            try { capture.start(resultCode, resultData) } catch (_: Exception) {}
        }

        if (hudView == null) {
            createFloatingHud()
            rebuildTargetMarkers()
        } else {
            updateHudStats()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val mgr = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "AA Macro V2 Service", NotificationManager.IMPORTANCE_LOW)
            mgr.createNotificationChannel(ch)
        }
        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("AA Macro V2 (Android)")
            .setContentText("แถบลอยมาโครกำลังทำงาน")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(101, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(101, notif)
            }
        } catch (_: Exception) {
            try { startForeground(101, notif) } catch (_: Exception) {}
        }
    }

    private fun overlayParams(x: Int, y: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
    }

    private fun createFloatingHud() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 8, 12, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC111827"))
                cornerRadius = 16f
                setStroke(1, Color.parseColor("#374151"))
            }
        }

        fun makeBtn(label: String, bgHex: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 10f
                setPadding(11, 5, 11, 5)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(bgHex))
                    cornerRadius = 10f
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 5, 0) }
                setOnClickListener { onClick() }
            }
        }

        // แถวบนแบบจิ๋ว: ปุ่มเล่น/หยุด + ปุ่มย่อ/ขยาย + สถิติย่อ
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnPlayToggle = makeBtn("▶", "#16A34A") { togglePlay() }
        btnCollapse = makeBtn("➖", "#374151") { setHudCollapsed(!hudCollapsed) }
        hudStatsText = TextView(this).apply {
            text = formatStatsLine()
            setTextColor(Color.parseColor("#4ADE80"))
            textSize = 9.5f
            setPadding(4, 0, 0, 0)
        }
        topRow.addView(btnPlayToggle)
        topRow.addView(btnCollapse)
        topRow.addView(hudStatsText)
        root.addView(topRow)

        // ส่วนรายละเอียดและปุ่มควบคุมเพิ่มเติม (ซ่อนได้เมื่อกดย่อ ➖ หรือตอนกดเริ่มเล่น)
        val extra = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 4, 0, 0)
        }
        hudStatusText = TextView(this).apply {
            text = "พร้อม (${profile.name})"
            setTextColor(Color.parseColor("#E5E7EB"))
            textSize = 9.5f
        }
        hudDropText = TextView(this).apply {
            text = formatDropLine()
            setTextColor(Color.parseColor("#FBBF24"))
            textSize = 9f
        }
        extra.addView(hudStatusText)
        extra.addView(hudDropText)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 5, 0, 0)
        }
        btnRecToggle = makeBtn("🔴", "#EA580C") { toggleRecord() }
        val btnAdd = makeBtn("＋", "#2563EB") { addNewMarker() }
        val btnJoy = makeBtn("🕹️", "#7C3AED") { toggleJoyMarker() }
        val btnTest = makeBtn("🔍", "#0891B2") { testOcrNow() }
        val btnHide = makeBtn("👁️", "#4B5563") { toggleMarkersVisibility() }
        val btnSave = makeBtn("💾", "#D97706") {
            MacroStorage.saveProfile(this, profile)
            MacroStorage.saveSettings(this, settings)
            Toast.makeText(this, "บันทึก ${profile.name} (${profile.steps.size} จุด)", Toast.LENGTH_SHORT).show()
        }
        val btnClose = makeBtn("✖", "#DC2626") { stopSelf() }

        btnRow.addView(btnRecToggle)
        btnRow.addView(btnAdd)
        btnRow.addView(btnJoy)
        btnRow.addView(btnTest)
        btnRow.addView(btnHide)
        btnRow.addView(btnSave)
        btnRow.addView(btnClose)
        extra.addView(btnRow)
        root.addView(extra)
        hudExtraRow = extra

        val params = overlayParams(16, 20)
        makeDraggable(root, params)
        wm.addView(root, params)
        hudView = root
    }

    private fun setHudCollapsed(collapsed: Boolean) {
        hudCollapsed = collapsed
        hudExtraRow?.visibility = if (collapsed) View.GONE else View.VISIBLE
        btnCollapse?.text = if (collapsed) "➕" else "➖"
    }

    private fun makeDraggable(view: View, params: WindowManager.LayoutParams, onMoved: ((Int, Int) -> Unit)? = null) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        view.setOnTouchListener { v, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) moved = true
                    params.x = initX + dx
                    params.y = initY + dy
                    wm.updateViewLayout(v, params)
                    onMoved?.invoke(params.x, params.y)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }
                else -> false
            }
        }
    }

    private fun addNewMarker() {
        val step = TouchStep(x = 500f + (profile.steps.size * 30 % 300), y = 450f, delayMs = 900L)
        profile.steps.add(step)
        markersVisible = true
        rebuildTargetMarkers()
    }

    private fun toggleJoyMarker() {
        if (joyView != null) {
            try { wm.removeView(joyView) } catch (_: Exception) {}
            joyView = null
            MacroStorage.saveSettings(this, settings)
            return
        }
        val size = 86
        val v = TextView(this).apply {
            text = "🕹️"
            gravity = Gravity.CENTER
            textSize = 18f
            width = size
            height = size
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#AA7C3AED"))
                setStroke(3, Color.WHITE)
            }
        }
        val p = overlayParams((settings.joyX - size / 2).toInt(), (settings.joyY - size / 2).toInt())
        makeDraggable(v, p) { nx, ny ->
            settings.joyX = nx + size / 2f
            settings.joyY = ny + size / 2f
        }
        wm.addView(v, p)
        joyView = v
        Toast.makeText(this, "ลาก 🕹️ ไปวางตรงกลางจอยเดินซ้ายล่าง แล้วกดปุ่ม 🕹️ อีกทีเพื่อซ่อน", Toast.LENGTH_SHORT).show()
    }

    private fun toggleMarkersVisibility() {
        markersVisible = !markersVisible
        rebuildTargetMarkers()
    }

    private fun rebuildTargetMarkers() {
        for (v in markerViews) {
            try { wm.removeView(v) } catch (_: Exception) {}
        }
        markerViews.clear()
        // ถ้าซ่อนจุดอยู่ ไม่ต้องสร้างหน้าต่าง Overlay ทิ้งไว้ (ป้องกัน ColorOS/Android เด้งเมื่ออัดเกิน 10-15 จุด)
        if (!markersVisible) return
        val size = 76
        val maxVisual = 12
        profile.steps.take(maxVisual).forEachIndexed { idx, step ->
            try {
                val tv = TextView(this).apply {
                    text = "${idx + 1}"
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    width = size
                    height = size
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#CC2563EB"))
                        setStroke(3, Color.WHITE)
                    }
                    setOnClickListener { showEditStepDialog(idx) }
                }
                val p = overlayParams((step.x - size / 2).toInt(), (step.y - size / 2).toInt())
                makeDraggable(tv, p) { nx, ny ->
                    step.x = nx + size / 2f
                    step.y = ny + size / 2f
                }
                wm.addView(tv, p)
                markerViews.add(tv)
            } catch (_: Exception) {
                return
            }
        }
    }

    private fun dismissEditPopup() {
        editPopupView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        editPopupView = null
    }

    private fun showEditStepDialog(index: Int) {
        if (index !in profile.steps.indices) return
        dismissEditPopup()
        try {
            val step = profile.steps[index]
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(20, 16, 20, 16)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#EE111827"))
                    cornerRadius = 18f
                    setStroke(2, Color.parseColor("#60A5FA"))
                }
            }
            val titleTv = TextView(this).apply {
                text = "จุดที่ ${index + 1} | เวลารอ: ${step.delayMs} ms"
                setTextColor(Color.WHITE)
                textSize = 12f
                setPadding(0, 0, 0, 10)
            }
            card.addView(titleTv)

            fun popBtn(label: String, bgHex: String, onClick: () -> Unit): TextView {
                return TextView(this).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    setPadding(14, 8, 14, 8)
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor(bgHex))
                        cornerRadius = 10f
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 0, 8, 0) }
                    setOnClickListener { onClick() }
                }
            }

            val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row1.addView(popBtn("-200ms", "#374151") {
                if (index in profile.steps.indices) {
                    profile.steps[index].delayMs = (profile.steps[index].delayMs - 200L).coerceAtLeast(250L)
                    titleTv.text = "จุดที่ ${index + 1} | เวลารอ: ${profile.steps[index].delayMs} ms"
                    MacroStorage.saveProfile(this, profile)
                }
            })
            row1.addView(popBtn("+200ms", "#374151") {
                if (index in profile.steps.indices) {
                    profile.steps[index].delayMs = (profile.steps[index].delayMs + 200L).coerceAtMost(30000L)
                    titleTv.text = "จุดที่ ${index + 1} | เวลารอ: ${profile.steps[index].delayMs} ms"
                    MacroStorage.saveProfile(this, profile)
                }
            })
            card.addView(row1)

            val row2 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 10, 0, 0)
            }
            row2.addView(popBtn("🗑️ ลบจุดนี้", "#DC2626") {
                if (index in profile.steps.indices) {
                    profile.steps.removeAt(index)
                    MacroStorage.saveProfile(this, profile)
                }
                dismissEditPopup()
                rebuildTargetMarkers()
                setStatus("ลบจุดแล้ว (เหลือ ${profile.steps.size} จุด)")
            })
            row2.addView(popBtn("🧹 ล้างทั้งหมด", "#991B1B") {
                profile.steps.clear()
                MacroStorage.saveProfile(this, profile)
                dismissEditPopup()
                rebuildTargetMarkers()
                setStatus("ล้างจุดทั้งหมดแล้ว")
            })
            row2.addView(popBtn("✖ ปิด", "#4B5563") { dismissEditPopup() })
            card.addView(row2)

            val p = overlayParams(120, 140)
            wm.addView(card, p)
            editPopupView = card
        } catch (_: Exception) {
            dismissEditPopup()
        }
    }

    private fun toggleRecord() {
        if (isPlaying) {
            Toast.makeText(this, "กรุณากดหยุดเล่นก่อนอัดครับ", Toast.LENGTH_SHORT).show()
            return
        }
        if (!MacroAccessibilityService.isEnabled()) {
            Toast.makeText(this, "กรุณาเปิดสิทธิ์ Accessibility ก่อนอัดครับ", Toast.LENGTH_LONG).show()
            return
        }
        if (!isRecording) {
            isRecording = true
            dismissEditPopup()
            profile.steps.clear()
            recordLastTime = System.currentTimeMillis()
            markersVisible = false
            rebuildTargetMarkers()

            // กางแผ่นใสทับหน้าจอเพื่อจับพิกัดนิ้ว แล้วส่งแตะทะลุลงเกม Roblox ให้ทันที
            val recParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            val recView = View(this).apply {
                setBackgroundColor(Color.parseColor("#0DFFFFFF"))
                setOnTouchListener { v, ev ->
                    if (ev.action == MotionEvent.ACTION_DOWN && isRecording) {
                        val tx = ev.rawX
                        val ty = ev.rawY
                        val now = System.currentTimeMillis()
                        val waitMs = (now - recordLastTime).coerceAtLeast(300L)
                        recordLastTime = now
                        profile.steps.add(TouchStep(x = tx, y = ty, delayMs = waitMs))
                        setStatus("🔴 กำลังอัด... (${profile.steps.size} จุด)")

                        // ปิดรับสัมผัสแผ่นใสชั่วคราวแล้วส่งแตะทะลุลงเกม Roblox จริง
                        scope.launch {
                            try {
                                recParams.flags = recParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                wm.updateViewLayout(v, recParams)
                                delay(25L)
                                MacroAccessibilityService.instance?.performTap(tx, ty, 50L)
                                delay(90L)
                                if (isRecording && recordOverlayView != null) {
                                    recParams.flags = recParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                                    wm.updateViewLayout(v, recParams)
                                }
                            } catch (_: Exception) {}
                        }
                    }
                    true
                }
            }
            wm.addView(recView, recParams)
            recordOverlayView = recView

            // ยกแถบ HUD ขึ้นมาอยู่บนสุดเหนือแผ่นอัด จะได้กดปุ่ม '⏹ หยุดอัด' ได้ตลอด
            hudView?.let { hud ->
                val hp = hud.layoutParams as WindowManager.LayoutParams
                try { wm.removeView(hud) } catch (_: Exception) {}
                wm.addView(hud, hp)
            }

            btnRecToggle?.text = "⏹"
            (btnRecToggle?.background as? GradientDrawable)?.setColor(Color.parseColor("#DC2626"))
            setStatus("🔴 กำลังอัดสด... แตะวางตัวในเกมได้เลย!")
        } else {
            isRecording = false
            recordOverlayView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            recordOverlayView = null
            try { MacroStorage.saveProfile(this, profile) } catch (_: Exception) {}
            markersVisible = false
            rebuildTargetMarkers()
            btnRecToggle?.text = "🔴"
            (btnRecToggle?.background as? GradientDrawable)?.setColor(Color.parseColor("#EA580C"))
            setStatus("บันทึก ${profile.steps.size} จุดแล้ว! กด ▶ ได้เลย")
            Toast.makeText(this, "อัดเสร็จแล้ว ${profile.steps.size} จุด!", Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePlay() {
        if (isRecording) toggleRecord()
        if (isPlaying) {
            isPlaying = false
            playJob?.cancel()
            playJob = null
            btnPlayToggle?.text = "▶"
            (btnPlayToggle?.background as? GradientDrawable)?.setColor(Color.parseColor("#16A34A"))
            setHudCollapsed(false)
            setStatus("หยุดทำงาน")
            return
        }
        if (!MacroAccessibilityService.isEnabled()) {
            Toast.makeText(this, "กรุณาเปิดสิทธิ์ Accessibility ก่อนครับ", Toast.LENGTH_LONG).show()
            return
        }
        // ซ่อนเป้าลอยและย่อแถบ HUD เป็นแถบจิ๋วอัตโนมัติตอนเริ่มเล่น ไม่ให้บังจอเกม
        markersVisible = false
        for (v in markerViews) v.visibility = View.GONE
        joyView?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
            joyView = null
        }
        MacroStorage.saveProfile(this, profile)
        MacroStorage.saveSettings(this, settings)

        isPlaying = true
        btnPlayToggle?.text = "⏹"
        (btnPlayToggle?.background as? GradientDrawable)?.setColor(Color.parseColor("#DC2626"))
        setHudCollapsed(true)
        setStatus("กำลังฟาร์ม AFK...")
        playJob = scope.launch { runAfkLoop() }
    }

    private fun setStatus(text: String) {
        scope.launch(Dispatchers.Main) { hudStatusText?.text = text }
    }

    private fun updateHudStats() {
        scope.launch(Dispatchers.Main) {
            hudStatsText?.text = formatStatsLine()
            hudDropText?.text = formatDropLine()
        }
    }

    private fun formatStatsLine(): String =
        "รอบ: ${settings.runCount} | 🎃 ${settings.totalPumpkins} | 🎫 ${settings.totalTickets}"

    private fun formatDropLine(): String =
        "✨ Page: ${settings.totalPhantomPage} | Portal: ${settings.totalZombiePortal}"

    private suspend fun safeTap(x: Float, y: Float) {
        val acc = MacroAccessibilityService.instance ?: return
        val now = System.currentTimeMillis()
        val gap = now - lastTapTime
        if (lastTapTime > 0 && gap < settings.minTapGapMs) {
            delay(settings.minTapGapMs - gap)
        }
        lastTapTime = System.currentTimeMillis()
        acc.performTap(x, y, 55L)
    }

    /** แปลงพิกัดจากภาพที่ย่อ 50% กลับเป็นพิกัดหน้าจอจริงแล้วแตะ */
    private suspend fun safeTapFromBmp(bx: Float, by: Float, bmpW: Int, bmpH: Int) {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val sx = if (bmpW > 0) metrics.widthPixels.toFloat() / bmpW.toFloat() else 1f
        val sy = if (bmpH > 0) metrics.heightPixels.toFloat() / bmpH.toFloat() else 1f
        safeTap(bx * sx, by * sy)
    }

    /** จับภาพหน้าจอเกม (รองรับทั้ง MediaProjection และสลับไปใช้ Accessibility Screenshot บน Roblox อัตโนมัติ) */
    private suspend fun grabScreen(): Bitmap? {
        val mp = withContext(Dispatchers.Default) {
            capture.captureBitmap()
        }
        if (mp != null) return mp
        return MacroAccessibilityService.instance?.takeScreenshotBitmap()
    }

    private fun testOcrNow() {
        scope.launch {
            setStatus("🔍 กำลังสแกนหน้าจอ...")
            val bmp = grabScreen()
            if (bmp == null) {
                setStatus("❌ จับภาพจอไม่ได้ (ปิด-เปิดสิทธิ์ Accessibility ใหม่ 1 รอบ)")
                return@launch
            }
            val words = ocr.recognizeWords(bmp)
            val found = mutableListOf<String>()
            for (btn in listOf("yes", "start", "next", "replay")) {
                if (ocr.findColoredButton(bmp, words, btn) != null) found.add(btn.uppercase())
            }
            val hp = ocr.findHp(words)
            val sizeTxt = "${bmp.width}x${bmp.height}"
            bmp.recycle()
            val foundTxt = if (found.isEmpty()) "ไม่พบปุ่ม" else found.joinToString(",")
            val hpTxt = hp?.let { " | HP ${it.current}/${it.max}" } ?: ""
            setStatus("🔍 $sizeTxt | เจอ: $foundTxt$hpTxt")
        }
    }

    private suspend fun walkBackwardJoystick() {
        if (!settings.useWalkBack) return
        val acc = MacroAccessibilityService.instance ?: return
        setStatus("เดินถอยหลัง (ลากจอยค้าง)...")
        acc.performJoystickHold(
            settings.joyX,
            settings.joyY,
            0f,
            180f,
            settings.walkBackMs.coerceIn(150L, 2000L)
        )
        delay(250L)
    }

    private suspend fun checkAndClickStart(): Boolean {
        val bmp = grabScreen() ?: return false
        val bw = bmp.width
        val bh = bmp.height
        return try {
            val words = ocr.recognizeWords(bmp)
            val yesPt = ocr.findColoredButton(bmp, words, "yes")
            if (yesPt != null) {
                setStatus("กดปุ่ม Yes...")
                safeTapFromBmp(yesPt.x, yesPt.y, bw, bh)
                val endWait = System.currentTimeMillis() + 4000L
                while (System.currentTimeMillis() < endWait && isPlaying) {
                    delay(450L)
                    val bmp2 = grabScreen() ?: continue
                    val bw2 = bmp2.width
                    val bh2 = bmp2.height
                    val w2 = ocr.recognizeWords(bmp2)
                    val startPt = ocr.findColoredButton(bmp2, w2, "start")
                    bmp2.recycle()
                    if (startPt != null) {
                        setStatus("กดปุ่ม Start!")
                        safeTapFromBmp(startPt.x, startPt.y, bw2, bh2)
                        delay(500L)
                        return true
                    }
                }
                return true
            }
            val startPt = ocr.findColoredButton(bmp, words, "start")
            if (startPt != null) {
                setStatus("กดปุ่ม Start!")
                safeTapFromBmp(startPt.x, startPt.y, bw, bh)
                delay(500L)
                return true
            }
            false
        } finally {
            bmp.recycle()
        }
    }

    private suspend fun autoBuyTextureGum(): Boolean {
        if (!settings.useAutoBuyGum) return false
        val bmp = grabScreen() ?: return false
        val bw1 = bmp.width
        val bh1 = bmp.height
        val words = ocr.recognizeWords(bmp)
        val buyGum = words.firstOrNull {
            it.box.left < bw1 * 0.30 && (it.text.lowercase().contains("gum") || it.text.lowercase().contains("buy"))
        }
        val shopBtn = words.firstOrNull {
            it.box.left < bw1 * 0.30 && (it.text.lowercase().contains("stadium") || it.text.lowercase().contains("shop"))
        }
        bmp.recycle()

        val openWord = buyGum ?: shopBtn ?: return false
        val closeWord = shopBtn ?: buyGum
        val openedViaBuyGum = buyGum != null

        setStatus("ยาหมด! เปิดร้านซื้อ Texture Gum...")
        safeTapFromBmp(openWord.box.centerX().toFloat(), openWord.box.centerY().toFloat(), bw1, bh1)
        delay(950L)

        if (!openedViaBuyGum) {
            val b2 = grabScreen()
            if (b2 != null) {
                val bw2 = b2.width
                val bh2 = b2.height
                val w2 = ocr.recognizeWords(b2)
                val upTab = w2.filter { it.text.lowercase().replace(Regex("[^a-z]"), "") == "upgrades" }
                    .maxByOrNull { it.box.top }
                b2.recycle()
                if (upTab != null) {
                    safeTapFromBmp(upTab.box.centerX().toFloat(), upTab.box.centerY().toFloat(), bw2, bh2)
                    delay(700L)
                }
            }
        }

        // หาการ์ด Texture Gum ในพื้นที่ร้านค้ากลางจอ
        val b3 = grabScreen() ?: return false
        val bw3 = b3.width
        val bh3 = b3.height
        val w3 = ocr.recognizeWords(b3)
        val gumCard = w3.firstOrNull {
            it.box.centerX() in (bw3 * 0.22).toInt()..(bw3 * 0.80).toInt() &&
                (it.text.lowercase().contains("texture") || it.text.lowercase().contains("gum"))
        }
        b3.recycle()

        var bought = false
        if (gumCard != null) {
            safeTapFromBmp(gumCard.box.centerX().toFloat(), (gumCard.box.top - bh3 * 0.04f).coerceAtLeast(10f), bw3, bh3)
            delay(650L)

            val b4 = grabScreen()
            if (b4 != null) {
                val bw4 = b4.width
                val bh4 = b4.height
                val w4 = ocr.recognizeWords(b4)
                val buyBtns = w4.filter {
                    it.box.centerX() > bw4 * 0.25 &&
                        it.text.lowercase().replace(Regex("[^a-z]"), "") == "buy"
                }.sortedBy { it.box.top }
                b4.recycle()
                if (buyBtns.isNotEmpty()) {
                    val qty = settings.buyGumQty.coerceIn(1, 10)
                    if (qty >= 10 && buyBtns.size >= 2) {
                        val btn = buyBtns.last()
                        setStatus("กด Buy 10 Texture Gum...")
                        safeTapFromBmp(btn.box.centerX().toFloat(), btn.box.centerY().toFloat(), bw4, bh4)
                        delay(600L)
                        bought = true
                    } else {
                        val btn = buyBtns.first()
                        for (i in 1..qty) {
                            if (!isPlaying) break
                            setStatus("กด Buy Texture Gum ($i/$qty)...")
                            safeTapFromBmp(btn.box.centerX().toFloat(), btn.box.centerY().toFloat(), bw4, bh4)
                            delay(550L)
                            bought = true
                        }
                    }
                }
            }
        }

        if (closeWord != null && isPlaying) {
            safeTapFromBmp(closeWord.box.centerX().toFloat(), closeWord.box.centerY().toFloat(), bw1, bh1)
            delay(700L)
        }
        return bought
    }

    private suspend fun handleEndScreenIfVisible(): Boolean {
        val bmp = grabScreen() ?: return false
        val bw = bmp.width
        val bh = bmp.height
        val words = ocr.recognizeWords(bmp)
        val nextPt = ocr.findColoredButton(bmp, words, "next")
        val replayPt = ocr.findColoredButton(bmp, words, "replay")

        if (nextPt != null) {
            // 1) Auto-Heal (+25% Max HP) ก่อนกด Next
            if (settings.useAutoHeal) {
                val hp = ocr.findHp(words)
                if (hp != null && (hp.max - hp.current) >= settings.healThreshold) {
                    val healPerClick = (hp.max / 4).coerceAtLeast(200)
                    val clicks = ((hp.max - hp.current) / healPerClick).coerceIn(1, 4)
                    val hx = hp.box.right + bw * 0.025f
                    val hy = hp.box.centerY().toFloat()
                    var boughtTried = false
                    var i = 0
                    while (i < clicks && isPlaying) {
                        setStatus("กดยาฮีล (${i + 1}/$clicks) | HP ${hp.current}/${hp.max}")
                        safeTapFromBmp(hx, hy, bw, bh)
                        delay(600L)
                        if (i == 0 && !boughtTried && settings.useAutoBuyGum) {
                            val checkBmp = grabScreen()
                            val afterHp = checkBmp?.let { ocr.findHp(ocr.recognizeWords(it)) }
                            checkBmp?.recycle()
                            if (afterHp != null && afterHp.current <= hp.current) {
                                boughtTried = true
                                if (autoBuyTextureGum()) continue else break
                            }
                        }
                        i++
                    }
                }
            }

            // 2) อ่านฟักทอง + ตั๋วก่อนกด Next
            val rewards = ocr.parseRewards(words, nextPt.y, bh)
            bmp.recycle()

            setStatus("กด Next...")
            safeTapFromBmp(nextPt.x, nextPt.y, bw, bh)
            delay(1800L)

            // 3) สแกน Secret Drop ครบทุกป๊อปอัพ (1-5 ชิ้น) และถ้าเจอ Replay ให้กดทันที
            val secretDrops = mutableListOf<String>()
            var dropShot: Bitmap? = null
            for (attempt in 0 until 5) {
                if (!isPlaying) break
                val b = grabScreen() ?: break
                val rbw = b.width
                val rbh = b.height
                val w = ocr.recognizeWords(b)
                val rep = ocr.findColoredButton(b, w, "replay")
                if (rep != null) {
                    b.recycle()
                    recordRoundAndNotify(rewards, secretDrops, dropShot)
                    dropShot?.recycle()
                    setStatus("กด Replay!")
                    safeTapFromBmp(rep.x, rep.y, rbw, rbh)
                    return true
                }
                val found = ocr.detectSecretDrops(b, w)
                if (found.isNotEmpty()) {
                    for (d in found) if (d !in secretDrops) secretDrops.add(d)
                    if (dropShot == null) dropShot = b.copy(Bitmap.Config.ARGB_8888, false)
                }
                b.recycle()
                safeTapFromBmp(nextPt.x, (nextPt.y - bh * 0.10f).coerceAtLeast(30f), bw, bh)
                delay(550L)
            }

            // 4) กด Replay
            val waitEnd = System.currentTimeMillis() + 3000L
            while (System.currentTimeMillis() < waitEnd && isPlaying) {
                val b = grabScreen()
                if (b != null) {
                    val rbw = b.width
                    val rbh = b.height
                    val w = ocr.recognizeWords(b)
                    val rep = ocr.findColoredButton(b, w, "replay")
                    b.recycle()
                    if (rep != null) {
                        recordRoundAndNotify(rewards, secretDrops, dropShot)
                        dropShot?.recycle()
                        setStatus("กด Replay!")
                        safeTapFromBmp(rep.x, rep.y, rbw, rbh)
                        return true
                    }
                }
                delay(400L)
            }
            dropShot?.recycle()
            return false
        }

        if (replayPt != null) {
            bmp.recycle()
            recordRoundAndNotify(RewardInfo(0, 0), emptyList(), null)
            setStatus("เจอปุ่ม Replay — กดทันที!")
            safeTapFromBmp(replayPt.x, replayPt.y, bw, bh)
            return true
        }

        bmp.recycle()
        return false
    }

    private fun recordRoundAndNotify(rewards: RewardInfo, secretDrops: List<String>, dropShot: Bitmap?) {
        settings.runCount += 1
        settings.totalPumpkins += rewards.pumpkins
        settings.totalTickets += rewards.tickets
        if ("Phantom Page" in secretDrops) settings.totalPhantomPage += 1
        if ("Zombified Boss Portal" in secretDrops) settings.totalZombiePortal += 1
        MacroStorage.saveSettings(this, settings)
        updateHudStats()

        val shotCopy = dropShot?.copy(Bitmap.Config.ARGB_8888, false)
        scope.launch {
            DiscordNotifier.sendReport(settings, rewards.pumpkins, rewards.tickets, secretDrops, shotCopy)
            shotCopy?.recycle()
        }
    }

    private suspend fun runAfkLoop() {
        var justReplayed = false
        var macroDoneThisRound = false
        while (scope.isActive && isPlaying) {
            try {
                if (justReplayed) {
                    delay(settings.loopDelaySec.coerceAtLeast(1) * 1000L)
                    if (!isPlaying) break
                    walkBackwardJoystick()
                    setStatus("รอกด Yes / Start รอบใหม่...")
                    val startLimit = System.currentTimeMillis() + 60_000L
                    while (System.currentTimeMillis() < startLimit && isPlaying) {
                        if (checkAndClickStart()) break
                        delay(550L)
                    }
                    justReplayed = false
                    macroDoneThisRound = false
                } else if (!macroDoneThisRound) {
                    if (handleEndScreenIfVisible()) {
                        justReplayed = true
                        macroDoneThisRound = false
                        continue
                    }
                    checkAndClickStart()
                }

                if (!macroDoneThisRound) {
                    var replayedEarly = false
                    var lastCheck = System.currentTimeMillis()
                    for ((idx, step) in profile.steps.withIndex()) {
                        if (!isPlaying) break
                        val waitEnd = System.currentTimeMillis() + step.delayMs
                        while (System.currentTimeMillis() < waitEnd && isPlaying) {
                            if (System.currentTimeMillis() - lastCheck >= 4000L) {
                                lastCheck = System.currentTimeMillis()
                                if (handleEndScreenIfVisible()) {
                                    replayedEarly = true
                                    break
                                }
                            }
                            delay(120L)
                        }
                        if (replayedEarly || !isPlaying) break
                        setStatus("AFK (จุด ${idx + 1}/${profile.steps.size})")
                        safeTap(step.x, step.y)
                    }

                    if (replayedEarly) {
                        justReplayed = true
                        macroDoneThisRound = false
                        continue
                    }
                    macroDoneThisRound = true
                }

                // เล่นครบ 1 รอบแล้ว รอจนกว่าจะจบด่านและกด Replay จริง (แม้เกิดเออเร่อกู้คืนก็จะไม่วนซ้ำกลางด่านเด็ดขาด)
                setStatus("เล่นครบแล้ว — รอจบด่าน / กด Replay...")
                while (isPlaying) {
                    if (handleEndScreenIfVisible()) {
                        justReplayed = true
                        macroDoneThisRound = false
                        break
                    }
                    delay(2000L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setStatus("⚠️ กู้คืนอัตโนมัติ (${e.javaClass.simpleName})")
                delay(1500L)
            }
        }
    }

    override fun onDestroy() {
        isPlaying = false
        isRecording = false
        playJob?.cancel()
        scope.cancel()
        capture.stop()
        ocr.close()
        dismissEditPopup()
        recordOverlayView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        hudView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        joyView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        for (v in markerViews) try { wm.removeView(v) } catch (_: Exception) {}
        super.onDestroy()
    }
}
