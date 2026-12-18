package com.aamacro.v2

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class TouchStep(
    var x: Float,
    var y: Float,
    var delayMs: Long = 900L,
    var label: String = ""
)

data class MacroProfile(
    var name: String,
    val steps: MutableList<TouchStep> = mutableListOf()
)

data class MacroSettings(
    var activeProfile: String = "default.json",
    var useWalkBack: Boolean = true,
    var walkBackMs: Long = 500L,
    var joyX: Float = 240f,
    var joyY: Float = 820f,
    var loopDelaySec: Int = 3,
    var minTapGapMs: Long = 600L,
    var waitUntilReplay: Boolean = true,
    var useAutoHeal: Boolean = true,
    var healThreshold: Int = 200,
    var useAutoBuyGum: Boolean = true,
    var buyGumQty: Int = 3,
    var useDiscord: Boolean = false,
    var discordSecretOnly: Boolean = true,
    var discordWebhookUrl: String = "",
    var runCount: Int = 0,
    var totalPumpkins: Int = 0,
    var totalTickets: Int = 0,
    var totalPhantomPage: Int = 0,
    var totalZombiePortal: Int = 0
)

object MacroStorage {
    private const val SETTINGS_FILE = "aa_macro_settings.json"
    private const val RECORDS_DIR = "records"

    private fun recordsDir(ctx: Context): File {
        val dir = File(ctx.filesDir, RECORDS_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun loadSettings(ctx: Context): MacroSettings {
        val f = File(ctx.filesDir, SETTINGS_FILE)
        val s = MacroSettings()
        if (!f.exists()) return s
        return try {
            val j = JSONObject(f.readText())
            s.activeProfile = j.optString("activeProfile", s.activeProfile)
            s.useWalkBack = j.optBoolean("useWalkBack", s.useWalkBack)
            s.walkBackMs = j.optLong("walkBackMs", s.walkBackMs)
            s.joyX = j.optDouble("joyX", s.joyX.toDouble()).toFloat()
            s.joyY = j.optDouble("joyY", s.joyY.toDouble()).toFloat()
            s.loopDelaySec = j.optInt("loopDelaySec", s.loopDelaySec)
            s.minTapGapMs = j.optLong("minTapGapMs", s.minTapGapMs)
            s.waitUntilReplay = j.optBoolean("waitUntilReplay", s.waitUntilReplay)
            s.useAutoHeal = j.optBoolean("useAutoHeal", s.useAutoHeal)
            s.healThreshold = j.optInt("healThreshold", s.healThreshold)
            s.useAutoBuyGum = j.optBoolean("useAutoBuyGum", s.useAutoBuyGum)
            s.buyGumQty = j.optInt("buyGumQty", s.buyGumQty)
            s.useDiscord = j.optBoolean("useDiscord", s.useDiscord)
            s.discordSecretOnly = j.optBoolean("discordSecretOnly", s.discordSecretOnly)
            s.discordWebhookUrl = j.optString("discordWebhookUrl", "")
            s.runCount = j.optInt("runCount", 0)
            s.totalPumpkins = j.optInt("totalPumpkins", 0)
            s.totalTickets = j.optInt("totalTickets", 0)
            s.totalPhantomPage = j.optInt("totalPhantomPage", 0)
            s.totalZombiePortal = j.optInt("totalZombiePortal", 0)
            s
        } catch (_: Exception) {
            s
        }
    }

    fun saveSettings(ctx: Context, s: MacroSettings) {
        val j = JSONObject().apply {
            put("activeProfile", s.activeProfile)
            put("useWalkBack", s.useWalkBack)
            put("walkBackMs", s.walkBackMs)
            put("joyX", s.joyX.toDouble())
            put("joyY", s.joyY.toDouble())
            put("loopDelaySec", s.loopDelaySec)
            put("minTapGapMs", s.minTapGapMs)
            put("waitUntilReplay", s.waitUntilReplay)
            put("useAutoHeal", s.useAutoHeal)
            put("healThreshold", s.healThreshold)
            put("useAutoBuyGum", s.useAutoBuyGum)
            put("buyGumQty", s.buyGumQty)
            put("useDiscord", s.useDiscord)
            put("discordSecretOnly", s.discordSecretOnly)
            put("discordWebhookUrl", s.discordWebhookUrl)
            put("runCount", s.runCount)
            put("totalPumpkins", s.totalPumpkins)
            put("totalTickets", s.totalTickets)
            put("totalPhantomPage", s.totalPhantomPage)
            put("totalZombiePortal", s.totalZombiePortal)
        }
        File(ctx.filesDir, SETTINGS_FILE).writeText(j.toString(2))
    }

    fun listProfiles(ctx: Context): List<String> {
        val files = recordsDir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()
        if (files.isEmpty()) {
            saveProfile(ctx, MacroProfile("default.json"))
            return listOf("default.json")
        }
        return files
    }

    fun loadProfile(ctx: Context, fileName: String): MacroProfile {
        val cleanName = if (fileName.endsWith(".json")) fileName else "$fileName.json"
        val f = File(recordsDir(ctx), cleanName)
        val profile = MacroProfile(cleanName)
        if (!f.exists()) return profile
        return try {
            val j = JSONObject(f.readText())
            val arr = j.optJSONArray("steps") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                profile.steps.add(
                    TouchStep(
                        x = obj.getDouble("x").toFloat(),
                        y = obj.getDouble("y").toFloat(),
                        delayMs = obj.optLong("delayMs", 900L),
                        label = obj.optString("label", "")
                    )
                )
            }
            profile
        } catch (_: Exception) {
            profile
        }
    }

    fun saveProfile(ctx: Context, profile: MacroProfile) {
        val cleanName = if (profile.name.endsWith(".json")) profile.name else "${profile.name}.json"
        val arr = JSONArray()
        for (step in profile.steps) {
            arr.put(JSONObject().apply {
                put("x", step.x.toDouble())
                put("y", step.y.toDouble())
                put("delayMs", step.delayMs)
                put("label", step.label)
            })
        }
        val root = JSONObject().apply {
            put("name", cleanName)
            put("steps", arr)
        }
        File(recordsDir(ctx), cleanName).writeText(root.toString(2))
    }

    fun deleteProfile(ctx: Context, fileName: String): Boolean {
        val f = File(recordsDir(ctx), fileName)
        return if (f.exists()) f.delete() else false
    }
}
