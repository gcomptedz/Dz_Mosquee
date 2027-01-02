package com.dz.mosquee

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class ScheduleRepository(private val ctx: Context, private val prefsRepo: PrefsRepository) {

    var rootJson: JSONObject? = null
    var douasArray: JSONArray? = null
    var douasRotationSec: Int = 25
    var afterSalatArray: JSONArray? = null
    var afterSalatDefaultSec: Int = 15

    fun loadLocalSchedules() {
        val file = prefsRepo.downloadedScheduleFile()
        if (file.exists() && file.length() > 0L) try {
            val parsed = JSONObject(file.readText())
            if (parsed.optJSONArray("days") != null) { rootJson = parsed; return }
        } catch (_: Exception) {}
        for (assetName in listOf("Times-1448.json", "horaires_blida_1448.json")) try {
            val txt = ctx.assets.open(assetName).bufferedReader().use { it.readText() }
            rootJson = JSONObject(txt); return
        } catch (_: Exception) {}
        rootJson = null
    }

    fun loadLocalDouas() {
        val file = prefsRepo.downloadedDouasFile()
        if (file.exists() && file.length() > 0L) try {
            val parsed = JSONObject(file.readText())
            val items = parsed.optJSONArray("items")
            if (items != null && items.length() > 0) {
                douasArray = items
                douasRotationSec = parsed.optInt("rotation_seconds", 25).coerceAtLeast(5)
                return
            }
        } catch (_: Exception) {}
        douasArray = JSONArray().apply {
            put(JSONObject().apply {
                put("ar", "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ")
                put("fr", "Ô Allah, prie et accorde le salut à notre Prophète Muhammad.")
                put("en", "O Allah, send prayers and peace upon our Prophet Muhammad.")
            })
        }
    }

    fun loadLocalAfterSalat() {
        val file = prefsRepo.downloadedAfterSalatFile()
        if (file.exists() && file.length() > 0L) try {
            val parsed = JSONObject(file.readText())
            val items = parsed.optJSONArray("items")
            if (items != null && items.length() > 0) {
                afterSalatArray = items
                afterSalatDefaultSec = parsed.optInt("default_duration_seconds", 15).coerceAtLeast(5)
                return
            }
        } catch (_: Exception) {}
        try {
            val txt = ctx.assets.open("after_salat.json").bufferedReader().use { it.readText() }
            val parsed = JSONObject(txt)
            val items = parsed.optJSONArray("items")
            if (items != null && items.length() > 0) {
                afterSalatArray = items
                afterSalatDefaultSec = parsed.optInt("default_duration_seconds", 15).coerceAtLeast(5)
                return
            }
        } catch (_: Exception) {}
        afterSalatArray = JSONArray().apply {
            put(JSONObject().apply {
                put("title_ar", "الاستغفار").put("title_fr", "Istighfar").put("title_en", "Istighfar")
                put("ar", "أَسْتَغْفِرُ اللَّهَ").put("fr", "Demander pardon à Allah.")
                put("en", "Seek forgiveness from Allah.").put("duration_seconds", 15)
            })
        }
    }

    fun readTime(day: JSONObject?, key: String): String {
        if (day == null) return "--:--"
        val baseTimes = day.optJSONObject("base_times")
        val source = baseTimes ?: day
        val candidates = when (key) {
            "dohr" -> listOf("dohr", "dhuhr")
            "icha" -> listOf("icha", "isha")
            else -> listOf(key)
        }
        for (c in candidates) {
            val v = source.optString(c, "")
            if (v.isNotBlank() && v != "--:--") return TimeUtils.normalizeDigits(v)
        }
        if (baseTimes != null) for (c in candidates) {
            val v = day.optString(c, "")
            if (v.isNotBlank() && v != "--:--") return TimeUtils.normalizeDigits(v)
        }
        return "--:--"
    }

    /**
     * Retourne l'offset (en minutes) pour une wilaya, un mois hégirien et une prière.
     * Structure attendue :
     * "wilaya_offsets_minutes": { "blida": { "7": { "fajr": 1, ... }, "8": {...}, "9": {...} } }
     * Aucun fallback : retourne 0 si absent.
     */
    fun getWilayaOffset(wilaya: String, hijriMonth: Int, prayerKey: String): Int {
        val offsetsRoot = rootJson?.optJSONObject("wilaya_offsets_minutes") ?: return 0
        val wilayaObj = offsetsRoot.optJSONObject(wilaya.lowercase(Locale.US)) ?: return 0
        val monthObj = wilayaObj.optJSONObject(hijriMonth.toString()) ?: return 0
        val keys = when (prayerKey) {
            "dohr" -> listOf("dohr", "dhuhr")
            "icha" -> listOf("icha", "isha")
            else -> listOf(prayerKey)
        }
        for (k in keys) if (monthObj.has(k)) return monthObj.optInt(k, 0)
        return 0
    }

    fun getAvailableWilayas(): List<String> {
        val offsetsObj = rootJson?.optJSONObject("wilaya_offsets_minutes")
        if (offsetsObj != null && offsetsObj.length() > 0) {
            val list = mutableListOf<String>()
            val keys = offsetsObj.keys()
            while (keys.hasNext()) list.add(keys.next().lowercase(Locale.US))
            return list.sorted()
        }
        return Constants.defaultWilayas
    }

    fun getAvailableBackgrounds(): List<String> {
        val list = mutableListOf("none")
        val dir = prefsRepo.logosDir()
        if (dir.exists()) dir.listFiles()?.filter { it.isFile && it.name.startsWith("background") }?.map { it.name }?.forEach {
            if (!list.contains(it)) list.add(it)
        }
        for (b in Constants.defaultBackgrounds) if (!list.contains(b)) list.add(b)
        return list
    }
}
