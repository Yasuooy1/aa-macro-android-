package com.aamacro.v2

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var settings: MacroSettings
    private lateinit var profileSpinner: Spinner
    private lateinit var statsText: TextView
    private lateinit var permStatusText: TextView
    private lateinit var cbWalkBack: CheckBox
    private lateinit var etWalkMs: EditText
    private lateinit var etLoopDelay: EditText
    private lateinit var etMinGap: EditText
    private lateinit var cbAutoHeal: CheckBox
    private lateinit var etHealThresh: EditText
    private lateinit var cbAutoBuy: CheckBox
    private lateinit var etBuyQty: EditText
    private lateinit var cbDiscord: CheckBox
    private lateinit var cbSecretOnly: CheckBox
    private lateinit var etWebhook: EditText

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            saveUiToSettings()
            val svc = Intent(this, OverlayMacroService::class.java).apply {
                action = OverlayMacroService.ACTION_START
                putExtra(OverlayMacroService.EXTRA_RESULT_CODE, res.resultCode)
                putExtra(OverlayMacroService.EXTRA_RESULT_DATA, res.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc)
            } else {
                startService(svc)
            }
            Toast.makeText(this, "เปิดแถบลอย AA Macro V2 แล้ว! สลับเข้าเกม Roblox ได้เลย", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "ต้องอนุญาตการจับภาพหน้าจอเพื่อตรวจจับปุ่มและ OCR ครับ", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = MacroStorage.loadSettings(this)
        setContentView(buildUi())
        refreshProfileSpinner()
    }

    override fun onResume() {
        super.onResume()
        settings = MacroStorage.loadSettings(this)
        updatePermissionAndStats()
    }

    private fun buildUi(): View {
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 40, 36, 48)
        }
        scroll.addView(root)

        fun title(text: String) {
            root.addView(TextView(this).apply {
                this.text = text
                textSize = 16f
                setPadding(0, 22, 0, 8)
            })
        }

        root.addView(TextView(this).apply {
            text = "AA Macro V2 (Android Touchscreen)"
            textSize = 20f
        })

        permStatusText = TextView(this).apply {
            textSize = 13f
            setPadding(0, 8, 0, 12)
        }
        root.addView(permStatusText)

        // ปุ่มขอสิทธิ์ + เปิดแถบลอย
        root.addView(Button(this).apply {
            text = "1. เปิดสิทธิ์ Accessibility (แตะ/ปัดหน้าจอ)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        })
        root.addView(Button(this).apply {
            text = "2. เปิดสิทธิ์ Overlay (แสดงแถบลอยทับเกม)"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    Toast.makeText(this@MainActivity, "เปิดสิทธิ์ Overlay เรียบร้อยแล้ว", Toast.LENGTH_SHORT).show()
                }
            }
        })
        root.addView(Button(this).apply {
            text = "▶ 3. เปิดแถบลอย & เริ่มใช้งานบน Roblox"
            setOnClickListener { launchOverlayWithCapture() }
        })

        // โปรไฟล์แยกไฟล์
        title("📁 ไฟล์อัดมาโคร (แยกโปรไฟล์)")
        profileSpinner = Spinner(this)
        root.addView(profileSpinner)
        val profBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profBtnRow.addView(Button(this).apply {
            text = "+ สร้างไฟล์ใหม่"
            setOnClickListener { promptNewProfile() }
        })
        profBtnRow.addView(Button(this).apply {
            text = "🗑️ ลบไฟล์นี้"
            setOnClickListener {
                if (MacroStorage.deleteProfile(this@MainActivity, settings.activeProfile)) {
                    val remaining = MacroStorage.listProfiles(this@MainActivity)
                    settings.activeProfile = remaining.first()
                    MacroStorage.saveSettings(this@MainActivity, settings)
                    refreshProfileSpinner()
                }
            }
        })
        root.addView(profBtnRow)

        // ตั้งค่าเดิน & จังหวะเวลา
        title("⚙️ ตั้งค่าเดินถอยหลัง & จังหวะเวลา")
        cbWalkBack = CheckBox(this).apply {
            text = "ลากจอยเดินถอยหลังหลังกด Replay"
            isChecked = settings.useWalkBack
        }
        root.addView(cbWalkBack)

        etWalkMs = addNumberField(root, "ระยะเวลาลากจอยเดินถอยหลัง (ms):", settings.walkBackMs.toString())
        etLoopDelay = addNumberField(root, "รอหลังกด Replay ก่อนเดิน/เริ่มรอบ (วิ):", settings.loopDelaySec.toString())
        etMinGap = addNumberField(root, "เว้นระยะขั้นต่ำระหว่างแตะ (ms):", settings.minTapGapMs.toString())

        // Auto-Heal & Auto-Buy Texture Gum
        title("💊 Auto-Heal & ซื้อ Texture Gum อัตโนมัติ")
        cbAutoHeal = CheckBox(this).apply {
            text = "ฮีลอัตโนมัติ (+25% Max HP) ก่อนกด Next"
            isChecked = settings.useAutoHeal
        }
        root.addView(cbAutoHeal)
        etHealThresh = addNumberField(root, "กดยาเมื่อเลือดลดอย่างน้อย (HP):", settings.healThreshold.toString())

        cbAutoBuy = CheckBox(this).apply {
            text = "ซื้อ Texture Gum อัตโนมัติเมื่อยาหมด"
            isChecked = settings.useAutoBuyGum
        }
        root.addView(cbAutoBuy)
        etBuyQty = addNumberField(root, "จำนวนที่ซื้อต่อครั้ง (1-10 ชิ้น):", settings.buyGumQty.toString())

        // Discord Webhook
        title("🔔 Discord Webhook")
        cbDiscord = CheckBox(this).apply {
            text = "เปิดแจ้งเตือนเข้า Discord"
            isChecked = settings.useDiscord
        }
        root.addView(cbDiscord)
        cbSecretOnly = CheckBox(this).apply {
            text = "ส่งเฉพาะตอนได้ Secret Drop เท่านั้น"
            isChecked = settings.discordSecretOnly
        }
        root.addView(cbSecretOnly)
        etWebhook = EditText(this).apply {
            hint = "วาง Discord Webhook URL ที่นี่"
            setText(settings.discordWebhookUrl)
        }
        root.addView(etWebhook)
        root.addView(Button(this).apply {
            text = "📨 ทดสอบส่งเข้า Discord"
            setOnClickListener {
                saveUiToSettings()
                CoroutineScope(Dispatchers.Main).launch {
                    val res = DiscordNotifier.sendReport(settings, 0, 0, emptyList(), null, forceTest = true)
                    val msg = if (res.isSuccess) "ส่งทดสอบเข้า Discord สำเร็จ!" else "ส่งไม่สำเร็จ: ${res.exceptionOrNull()?.message}"
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                }
            }
        })

        // สถิติ
        title("📊 สถิติสะสม")
        statsText = TextView(this).apply { textSize = 14f }
        root.addView(statsText)
        root.addView(Button(this).apply {
            text = "รีเซ็ตสถิติ"
            setOnClickListener {
                settings.runCount = 0
                settings.totalPumpkins = 0
                settings.totalTickets = 0
                settings.totalPhantomPage = 0
                settings.totalZombiePortal = 0
                MacroStorage.saveSettings(this@MainActivity, settings)
                updatePermissionAndStats()
            }
        })

        root.addView(Button(this).apply {
            text = "💾 บันทึกการตั้งค่าทั้งหมด"
            setOnClickListener {
                saveUiToSettings()
                Toast.makeText(this@MainActivity, "บันทึกการตั้งค่าแล้ว", Toast.LENGTH_SHORT).show()
            }
        })

        return scroll
    }

    private fun addNumberField(parent: LinearLayout, label: String, initial: String): EditText {
        parent.addView(TextView(this).apply { text = label })
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(initial)
        }
        parent.addView(et)
        return et
    }

    private fun refreshProfileSpinner() {
        val list = MacroStorage.listProfiles(this)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, list)
        profileSpinner.adapter = adapter
        val idx = list.indexOf(settings.activeProfile).coerceAtLeast(0)
        profileSpinner.setSelection(idx)
        profileSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                settings.activeProfile = list[pos]
                MacroStorage.saveSettings(this@MainActivity, settings)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun promptNewProfile() {
        val input = EditText(this).apply { hint = "เช่น halloween_solo" }
        AlertDialog.Builder(this)
            .setTitle("สร้างไฟล์อัดมาโครใหม่")
            .setView(input)
            .setPositiveButton("สร้าง") { _, _ ->
                val raw = input.text.toString().trim().replace(Regex("[^a-zA-Z0-9_-]"), "_")
                if (raw.isNotEmpty()) {
                    val fileName = "$raw.json"
                    MacroStorage.saveProfile(this, MacroProfile(fileName))
                    settings.activeProfile = fileName
                    MacroStorage.saveSettings(this, settings)
                    refreshProfileSpinner()
                }
            }
            .setNegativeButton("ยกเลิก", null)
            .show()
    }

    private fun saveUiToSettings() {
        settings.useWalkBack = cbWalkBack.isChecked
        settings.walkBackMs = etWalkMs.text.toString().toLongOrNull() ?: 500L
        settings.loopDelaySec = etLoopDelay.text.toString().toIntOrNull() ?: 3
        settings.minTapGapMs = etMinGap.text.toString().toLongOrNull() ?: 600L
        settings.useAutoHeal = cbAutoHeal.isChecked
        settings.healThreshold = etHealThresh.text.toString().toIntOrNull() ?: 200
        settings.useAutoBuyGum = cbAutoBuy.isChecked
        settings.buyGumQty = etBuyQty.text.toString().toIntOrNull()?.coerceIn(1, 10) ?: 3
        settings.useDiscord = cbDiscord.isChecked
        settings.discordSecretOnly = cbSecretOnly.isChecked
        settings.discordWebhookUrl = etWebhook.text.toString().trim()
        MacroStorage.saveSettings(this, settings)
    }

    private fun updatePermissionAndStats() {
        val accOk = if (MacroAccessibilityService.isEnabled()) "✅ เปิดแล้ว" else "❌ ยังไม่เปิด"
        val ovOk = if (Settings.canDrawOverlays(this)) "✅ เปิดแล้ว" else "❌ ยังไม่เปิด"
        permStatusText.text = "Accessibility: $accOk | Overlay: $ovOk"
        statsText.text = "รอบ: ${settings.runCount} | 🎃 ${settings.totalPumpkins} | 🎫 ${settings.totalTickets}\n" +
            "✨ Phantom Page: ${settings.totalPhantomPage} | Zombified Boss Portal: ${settings.totalZombiePortal}"
    }

    private fun launchOverlayWithCapture() {
        if (!MacroAccessibilityService.isEnabled()) {
            Toast.makeText(this, "กรุณากดข้อ 1 เปิดสิทธิ์ Accessibility ก่อนครับ", Toast.LENGTH_LONG).show()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "กรุณากดข้อ 2 เปิดสิทธิ์ Overlay ก่อนครับ", Toast.LENGTH_LONG).show()
            return
        }
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mgr.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mgr.createScreenCaptureIntent()
        }
        screenCaptureLauncher.launch(intent)
    }
}
