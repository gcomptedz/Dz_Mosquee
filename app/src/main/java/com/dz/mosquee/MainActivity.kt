package com.dz.mosquee

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private val tz = TimeZone.getTimeZone("Africa/Algiers")

    private var rootJson: JSONObject? = null
    private var douasArray: JSONArray? = null
    private var douasRotationSec: Int = 25
    private var douasIndex: Int = 0
    private var lastDouaTickMs: Long = 0L

    private lateinit var clockText: TextView
    private lateinit var secondsText: TextView
    private lateinit var dateText: TextView
    private lateinit var hijriText: TextView
    private lateinit var mosqueText: TextView
    private lateinit var nextPrayerText: TextView
    private lateinit var displayHost: LinearLayout
    private lateinit var mainBg: LinearLayout
    private lateinit var alertText: TextView
    private lateinit var bannerText: TextView
    private lateinit var versionBadge: TextView
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var settingsBtn: Button

    private var lastMinuteRendered = ""
    private val bootRefMs = SystemClock.elapsedRealtime()
    private var fallbackStartEpochMs = 0L

    private val tickRunnable = object : Runnable {
        override fun run() {
            try {
                updateClockAndPrayers()
            } catch (_: Exception) {
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            prefs = getSharedPreferences("mosquee_settings", Context.MODE_PRIVATE)

            loadLocalSchedules()
            loadLocalDouas()
            buildUi()
            applyLanguageDirection()
            applyTheme()
            updateNetworkIndicator()

            lastMinuteRendered = ""
            updateClockAndPrayers()
            handler.post(tickRunnable)

            val firstInstallDone = prefs.getBoolean("initial_fetch_done", false)
            if (!firstInstallDone && (!downloadedScheduleFile().exists() || !downloadedDouasFile().exists())) {
                prefs.edit().putBoolean("initial_fetch_done", true).apply()
                downloadSchedulesFromGitHub(silentIfOffline = true)
                downloadDouasFromGitHub(silentIfOffline = true)
            }
        } catch (e: Exception) {
            val tv = TextView(this).apply {
                setPadding(32, 32, 32, 32)
                text = "Erreur démarrage : ${e.javaClass.simpleName} - ${e.message ?: ""}"
            }
            setContentView(tv)
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            updateNetworkIndicator()
        } catch (_: Exception) {
        }
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    override fun onPause() {
        handler.removeCallbacks(tickRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        super.onDestroy()
    }

    private fun langCode(): String = prefs.getString("lang", "ar") ?: "ar"
    private fun isArabic(): Boolean = langCode() == "ar"
    private fun tr(fr: String, ar: String, en: String): String = when (langCode()) {
        "ar" -> ar
        "en" -> en
        else -> fr
    }

    private fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun downloadedScheduleFile(): File = File(filesDir, "Times-1448.json")
    private fun downloadedDouasFile(): File = File(filesDir, "douas_default.json")

    private fun loadLocalSchedules() {
        val file = downloadedScheduleFile()
        if (file.exists() && file.length() > 0L) {
            try {
                val parsed = JSONObject(file.readText())
                if (parsed.optJSONArray("days") != null) {
                    rootJson = parsed
                    return
                }
            } catch (_: Exception) {
            }
        }
        for (assetName in listOf("Times-1448.json", "horaires_blida_1448.json")) {
            try {
                val txt = assets.open(assetName).bufferedReader().use { it.readText() }
                rootJson = JSONObject(txt)
                return
            } catch (_: Exception) {
            }
        }
        rootJson = null
    }

    private fun loadLocalDouas() {
        val file = downloadedDouasFile()
        if (file.exists() && file.length() > 0L) {
            try {
                val parsed = JSONObject(file.readText())
                val items = parsed.optJSONArray("items")
                if (items != null && items.length() > 0) {
                    douasArray = items
                    douasRotationSec = parsed.optInt("rotation_seconds", 25).coerceAtLeast(5)
                    return
                }
            } catch (_: Exception) {
            }
        }
        douasArray = JSONArray().apply {
            put(JSONObject().apply {
                put("ar", "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ")
                put("fr", "Ô Allah, prie et accorde le salut à notre Prophète Muhammad.")
                put("en", "O Allah, send prayers and peace upon our Prophet Muhammad.")
            })
            put(JSONObject().apply {
                put("ar", "أَسْتَغْفِرُ اللَّهَ الْعَظِيمَ وَأَتُوبُ إِلَيْهِ")
                put("fr", "J'implore le pardon d'Allah l'Immense.")
                put("en", "I seek the forgiveness of Allah, the Almighty.")
            })
        }
    }

    private fun currentVersionName(): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            normalizeDigits(info.versionName ?: "1.0.0")
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    @Suppress("DEPRECATION")
    private fun isNetworkConnected(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                val info = cm.activeNetworkInfo
                info != null && info.isConnected
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun updateNetworkIndicator() {
        val online = isNetworkConnected()
        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (online) Color.parseColor("#22C55E") else Color.parseColor("#F59E0B"))
        }
        statusText.text = if (online) {
            tr("En ligne", "متصل", "Online")
        } else {
            tr("Hors ligne", "غير متصل", "Offline")
        }
    }

    private fun applyLanguageDirection() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            mainBg.layoutDirection = if (isArabic()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        mosqueText.gravity = if (isArabic()) Gravity.START else Gravity.END
        settingsBtn.text = tr("⚙ Settings", "⚙ الإعدادات", "⚙ Settings")
        updateNetworkIndicator()
    }

    private fun buildUi() {
        mainBg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 22, 36, 18)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val leftDate = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        hijriText = TextView(this).apply {
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
        }
        dateText = TextView(this).apply { textSize = 15f }
        leftDate.addView(hijriText)
        leftDate.addView(dateText)

        mosqueText = TextView(this).apply {
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
        }
        topBar.addView(leftDate)
        topBar.addView(mosqueText)
        mainBg.addView(topBar)

        alertText = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.parseColor("#EF4444"))
            setPadding(0, 4, 0, 0)
        }
        mainBg.addView(alertText)

        // Toujours LTR pour garder HH:mm à gauche et :ss à droite même en arabe (RTL)
        val clockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.CENTER_HORIZONTAL
            setPadding(0, 14, 0, 4)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
        }
        clockText = TextView(this).apply {
            textSize = 74f
            setTypeface(typeface, Typeface.BOLD)
        }
        secondsText = TextView(this).apply {
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(8, 0, 0, 0)
        }
        clockRow.addView(clockText)
        clockRow.addView(secondsText)
        mainBg.addView(clockRow)

        nextPrayerText = TextView(this).apply {
            textSize = 21f
            gravity = Gravity.CENTER_HORIZONTAL
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, 14)
        }
        mainBg.addView(nextPrayerText)

        displayHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        mainBg.addView(displayHost)

        bannerText = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(16, 12, 16, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 14, 0, 0) }
        }
        mainBg.addView(bannerText)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 18, 0, 0)
        }

        val statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 16, 0)
        }
        statusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(14, 14).apply { setMargins(0, 0, 8, 0) }
        }
        statusText = TextView(this).apply {
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
        }
        statusBox.addView(statusDot)
        statusBox.addView(statusText)

        versionBadge = TextView(this).apply {
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        settingsBtn = Button(this).apply {
            textSize = 15f
            setOnClickListener { showSettingsDialog() }
        }
        bottomBar.addView(statusBox)
        bottomBar.addView(versionBadge)
        bottomBar.addView(settingsBtn)
        mainBg.addView(bottomBar)

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(mainBg)
        })
    }

    private fun themeColors(): Map<String, Int> {
        return when (prefs.getString("theme", "Sombre")) {
            "Blanc" -> mapOf(
                "bg" to Color.parseColor("#F8FAFC"),
                "accent" to Color.parseColor("#0F766E"),
                "text" to Color.parseColor("#0F172A"),
                "muted" to Color.parseColor("#475569"),
                "card" to Color.parseColor("#FFFFFF"),
                "border" to Color.parseColor("#CBD5E1")
            )
            "Emerald" -> mapOf(
                "bg" to Color.parseColor("#071E18"),
                "accent" to Color.parseColor("#34D399"),
                "text" to Color.parseColor("#FFFFFF"),
                "muted" to Color.parseColor("#9CC2B8"),
                "card" to Color.parseColor("#11332A"),
                "border" to Color.parseColor("#1F5A4B")
            )
            else -> mapOf(
                "bg" to Color.parseColor("#060B16"),
                "accent" to Color.parseColor("#E5B842"),
                "text" to Color.parseColor("#FFFFFF"),
                "muted" to Color.parseColor("#8A94A6"),
                "card" to Color.parseColor("#111C30"),
                "border" to Color.parseColor("#243656")
            )
        }
    }

    private fun applyTheme() {
        val c = themeColors()
        mainBg.setBackgroundColor(c["bg"]!!)
        hijriText.setTextColor(c["accent"]!!)
        dateText.setTextColor(c["muted"]!!)
        mosqueText.setTextColor(c["text"]!!)
        clockText.setTextColor(c["text"]!!)
        secondsText.setTextColor(c["accent"]!!)
        nextPrayerText.setTextColor(c["text"]!!)
        bannerText.setTextColor(c["accent"]!!)
        bannerText.background = GradientDrawable().apply {
            setColor(c["card"]!!)
            cornerRadius = 14f
            setStroke(2, c["border"]!!)
        }
        statusText.setTextColor(c["text"]!!)
        val city = (prefs.getString("wilaya", "alger") ?: "alger")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        val modeLabel = modeDisplayLabel(prefs.getString("display_mode", "Cartes") ?: "Cartes")
        versionBadge.text = normalizeDigits("$city • $modeLabel • v${currentVersionName()}")
        versionBadge.setTextColor(c["muted"]!!)
    }

    private fun modeDisplayLabel(mode: String): String = when (mode) {
        "TV Mosquée" -> tr("TV Mosquée", "شاشة المسجد", "Mosque TV")
        "Tableau" -> tr("Tableau", "جدول", "Table")
        else -> tr("Cartes", "بطاقات", "Cards")
    }

    private fun themeDisplayLabel(theme: String): String = when (theme) {
        "Blanc" -> tr("Blanc", "أبيض", "White")
        "Emerald" -> tr("Émeraude", "زمردي", "Emerald")
        else -> tr("Sombre", "داكن", "Dark")
    }

    private fun iqamahOffset(key: String, fallbackDefault: Int): Int {
        val prefKey = "iqamah_$key"
        if (prefs.contains(prefKey)) return prefs.getInt(prefKey, fallbackDefault)
        val jsonDefault = rootJson?.optJSONObject("iqamah_offsets_minutes")?.optInt(key, fallbackDefault)
        return jsonDefault ?: fallbackDefault
    }

    private fun rotateDouaIfNeeded(nowElapsedMs: Long) {
        val arr = douasArray ?: return
        if (arr.length() == 0) return
        if (lastDouaTickMs == 0L || nowElapsedMs - lastDouaTickMs >= douasRotationSec * 1000L) {
            lastDouaTickMs = nowElapsedMs
            val item = arr.optJSONObject(douasIndex % arr.length())
            douasIndex = (douasIndex + 1) % arr.length()
            val ar = item?.optString("ar", "").orEmpty()
            val trText = when (langCode()) {
                "ar" -> ""
                "en" -> item?.optString("en", "").orEmpty()
                else -> item?.optString("fr", "").orEmpty()
            }
            bannerText.text = if (trText.isNotEmpty() && !isArabic()) "$ar\n$trText" else ar
        }
    }

    private fun formatHijriFallback(): String {
        return normalizeDigits(tr("Algérie — 1448H", "الجزائر — 1448 هـ", "Algeria — 1448 AH"))
    }

    private fun parseTimeToMinutes(hhmm: String): Int? {
        val parts = normalizeDigits(hhmm).trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private fun updateClockAndPrayers() {
        val elapsed = SystemClock.elapsedRealtime()
        rotateDouaIfNeeded(elapsed)

        val nowMs = System.currentTimeMillis()
        val lastMs = prefs.getLong("last_known_epoch_ms", 0L)
        val regressed = lastMs > 0L && nowMs < (lastMs - 5 * 60 * 1000L)

        val effectiveMs = if (regressed) {
            if (fallbackStartEpochMs == 0L) fallbackStartEpochMs = lastMs
            fallbackStartEpochMs + (elapsed - bootRefMs)
        } else {
            fallbackStartEpochMs = 0L
            if (nowMs > 1_700_000_000_000L) {
                prefs.edit().putLong("last_known_epoch_ms", nowMs).apply()
            }
            nowMs
        }

        val now = Date(effectiveMs)
        val hhmm = normalizeDigits(SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(now))
        val ss = normalizeDigits(SimpleDateFormat(":ss", Locale.US).apply { timeZone = tz }.format(now))

        clockText.text = hhmm
        secondsText.text = ss

        val isoDate = normalizeDigits(SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(now))
        val dateLocale = when (langCode()) {
            "ar" -> Locale("ar")
            "en" -> Locale.ENGLISH
            else -> Locale.FRENCH
        }
        val displayDate = normalizeDigits(SimpleDateFormat("EEEE d MMMM yyyy", dateLocale).apply { timeZone = tz }.format(now))

        mosqueText.text = prefs.getString("mosque_name", tr("Mosquée", "مسجد", "Mosque"))
        dateText.text = displayDate

        val days = rootJson?.optJSONArray("days")
        var matchedDay: JSONObject? = null
        if (days != null) {
            for (i in 0 until days.length()) {
                val item = days.optJSONObject(i)
                if (item != null && item.optString("date") == isoDate) {
                    matchedDay = item
                    break
                }
            }
        }

        val missingDateMsg = if (matchedDay == null) {
            normalizeDigits(
                tr(
                    "Aucun horaire trouvé pour $isoDate dans Times-1448.json",
                    "لا توجد مواقيت لـ $isoDate في Times-1448.json",
                    "No schedule found for $isoDate in Times-1448.json"
                )
            )
        } else {
            ""
        }

        alertText.text = when {
            regressed -> tr(
                "ALERTE HORLOGE : date TV antérieure détectée (mode secours)",
                "تنبيه الساعة: تم رصد تاريخ سابق (وضع احتياطي)",
                "CLOCK ALERT: earlier system date detected (fallback mode)"
            )
            else -> missingDateMsg
        }

        if (hhmm == lastMinuteRendered && displayHost.childCount > 0) return
        lastMinuteRendered = hhmm

        val jsonHijri = when (langCode()) {
            "ar" -> matchedDay?.optString("hijri_label_ar", "").orEmpty()
            "en" -> matchedDay?.optString("hijri_label_en", "").orEmpty()
            else -> matchedDay?.optString("hijri_label_fr", "").orEmpty()
        }
        hijriText.text = normalizeDigits(
            jsonHijri.ifEmpty {
                matchedDay?.optString("hijri", "").orEmpty().ifEmpty { formatHijriFallback() }
            }
        )

        val wilaya = (prefs.getString("wilaya", "alger") ?: "alger").lowercase(Locale.US)
        val offsetObj = rootJson?.optJSONObject("wilaya_offsets_minutes")?.optJSONObject(wilaya)
        val baseTimes = matchedDay?.optJSONObject("base_times") ?: matchedDay

        fun adjustedTime(key: String): String {
            val raw = normalizeDigits(baseTimes?.optString(key, "--:--") ?: "--:--")
            val off = offsetObj?.optInt(key, 0) ?: 0
            return if (off == 0) raw else addMinutes(raw, off)
        }

        val prayers = listOf(
            Triple("fajr", tr("FAJR", "الفجر", "FAJR"), adjustedTime("fajr")),
            Triple("chourouq", tr("CHOUROUQ", "الشروق", "SUNRISE"), adjustedTime("chourouq")),
            Triple("dohr", tr("DOHR", "الظهر", "DHUHR"), adjustedTime("dohr")),
            Triple("asr", tr("ASR", "العصر", "ASR"), adjustedTime("asr")),
            Triple("maghrib", tr("MAGHRIB", "المغرب", "MAGHRIB"), adjustedTime("maghrib")),
            Triple("icha", tr("ISHA", "العشاء", "ISHA"), adjustedTime("icha"))
        )

        val nowMin = parseTimeToMinutes(hhmm) ?: 0
        var nextIdx = -1
        var diffMin = -1
        for (i in prayers.indices) {
            val pMin = parseTimeToMinutes(prayers[i].third) ?: continue
            if (pMin > nowMin) {
                nextIdx = i
                diffMin = pMin - nowMin
                break
            }
        }

        nextPrayerText.text = normalizeDigits(
            if (nextIdx != -1) {
                val h = diffMin / 60
                val m = diffMin % 60
                tr(
                    "${prayers[nextIdx].second} dans ${h} h ${m} m",
                    "${prayers[nextIdx].second} بعد ${h} س و ${m} د",
                    "${prayers[nextIdx].second} in ${h}h ${m}m"
                )
            } else {
                tr("Prochaine prière : Fajr demain", "الصلاة القادمة: الفجر غداً", "Next prayer: Fajr tomorrow")
            }
        )

        renderDisplayMode(prayers, nextIdx)
    }

    private fun renderDisplayMode(prayers: List<Triple<String, String, String>>, nextIdx: Int) {
        val c = themeColors()
        val mode = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        displayHost.removeAllViews()

        when (mode) {
            "TV Mosquée" -> {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(c["card"]!!)
                        cornerRadius = 16f
                        setStroke(2, c["border"]!!)
                    }
                    setPadding(12, 16, 12, 16)
                }
                for (i in prayers.indices) {
                    val isNext = i == nextIdx
                    val col = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(this).apply {
                        text = prayers[i].second
                        textSize = 14f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (isNext) c["accent"]!! else c["muted"]!!)
                    })
                    col.addView(TextView(this).apply {
                        text = normalizeDigits(prayers[i].third)
                        textSize = 24f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (isNext) c["accent"]!! else c["text"]!!)
                        setPadding(0, 4, 0, 0)
                    })
                    row.addView(col)
                }
                displayHost.addView(row)
            }

            "Tableau" -> {
                val tableBox = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = GradientDrawable().apply {
                        setColor(c["card"]!!)
                        cornerRadius = 16f
                        setStroke(2, c["border"]!!)
                    }
                    setPadding(20, 14, 20, 14)
                }
                val header = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(8, 4, 8, 10)
                }
                header.addView(TextView(this).apply {
                    text = tr("SALAH", "الصلاة", "PRAYER")
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(c["muted"]!!)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f)
                })
                header.addView(TextView(this).apply {
                    text = tr("ADHAN", "الأذان", "ADHAN")
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(c["muted"]!!)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                header.addView(TextView(this).apply {
                    text = tr("IQAMAH", "الإقامة", "IQAMAH")
                    textSize = 14f
                    gravity = Gravity.END
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(c["muted"]!!)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                tableBox.addView(header)

                val defaults = mapOf("fajr" to 20, "dohr" to 10, "asr" to 10, "maghrib" to 5, "icha" to 10)

                for (i in prayers.indices) {
                    val key = prayers[i].first
                    val isNext = i == nextIdx
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(12, 10, 12, 10)
                        if (isNext) {
                            background = GradientDrawable().apply {
                                setColor(c["bg"]!!)
                                cornerRadius = 10f
                                setStroke(3, c["accent"]!!)
                            }
                        }
                    }
                    val colorRow = if (isNext) c["accent"]!! else c["text"]!!
                    row.addView(TextView(this).apply {
                        text = prayers[i].second
                        textSize = 18f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(colorRow)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f)
                    })
                    row.addView(TextView(this).apply {
                        text = normalizeDigits(prayers[i].third)
                        textSize = 18f
                        gravity = Gravity.CENTER
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(colorRow)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    val iqamahText = if (key == "chourouq") {
                        "—"
                    } else {
                        normalizeDigits(addMinutes(prayers[i].third, iqamahOffset(key, defaults[key] ?: 10)))
                    }
                    row.addView(TextView(this).apply {
                        text = iqamahText
                        textSize = 18f
                        gravity = Gravity.END
                        setTextColor(if (isNext) c["accent"]!! else c["muted"]!!)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    tableBox.addView(row)
                    if (i < prayers.lastIndex) {
                        tableBox.addView(View(this).apply {
                            setBackgroundColor(c["border"]!!)
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                        })
                    }
                }
                displayHost.addView(tableBox)
            }

            else -> {
                val cardsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                for (i in prayers.indices) {
                    val isNext = i == nextIdx
                    val bg = GradientDrawable().apply {
                        setColor(c["card"]!!)
                        cornerRadius = 18f
                        setStroke(if (isNext) 4 else 2, if (isNext) c["accent"]!! else c["border"]!!)
                    }
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        background = bg
                        setPadding(12, 18, 12, 18)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            setMargins(6, 0, 6, 0)
                        }
                    }
                    card.addView(TextView(this).apply {
                        text = prayers[i].second
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (isNext) c["accent"]!! else c["muted"]!!)
                    })
                    card.addView(TextView(this).apply {
                        text = normalizeDigits(prayers[i].third)
                        textSize = 24f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (isNext) c["accent"]!! else c["text"]!!)
                        setPadding(0, 6, 0, 0)
                    })
                    cardsRow.addView(card)
                }
                displayHost.addView(cardsRow)
            }
        }
    }

    private fun addMinutes(hhmm: String, add: Int): String {
        val baseMin = parseTimeToMinutes(hhmm) ?: return "--:--"
        val dayMin = 24 * 60
        val total = ((baseMin + add) % dayMin + dayMin) % dayMin
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 16)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                layoutDirection = if (isArabic()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            }
        }

        layout.addView(TextView(this).apply {
            text = tr("Nom de la mosquée :", "اسم المسجد:", "Mosque name:")
            setTypeface(typeface, Typeface.BOLD)
        })
        val nameInput = EditText(this).apply {
            setText(prefs.getString("mosque_name", tr("Mosquée", "مسجد", "Mosque")))
        }
        layout.addView(nameInput)

        layout.addView(TextView(this).apply {
            text = tr("Wilaya / Ville (ex: alger, blida, oran) :", "الولاية / المدينة:", "Wilaya / City:")
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 12, 0, 0)
        })
        val wilayaInput = EditText(this).apply {
            setText(prefs.getString("wilaya", "alger"))
        }
        layout.addView(wilayaInput)

        val langs = arrayOf("ar", "fr", "en")
        var selectedLang = langCode()
        layout.addView(TextView(this).apply {
            text = tr("Langue :", "اللغة:", "Language:")
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 14, 0, 6)
        })
        val langBtn = Button(this).apply {
            text = when (selectedLang) {
                "ar" -> "العربية"
                "en" -> "English"
                else -> "Français"
            }
            setOnClickListener {
                selectedLang = langs[(langs.indexOf(selectedLang) + 1) % langs.size]
                text = when (selectedLang) {
                    "ar" -> "العربية"
                    "en" -> "English"
                    else -> "Français"
                }
            }
        }
        layout.addView(langBtn)

        val themes = arrayOf("Sombre", "Blanc", "Emerald")
        var selectedTheme = prefs.getString("theme", "Sombre") ?: "Sombre"
        layout.addView(TextView(this).apply {
            text = tr("Thème :", "المظهر:", "Theme:")
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 14, 0, 6)
        })
        val themeBtn = Button(this).apply {
            text = themeDisplayLabel(selectedTheme)
            setOnClickListener {
                selectedTheme = themes[(themes.indexOf(selectedTheme) + 1) % themes.size]
                text = themeDisplayLabel(selectedTheme)
            }
        }
        layout.addView(themeBtn)

        val modes = arrayOf("Cartes", "TV Mosquée", "Tableau")
        var selectedMode = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        layout.addView(TextView(this).apply {
            text = tr("Mode d'affichage :", "نمط العرض:", "Display mode:")
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 14, 0, 6)
        })
        val modeBtn = Button(this).apply {
            text = modeDisplayLabel(selectedMode)
            setOnClickListener {
                selectedMode = modes[(modes.indexOf(selectedMode) + 1) % modes.size]
                text = modeDisplayLabel(selectedMode)
            }
        }
        layout.addView(modeBtn)

        layout.addView(TextView(this).apply {
            text = tr("Minutes avant Iqamah :", "دقائق الإقامة بعد الأذان:", "Minutes before Iqamah:")
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 16, 0, 6)
        })

        val iqamahInputs = linkedMapOf(
            "fajr" to tr("Fajr", "الفجر", "Fajr"),
            "dohr" to tr("Dohr", "الظهر", "Dhuhr"),
            "asr" to tr("Asr", "العصر", "Asr"),
            "maghrib" to tr("Maghrib", "المغرب", "Maghrib"),
            "icha" to tr("Isha", "العشاء", "Isha")
        )
        val defaults = mapOf("fajr" to 20, "dohr" to 10, "asr" to 10, "maghrib" to 5, "icha" to 10)
        val edits = mutableMapOf<String, EditText>()

        for ((key, label) in iqamahInputs) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply {
                text = label
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val et = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(normalizeDigits(iqamahOffset(key, defaults[key] ?: 10).toString()))
                layoutParams = LinearLayout.LayoutParams(160, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            edits[key] = et
            row.addView(et)
            layout.addView(row)
        }

        layout.addView(Button(this).apply {
            text = tr("Télécharger Times-1448.json (GitHub)", "تحميل Times-1448.json", "Download Times-1448.json")
            setOnClickListener { downloadSchedulesFromGitHub(silentIfOffline = false) }
        })
        layout.addView(Button(this).apply {
            text = tr("Télécharger Douas (GitHub)", "تحميل الأذكار", "Download Douas")
            setOnClickListener { downloadDouasFromGitHub(silentIfOffline = false) }
        })
        layout.addView(Button(this).apply {
            text = tr("Vérifier mise à jour APK", "التحقق من تحديث التطبيق", "Check APK update")
            setOnClickListener { checkForUpdates() }
        })

        AlertDialog.Builder(this)
            .setTitle(tr("Settings", "الإعدادات", "Settings"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton(tr("Enregistrer", "حفظ", "Save")) { _, _ ->
                val editor = prefs.edit()
                    .putString("mosque_name", nameInput.text.toString().trim().ifEmpty { tr("Mosquée", "مسجد", "Mosque") })
                    .putString("wilaya", wilayaInput.text.toString().trim().lowercase(Locale.US).ifEmpty { "alger" })
                    .putString("lang", selectedLang)
                    .putString("theme", selectedTheme)
                    .putString("display_mode", selectedMode)
                for ((key, et) in edits) {
                    val mins = normalizeDigits(et.text.toString()).trim().toIntOrNull()?.coerceIn(0, 90)
                        ?: (defaults[key] ?: 10)
                    editor.putInt("iqamah_$key", mins)
                }
                editor.apply()

                applyLanguageDirection()
                applyTheme()
                lastMinuteRendered = ""
                lastDouaTickMs = 0L
                updateClockAndPrayers()
            }
            .setNegativeButton(tr("Fermer", "إغلاق", "Close"), null)
            .show()
    }

    private fun downloadSchedulesFromGitHub(silentIfOffline: Boolean) {
        val rawUrl = "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/schedules/Times-1448.json"
        if (!silentIfOffline) {
            Toast.makeText(this, tr("Téléchargement...", "جاري التحميل...", "Downloading..."), Toast.LENGTH_SHORT).show()
        }
        thread {
            try {
                val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val parsed = JSONObject(body)
                    if (parsed.optJSONArray("days") != null) {
                        downloadedScheduleFile().writeText(body)
                        runOnUiThread {
                            rootJson = parsed
                            lastMinuteRendered = ""
                            updateNetworkIndicator()
                            updateClockAndPrayers()
                            Toast.makeText(this, tr("Horaires mis à jour.", "تم تحديث المواقيت.", "Schedules updated."), Toast.LENGTH_LONG).show()
                        }
                        return@thread
                    }
                }
                if (!silentIfOffline) {
                    runOnUiThread { Toast.makeText(this, "HTTP ${conn.responseCode}", Toast.LENGTH_LONG).show() }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) {
                    runOnUiThread { Toast.makeText(this, tr("Hors ligne.", "غير متصل.", "Offline."), Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    private fun downloadDouasFromGitHub(silentIfOffline: Boolean) {
        val rawUrl = "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/douas/default.json"
        if (!silentIfOffline) {
            Toast.makeText(this, tr("Téléchargement...", "جاري التحميل...", "Downloading..."), Toast.LENGTH_SHORT).show()
        }
        thread {
            try {
                val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val parsed = JSONObject(body)
                    val items = parsed.optJSONArray("items")
                    if (items != null && items.length() > 0) {
                        downloadedDouasFile().writeText(body)
                        runOnUiThread {
                            douasArray = items
                            douasRotationSec = parsed.optInt("rotation_seconds", 25).coerceAtLeast(5)
                            douasIndex = 0
                            lastDouaTickMs = 0L
                            updateNetworkIndicator()
                            rotateDouaIfNeeded(SystemClock.elapsedRealtime())
                            Toast.makeText(this, tr("Douas mises à jour.", "تم تحديث الأذكار.", "Douas updated."), Toast.LENGTH_LONG).show()
                        }
                        return@thread
                    }
                }
                if (!silentIfOffline) {
                    runOnUiThread { Toast.makeText(this, "HTTP ${conn.responseCode}", Toast.LENGTH_LONG).show() }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) {
                    runOnUiThread { Toast.makeText(this, tr("Hors ligne.", "غير متصل.", "Offline."), Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    private fun checkForUpdates() {
        Toast.makeText(this, tr("Vérification...", "جاري التحقق...", "Checking..."), Toast.LENGTH_SHORT).show()
        thread {
            try {
                val url = URL("https://api.github.com/repos/gcomptedz/Dz_Mosquee/releases/latest")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val latestTag = json.optString("tag_name", "").removePrefix("v")
                    val current = currentVersionName()
                    val apkUrl = json.optString("html_url", "https://github.com/gcomptedz/Dz_Mosquee/releases")
                    runOnUiThread {
                        if (latestTag.isNotEmpty() && latestTag != current) {
                            AlertDialog.Builder(this)
                                .setTitle(tr("Mise à jour", "تحديث", "Update"))
                                .setMessage(normalizeDigits("v$current -> v$latestTag"))
                                .setPositiveButton(tr("Télécharger", "تحميل", "Download")) { _, _ ->
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)))
                                }
                                .setNegativeButton(tr("Plus tard", "لاحقاً", "Later"), null)
                                .show()
                        } else {
                            Toast.makeText(this, normalizeDigits("v$current"), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (_: Exception) {
                runOnUiThread { Toast.makeText(this, tr("Hors ligne.", "غير متصل.", "Offline."), Toast.LENGTH_SHORT).show() }
            }
        }
    }
}
