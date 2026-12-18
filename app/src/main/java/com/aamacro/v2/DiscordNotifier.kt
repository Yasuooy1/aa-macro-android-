package com.aamacro.v2

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object DiscordNotifier {

    suspend fun sendReport(
        settings: MacroSettings,
        gainPumpkins: Int,
        gainTickets: Int,
        secretDrops: List<String>,
        screenshot: Bitmap? = null,
        forceTest: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val urlStr = settings.discordWebhookUrl.trim()
            if (!urlStr.startsWith("http")) return@withContext Result.failure(IllegalArgumentException("Webhook URL ไม่ถูกต้อง"))
            val hasSecret = secretDrops.isNotEmpty()
            if (!forceTest) {
                if (!settings.useDiscord) return@withContext Result.success(Unit)
                if (settings.discordSecretOnly && !hasSecret) return@withContext Result.success(Unit)
            }

            val embed = if (forceTest) {
                JSONObject().apply {
                    put("title", "✅ เชื่อมต่อ AA Macro V2 (Android) สำเร็จ!")
                    put(
                        "description",
                        "รอบ: ${settings.runCount} | 🎃 ${settings.totalPumpkins} | 🎫 ${settings.totalTickets}\n" +
                            "✨ Phantom Page: ${settings.totalPhantomPage} | Zombified Boss Portal: ${settings.totalZombiePortal}"
                    )
                    put("color", 0x0D6EFD)
                }
            } else {
                val fields = JSONArray().apply {
                    if (hasSecret) {
                        put(JSONObject().apply {
                            put("name", "🔥 ดรอปรอบนี้!")
                            put("value", secretDrops.joinToString(", "))
                            put("inline", false)
                        })
                    }
                    put(JSONObject().apply {
                        put("name", "🎃 ฟักทอง")
                        put("value", "+$gainPumpkins (สะสม **${settings.totalPumpkins}**)")
                        put("inline", true)
                    })
                    put(JSONObject().apply {
                        put("name", "🎫 ตั๋ว")
                        put("value", "+$gainTickets (สะสม **${settings.totalTickets}**)")
                        put("inline", true)
                    })
                    put(JSONObject().apply {
                        put("name", "✨ Secret Drop สะสม")
                        put(
                            "value",
                            "Phantom Page: **${settings.totalPhantomPage}**\nZombified Boss Portal: **${settings.totalZombiePortal}**"
                        )
                        put("inline", false)
                    })
                }
                JSONObject().apply {
                    put("title", if (hasSecret) "🌟 SECRET DROP FOUND!! (Android)" else "🎃 จบรอบที่ ${settings.runCount} (Android)")
                    put("color", if (hasSecret) 0xFFD700 else 0x28A745)
                    put("fields", fields)
                    if (hasSecret && screenshot != null) {
                        put("image", JSONObject().put("url", "attachment://drop.png"))
                    }
                }
            }

            val payload = JSONObject().put("embeds", JSONArray().put(embed)).toString()
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "AAMacroV2-Android/2.0")
            }

            if (hasSecret && screenshot != null && !forceTest) {
                val boundary = "----AAMacroAndroid${UUID.randomUUID().toString().replace("-", "")}"
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                val pngOut = ByteArrayOutputStream()
                screenshot.compress(Bitmap.CompressFormat.PNG, 90, pngOut)
                val imgBytes = pngOut.toByteArray()

                conn.outputStream.use { os ->
                    os.write("--$boundary\r\nContent-Disposition: form-data; name=\"payload_json\"\r\nContent-Type: application/json\r\n\r\n$payload\r\n".toByteArray())
                    os.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"drop.png\"\r\nContent-Type: image/png\r\n\r\n".toByteArray())
                    os.write(imgBytes)
                    os.write("\r\n--$boundary--\r\n".toByteArray())
                }
            } else {
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }

            val code = conn.responseCode
            conn.disconnect()
            if (code in 200..299) Result.success(Unit)
            else Result.failure(IllegalStateException("HTTP $code"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
