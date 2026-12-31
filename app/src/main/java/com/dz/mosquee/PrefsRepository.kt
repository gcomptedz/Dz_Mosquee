package com.dz.mosquee

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PrefsRepository(
    private val ctx: Context,
    private val scheduleVersionFallback: () -> String
) {
    val prefs: SharedPreferences =
        ctx.getSharedPreferences("mosquee_settings", Context.MODE_PRIVATE)

    // --- chemins ---
    fun downloadedScheduleFile(): File = File(ctx.filesDir, "Times-1448.json")
    fun downloadedDouasFile(): File = File(ctx.filesDir, "douas_default.json")
    fun downloadedAfterSalatFile(): File = File(ctx.filesDir, "after_salat.json")
    fun logosDir(): File = File(ctx.filesDir, "logos")
    fun localBackupFile(): File = File(ctx.filesDir, "dz_mosquee_backup.json")

    @Suppress("DEPRECATION")
    fun sharedBackupFile(): File {
        val dl = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        return File(File(dl, "Dz_Mosquee"), "dz_mosquee_backup.json")
    }

    // --- font scale ---
    fun fontScale(): Float = prefs.getFloat("font_scale", 1.0f).coerceIn(0.7f, 1.4f)
    fun sp(base: Float): Float = base * fontScale()

    // --- phase durations ---
    fun phaseDurationSec(key: String, defaultSec: Int): Int =
        prefs.getInt("phase_$key", defaultSec).coerceAtLeast(1)

    // --- iqamah ---
    fun iqamahOffset(key: String, fallbackDefault: Int): Int {
        val prefKey = "iqamah_$key"
        if (prefs.contains(prefKey)) return prefs.getInt(prefKey, fallbackDefault)
        return fallbackDefault
    }

    // --- version fichier json ---
    fun jsonFileVersion(file: File): String {
        if (!file.exists() || file.length() == 0L) return "?"
        return try {
            val root = JSONObject(file.readText())
            val v = root.optString("version", "").trim()
            if (v.isNotBlank()) v
            else SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .apply { timeZone = Constants.TZ }.format(Date(file.lastModified()))
        } catch (_: Exception) { "?" }
    }

    // --- backup ---
    fun writeBackupJson() {
        try {
            val iqamahObj = JSONObject().apply {
                for (k in Constants.fivePrayerKeys)
                    put(k, iqamahOffset(k, Constants.defaultsIqamah[k] ?: 10))
            }
            val phasesObj = JSONObject().apply {
                put("pre_adhan", phaseDurationSec("pre_adhan", 600))
                put("adhan_logo", phaseDurationSec("adhan_logo", 90))
                put("adhan_doua", phaseDurationSec("adhan_doua", 120))
                put("phone_reminder", phaseDurationSec("phone_reminder", 60))
                put("iqamah_countdown", phaseDurationSec("iqamah_countdown", 120))
                put("salat_logo", phaseDurationSec("salat_logo", 420))
                put("after_salat_item", phaseDurationSec("after_salat_item", 15))
            }
            val bgFile = prefs.getString("bg_file", "") ?: ""
            val bgObj = JSONObject().apply {
                put("mode", if (bgFile.isBlank() || bgFile == "none") "none" else "file")
                put("selected_file", bgFile)
                put("available_files", JSONArray(Constants.defaultBackgrounds))
                put("fallback_color", "#000000")
                put("dynamic_enabled", prefs.getBoolean("dynamic_bg_enabled", false))
            }
            val clockObj = JSONObject().apply {
                put("enabled", prefs.getBoolean("manual_clock_enabled", false))
                put("offset_minutes", prefs.getLong("manual_offset_minutes", 0L))
                put("min_date_iso", prefs.getString("manual_min_date_iso", TimeUtils.todayIsoDate()) ?: TimeUtils.todayIsoDate())
            }
            val settingsObj = JSONObject().apply {
                put("mosque_name", prefs.getString("mosque_name", "Mosquée") ?: "Mosquée")
                put("wilaya", prefs.getString("wilaya", "alger") ?: "alger")
                put("lang", prefs.getString("lang", "ar") ?: "ar")
                put("theme", prefs.getString("theme", "Sombre") ?: "Sombre")
                put("display_mode", prefs.getString("display_mode", "Cartes") ?: "Cartes")
                put("hijri_text_size_sp", prefs.getInt("hijri_text_size_sp", 16))
                put("fullscreen_enabled", prefs.getBoolean("fullscreen_enabled", true))
                put("font_scale", prefs.getFloat("font_scale", 1.0f))
                put("background", bgObj)
                put("manual_clock", clockObj)
                put("iqamah_offsets_minutes", iqamahObj)
                put("phase_durations_seconds", phasesObj)
            }
            val root = JSONObject().apply {
                put("schema_version", 1)
                put("app_id", ctx.packageName)
                put("exported_at_iso", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
                put("source_version_name", scheduleVersionFallback())
                put("settings", settingsObj)
            }
            val jsonStr = root.toString(2)
            localBackupFile().writeText(jsonStr)
            try {
                val shared = sharedBackupFile()
                shared.parentFile?.mkdirs()
                shared.writeText(jsonStr)
            } catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    fun applySettingsFromJson(s: JSONObject) {
        val editor = prefs.edit()
        editor.putBoolean("settings_initialized", true)
        editor.putString("mosque_name", s.optString("mosque_name", "Mosquée"))
        editor.putString("wilaya", s.optString("wilaya", "alger"))
        editor.putString("lang", s.optString("lang", "ar"))
        editor.putString("theme", s.optString("theme", "Sombre"))
        editor.putString("display_mode", s.optString("display_mode", "Cartes"))
        editor.putInt("hijri_text_size_sp", s.optInt("hijri_text_size_sp", 16).coerceIn(10, 32))
        editor.putBoolean("fullscreen_enabled", s.optBoolean("fullscreen_enabled", true))
        editor.putFloat("font_scale", s.optDouble("font_scale", 1.0).toFloat().coerceIn(0.7f, 1.4f))

        val bg = s.optJSONObject("background")
        if (bg != null) {
            val mode = bg.optString("mode", "none")
            val file = if (mode == "none") "" else bg.optString("selected_file", "")
            editor.putString("bg_file", file)
            editor.putBoolean("dynamic_bg_enabled", bg.optBoolean("dynamic_enabled", false))
        }
        val mc = s.optJSONObject("manual_clock")
        if (mc != null) {
            editor.putBoolean("manual_clock_enabled", mc.optBoolean("enabled", false))
            editor.putLong("manual_offset_minutes", mc.optLong("offset_minutes", 0L))
            editor.putString("manual_min_date_iso", mc.optString("min_date_iso", ""))
        }
        val iq = s.optJSONObject("iqamah_offsets_minutes")
        if (iq != null) for (k in Constants.fivePrayerKeys)
            if (iq.has(k)) editor.putInt("iqamah_$k", iq.optInt(k, 10).coerceIn(0, 90))
        val ph = s.optJSONObject("phase_durations_seconds")
        if (ph != null) for (k in listOf("pre_adhan", "adhan_logo", "adhan_doua", "phone_reminder", "iqamah_countdown", "salat_logo", "after_salat_item"))
            if (ph.has(k)) editor.putInt("phase_$k", ph.optInt(k, 15).coerceIn(5, 3600))
        editor.apply()
    }

    fun applyBackupOrNothing(): Boolean {
        val backup = sharedBackupFile()
        if (backup.exists() && backup.length() > 0L) {
            try {
                val root = JSONObject(backup.readText())
                val s = root.optJSONObject("settings")
                if (s != null) { applySettingsFromJson(s); return true }
            } catch (_: Exception) {}
        }
        return false
    }
}
