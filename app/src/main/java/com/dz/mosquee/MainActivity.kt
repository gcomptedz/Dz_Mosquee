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
    private lateinit var cardsContainer: LinearLayout
    private lateinit var mainBg: LinearLayout
    private lateinit var alertText: TextView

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
            setPadding(36, 24, 36, 20)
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
            textSize = 14f
            gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.parseColor("#FFCDD2"))
            setPadding(0, 6, 0, 0)
        }
        mainBg.addView(alertText)

        // Horloge centrale
        val clockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 6)
        }
        clockText = TextView(this).apply {
            textSize = 76f
            setTypeface(typeface, Typeface.BOLD)
        }
        secondsText = TextView(this).apply {
            textSize = 34f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(6, 0, 0, 0)
        }
        clockRow.addView(clockText)
        clockRow.addView(secondsText)
        mainBg.addView(clockRow)

        nextPrayerText = TextView(this).apply {
            textSize = 22f
            gravity = Gravity.CENTER_HORIZONTAL
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, 18)
        }
        mainBg.addView(nextPrayerText)

        // Cartes des 6 prières
        cardsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        mainBg.addView(cardsContainer)

        // Barre du bas : Version (gauche) + Bouton Settings (droite)
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 22, 0, 0)
        }
        val versionBadge = TextView(this).apply {
            text = "Blida • v${currentVersionName()}"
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
        return when (prefs.getString("theme", "Midnight Gold")) {
            "Emerald" -> mapOf(
                "bg" to Color.parseColor("#0B1F1A"),
                "accent" to Color.parseColor("#34D399"),
                "text" to Color.parseColor("#FFFFFF"),
                "muted" to Color.parseColor("#9CC2B8"),
                "card" to Color.parseColor("#133029")
            )
            "Light Day" -> mapOf(
                "bg" to Color.parseColor("#F5EFE0"),
                "accent" to Color.parseColor("#9A6B16"),
                "text" to Color.parseColor("#1F2937"),
                "muted" to Color.parseColor("#6B7280"),
                "card" to Color.parseColor("#FFFFFF")
            )
            else -> mapOf(
                "bg" to Color.parseColor("#0B1120"),
                "accent" to Color.parseColor("#E5B842"),
                "text" to Color.parseColor("#FFFFFF"),
                "muted" to Color.parseColor("#8A94A6"),
                "card" to Color.parseColor("#162033")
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

        // Mise à jour légère chaque seconde
        clockText.text = hhmm
        secondsText.text = ss
        alertText.text = if (regressed) "ALERTE HORLOGE : date TV antérieure détectée (mode secours)" else ""

        // Reconstruction complète uniquement si la minute change ou si les cartes sont vides
        if (hhmm == lastMinuteRendered && cardsContainer.childCount > 0) return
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

        val c = themeColors()
        cardsContainer.removeAllViews()
        for (i in list.indices) {
            val isNext = i == nextIdx
            val bg = GradientDrawable().apply {
                setColor(c["card"]!!)
                cornerRadius = 18f
                if (isNext) setStroke(4, c["accent"]!!)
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
            cardsContainer.addView(card)
        }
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

        val currentTheme = prefs.getString("theme", "Midnight Gold") ?: "Midnight Gold"
        val themes = arrayOf("Midnight Gold", "Emerald", "Light Day")
        var selectedTheme = currentTheme
        val themeBtn = Button(this).apply {
            text = "Thème : $selectedTheme"
            setOnClickListener {
                val next = (themes.indexOf(selectedTheme) + 1) % themes.size
                selectedTheme = themes[next]
                text = "Thème : $selectedTheme"
            }
        }
        layout.addView(themeBtn)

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
