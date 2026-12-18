package com.aamacro.v2

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class OcrWord(val text: String, val box: Rect)
data class HpInfo(val current: Int, val max: Int, val box: Rect)
data class RewardInfo(val pumpkins: Int, val tickets: Int)

class OcrDetector {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognizeWords(bitmap: Bitmap): List<OcrWord> =
        suspendCancellableCoroutine { cont ->
            val img = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(img)
                .addOnSuccessListener { result ->
                    val list = mutableListOf<OcrWord>()
                    for (block in result.textBlocks) {
                        for (line in block.lines) {
                            for (el in line.elements) {
                                val b = el.boundingBox ?: continue
                                list.add(OcrWord(el.text, b))
                            }
                        }
                    }
                    if (cont.isActive) cont.resume(list)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }

    /** หาปุ่ม Yes / Start / Next / Replay พร้อมตรวจสีพื้นปุ่มเพื่อกันกดโดนข้อความในแชต */
    fun findColoredButton(bitmap: Bitmap, words: List<OcrWord>, target: String): PointF? {
        val wanted = target.lowercase()
        val bw = bitmap.width
        val bh = bitmap.height
        for (w in words) {
            val clean = w.text.lowercase().replace(Regex("[^a-z]"), "")
            if (clean != wanted) continue
            val r = w.box
            val cx = r.centerX().coerceIn(0, bw - 1)
            val cy = r.centerY().coerceIn(0, bh - 1)
            val samples = listOf(
                Pair((r.left - 4).coerceIn(0, bw - 1), cy),
                Pair((r.left - 10).coerceIn(0, bw - 1), cy),
                Pair((r.right + 4).coerceIn(0, bw - 1), cy),
                Pair((r.right + 10).coerceIn(0, bw - 1), cy),
                Pair(cx, (r.top - 4).coerceIn(0, bh - 1)),
                Pair(cx, (r.top - 10).coerceIn(0, bh - 1)),
                Pair(cx, (r.bottom + 4).coerceIn(0, bh - 1)),
                Pair(cx, (r.bottom + 10).coerceIn(0, bh - 1)),
                Pair((r.left + 2).coerceIn(0, bw - 1), (r.top + 2).coerceIn(0, bh - 1)),
                Pair((r.right - 2).coerceIn(0, bw - 1), (r.bottom - 2).coerceIn(0, bh - 1))
            )
            for ((sx, sy) in samples) {
                val px = bitmap.getPixel(sx, sy)
                val red = Color.red(px)
                val green = Color.green(px)
                val blue = Color.blue(px)
                val match = when (wanted) {
                    "yes", "start", "next" -> green > 105 && green > red + 15 && green > blue + 15
                    "replay" -> red > 140 && green > 80 && (red - blue) > 45 && (green - blue) > 15
                    else -> true
                }
                if (match) return PointF(cx.toFloat(), cy.toFloat())
            }
        }
        return null
    }

    /** อ่านค่า HP รูปแบบ cur/max (รองรับลูกน้ำ เช่น 750/1,200) */
    fun findHp(words: List<OcrWord>): HpInfo? {
        val regex = Regex("^(\\d+)\\s*/\\s*(\\d+)$")
        for (w in words) {
            val clean = w.text.trim().replace(",", "")
            val m = regex.matchEntire(clean) ?: continue
            val cur = m.groupValues[1].toIntOrNull() ?: continue
            val max = m.groupValues[2].toIntOrNull() ?: continue
            if (max >= 200 && cur in 0..max) {
                return HpInfo(cur, max, w.box)
            }
        }
        return null
    }

    /** อ่านฟักทองและตั๋วจากแถวรางวัลเหนือปุ่ม Next (ข้าม +XP) */
    fun parseRewards(words: List<OcrWord>, nextCenterY: Float, bmpHeight: Int = 1080): RewardInfo {
        val bandTop = nextCenterY - (bmpHeight * 0.22f)
        val bandBot = nextCenterY - (bmpHeight * 0.02f)
        val band = words
            .filter { it.box.centerY().toFloat() in bandTop..bandBot }
            .sortedBy { it.box.left }
        val nums = mutableListOf<Int>()
        for (i in band.indices) {
            val t = band[i].text.trim()
            if (t.uppercase().contains("XP")) continue
            if (i + 1 < band.size && band[i + 1].text.uppercase().contains("XP")) continue
            val m = Regex("\\+?(\\d+)").find(t) ?: continue
            val v = m.groupValues[1].toIntOrNull() ?: continue
            if (v > 0) nums.add(v)
        }
        val pumpkins = nums.getOrNull(0) ?: 0
        val tickets = nums.getOrNull(1) ?: 0
        return RewardInfo(pumpkins, tickets)
    }

    /** สแกนเฉพาะกลางจอเกมหา Secret Drop (Phantom Page / Zombified Boss Portal) */
    fun detectSecretDrops(bitmap: Bitmap, words: List<OcrWord>): List<String> {
        val x1 = (bitmap.width * 0.22f).toInt()
        val x2 = (bitmap.width * 0.78f).toInt()
        val y1 = (bitmap.height * 0.20f).toInt()
        val y2 = (bitmap.height * 0.80f).toInt()

        val centerText = words
            .filter { it.box.centerX() in x1..x2 && it.box.centerY() in y1..y2 }
            .joinToString(" ") { it.text.lowercase() }

        if (listOf("secret drop", "aa macro", "victory", "defeat", "floor cleared").any { centerText.contains(it) }) {
            return emptyList()
        }
        val drops = mutableListOf<String>()
        if (centerText.contains("phantom page")) drops.add("Phantom Page")
        if (centerText.contains("zombified boss") || centerText.contains("boss portal")) {
            drops.add("Zombified Boss Portal")
        }
        return drops
    }

    fun close() {
        recognizer.close()
    }
}
