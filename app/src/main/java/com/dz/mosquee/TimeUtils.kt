package com.dz.mosquee

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object TimeUtils {

    fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) when (ch) {
            in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
            in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
            else -> sb.append(ch)
        }
        return sb.toString()
    }

    fun formatMmSs(totalSec: Long): String {
        val safeSec = totalSec.coerceAtLeast(0L)
        return normalizeDigits(String.format(Locale.US, "%02d:%02d", safeSec / 60L, safeSec % 60L))
    }

    /** H:MM:SS si >= 1h, sinon MM:SS */
    fun formatHourMinSec(totalSec: Long): String {
        val safe = totalSec.coerceAtLeast(0L)
        val h = safe / 3600L
        val m = (safe % 3600L) / 60L
        val s = safe % 60L
        return normalizeDigits(
            if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s)
        )
    }

    fun parseTimeToMinutes(hhmm: String): Int? {
        val parts = normalizeDigits(hhmm).trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun addMinutes(hhmm: String, add: Int): String {
        val baseMin = parseTimeToMinutes(hhmm) ?: return "--:--"
        val dayMin = 24 * 60
        val total = ((baseMin + add) % dayMin + dayMin) % dayMin
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }

    fun startOfDayEpochMs(epochMs: Long): Long {
        val cal = Calendar.getInstance(Constants.TZ).apply {
            timeInMillis = epochMs
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun todayIsoDate(epochMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = Constants.TZ }.format(Date(epochMs))

    fun epochForTodayTime(baseDayEpochMs: Long, hhmm: String): Long? {
        val mins = parseTimeToMinutes(hhmm) ?: return null
        val dayStart = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .apply { timeZone = Constants.TZ }.format(Date(baseDayEpochMs))
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            .apply { timeZone = Constants.TZ }
            .parse("$dayStart ${String.format(Locale.US, "%02d:%02d", mins / 60, mins % 60)}")?.time
    }

    /** Date grégorienne avec mois algériens (جانفي، فيفري…). */
    fun formatAlgerianDate(date: Date, withWeekday: Boolean = true): String {
        val cal = Calendar.getInstance(Constants.TZ).apply { timeInMillis = date.time }
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val month = cal.get(Calendar.MONTH)
        val year = cal.get(Calendar.YEAR)
        val months = listOf(
            "جانفي", "فيفري", "مارس", "أفريل", "ماي", "جوان",
            "جويلية", "أوت", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
        )
        val weekdays = listOf(
            "الأحد", "الإثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت"
        )
        val wd = cal.get(Calendar.DAY_OF_WEEK) - 1
        val monthName = months[month.coerceIn(0, 11)]
        return if (withWeekday) "${weekdays[wd]} $day $monthName $year"
        else "$day $monthName $year"
    }
}
