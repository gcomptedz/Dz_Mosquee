package com.dz.mosquee

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.widget.FrameLayout
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class BackgroundManager(
    private val ctx: Context,
    private val prefsRepo: PrefsRepository,
    private val scheduleRepo: ScheduleRepository,
    private val rootFrame: FrameLayout
) {
    fun hijriOccasionKey(day: JSONObject?): String {
        if (day == null) return "default"
        val month = day.optInt("hijri_month", 0)
        val hDay = day.optInt("hijri_day", 0)
        return when {
            month == 9 -> "ramadan"
            month == 10 && hDay == 1 -> "eid_fitr"
            month == 12 && hDay in 10..13 -> "eid_adha"
            month == 1 && hDay == 10 -> "achoura"
            month == 3 && hDay == 12 -> "mawlid"
            month == 1 && hDay == 1 -> "new_hijri_year"
            else -> "default"
        }
    }

    fun dayPeriodKey(hour: Int): String = when (hour) {
        in 4..6 -> "fajr"
        in 7..11 -> "morning"
        in 12..15 -> "dhuhr"
        in 16..17 -> "asr"
        in 18..19 -> "maghrib"
        else -> "night"
    }

    private fun assetsHas(path: String): Boolean =
        try { ctx.assets.open(path).use { true } } catch (_: Exception) { false }

    fun loadLogoBitmap(filename: String): Bitmap? {
        val cached = File(prefsRepo.logosDir(), filename)
        if (cached.exists() && cached.length() > 0L)
            BitmapFactory.decodeFile(cached.absolutePath)?.let { return it }
        return try {
            ctx.assets.open("logos/$filename").use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) { null }
    }

    fun applyBackground(dynamic: Boolean = true) {
        val bgFile = prefsRepo.prefs.getString("bg_file", "") ?: ""
        val dynamicEnabled = prefsRepo.prefs.getBoolean("dynamic_bg_enabled", false)
        val chosenFile: String = if (dynamicEnabled && dynamic) {
            val now = Date()
            val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .apply { timeZone = Constants.TZ }.format(now)
            val days = scheduleRepo.rootJson?.optJSONArray("days")
            var matchedDay: JSONObject? = null
            if (days != null) for (i in 0 until days.length()) {
                val item = days.optJSONObject(i)
                if (item != null && item.optString("date") == isoDate) { matchedDay = item; break }
            }
            val occasion = hijriOccasionKey(matchedDay)
            val hour = Calendar.getInstance(Constants.TZ)
                .apply { timeInMillis = now.time }.get(Calendar.HOUR_OF_DAY)
            val period = dayPeriodKey(hour)
            listOf(
                "bg_${occasion}.jpg", "bg_${occasion}.png",
                "bg_${period}.jpg", "bg_${period}.png",
                bgFile
            ).firstOrNull { name ->
                name.isNotBlank() && name != "none" &&
                    (File(prefsRepo.logosDir(), name).exists() || assetsHas("logos/$name"))
            } ?: bgFile
        } else bgFile

        if (chosenFile.isBlank() || chosenFile == "none") {
            rootFrame.background = null
            rootFrame.setBackgroundColor(Color.BLACK)
            return
        }
        val bmp = loadLogoBitmap(chosenFile)
        if (bmp != null) rootFrame.background = BitmapDrawable(ctx.resources, bmp)
        else {
            rootFrame.background = null
            rootFrame.setBackgroundColor(Color.BLACK)
        }
    }
}
