package com.dz.mosquee

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import org.json.JSONObject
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

    private var lastMinuteRendered = ""
    private val bootRefMs = SystemClock.elapsedRealtime()
    private var fallbackStartEpochMs = 0L

    private val tickRunnable = object : Runnable {
        override fun run() {
            updateClockAndPrayers()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("mosquee_settings", Context.MODE_PRIVATE)

        try {
            val jsonText = assets.open("horaires_blida_1448.json").bufferedReader().use { it.readText() }
            rootJson = JSONObject(jsonText)
        } catch (_: Exception) {
            rootJson = null
        }

        buildUi()
        applyTheme()
        lastMinuteRendered = ""
        updateClockAndPrayers()
        handler.post(tickRunnable)
    }

    override fun onResume() {
        super.onResume()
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

    private fun currentVersionName(): String {
        return try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    private fun buildUi() {
        mainBg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 22, 36, 18)
        }

        // Ligne du haut : Date (gauche) + Nom de la mosquée (droite)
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
            gravity = Gravity.END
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

        // Horloge centrale
        val clockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 14, 0, 4)
        }
        clockText = TextView(this).apply {
            textSize = 74f
            setTypeface(typeface, Typeface.BOLD)
        }
        secondsText = TextView(this).apply {
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(6, 0, 0, 0)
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

        // Zone dynamique selon le mode d'affichage choisi
        displayHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        mainBg.addView(displayHost)

        // Bandeau rappel / dhikr
        bannerText = TextView(this).apply {
            text = "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّد"
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(16, 12, 16, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 14, 0, 0) }
        }
        mainBg.addView(bannerText)

        // Barre du bas : Mode & Version + Bouton Settings
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 18, 0, 0)
        }
        val modeName = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        val versionBadge = TextView(this).apply {
            tag = "version_badge"
            text = "Blida • $modeName • v${currentVersionName()}"
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setTextColor(Color.parseColor("#9AA0A6"))
        }
        val settingsBtn = Button(this).apply {
            text = "⚙ Settings"
            textSize = 15f
            setOnClickListener { showSettingsDialog() }
        }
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
            else -> mapOf( // "Sombre" (Midnight Gold)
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
        val modeName = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        mainBg.findViewWithTag<TextView>("version_badge")?.apply {
            text = "Blida • $modeName • v${currentVersionName()}"
            setTextColor(c["muted"]!!)
        }
    }

    private fun updateClockAndPrayers() {
        val nowMs = System.currentTimeMillis()
        val lastMs = prefs.getLong("last_known_epoch_ms", 0L)
        val regressed = lastMs > 0L && nowMs < (lastMs - 5 * 60 * 1000L)

        val effectiveMs = if (regressed) {
            if (fallbackStartEpochMs == 0L) fallbackStartEpochMs = lastMs
            fallbackStartEpochMs + (SystemClock.elapsedRealtime() - bootRefMs)
        } else {
            fallbackStartEpochMs = 0L
            if (nowMs > 1_700_000_000_000L) {
                prefs.edit().putLong("last_known_epoch_ms", nowMs).apply()
            }
            nowMs
        }

        val now = Date(effectiveMs)
        val hhmm = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(now)
        val ss = SimpleDateFormat(":ss", Locale.US).apply { timeZone = tz }.format(now)

        clockText.text = hhmm
        secondsText.text = ss
        alertText.text = if (regressed) "ALERTE HORLOGE : date TV antérieure détectée (mode secours)" else ""

        if (hhmm == lastMinuteRendered && displayHost.childCount > 0) return
        lastMinuteRendered = hhmm

        val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(now)
        val displayDate = SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRENCH).apply { timeZone = tz }.format(now)

        mosqueText.text = prefs.getString("mosque_name", "مسجد البليدة — Mosquée Blida")
        dateText.text = displayDate

        val days = rootJson?.optJSONArray("days")
        var matchedDay: JSONObject? = null
        if (days != null) {
            for (i in 0 until days.length()) {
                val item = days.getJSONObject(i)
                if (item.optString("date") == isoDate) {
                    matchedDay = item
                    break
                }
            }
        }

        hijriText.text = matchedDay?.optString("hijri_label", "") ?: "Blida — 1448H"
        val times = matchedDay?.optJSONObject("blida_adjusted") ?: matchedDay?.optJSONObject("base_algiers")
        val list = listOf(
            "FAJR" to (times?.optString("fajr") ?: "--:--"),
            "CHOUROUQ" to (times?.optString("chourouq") ?: "--:--"),
            "DOHR" to (times?.optString("dohr") ?: "--:--"),
            "ASR" to (times?.optString("asr") ?: "--:--"),
            "MAGHRIB" to (times?.optString("maghrib") ?: "--:--"),
            "ISHA" to (times?.optString("icha") ?: "--:--")
        )

        val nowMin = hhmm.substring(0, 2).toInt() * 60 + hhmm.substring(3, 5).toInt()
        var nextIdx = -1
        var diffMin = -1
        for (i in list.indices) {
            val t = list[i].second
            if (t.contains(":")) {
                val pMin = t.substring(0, 2).toInt() * 60 + t.substring(3, 5).toInt()
                if (pMin > nowMin) {
                    nextIdx = i
                    diffMin = pMin - nowMin
                    break
                }
            }
        }

        nextPrayerText.text = if (nextIdx != -1) {
            val h = diffMin / 60
            val m = diffMin % 60
            "${list[nextIdx].first} dans ${h} h ${m} m"
        } else {
            "Prochaine prière : Fajr demain"
        }

        renderDisplayMode(list, nextIdx)
    }

    private fun renderDisplayMode(list: List<Pair<String, String>>, nextIdx: Int) {
        val c = themeColors()
        val mode = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        displayHost.removeAllViews()

        when (mode) {
            "TV Mosquée" -> {
                // Ligne compacte style écran mural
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
                for (i in list.indices) {
                    val isNext = i == nextIdx
                    val col = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(this).apply {
                        text = list[i].first
                        textSize = 13f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (isNext) c["accent"]!! else c["muted"]!!)
                    })
                    col.addView(TextView(this).apply {
                        text = list[i].second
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
                // Tableau structuré Salah / Adhan / Iqamah (+10 min)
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
                    text = "SALAH"
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(c["muted"]!!)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f)
                })
                header.addView(TextView(this).apply {
                    text = "ADHAN"
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(c["muted"]!!)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                header.addView(TextView(this).apply {
                    text = "IQAMAH"
                    textSize = 14f
                    gravity = Gravity.END
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(c["muted"]!!)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                tableBox.addView(header)

                for (i in list.indices) {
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
                        text = list[i].first
                        textSize = 18f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(colorRow)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f)
                    })
                    row.addView(TextView(this).apply {
                        text = list[i].second
                        textSize = 18f
                        gravity = Gravity.CENTER
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(colorRow)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    val iqamahText = if (list[i].first == "CHOUROUQ") "—" else addMinutes(list[i].second, 10)
                    row.addView(TextView(this).apply {
                        text = iqamahText
                        textSize = 18f
                        gravity = Gravity.END
                        setTextColor(if (isNext) c["accent"]!! else c["muted"]!!)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    tableBox.addView(row)
                    if (i < list.lastIndex) {
                        tableBox.addView(View(this).apply {
                            setBackgroundColor(c["border"]!!)
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                        })
                    }
                }
                displayHost.addView(tableBox)
            }

            else -> {
                // Mode "Cartes" (6 cartes horizontales)
                val cardsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                for (i in list.indices) {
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
                        text = list[i].first
                        textSize = 14f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(if (isNext) c["accent"]!! else c["muted"]!!)
                    })
                    card.addView(TextView(this).apply {
                        text = list[i].second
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
        if (!hhmm.contains(":")) return "--:--"
        val parts = hhmm.split(":")
        val h = parts[0].toIntOrNull() ?: return "--:--"
        val m = parts[1].toIntOrNull() ?: return "--:--"
        val total = (h * 60 + m + add) % (24 * 60)
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }

        layout.addView(TextView(this).apply {
            text = "Nom de la mosquée :"
            setTypeface(typeface, Typeface.BOLD)
        })
        val nameInput = EditText(this).apply {
            setText(prefs.getString("mosque_name", "مسجد البليدة — Mosquée Blida"))
        }
        layout.addView(nameInput)

        // Thème : Blanc / Sombre / Emerald
        val themes = arrayOf("Blanc", "Sombre", "Emerald")
        var selectedTheme = prefs.getString("theme", "Sombre") ?: "Sombre"
        layout.addView(TextView(this).apply {
            text = "Thème (Blanc / Sombre) :"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 16, 0, 6)
        })
        val themeBtn = Button(this).apply {
            text = "Thème : $selectedTheme"
            setOnClickListener {
                val next = (themes.indexOf(selectedTheme) + 1) % themes.size
                selectedTheme = themes[next]
                text = "Thème : $selectedTheme"
            }
        }
        layout.addView(themeBtn)

        // Mode d'affichage
        val modes = arrayOf("Cartes", "TV Mosquée", "Tableau")
        var selectedMode = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        layout.addView(TextView(this).apply {
            text = "Mode d'affichage :"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 16, 0, 6)
        })
        val modeBtn = Button(this).apply {
            text = "Affichage : $selectedMode"
            setOnClickListener {
                val next = (modes.indexOf(selectedMode) + 1) % modes.size
                selectedMode = modes[next]
                text = "Affichage : $selectedMode"
            }
        }
        layout.addView(modeBtn)

        val versionInfo = TextView(this).apply {
            text = "Version actuelle : v${currentVersionName()}"
            setPadding(0, 18, 0, 8)
        }
        layout.addView(versionInfo)

        val updateBtn = Button(this).apply {
            text = "Vérifier les mises à jour (GitHub)"
            setOnClickListener { checkForUpdates() }
        }
        layout.addView(updateBtn)

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(layout)
            .setPositiveButton("Enregistrer") { _, _ ->
                prefs.edit()
                    .putString("mosque_name", nameInput.text.toString().trim().ifEmpty { "Mosquée Blida" })
                    .putString("theme", selectedTheme)
                    .putString("display_mode", selectedMode)
                    .apply()
                applyTheme()
                lastMinuteRendered = ""
                updateClockAndPrayers()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun checkForUpdates() {
        Toast.makeText(this, "Vérification en cours...", Toast.LENGTH_SHORT).show()
        thread {
            try {
                val url = URL("https://api.github.com/repos/gcomptedz/Dz_Mosquee/releases/latest")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val code = conn.responseCode
                if (code == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val latestTag = json.optString("tag_name", "").removePrefix("v")
                    val current = currentVersionName()
                    val assets = json.optJSONArray("assets")
                    var apkUrl = json.optString("html_url", "https://github.com/gcomptedz/Dz_Mosquee/releases")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            if (asset.optString("name").endsWith(".apk")) {
                                apkUrl = asset.optString("browser_download_url", apkUrl)
                                break
                            }
                        }
                    }
                    runOnUiThread {
                        if (latestTag.isNotEmpty() && latestTag != current) {
                            AlertDialog.Builder(this)
                                .setTitle("Mise à jour disponible")
                                .setMessage("Version actuelle : v$current\nNouvelle version : v$latestTag\n\nVoulez-vous télécharger le nouvel APK ?")
                                .setPositiveButton("Télécharger") { _, _ ->
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)))
                                }
                                .setNegativeButton("Plus tard", null)
                                .show()
                        } else {
                            Toast.makeText(this, "Vous avez déjà la dernière version (v$current).", Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    runOnUiThread {
                        Toast.makeText(this, "Aucune release publiée (HTTP $code).", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Impossible de vérifier (pas d'internet).", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
