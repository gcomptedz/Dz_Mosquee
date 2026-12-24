package com.dz.mosquee

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences("mosquee_clock", Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val lastMs = prefs.getLong("last_known_epoch_ms", 0L)

        val clockRegressed = lastMs > 0L && nowMs < (lastMs - 5 * 60 * 1000L)
        val effectiveMs = if (clockRegressed) lastMs else nowMs
        if (!clockRegressed && nowMs > 1_700_000_000_000L) {
            prefs.edit().putLong("last_known_epoch_ms", nowMs).apply()
        }

        val tz = TimeZone.getTimeZone("Africa/Algiers")
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = tz }

        val dateStr = dateFmt.format(Date(effectiveMs))
        val timeStr = timeFmt.format(Date(effectiveMs))

        val jsonText = assets.open("horaires_blida_1448.json").bufferedReader().use { it.readText() }
        val root = JSONObject(jsonText)
        val days = root.getJSONArray("days")

        var matchedDay: JSONObject? = null
        for (i in 0 until days.length()) {
            val item = days.getJSONObject(i)
            if (item.optString("date") == dateStr) {
                matchedDay = item
                break
            }
        }

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1F1A"))
            setPadding(32, 24, 32, 24)
        }

        fun addText(msg: String, size: Float, color: String, bold: Boolean = false) {
            rootLayout.addView(TextView(this).apply {
                text = msg
                textSize = size
                setTextColor(Color.parseColor(color))
                gravity = Gravity.CENTER_HORIZONTAL
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, 6, 0, 6)
            })
        }

        addText("مسجد البليدة — Mosquée Blida", 28f, "#E6F4EA", true)
        addText("$dateStr   |   $timeStr", 36f, "#A8DAB5", true)

        if (clockRegressed) {
            addText("ALERTE HORLOGE : date TV antérieure détectée — mode secours (dernière date connue)", 18f, "#FAD2CF", true)
        }

        if (matchedDay != null) {
            val hijri = matchedDay.optString("hijri_label", "")
            val times = matchedDay.optJSONObject("blida_adjusted") ?: matchedDay.optJSONObject("base_algiers")
            addText(hijri, 22f, "#FDD663")
            if (times != null) {
                val summary = """
                    Fajr: ${times.optString("fajr")}    |    Chourouq: ${times.optString("chourouq")}    |    Dohr: ${times.optString("dohr")}
                    Asr: ${times.optString("asr")}    |    Maghrib: ${times.optString("maghrib")}    |    Isha: ${times.optString("icha")}
                """.trimIndent()
                addText(summary, 24f, "#FFFFFF", true)
            }
        } else {
            addText("Aucune entrée trouvée dans horaires_blida_1448.json pour $dateStr", 20f, "#FDE293")
        }

        setContentView(ScrollView(this).apply { addView(rootLayout) })
    }
}

