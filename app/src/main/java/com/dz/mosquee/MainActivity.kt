package com.dz.mosquee

import android.Manifest
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private val tz = TimeZone.getTimeZone("Africa/Algiers")

    private var rootJson: JSONObject? = null
    private var douasArray: JSONArray? = null
    private var douasRotationSec: Int = 25
    private var douasIndex: Int = 0
    private var lastDouaTickMs: Long = 0L

    private var afterSalatArray: JSONArray? = null
    private var afterSalatDefaultSec: Int = 15

    private var isDownloadingApk: Boolean = false
    private var pendingApkFile: File? = null
    private var pendingApkVersion: String = ""

    private val REQ_STORAGE = 1001
    private val REQ_MANAGE_STORAGE = 1002

    private var lastDynamicBgKey: String = ""

    private enum class PrayerPhase {
        NONE, PRE_ADHAN, ADHAN_LOGO, ADHAN_DOUA, PHONE_REMINDER,
        IQAMAH_COUNTDOWN, SALAT_LOGO, AFTER_SALAT_DOUAS
    }

    private var activePrayerKey: String = ""
    private var activePrayerLabel: String = ""
    private var activeAdhanEpochMs: Long = 0L
    private var activeIqamahEpochMs: Long = 0L
    private var lastCompletedCycleKey: String = ""

    private lateinit var rootFrame: FrameLayout
    private lateinit var mainRoot: LinearLayout
    private lateinit var mainBg: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var overlayContainer: LinearLayout
    private lateinit var overlayTitle: TextView
    private lateinit var overlayImage: ImageView
    private lateinit var overlayText: TextView
    private lateinit var overlaySubText: TextView
    private lateinit var overlayPrayerBar: LinearLayout

    private lateinit var durationsContainer: LinearLayout
    private lateinit var durationsSummary: TextView
    private lateinit var durationsEditHost: LinearLayout
    private lateinit var durationsEditBtn: Button
    private lateinit var durationsBackBtn: Button

    private var durationsEditing = false
    private val phaseEdits = mutableMapOf<String, EditText>()
    private val iqamahEdits = mutableMapOf<String, EditText>()
    private var lastDurationsClickMs = 0L

    private lateinit var clockRowContainer: LinearLayout
    private lateinit var clockText: TextView
    private lateinit var secondsText: TextView
    private lateinit var dateText: TextView
    private lateinit var hijriText: TextView
    private lateinit var mosqueText: TextView
    private lateinit var nextPrayerLabel: TextView
    private lateinit var nextPrayerCountdown: TextView
    private lateinit var nextCard: LinearLayout
    private lateinit var displayHost: LinearLayout
    private lateinit var alertText: TextView
    private lateinit var bannerText: TextView
    private lateinit var versionBadge: TextView
    private lateinit var statusDot: View
    private lateinit var settingsBtn: Button
    private lateinit var menuBtn: Button
    private lateinit var durationsBtn: Button
    private lateinit var prayerEditBtn: Button
    private var prayerEditMode = false

    private var lastMinuteRendered = ""
    private val bootRefMs = SystemClock.elapsedRealtime()
    private var fallbackStartEpochMs = 0L

    private var settingsDialogOpen = false
    private var settingsDialog: AlertDialog? = null

    private val defaultWilayas = listOf(
        "adrar", "chlef", "laghouat", "oum el bouaghi", "batna",
        "bejaia", "biskra", "bechar", "blida", "bouira",
        "tamanrasset", "tebessa", "tlemcen", "tiaret", "tizi ouzou",
        "alger", "djelfa", "jijel", "setif", "saida",
        "skikda", "sidi bel abbes", "annaba", "guelma", "constantine"
    )

    private val defaultBackgrounds = listOf("background1.jpg", "background2.jpg", "background3.jpg")

    private val tickRunnable = object : Runnable {
        override fun run() {
            try { updateClockAndPrayers() } catch (_: Exception) {}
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
            loadLocalAfterSalat()
            loadPendingApkIfExists()
            ensureMinManualClockFloor()

            buildUi()
            applyLanguageDirection()
            applyTheme()
            applyBackground(dynamic = true)
            applyFullscreen()
            updateNetworkIndicator()

            window.decorView.post { applyFullscreen() }
            window.decorView.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) applyFullscreen()
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                window.decorView.setOnSystemUiVisibilityChangeListener { visibility ->
                    if ((visibility and View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
                        window.decorView.postDelayed({ applyFullscreen() }, 150L)
                    }
                }
            }

            lastMinuteRendered = ""
            updateClockAndPrayers()
            handler.post(tickRunnable)

            handleFirstLaunchBackup()

            val firstInstallDone = prefs.getBoolean("initial_fetch_done", false)
            if (!firstInstallDone && (!downloadedScheduleFile().exists() || !downloadedDouasFile().exists())) {
                prefs.edit().putBoolean("initial_fetch_done", true).apply()
                downloadSchedulesFromGitHub(silentIfOffline = true)
                downloadDouasFromGitHub(silentIfOffline = true)
                downloadAfterSalatFromGitHub(silentIfOffline = true)
                downloadLogosFromGitHub(silentIfOffline = true)
            }

            val lastCheckMs = prefs.getLong("last_update_check_ms", 0L)
            val oneDayMs = 24L * 60L * 60L * 1000L
            if (isNetworkConnected() && System.currentTimeMillis() - lastCheckMs > oneDayMs) {
                prefs.edit().putLong("last_update_check_ms", System.currentTimeMillis()).apply()
                checkForUpdates(quiet = true)
            }
        } catch (e: Exception) {
            val tv = TextView(this).apply {
                setPadding(32, 32, 32, 32)
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.BLACK)
                text = "${getString(R.string.startup_error_prefix)} ${e.javaClass.simpleName} - ${e.message ?: ""}"
            }
            setContentView(tv)
        }
    }

    override fun onResume() {
        super.onResume()
        try { applyFullscreen(); updateNetworkIndicator() } catch (_: Exception) {}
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

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) { showSettingsDialog(); return true }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            event?.startTracking()
            if (durationsContainer.visibility == View.VISIBLE && !durationsEditing) {
                toggleDurationsEditing(); return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (durationsContainer.visibility == View.VISIBLE) {
                if (!durationsEditing) toggleDurationsEditing(); return true
            }
            showSettingsDialog(); return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    private fun fontScale(): Float = prefs.getFloat("font_scale", 1.0f).coerceIn(0.7f, 1.4f)
    private fun sp(base: Float): Float = base * fontScale()

    private fun handleFirstLaunchBackup() {
        if (prefs.getBoolean("first_launch_backup_checked", false)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                applyBackupOrDefaults()
                prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
            } else requestManageStoragePermission()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                applyBackupOrDefaults()
                prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
            } else ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
        } else {
            applyBackupOrDefaults()
            prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
        }
    }

    private fun applyBackupOrDefaults() {
        val backup = sharedBackupFile()
        if (backup.exists() && backup.length() > 0L) {
            try {
                val root = JSONObject(backup.readText())
                val s = root.optJSONObject("settings")
                if (s != null) applySettingsFromJson(s)
            } catch (_: Exception) {}
        }
        applyLanguageDirection()
        applyBackground(dynamic = true)
        applyTheme()
        lastMinuteRendered = ""
        updateClockAndPrayers()
    }

    private fun applySettingsFromJson(s: JSONObject) {
        val editor = prefs.edit()
        editor.putBoolean("settings_initialized", true)
        editor.putString("mosque_name", s.optString("mosque_name", getString(R.string.default_mosque_name)))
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
        if (iq != null) for (k in listOf("fajr", "dohr", "asr", "maghrib", "icha")) if (iq.has(k)) editor.putInt("iqamah_$k", iq.optInt(k, 10).coerceIn(0, 90))
        val ph = s.optJSONObject("phase_durations_seconds")
        if (ph != null) for (k in listOf("pre_adhan", "adhan_logo", "adhan_doua", "phone_reminder", "iqamah_countdown", "salat_logo", "after_salat_item")) if (ph.has(k)) editor.putInt("phase_$k", ph.optInt(k, 15).coerceIn(5, 3600))
        editor.apply()
    }

    private fun requestManageStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivityForResult(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }, REQ_MANAGE_STORAGE)
            } catch (_: Exception) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                catch (_: Exception) {
                    Toast.makeText(this, "Impossible d'ouvrir les paramètres", Toast.LENGTH_LONG).show()
                    prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (!prefs.getBoolean("first_launch_backup_checked", false)) {
                if (ok) applyBackupOrDefaults()
                prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
            } else maybeResumePendingApkDownload()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MANAGE_STORAGE) {
            if (!prefs.getBoolean("first_launch_backup_checked", false)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) applyBackupOrDefaults()
                prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
            } else maybeResumePendingApkDownload()
        }
    }

    private fun canWriteToDownloads(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Environment.isExternalStorageManager()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            else -> true
        }
    }

    private fun updatesDir(): File {
        return if (canWriteToDownloads()) {
            @Suppress("DEPRECATION")
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            File(File(dl, "Dz_Mosquee"), "updates").apply { mkdirs() }
        } else File(cacheDir, "updates").apply { mkdirs() }
    }

    private fun applyFullscreen() {
        val enabled = prefs.getBoolean("fullscreen_enabled", true)
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (enabled) {
                window.setDecorFitsSystemWindows(false)
                window.insetsController?.let {
                    it.hide(WindowInsets.Type.systemBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                window.setDecorFitsSystemWindows(true)
                window.insetsController?.show(WindowInsets.Type.systemBars())
            }
        } else {
            if (enabled) {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    private fun readTime(day: JSONObject?, key: String): String {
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
            if (v.isNotBlank() && v != "--:--") return normalizeDigits(v)
        }
        if (baseTimes != null) for (c in candidates) {
            val v = day.optString(c, "")
            if (v.isNotBlank() && v != "--:--") return normalizeDigits(v)
        }
        return "--:--"
    }

    private fun langCode(): String = prefs.getString("lang", "ar") ?: "ar"
    private fun isArabic(): Boolean = langCode() == "ar"
    private fun tr(fr: String, ar: String, en: String): String = when (langCode()) {
        "ar" -> ar; "en" -> en; else -> fr
    }

    private fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) when (ch) {
            in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
            in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
            else -> sb.append(ch)
        }
        return sb.toString()
    }

    private fun formatMmSs(totalSec: Long): String {
        val safeSec = totalSec.coerceAtLeast(0L)
        return normalizeDigits(String.format(Locale.US, "%02d:%02d", safeSec / 60L, safeSec % 60L))
    }

    private fun downloadedScheduleFile(): File = File(filesDir, "Times-1448.json")
    private fun downloadedDouasFile(): File = File(filesDir, "douas_default.json")
    private fun downloadedAfterSalatFile(): File = File(filesDir, "after_salat.json")
    private fun logosDir(): File = File(filesDir, "logos")

    private fun sharedBackupFile(): File {
        @Suppress("DEPRECATION")
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return File(File(dl, "Dz_Mosquee"), "dz_mosquee_backup.json")
    }

    private fun localBackupFile(): File = File(filesDir, "dz_mosquee_backup.json")

    private fun jsonFileVersion(file: File): String {
        if (!file.exists() || file.length() == 0L) return "?"
        return try {
            val root = JSONObject(file.readText())
            val v = root.optString("version", "").trim()
            if (v.isNotBlank()) v
            else SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(Date(file.lastModified()))
        } catch (_: Exception) { "?" }
    }

    private fun writeBackupJson() {
        try {
            val iqamahObj = JSONObject().apply {
                for (k in listOf("fajr", "dohr", "asr", "maghrib", "icha")) put(k, iqamahOffset(k, when (k) { "fajr" -> 20; "maghrib" -> 5; else -> 10 }))
            }
            val phasesObj = JSONObject().apply {
                put("pre_adhan", phaseDurationSec("pre_adhan", 600))
                put("adhan_logo", phaseDurationSec("adhan_logo", 90))
                put("adhan_doua", phaseDurationSec("adhan_doua", 120))
                put("phone_reminder", phaseDurationSec("phone_reminder", 60))
                put("iqamah_countdown", phaseDurationSec("iqamah_countdown", 120))
                put("salat_logo", phaseDurationSec("salat_logo", 420))
                put("after_salat_item", phaseDurationSec("after_salat_item", afterSalatDefaultSec))
            }
            val bgFile = prefs.getString("bg_file", "") ?: ""
            val bgObj = JSONObject().apply {
                put("mode", if (bgFile.isBlank() || bgFile == "none") "none" else "file")
                put("selected_file", bgFile)
                put("available_files", JSONArray(defaultBackgrounds))
                put("fallback_color", "#000000")
                put("dynamic_enabled", prefs.getBoolean("dynamic_bg_enabled", false))
            }
            val clockObj = JSONObject().apply {
                put("enabled", prefs.getBoolean("manual_clock_enabled", false))
                put("offset_minutes", prefs.getLong("manual_offset_minutes", 0L))
                put("min_date_iso", prefs.getString("manual_min_date_iso", todayIsoDate()) ?: todayIsoDate())
            }
            val settingsObj = JSONObject().apply {
                put("mosque_name", prefs.getString("mosque_name", getString(R.string.default_mosque_name)) ?: getString(R.string.default_mosque_name))
                put("wilaya", prefs.getString("wilaya", "alger") ?: "alger")
                put("lang", langCode())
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
                put("app_id", packageName)
                put("exported_at_iso", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
                put("source_version_name", currentVersionName())
                put("settings", settingsObj)
            }
            val jsonStr = root.toString(2)
            localBackupFile().writeText(jsonStr)
            if (canWriteToDownloads()) try {
                val shared = sharedBackupFile()
                shared.parentFile?.mkdirs()
                shared.writeText(jsonStr)
            } catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    private fun todayIsoDate(epochMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(Date(epochMs))

    private fun ensureMinManualClockFloor() {
        if (!prefs.getBoolean("manual_clock_enabled", false)) return
        val systemNow = System.currentTimeMillis()
        val effective = systemNow + prefs.getLong("manual_offset_minutes", 0L) * 60_000L
        if (effective < startOfDayEpochMs(systemNow)) {
            prefs.edit().putLong("manual_offset_minutes", 0L).putBoolean("manual_clock_enabled", false).apply()
        }
    }

    private fun startOfDayEpochMs(epochMs: Long): Long {
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = epochMs
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun loadLocalSchedules() {
        val file = downloadedScheduleFile()
        if (file.exists() && file.length() > 0L) try {
            val parsed = JSONObject(file.readText())
            if (parsed.optJSONArray("days") != null) { rootJson = parsed; return }
        } catch (_: Exception) {}
        for (assetName in listOf("Times-1448.json", "horaires_blida_1448.json")) try {
            val txt = assets.open(assetName).bufferedReader().use { it.readText() }
            rootJson = JSONObject(txt); return
        } catch (_: Exception) {}
        rootJson = null
    }

    private fun loadLocalDouas() {
        val file = downloadedDouasFile()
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

    private fun loadLocalAfterSalat() {
        val file = downloadedAfterSalatFile()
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
            val txt = assets.open("after_salat.json").bufferedReader().use { it.readText() }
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

    private fun loadPendingApkIfExists() {
        val savedPath = prefs.getString("pending_apk_path", "") ?: ""
        val savedVersion = prefs.getString("pending_apk_version", "") ?: ""
        if (savedPath.isNotBlank() && savedVersion.isNotBlank()) {
            val f = File(savedPath)
            if (f.exists() && f.length() > 0L && isRemoteVersionNewer(currentVersionName(), savedVersion)) {
                pendingApkFile = f; pendingApkVersion = savedVersion
            } else prefs.edit().remove("pending_apk_path").remove("pending_apk_version").apply()
        }
    }

    private fun getAvailableWilayas(): List<String> {
        val offsetsObj = rootJson?.optJSONObject("wilaya_offsets_minutes")
        if (offsetsObj != null && offsetsObj.length() > 0) {
            val list = mutableListOf<String>()
            val keys = offsetsObj.keys()
            while (keys.hasNext()) list.add(keys.next().lowercase(Locale.US))
            return list.sorted()
        }
        return defaultWilayas
    }

    private fun getAvailableBackgrounds(): List<String> {
        val list = mutableListOf("none")
        val dir = logosDir()
        if (dir.exists()) dir.listFiles()?.filter { it.isFile && it.name.startsWith("background") }?.map { it.name }?.forEach {
            if (!list.contains(it)) list.add(it)
        }
        for (b in defaultBackgrounds) if (!list.contains(b)) list.add(b)
        return list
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
        } catch (_: Exception) { "1.0.0" }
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
        } catch (_: Exception) { false }
    }

    private fun updateNetworkIndicator() {
        val online = isNetworkConnected()
        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (online) Color.parseColor("#22C55E") else Color.parseColor("#EF4444"))
        }
    }

    private fun applyLanguageDirection() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            mainBg.layoutDirection = if (isArabic()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            bottomBar.layoutDirection = if (isArabic()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            overlayContainer.layoutDirection = if (isArabic()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            overlayPrayerBar.layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        mosqueText.gravity = Gravity.CENTER
        settingsBtn.text = "⚙"
        durationsBtn.text = "⏱"
        prayerEditBtn.text = if (prayerEditMode) "✕" else "✎"
        menuBtn.text = "☰"
        updateNetworkIndicator()
    }

    private fun hijriOccasionKey(day: JSONObject?): String {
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

    private fun dayPeriodKey(hour: Int): String = when (hour) {
        in 4..6 -> "fajr"; in 7..11 -> "morning"; in 12..15 -> "dhuhr"
        in 16..17 -> "asr"; in 18..19 -> "maghrib"; else -> "night"
    }

    private fun assetsHas(path: String): Boolean {
        return try { assets.open(path).use { true } } catch (_: Exception) { false }
    }

    private fun applyBackground(dynamic: Boolean = true) {
        val bgFile = prefs.getString("bg_file", "") ?: ""
        val dynamicEnabled = prefs.getBoolean("dynamic_bg_enabled", false)
        val chosenFile: String = if (dynamicEnabled && dynamic) {
            val now = Date()
            val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(now)
            val days = rootJson?.optJSONArray("days")
            var matchedDay: JSONObject? = null
            if (days != null) for (i in 0 until days.length()) {
                val item = days.optJSONObject(i)
                if (item != null && item.optString("date") == isoDate) { matchedDay = item; break }
            }
            val occasion = hijriOccasionKey(matchedDay)
            val hour = Calendar.getInstance(tz).apply { timeInMillis = now.time }.get(Calendar.HOUR_OF_DAY)
            val period = dayPeriodKey(hour)
            listOf("bg_${occasion}.jpg", "bg_${occasion}.png", "bg_${period}.jpg", "bg_${period}.png", bgFile)
                .firstOrNull { name ->
                    name.isNotBlank() && name != "none" &&
                        (File(logosDir(), name).exists() || assetsHas("logos/$name"))
                } ?: bgFile
        } else bgFile

        if (chosenFile.isBlank() || chosenFile == "none") {
            rootFrame.background = null; rootFrame.setBackgroundColor(Color.BLACK); return
        }
        val bmp = loadLogoBitmap(chosenFile)
        if (bmp != null) rootFrame.background = BitmapDrawable(resources, bmp)
        else { rootFrame.background = null; rootFrame.setBackgroundColor(Color.BLACK) }
    }

    private fun roundIconButton(symbol: String, sizeDp: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = symbol
            textSize = sp(16f)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC111C30"))
                setStroke(1, Color.parseColor("#55FFFFFF"))
            }
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                (sizeDp * resources.displayMetrics.density).toInt(),
                (sizeDp * resources.displayMetrics.density).toInt()
            ).apply { setMargins(6, 0, 6, 0) }
            setOnClickListener { onClick() }
            minWidth = 0; minimumWidth = 0
        }
    }

    private fun buildUi() {
        rootFrame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        mainRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        mainBg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 16, 22, 8)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        menuBtn = Button(this).apply {
            text = "☰"
            textSize = sp(18f)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC111C30"))
                setStroke(1, Color.parseColor("#55FFFFFF"))
            }
            minWidth = 0; minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(46, 46)
            setOnClickListener { showSettingsDialog() }
        }
        topBar.addView(menuBtn)

        val centerTop = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        dateText = TextView(this).apply {
            textSize = sp(16f); gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
        }
        mosqueText = TextView(this).apply {
            textSize = sp(18f); gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
        }
        hijriText = TextView(this).apply {
            textSize = sp(15f); gravity = Gravity.CENTER
            setPadding(0, 2, 0, 0)
        }
        centerTop.addView(dateText)
        centerTop.addView(mosqueText)
        centerTop.addView(hijriText)
        topBar.addView(centerTop)

        statusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(16, 16).apply { setMargins(8, 0, 8, 0) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#22C55E"))
            }
        }
        topBar.addView(statusDot)
        mainBg.addView(topBar)

        alertText = TextView(this).apply {
            textSize = sp(13f); gravity = Gravity.CENTER_HORIZONTAL
            setTextColor(Color.parseColor("#EF4444")); setPadding(0, 4, 0, 0)
            visibility = View.GONE
        }
        mainBg.addView(alertText)

        clockRowContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 10, 0, 8)
        }

        val clockBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
        }
        clockText = TextView(this).apply {
            textSize = sp(92f); setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE); includeFontPadding = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        secondsText = TextView(this).apply {
            textSize = sp(38f); setTypeface(typeface, Typeface.BOLD)
            setPadding(6, 0, 0, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        clockBox.addView(clockText)
        clockBox.addView(secondsText)
        clockRowContainer.addView(clockBox)

        nextCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(14, 10, 14, 10)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC101827"))
                cornerRadius = 28f
                setStroke(2, Color.parseColor("#55E5B842"))
            }
        }
        nextPrayerCountdown = TextView(this).apply {
            textSize = sp(32f); setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        nextPrayerLabel = TextView(this).apply {
            textSize = sp(13f); gravity = Gravity.CENTER
        }
        nextCard.addView(nextPrayerCountdown)
        nextCard.addView(nextPrayerLabel)
        clockRowContainer.addView(nextCard)

        mainBg.addView(clockRowContainer)

        displayHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        mainBg.addView(displayHost)

        bannerText = TextView(this).apply {
            textSize = sp(17f); gravity = Gravity.CENTER; setPadding(16, 10, 16, 10)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 10, 0, 0) }
        }
        mainBg.addView(bannerText)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(mainBg)
        }
        mainRoot.addView(scroll)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 6, 18, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        versionBadge = TextView(this).apply {
            textSize = sp(13f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        prayerEditBtn = roundIconButton(if (prayerEditMode) "✕" else "✎", 42) {
            prayerEditMode = !prayerEditMode
            prayerEditBtn.text = if (prayerEditMode) "✕" else "✎"
            Toast.makeText(this@MainActivity, if (prayerEditMode) tr("Sélectionnez une prière", "اختر صلاة", "Select a prayer") else tr("Mode édition terminé", "انتهى وضع التعديل", "Edit finished"), Toast.LENGTH_SHORT).show()
            lastMinuteRendered = ""
            updateClockAndPrayers()
        }
        durationsBtn = roundIconButton("⏱", 42) { showDurationsScreen() }
        settingsBtn = roundIconButton("⚙", 42) { showSettingsDialog() }

        bottomBar.addView(versionBadge)
        bottomBar.addView(prayerEditBtn)
        bottomBar.addView(durationsBtn)
        bottomBar.addView(settingsBtn)
        mainRoot.addView(bottomBar)

        rootFrame.addView(mainRoot)

        overlayContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(40, 28, 40, 24)
            visibility = View.GONE; alpha = 0f
            isClickable = true; isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        overlayTitle = TextView(this).apply {
            textSize = sp(30f); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER; setPadding(0, 0, 0, 14)
        }
        overlayImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(420, 220).apply { setMargins(0, 4, 0, 12) }
            visibility = View.GONE
        }
        overlayText = TextView(this).apply {
            textSize = sp(96f); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER; setPadding(16, 8, 16, 8)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                .apply { gravity = Gravity.CENTER }
        }
        overlaySubText = TextView(this).apply {
            textSize = sp(24f); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER; setPadding(16, 4, 16, 16)
        }
        overlayPrayerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER; visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 8, 0, 0) }
        }
        overlayContainer.addView(overlayTitle)
        overlayContainer.addView(overlayImage)
        overlayContainer.addView(overlayText)
        overlayContainer.addView(overlaySubText)
        overlayContainer.addView(overlayPrayerBar)

        durationsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, 28, 40, 24)
            visibility = View.GONE
            isClickable = true; isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        durationsBackBtn = Button(this).apply {
            text = tr("← Retour", "← رجوع", "← Back")
            setOnClickListener {
                if (durationsEditing) {
                    durationsEditing = false
                    durationsEditBtn.text = tr("✏️ Modifier", "✏️ تعديل", "✏️ Edit")
                    durationsSummary.visibility = View.VISIBLE
                    durationsEditHost.removeAllViews()
                }
                durationsContainer.visibility = View.GONE
                mainRoot.visibility = View.VISIBLE
            }
        }
        val durTitle = TextView(this).apply {
            text = tr("Durées des phases et Iqamah", "مدد المراحل والإقامة", "Phase & Iqamah durations")
            textSize = sp(26f); setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER; setPadding(0, 8, 0, 8)
        }
        durationsSummary = TextView(this).apply {
            textSize = sp(18f); gravity = Gravity.CENTER; setPadding(0, 8, 0, 8)
        }
        durationsEditBtn = Button(this).apply {
            text = tr("✏️ Modifier", "✏️ تعديل", "✏️ Edit")
            setOnClickListener { toggleDurationsEditing() }
        }
        durationsEditHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        durationsContainer.addView(durationsBackBtn)
        durationsContainer.addView(durTitle)
        durationsContainer.addView(durationsSummary)
        durationsContainer.addView(durationsEditBtn)
        durationsContainer.addView(ScrollView(this).apply { addView(durationsEditHost) })

        val enterEdit = View.OnClickListener {
            val nowMs = SystemClock.elapsedRealtime()
            val isDouble = nowMs - lastDurationsClickMs < 400L
            lastDurationsClickMs = nowMs
            if (isDouble && !durationsEditing) toggleDurationsEditing()
        }
        durationsSummary.setOnClickListener(enterEdit)
        durationsSummary.setOnLongClickListener {
            if (!durationsEditing) toggleDurationsEditing(); true
        }
        durationsContainer.setOnLongClickListener {
            if (!durationsEditing) toggleDurationsEditing(); true
        }

        rootFrame.addView(overlayContainer)
        rootFrame.addView(durationsContainer)
        setContentView(rootFrame)
    }

    private fun themeColors(): Map<String, Int> {
        return when (prefs.getString("theme", "Sombre")) {
            "Blanc" -> mapOf(
                "bg" to Color.parseColor("#F8FAFC"), "accent" to Color.parseColor("#0F766E"),
                "text" to Color.parseColor("#0F172A"), "muted" to Color.parseColor("#475569"),
                "card" to Color.parseColor("#FFFFFF"), "border" to Color.parseColor("#CBD5E1")
            )
            "Emerald" -> mapOf(
                "bg" to Color.parseColor("#071E18"), "accent" to Color.parseColor("#34D399"),
                "text" to Color.parseColor("#FFFFFF"), "muted" to Color.parseColor("#9CC2B8"),
                "card" to Color.parseColor("#11332A"), "border" to Color.parseColor("#1F5A4B")
            )
            "Miqaty" -> mapOf(
                "bg" to Color.parseColor("#0B1220"), "accent" to Color.parseColor("#F0C24B"),
                "text" to Color.parseColor("#F5F7FA"), "muted" to Color.parseColor("#8A93A6"),
                "card" to Color.parseColor("#141C2E"), "border" to Color.parseColor("#1E2A44")
            )
            else -> mapOf(
                "bg" to Color.parseColor("#060B16"), "accent" to Color.parseColor("#E5B842"),
                "text" to Color.parseColor("#FFFFFF"), "muted" to Color.parseColor("#8A94A6"),
                "card" to Color.parseColor("#111C30"), "border" to Color.parseColor("#243656")
            )
        }
    }

    private fun applyTheme() {
        val c = themeColors()
        val hasBg = !(prefs.getString("bg_file", "") ?: "").isBlank() && prefs.getString("bg_file", "") != "none"
        mainBg.setBackgroundColor(if (hasBg) Color.parseColor("#88000000") else c["bg"]!!)
        bottomBar.setBackgroundColor(c["bg"]!!)
        overlayContainer.setBackgroundColor(Color.parseColor("#050B18"))
        durationsContainer.setBackgroundColor(c["bg"]!!)
        hijriText.setTextColor(c["accent"]!!)
        hijriText.textSize = sp(prefs.getInt("hijri_text_size_sp", 16).toFloat())
        dateText.setTextColor(Color.WHITE)
        mosqueText.setTextColor(c["text"]!!)
        clockText.setTextColor(c["text"]!!)
        secondsText.setTextColor(c["accent"]!!)
        nextPrayerCountdown.setTextColor(c["accent"]!!)
        nextPrayerLabel.setTextColor(c["text"]!!)
        bannerText.setTextColor(c["accent"]!!)
        bannerText.background = GradientDrawable().apply {
            setColor(c["card"]!!); cornerRadius = 14f; setStroke(2, c["border"]!!)
        }
        overlayTitle.setTextColor(Color.WHITE)
        overlayText.setTextColor(Color.WHITE)
        overlaySubText.setTextColor(Color.parseColor("#CBD5E1"))
        durationsSummary.setTextColor(c["text"]!!)

        val city = (prefs.getString("wilaya", "alger") ?: "alger")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        val modeLabel = modeDisplayLabel(prefs.getString("display_mode", "Cartes") ?: "Cartes")
        versionBadge.text = normalizeDigits("$city • $modeLabel • v${currentVersionName()}")
        versionBadge.setTextColor(c["muted"]!!)
    }

    private fun modeDisplayLabel(mode: String): String = when (mode) {
        "TV Mosquée" -> tr(getString(R.string.mode_tv), "شاشة المسجد", "Mosque TV")
        "Tableau" -> tr(getString(R.string.mode_table), "جدول", "Table")
        "Tableau Radio" -> tr("Tableau Radio", "جدول المسجد", "Mosque Table")
        else -> tr(getString(R.string.mode_cards), "بطاقات", "Cards")
    }

    private fun themeDisplayLabel(theme: String): String = when (theme) {
        "Blanc" -> tr(getString(R.string.theme_light), "أبيض", "White")
        "Emerald" -> tr(getString(R.string.theme_emerald), "زمردي", "Emerald")
        "Miqaty" -> tr("Miqaty", "ميقاتي", "Miqaty")
        else -> tr(getString(R.string.theme_dark), "داكن", "Dark")
    }

    private fun iqamahOffset(key: String, fallbackDefault: Int): Int {
        val prefKey = "iqamah_$key"
        if (prefs.contains(prefKey)) return prefs.getInt(prefKey, fallbackDefault)
        val jsonDefault = rootJson?.optJSONObject("iqamah_offsets_minutes")?.optInt(key, fallbackDefault)
        return jsonDefault ?: fallbackDefault
    }

    private fun phaseDurationSec(key: String, defaultSec: Int): Int {
        return prefs.getInt("phase_$key", defaultSec).coerceAtLeast(1)
    }

    private fun loadLogoBitmap(filename: String): Bitmap? {
        val cached = File(logosDir(), filename)
        if (cached.exists() && cached.length() > 0L) BitmapFactory.decodeFile(cached.absolutePath)?.let { return it }
        return try { assets.open("logos/$filename").use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }
    }

    private fun durationSummaryText(): String {
        val p = listOf(
            tr("Logo Adhan", "شعار الأذان", "Adhan logo") to phaseDurationSec("adhan_logo", 90),
            tr("Doua Adhan", "دعاء الأذان", "Adhan doua") to phaseDurationSec("adhan_doua", 120),
            tr("Téléphone", "الهاتف", "Phone") to phaseDurationSec("phone_reminder", 60),
            tr("Chrono Iqamah", "عد الإقامة", "Iqamah chrono") to phaseDurationSec("iqamah_countdown", 120),
            tr("Salat logo", "شعار الصلاة", "Salat logo") to phaseDurationSec("salat_logo", 420),
            tr("Doua/item", "ذكر/عنصر", "Doua/item") to phaseDurationSec("after_salat_item", afterSalatDefaultSec)
        )
        val i = listOf("fajr", "dohr", "asr", "maghrib", "icha").map {
            "${it.uppercase(Locale.US)} +${iqamahOffset(it, if (it == "fajr") 20 else if (it == "maghrib") 5 else 10)}${tr("m", "د", "m")}"
        }
        val sb = StringBuilder()
        sb.append(tr("Phases (sec) : ", "المراحل (ثانية): ", "Phases (sec): "))
        sb.append(p.joinToString(" • ") { "${it.first}=${it.second}" })
        sb.append("\n")
        sb.append(tr("Iqamah (min) : ", "الإقامة (دقيقة): ", "Iqamah (min): "))
        sb.append(i.joinToString(" • "))
        sb.append("\n\n")
        sb.append(tr("(Double-clic ou appui long pour modifier)", "(انقر مرتين أو اضغط مطولاً للتعديل)", "(Double-click or long-press to edit)"))
        return sb.toString()
    }

    private fun showDurationsScreen() {
        durationsEditing = false
        durationsEditBtn.text = tr("✏️ Modifier", "✏️ تعديل", "✏️ Edit")
        durationsSummary.text = durationSummaryText()
        durationsSummary.visibility = View.VISIBLE
        durationsEditHost.removeAllViews()
        durationsContainer.visibility = View.VISIBLE
        mainRoot.visibility = View.GONE
        lastDurationsClickMs = 0L
    }

    private fun toggleDurationsEditing() {
        durationsEditing = !durationsEditing
        if (durationsEditing) {
            durationsEditBtn.text = tr("✔ Enregistrer", "✔ حفظ", "✔ Save")
            durationsSummary.visibility = View.GONE
            durationsEditHost.removeAllViews()
            phaseEdits.clear(); iqamahEdits.clear()

            val phaseDefs = listOf(
                Triple("adhan_logo", tr("Logo Adhan", "شعار الأذان", "Adhan logo"), 90),
                Triple("adhan_doua", tr("Doua Adhan", "دعاء الأذان", "Adhan doua"), 120),
                Triple("phone_reminder", tr("Téléphone", "الهاتف", "Phone"), 60),
                Triple("iqamah_countdown", tr("Chrono Iqamah", "عد الإقامة", "Iqamah chrono"), 120),
                Triple("salat_logo", tr("Salat logo", "شعار الصلاة", "Salat logo"), 420),
                Triple("after_salat_item", tr("Doua/item", "ذكر/عنصر", "Doua/item"), 15)
            )
            for ((k, lbl, def) in phaseDefs) {
                durationsEditHost.addView(buildStepperRow(lbl, phaseDurationSec(k, def), 5, 3600) { newVal ->
                    phaseEdits[k]?.setText(newVal.toString())
                }.also { row -> (row.tag as? EditText)?.let { phaseEdits[k] = it } })
            }
            val iqDefaults = mapOf("fajr" to 20, "dohr" to 10, "asr" to 10, "maghrib" to 5, "icha" to 10)
            for ((k, def) in iqDefaults) {
                durationsEditHost.addView(buildStepperRow("Iqamah ${k.uppercase(Locale.US)}", iqamahOffset(k, def), 0, 90) { newVal ->
                    iqamahEdits[k]?.setText(newVal.toString())
                }.also { row -> (row.tag as? EditText)?.let { iqamahEdits[k] = it } })
            }
        } else {
            val editor = prefs.edit()
            for ((k, et) in phaseEdits) {
                val v = normalizeDigits(et.text.toString()).trim().toIntOrNull() ?: 15
                editor.putInt("phase_$k", v.coerceIn(5, 3600))
            }
            for ((k, et) in iqamahEdits) {
                val v = normalizeDigits(et.text.toString()).trim().toIntOrNull() ?: 10
                editor.putInt("iqamah_$k", v.coerceIn(0, 90))
            }
            editor.apply()
            writeBackupJson()
            lastCompletedCycleKey = ""
            durationsEditBtn.text = tr("✏️ Modifier", "✏️ تعديل", "✏️ Edit")
            durationsSummary.visibility = View.VISIBLE
            durationsSummary.text = durationSummaryText()
            durationsEditHost.removeAllViews()
            lastMinuteRendered = ""
            updateClockAndPrayers()
        }
    }

    private fun buildStepperRow(label: String, initial: Int, min: Int, max: Int, onChanged: (Int) -> Unit): LinearLayout {
        val c = themeColors()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 6)
        }
        val tv = TextView(this).apply {
            text = label; textSize = sp(16f); setTextColor(c["text"]!!)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val minus = Button(this).apply {
            text = "−"; textSize = sp(18f)
            layoutParams = LinearLayout.LayoutParams(64, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                val cur = normalizeDigits((row.tag as? EditText)?.text?.toString() ?: "0").toIntOrNull() ?: 0
                val nv = (cur - 1).coerceIn(min, max)
                (row.tag as? EditText)?.setText(nv.toString()); onChanged(nv)
            }
        }
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(initial.toString()); textSize = sp(16f); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(120, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val plus = Button(this).apply {
            text = "+"; textSize = sp(18f)
            layoutParams = LinearLayout.LayoutParams(64, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                val cur = normalizeDigits((row.tag as? EditText)?.text?.toString() ?: "0").toIntOrNull() ?: 0
                val nv = (cur + 1).coerceIn(min, max)
                (row.tag as? EditText)?.setText(nv.toString()); onChanged(nv)
            }
        }
        row.tag = et
        row.addView(tv); row.addView(minus); row.addView(et); row.addView(plus)
        return row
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
            val newText = if (trText.isNotEmpty() && !isArabic()) "$ar\n$trText" else ar
            setBannerTextAnimated(newText)
        }
    }

    private fun setBannerTextAnimated(newText: String) {
        if (bannerText.text.toString() == newText) return
        bannerText.animate().cancel()
        bannerText.animate().alpha(0f).setDuration(300L).withEndAction {
            bannerText.text = newText
            bannerText.animate().alpha(1f).setDuration(400L).start()
        }.start()
    }

    private fun formatHijriFallback(): String =
        normalizeDigits(tr(getString(R.string.hijri_fallback), "الجزائر — 1448 هـ", "Algeria — 1448 AH"))

    private fun parseTimeToMinutes(hhmm: String): Int? {
        val parts = normalizeDigits(hhmm).trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private fun epochForTodayTime(baseDayEpochMs: Long, hhmm: String): Long? {
        val mins = parseTimeToMinutes(hhmm) ?: return null
        val dayStart = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(Date(baseDayEpochMs))
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
            .parse("$dayStart ${String.format(Locale.US, "%02d:%02d", mins / 60, mins % 60)}")?.time
    }

    private fun showOverlayWithFade() {
        if (overlayContainer.visibility != View.VISIBLE) {
            overlayContainer.alpha = 0f; overlayContainer.visibility = View.VISIBLE
            overlayContainer.animate().alpha(1f).setDuration(250L).start()
        } else if (overlayContainer.alpha < 1f) overlayContainer.alpha = 1f
        mainRoot.visibility = View.INVISIBLE
    }

    private fun hideOverlay() {
        if (overlayContainer.visibility != View.GONE) {
            overlayContainer.animate().cancel()
            overlayContainer.alpha = 0f; overlayContainer.visibility = View.GONE
        }
        mainRoot.visibility = View.VISIBLE
    }

    private fun renderOverlayPrayerBar(prayers: List<Triple<String, String, String>>, activeKey: String) {
        val fiveKeys = listOf("fajr", "dohr", "asr", "maghrib", "icha")
        val fivePrayers = fiveKeys.mapNotNull { key -> prayers.firstOrNull { it.first == key } }.reversed()
        overlayPrayerBar.removeAllViews()
        overlayPrayerBar.visibility = View.VISIBLE
        for (p in fivePrayers) {
            val isActive = p.first == activeKey
            val pill = TextView(this).apply {
                text = normalizeDigits(p.third); textSize = sp(24f); setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(18, 10, 18, 10)
                if (isActive) background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2563EB")); cornerRadius = 18f
                } else background = null
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(8, 0, 8, 0) }
            }
            overlayPrayerBar.addView(pill)
        }
    }

    private fun updatePrayerOverlay(
        nowMs: Long, currentHhmm: String,
        prayers: List<Triple<String, String, String>>,
        defaultsIqamah: Map<String, Int>
    ) {
        val adhanKeys = listOf("fajr", "dohr", "asr", "maghrib", "icha")
        val d0 = phaseDurationSec("pre_adhan", 600)
        val d1 = phaseDurationSec("adhan_logo", 90)
        val d2 = phaseDurationSec("adhan_doua", 120)
        val d3 = phaseDurationSec("phone_reminder", 60)
        val d4Countdown = phaseDurationSec("iqamah_countdown", 120)
        val d5Salat = phaseDurationSec("salat_logo", 420)
        val d6PerDoua = phaseDurationSec("after_salat_item", afterSalatDefaultSec)
        val arrAfter = afterSalatArray
        val afterCount = arrAfter?.length() ?: 0
        val d6Total = if (afterCount > 0) afterCount * d6PerDoua else d6PerDoua
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(Date(nowMs))

        var matchedPhase: PrayerPhase = PrayerPhase.NONE
        var matchedKey = ""; var matchedLabel = ""
        var matchedAdhanMs = 0L; var matchedIqamahMs = 0L

        for (i in adhanKeys.indices) {
            val key = adhanKeys[i]
            val pTriple = prayers.firstOrNull { it.first == key } ?: continue
            val adhanMs = epochForTodayTime(nowMs, pTriple.third) ?: continue
            val iqamahMs = adhanMs + iqamahOffset(key, defaultsIqamah[key] ?: 10) * 60_000L
            val cycleId = "$dayKey-$key"
            if (cycleId == lastCompletedCycleKey) continue
            val end1 = adhanMs + d1 * 1000L
            val end2 = end1 + d2 * 1000L
            val end3 = end2 + d3 * 1000L
            val start4 = iqamahMs - d4Countdown * 1000L
            val end5 = iqamahMs + d5Salat * 1000L
            val end6 = end5 + d6Total * 1000L
            when {
                nowMs in (adhanMs - d0 * 1000L) until adhanMs -> matchedPhase = PrayerPhase.PRE_ADHAN
                nowMs in adhanMs until end1 -> matchedPhase = PrayerPhase.ADHAN_LOGO
                nowMs in end1 until end2 -> matchedPhase = PrayerPhase.ADHAN_DOUA
                nowMs in end2 until end3 -> matchedPhase = PrayerPhase.PHONE_REMINDER
                nowMs in start4 until iqamahMs -> matchedPhase = PrayerPhase.IQAMAH_COUNTDOWN
                nowMs in iqamahMs until end5 -> matchedPhase = PrayerPhase.SALAT_LOGO
                nowMs in end5 until end6 -> matchedPhase = PrayerPhase.AFTER_SALAT_DOUAS
                nowMs >= end6 && nowMs < end6 + 10_000L -> lastCompletedCycleKey = cycleId
            }
            if (matchedPhase != PrayerPhase.NONE) {
                matchedKey = key; matchedLabel = pTriple.second
                matchedAdhanMs = adhanMs; matchedIqamahMs = iqamahMs
                break
            }
        }

        if (matchedPhase == PrayerPhase.NONE) { hideOverlay(); activePrayerKey = ""; return }
        activePrayerKey = matchedKey; activePrayerLabel = matchedLabel
        activeAdhanEpochMs = matchedAdhanMs; activeIqamahEpochMs = matchedIqamahMs

        overlayContainer.setBackgroundColor(Color.parseColor("#050B18"))
        showOverlayWithFade()

        when (matchedPhase) {
            PrayerPhase.PRE_ADHAN -> {
                overlayImage.visibility = View.GONE; overlayPrayerBar.visibility = View.VISIBLE
                overlaySubText.visibility = View.VISIBLE; overlaySubText.textSize = sp(24f)
                overlayTitle.text = tr("Adhan $matchedLabel dans :", "أذان $matchedLabel بعد:", "$matchedLabel Adhan in:")
                val remSec = ((matchedAdhanMs - nowMs) / 1000L).coerceAtLeast(0L)
                overlayText.textSize = sp(136f); overlayText.text = formatMmSs(remSec)
                overlaySubText.text = normalizeDigits(currentHhmm)
                renderOverlayPrayerBar(prayers, matchedKey)
            }
            PrayerPhase.ADHAN_LOGO -> {
                overlayImage.visibility = View.GONE
                overlayTitle.text = tr("Adhan $matchedLabel", "أذان $matchedLabel", "Adhan $matchedLabel")
                overlayText.textSize = sp(116f); overlayText.text = tr("Adhan", "الأذان", "Adhan")
                overlaySubText.visibility = View.VISIBLE; overlaySubText.textSize = sp(26f)
                overlaySubText.text = normalizeDigits(currentHhmm)
                renderOverlayPrayerBar(prayers, matchedKey)
            }
            PrayerPhase.ADHAN_DOUA -> {
                overlayImage.visibility = View.GONE; overlayPrayerBar.visibility = View.GONE
                overlaySubText.visibility = View.VISIBLE; overlaySubText.textSize = sp(24f)
                overlayTitle.text = tr(getString(R.string.phase_adhan_doua_title), "دعاء بعد الأذان", "Supplication after Adhan")
                overlayText.textSize = sp(30f)
                overlayText.text = "اللَّهُمَّ رَبَّ هَذِهِ الدَّعْوَةِ التَّامَّةِ وَالصَّلَاةِ الْقَائِمَةِ آتِ مُحَمَّداً الْوَسِيلَةَ وَالْفَضِيلَةَ"
                val iqamahSec = ((activeIqamahEpochMs - nowMs) / 1000L).coerceAtLeast(0L)
                val iqamahClock = formatMmSs(iqamahSec)
                overlaySubText.text = tr("Iqamah dans $iqamahClock", "الإقامة بعد $iqamahClock", "Iqamah in $iqamahClock")
            }
            PrayerPhase.PHONE_REMINDER -> {
                overlayImage.visibility = View.GONE; overlayPrayerBar.visibility = View.GONE
                overlayTitle.text = tr(getString(R.string.phase_phone_reminder_title), "تنبيه مهم", "IMPORTANT REMINDER")
                overlayText.textSize = sp(34f)
                overlayText.text = tr(getString(R.string.phase_phone_reminder_body), "يرجى إغلاق الهاتف أو وضعه على الصامت", "Please turn off or silence your phone")
                overlaySubText.text = ""; overlaySubText.visibility = View.GONE
            }
            PrayerPhase.IQAMAH_COUNTDOWN -> {
                overlayImage.visibility = View.GONE
                overlayTitle.text = tr("Iqamah $matchedLabel dans :", "إقامة صلاة $matchedLabel بعد :", "$matchedLabel Iqamah in :")
                val remSec = ((activeIqamahEpochMs - nowMs) / 1000L).coerceAtLeast(0L)
                overlayText.textSize = sp(136f); overlayText.text = formatMmSs(remSec)
                overlaySubText.text = ""; overlaySubText.visibility = View.GONE
                renderOverlayPrayerBar(prayers, matchedKey)
            }
            PrayerPhase.SALAT_LOGO -> {
                overlayPrayerBar.visibility = View.GONE
                overlaySubText.visibility = View.VISIBLE; overlaySubText.textSize = sp(26f)
                overlayTitle.text = "${tr(getString(R.string.phase_salat_prefix), "الصلاة الآن", "PRAYER IN PROGRESS")} — $matchedLabel"
                val bmp = loadLogoBitmap("salatlogo1.png")
                if (bmp != null) {
                    overlayImage.visibility = View.VISIBLE; overlayImage.setImageBitmap(bmp); overlayText.text = ""
                } else {
                    overlayImage.visibility = View.GONE; overlayText.textSize = sp(64f); overlayText.text = "إقامة الصلاة"
                }
                val remSec = ((activeIqamahEpochMs + d5Salat * 1000L - nowMs) / 1000L).coerceAtLeast(0L)
                overlaySubText.text = formatMmSs(remSec)
            }
            PrayerPhase.AFTER_SALAT_DOUAS -> {
                overlayImage.visibility = View.GONE; overlayPrayerBar.visibility = View.GONE
                overlaySubText.visibility = View.VISIBLE; overlaySubText.textSize = sp(22f)
                val elapsedAfterMs = (nowMs - (activeIqamahEpochMs + d5Salat * 1000L)).coerceAtLeast(0L)
                val idx = if (afterCount > 0) ((elapsedAfterMs / (d6PerDoua * 1000L)).toInt() % afterCount) else 0
                val item = arrAfter?.optJSONObject(idx)
                val title = when (langCode()) {
                    "ar" -> item?.optString("title_ar", "أذكار بعد الصلاة").orEmpty()
                    "en" -> item?.optString("title_en", "After Prayer").orEmpty()
                    else -> item?.optString("title_fr", getString(R.string.phase_after_salat_title)).orEmpty()
                }
                val ar = item?.optString("ar", "").orEmpty()
                val sub = when (langCode()) {
                    "ar" -> ""
                    "en" -> item?.optString("en", "").orEmpty()
                    else -> item?.optString("fr", "").orEmpty()
                }
                overlayTitle.text = title
                overlayText.textSize = sp(32f); overlayText.text = ar
                overlaySubText.text = if (sub.isNotEmpty()) "$sub  •  ${normalizeDigits("${idx + 1}/$afterCount")}" else normalizeDigits("${idx + 1}/$afterCount")
            }
            PrayerPhase.NONE -> Unit
        }
    }

    private fun updateClockAndPrayers() {
        val elapsed = SystemClock.elapsedRealtime()
        rotateDouaIfNeeded(elapsed)

        val systemNowMs = System.currentTimeMillis()
        val lastMs = prefs.getLong("last_known_epoch_ms", 0L)
        val regressed = lastMs > 0L && systemNowMs < (lastMs - 5 * 60 * 1000L)

        val baseMs = if (regressed) {
            if (fallbackStartEpochMs == 0L) fallbackStartEpochMs = lastMs
            fallbackStartEpochMs + (elapsed - bootRefMs)
        } else {
            fallbackStartEpochMs = 0L
            if (systemNowMs > 1_700_000_000_000L) prefs.edit().putLong("last_known_epoch_ms", systemNowMs).apply()
            systemNowMs
        }

        val manualEnabled = prefs.getBoolean("manual_clock_enabled", false)
        val manualOffsetMin = prefs.getLong("manual_offset_minutes", 0L)
        val effectiveMs = if (manualEnabled) {
            val candidate = baseMs + manualOffsetMin * 60_000L
            val minFloor = startOfDayEpochMs(baseMs)
            if (candidate < minFloor) minFloor else candidate
        } else baseMs

        val now = Date(effectiveMs)
        val hhmm = normalizeDigits(SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(now))
        val ss = normalizeDigits(SimpleDateFormat("ss", Locale.US).apply { timeZone = tz }.format(now))
        clockText.text = hhmm
        secondsText.text = ss

        val isoDate = normalizeDigits(SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(now))
        val dateLocale = when (langCode()) { "ar" -> Locale("ar"); "en" -> Locale.ENGLISH; else -> Locale.FRENCH }
        val displayDate = normalizeDigits(SimpleDateFormat("EEEE d MMMM yyyy", dateLocale).apply { timeZone = tz }.format(now))
        mosqueText.text = prefs.getString("mosque_name", getString(R.string.default_mosque_name))
        dateText.text = displayDate

        val days = rootJson?.optJSONArray("days")
        var matchedDay: JSONObject? = null
        if (days != null) for (i in 0 until days.length()) {
            val item = days.optJSONObject(i)
            if (item != null && item.optString("date") == isoDate) { matchedDay = item; break }
        }

        if (prefs.getBoolean("dynamic_bg_enabled", false)) {
            val key = hijriOccasionKey(matchedDay) + "|" +
                dayPeriodKey(Calendar.getInstance(tz).apply { timeInMillis = effectiveMs }.get(Calendar.HOUR_OF_DAY))
            if (key != lastDynamicBgKey) { lastDynamicBgKey = key; applyBackground(dynamic = true) }
        }

        val missingDateMsg = if (matchedDay == null) {
            normalizeDigits(tr(
                "${getString(R.string.missing_schedule_date)} ($isoDate)",
                "لا توجد مواقيت لـ $isoDate في Times-1448.json",
                "No schedule found for $isoDate in Times-1448.json"
            ))
        } else ""

        if (missingDateMsg.isNotBlank() || regressed) {
            alertText.visibility = View.VISIBLE
            alertText.text = when {
                regressed -> tr(getString(R.string.clock_regression_alert), "تنبيه الساعة: تم رصد تاريخ سابق (وضع احتياطي)", "CLOCK ALERT: earlier system date detected (fallback mode)")
                else -> missingDateMsg
            }
        } else {
            alertText.visibility = View.GONE
        }

        val wilaya = (prefs.getString("wilaya", "alger") ?: "alger").lowercase(Locale.US)
        val offsetObj = rootJson?.optJSONObject("wilaya_offsets_minutes")?.optJSONObject(wilaya)

        fun adjustedTime(key: String): String {
            val raw = readTime(matchedDay, key)
            val off = offsetObj?.optInt(key, 0) ?: 0
            return if (off == 0 || raw == "--:--") raw else addMinutes(raw, off)
        }

        val prayers = listOf(
            Triple("fajr", tr(getString(R.string.prayer_fajr), "الفجر", "FAJR"), adjustedTime("fajr")),
            Triple("chourouq", tr(getString(R.string.prayer_chourouq), "الشروق", "SUNRISE"), adjustedTime("chourouq")),
            Triple("dohr", tr(getString(R.string.prayer_dohr), "الظهر", "DHUHR"), adjustedTime("dohr")),
            Triple("asr", tr(getString(R.string.prayer_asr), "العصر", "ASR"), adjustedTime("asr")),
            Triple("maghrib", tr(getString(R.string.prayer_maghrib), "المغرب", "MAGHRIB"), adjustedTime("maghrib")),
            Triple("icha", tr(getString(R.string.prayer_icha), "العشاء", "ISHA"), adjustedTime("icha"))
        )

        val defaultsIqamah = mapOf("fajr" to 20, "dohr" to 10, "asr" to 10, "maghrib" to 5, "icha" to 10)
        updatePrayerOverlay(effectiveMs, hhmm, prayers, defaultsIqamah)

        hijriText.text = buildHijriLabel(matchedDay)

        val nowMin = parseTimeToMinutes(hhmm) ?: 0
        var nextIdx = -1; var diffMin = -1
        for (i in prayers.indices) {
            val pMin = parseTimeToMinutes(prayers[i].third) ?: continue
            if (pMin > nowMin) { nextIdx = i; diffMin = pMin - nowMin; break }
        }

        if (nextIdx != -1) {
            val h = diffMin / 60; val m = diffMin % 60
            nextPrayerLabel.text = tr(
                "Next prayer • ${prayers[nextIdx].second}",
                "الصلاة القادمة • ${prayers[nextIdx].second}",
                "Next prayer • ${prayers[nextIdx].second}"
            )
            nextPrayerCountdown.text = normalizeDigits(
                if (h > 0) String.format(Locale.US, "%d:%02d", h, m)
                else String.format(Locale.US, "%02d:%02d", 0, m)
            )
        } else {
            val fajrMin = parseTimeToMinutes(prayers[0].third) ?: 0
            val minsLeft = (24 * 60 - nowMin) + fajrMin
            val h = minsLeft / 60; val m = minsLeft % 60
            nextPrayerLabel.text = tr(
                "Next prayer • Fajr (tomorrow)",
                "الصلاة القادمة • الفجر غداً",
                "Next prayer • Fajr (tomorrow)"
            )
            nextPrayerCountdown.text = normalizeDigits(
                if (h > 0) String.format(Locale.US, "%d:%02d", h, m)
                else String.format(Locale.US, "%02d:%02d", 0, m)
            )
        }

        val mode = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        clockRowContainer.visibility = if (mode == "Tableau" || mode == "Tableau Radio") View.GONE else View.VISIBLE

        if (hhmm == lastMinuteRendered && displayHost.childCount > 0) return
        lastMinuteRendered = hhmm
        renderDisplayMode(prayers, nextIdx, defaultsIqamah)
    }

    private fun buildHijriLabel(day: JSONObject?): String {
        if (day == null) return formatHijriFallback()
        val existing = when (langCode()) {
            "ar" -> day.optString("hijri_label_ar", "")
            "en" -> day.optString("hijri_label_en", "")
            else -> day.optString("hijri_label_fr", "")
        }
        if (existing.isNotBlank()) return normalizeDigits(existing)
        val dayNum = day.optInt("hijri_day", 0)
        val monthAr = day.optString("hijri_month_ar", "")
        val monthEn = day.optString("hijri_month_en", "")
        if (dayNum > 0 && (monthAr.isNotBlank() || monthEn.isNotBlank())) {
            return when (langCode()) {
                "ar" -> normalizeDigits("$dayNum $monthAr 1448 هـ")
                "en" -> normalizeDigits("$dayNum $monthEn 1448 AH")
                else -> normalizeDigits("$dayNum $monthAr 1448")
            }
        }
        val hijriIso = day.optString("hijri", "")
        if (hijriIso.isNotBlank()) return normalizeDigits(hijriIso)
        return formatHijriFallback()
    }

    private fun formatIqamahBadge(key: String, defaultsIqamah: Map<String, Int>): String {
        if (key == "chourouq") return ""
        val min = iqamahOffset(key, defaultsIqamah[key] ?: 10)
        return normalizeDigits(tr("+${min}m", "+${min}د", "+${min}m"))
    }

    private fun renderDisplayMode(prayers: List<Triple<String, String, String>>, nextIdx: Int, defaultsIqamah: Map<String, Int>) {
        val c = themeColors()
        val mode = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        if (displayHost.childCount > 0) {
            displayHost.animate().cancel()
            displayHost.animate().alpha(0f).setDuration(180L).withEndAction {
                displayHost.removeAllViews()
                buildDisplayModeContent(prayers, nextIdx, defaultsIqamah, c, mode)
                displayHost.alpha = 0f
                displayHost.animate().alpha(1f).setDuration(250L).start()
            }.start()
        } else buildDisplayModeContent(prayers, nextIdx, defaultsIqamah, c, mode)
    }

    private fun buildDisplayModeContent(
        prayers: List<Triple<String, String, String>>, nextIdx: Int,
        defaultsIqamah: Map<String, Int>, c: Map<String, Int>, mode: String
    ) {
        val isRtl = isArabic()
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        when (mode) {
            "Tableau Radio" -> {
                // ===== NOUVEAU MODE MOSQUÉE (inspiré de l'image : colonne gauche 5 prières + grand compte à rebours vert à droite) =====
                val rootRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#0A4A5A"))
                        cornerRadius = 16f
                        setStroke(2, Color.parseColor("#E5B842"))
                    }
                    setPadding(18, 14, 18, 14)
                    layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                }

                // Colonne gauche : 5 prières obligatoires
                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.42f)
                }
                val fiveKeys = listOf("fajr", "dohr", "asr", "maghrib", "icha")
                for (k in fiveKeys) {
                    val p = prayers.firstOrNull { it.first == k } ?: continue
                    val box = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor("#0B2238"))
                            cornerRadius = 8f
                            setStroke(1, Color.parseColor("#4FA3C7"))
                        }
                        setPadding(10, 8, 10, 8)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(0, 4, 0, 4) }
                        setOnClickListener {
                            if (prayerEditMode) showPrayerIqamahDialog(k, p.second, defaultsIqamah[k] ?: 10)
                        }
                    }
                    val timeTxt = TextView(this).apply {
                        text = normalizeDigits(p.third)
                        textSize = sp(28f); setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Color.parseColor("#B8FF9A"))
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) layoutDirection = View.LAYOUT_DIRECTION_LTR
                    }
                    val nameTxt = TextView(this).apply {
                        text = p.second
                        textSize = sp(20f); setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Color.parseColor("#DCEFFF"))
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    box.addView(timeTxt)
                    box.addView(nameTxt)
                    leftCol.addView(box)
                }
                rootRow.addView(leftCol)

                // Colonne droite : mosquée, dates, grand compte à rebours vert, horloge
                val rightCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.58f)
                    setPadding(18, 0, 0, 0)
                }

                val mosqueTitle = TextView(this).apply {
                    text = prefs.getString("mosque_name", getString(R.string.default_mosque_name))
                    textSize = sp(20f); setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#DCEFFF")); gravity = Gravity.CENTER
                }
                rightCol.addView(mosqueTitle)

                val nowDate = Date()
                val dateLocale = when (langCode()) { "ar" -> Locale("ar"); "en" -> Locale.ENGLISH; else -> Locale.FRENCH }
                val grDateTxt = TextView(this).apply {
                    text = normalizeDigits(SimpleDateFormat("d MMMM yyyy", dateLocale).apply { timeZone = tz }.format(nowDate))
                    textSize = sp(16f); setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#DCEFFF")); gravity = Gravity.CENTER
                }
                rightCol.addView(grDateTxt)

                val hijriForRadio = hijriText.text.toString()
                if (hijriForRadio.isNotBlank()) {
                    val hTxt = TextView(this).apply {
                        text = hijriForRadio
                        textSize = sp(16f); setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Color.parseColor("#FFE07A")); gravity = Gravity.CENTER
                    }
                    rightCol.addView(hTxt)
                }

                // Calcul du compte à rebours (Iqamah de la prière active ou Adhan de la prochaine)
                val nowSec = (System.currentTimeMillis() / 1000L) % 86400L
                val nowMin = parseTimeToMinutes(normalizeDigits(SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(nowDate))) ?: 0
                var labelCountdown = tr("الوقت المتبقي للإقامة", "الوقت المتبقي للإقامة", "Time left for Iqamah")
                var countdownSec: Long = 0L

                // 1) Chercher une prière dont l'Adhan est passé et l'Iqamah à venir
                var foundIqamah = false
                for (k in fiveKeys) {
                    val p = prayers.firstOrNull { it.first == k } ?: continue
                    val adhanMin = parseTimeToMinutes(p.third) ?: continue
                    val iqMin = adhanMin + iqamahOffset(k, defaultsIqamah[k] ?: 10)
                    if (nowMin in adhanMin until iqMin) {
                        val iqEpoch = startOfDayEpochMs(System.currentTimeMillis()) + iqMin * 60_000L
                        countdownSec = ((iqEpoch - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                        labelCountdown = tr("الوقت المتبقي للإقامة", "الوقت المتبقي للإقامة", "Time left for Iqamah")
                        foundIqamah = true
                        break
                    }
                }
                // 2) Sinon, compte à rebours vers la prochaine prière
                if (!foundIqamah) {
                    if (nextIdx != -1) {
                        val nextAdhanMin = parseTimeToMinutes(prayers[nextIdx].third) ?: nowMin
                        val diffMin = (nextAdhanMin - nowMin).coerceAtLeast(0)
                        countdownSec = diffMin * 60L - (nowSec % 60L)
                        labelCountdown = tr("الوقت المتبقي للأذان", "الوقت المتبقي للأذان", "Time left for Adhan")
                    }
                }

                val cdLabel = TextView(this).apply {
                    text = labelCountdown
                    textSize = sp(18f); setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#FFE07A")); gravity = Gravity.CENTER
                    setPadding(0, 8, 0, 4)
                }
                rightCol.addView(cdLabel)

                val cdBox = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#071826"))
                        cornerRadius = 12f
                        setStroke(2, Color.parseColor("#1F4E66"))
                    }
                    setPadding(24, 12, 24, 12)
                }
                val cdValue = TextView(this).apply {
                    text = formatMmSs(countdownSec)
                    textSize = sp(78f); setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#22FF44"))
                    gravity = Gravity.CENTER
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) layoutDirection = View.LAYOUT_DIRECTION_LTR
                }
                cdBox.addView(cdValue)
                rightCol.addView(cdBox)

                val liveClock = TextView(this).apply {
                    text = normalizeDigits(SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = tz }.format(nowDate))
                    textSize = sp(32f); setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE); gravity = Gravity.CENTER
                    setPadding(0, 8, 0, 0)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) layoutDirection = View.LAYOUT_DIRECTION_LTR
                }
                rightCol.addView(liveClock)

                rootRow.addView(rightCol)
                displayHost.addView(rootRow)
            }

            "Tableau" -> {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(c["card"]!!); cornerRadius = 16f; setStroke(2, c["border"]!!)
                    }
                    setPadding(16, 12, 16, 12)
                }
                val leftPanel = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.35f)
                }
                val analogView = AnalogClockView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        (190 * resources.displayMetrics.density).toInt(),
                        (190 * resources.displayMetrics.density).toInt()
                    )
                }
                leftPanel.addView(analogView)

                val now = Date()
                val dateLocale = when (langCode()) { "ar" -> Locale("ar"); "en" -> Locale.ENGLISH; else -> Locale.FRENCH }
                val smallDate = TextView(this).apply {
                    text = normalizeDigits(SimpleDateFormat("d MMMM yyyy • EEEE", dateLocale).apply { timeZone = tz }.format(now))
                    textSize = sp(12f); gravity = Gravity.CENTER; setTextColor(c["muted"]!!)
                    setPadding(0, 6, 0, 0)
                }
                leftPanel.addView(smallDate)
                row.addView(leftPanel)

                val rightPanel = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.65f)
                    setPadding(16, 0, 0, 0)
                }

                if (nextIdx != -1) {
                    val rem = ((parseTimeToMinutes(prayers[nextIdx].third) ?: 0) -
                        (parseTimeToMinutes(normalizeDigits(SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(now))) ?: 0))
                    val remTxt = normalizeDigits("${rem.coerceAtLeast(0)} min")
                    val nextBanner = TextView(this).apply {
                        text = if (isRtl) "${prayers[nextIdx].second} للأذان • $remTxt"
                        else "Adhan ${prayers[nextIdx].second} in • $remTxt"
                        textSize = sp(20f); setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setTextColor(c["accent"]!!)
                        setPadding(0, 6, 0, 10)
                    }
                    rightPanel.addView(nextBanner)
                }

                val table = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = GradientDrawable().apply {
                        setColor(c["bg"]!!); cornerRadius = 12f; setStroke(1, c["border"]!!)
                    }
                    setPadding(10, 8, 10, 8)
                    layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                }

                val header = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(4, 4, 4, 8)
                }
                val cols = if (isRtl)
                    listOf("الصلاة", "الأذان", "الإقامة", "المتبقي")
                else
                    listOf("Salah", "Adhan", "Iqamah", "Time left")
                for (h in cols) {
                    header.addView(TextView(this).apply {
                        text = h; textSize = sp(13f); setTypeface(typeface, Typeface.BOLD)
                        setTextColor(c["muted"]!!); gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                }
                table.addView(header)

                val nowDate = Date()
                val nowMin = parseTimeToMinutes(
                    normalizeDigits(SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(nowDate))
                ) ?: 0

                for (i in prayers.indices) {
                    val key = prayers[i].first
                    val adhan = prayers[i].third
                    val isNext = i == nextIdx
                    val iq = if (key == "chourouq" || adhan == "--:--") "—"
                    else normalizeDigits(addMinutes(adhan, iqamahOffset(key, defaultsIqamah[key] ?: 10)))
                    val leftTxt: String = run {
                        val pMin = parseTimeToMinutes(adhan) ?: return@run "—"
                        val diff = pMin - nowMin
                        if (diff < 0) "—" else "${diff.coerceAtLeast(0)}m"
                    }

                    val tr = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(4, 6, 4, 6)
                        if (isNext) background = GradientDrawable().apply {
                            setColor(c["card"]!!); cornerRadius = 8f; setStroke(2, c["accent"]!!)
                        }
                    }
                    val rowColor = if (isNext) c["accent"]!! else c["text"]!!
                    val vals = listOf(prayers[i].second, normalizeDigits(adhan), iq, leftTxt)

                    for ((idx, v) in vals.withIndex()) {
                        tr.addView(TextView(this).apply {
                            text = v
                            textSize = sp(if (idx == 0) 15f else 14f)
                            setTypeface(typeface, if (idx == 0 || isNext) Typeface.BOLD else Typeface.NORMAL)
                            setTextColor(rowColor)
                            gravity = Gravity.CENTER
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                            if (idx == 1 || idx == 2) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                                }
                            }
                            setOnClickListener {
                                if (prayerEditMode && key != "chourouq") {
                                    showPrayerIqamahDialog(key, prayers[i].second, defaultsIqamah[key] ?: 10)
                                }
                            }
                        })
                    }
                    table.addView(tr)
                    if (i < prayers.lastIndex) table.addView(View(this).apply {
                        setBackgroundColor(c["border"]!!)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    })
                }

                rightPanel.addView(table)
                row.addView(rightPanel)
                displayHost.addView(row)
            }

            else -> {
                val rows = if (isLandscape) listOf(prayers) else listOf(prayers.take(3), prayers.drop(3))
                for (group in rows) {
                    val cardsRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        setPadding(0, 4, 0, 4)
                    }
                    for (i in group.indices) {
                        val globalIdx = prayers.indexOfFirst { it.first == group[i].first }
                        val key = group[i].first
                        val isNext = globalIdx == nextIdx
                        val bg = GradientDrawable().apply {
                            if (isNext) { setColor(Color.parseColor("#2563EB")); cornerRadius = 16f }
                            else { setColor(Color.parseColor("#CC101827")); cornerRadius = 16f; setStroke(1, Color.parseColor("#334155")) }
                        }
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                            background = bg
                            setPadding(8, 10, 8, 10)
                            isClickable = true; isFocusable = true
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                                .apply { setMargins(4, 0, 4, 0) }
                            setOnClickListener {
                                if (prayerEditMode && key != "chourouq") showPrayerIqamahDialog(key, group[i].second, defaultsIqamah[key] ?: 10)
                            }
                            setOnLongClickListener {
                                if (key != "chourouq") { showPrayerIqamahDialog(key, group[i].second, defaultsIqamah[key] ?: 10); true } else false
                            }
                        }
                        if (prayerEditMode) {
                            card.background = GradientDrawable().apply {
                                setColor(Color.parseColor("#CC101827")); cornerRadius = 16f
                                setStroke((2 * resources.displayMetrics.density).toInt(), Color.parseColor("#E5B842"))
                            }
                        }
                        card.addView(TextView(this).apply {
                            text = group[i].second; textSize = sp(14f); gravity = Gravity.CENTER
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(if (isNext) Color.WHITE else Color.parseColor("#CBD5E1"))
                        })
                        card.addView(TextView(this).apply {
                            text = normalizeDigits(group[i].third); textSize = sp(26f); gravity = Gravity.CENTER
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(Color.WHITE)
                            setPadding(0, 2, 0, 0)
                        })
                        val iqText = if (key == "chourouq") "" else {
                            val adhan = group[i].third
                            if (adhan == "--:--") ""
                            else if (isNext) normalizeDigits(addMinutes(adhan, iqamahOffset(key, defaultsIqamah[key] ?: 10)))
                            else formatIqamahBadge(key, defaultsIqamah)
                        }
                        card.addView(TextView(this).apply {
                            text = iqText
                            textSize = sp(12f); gravity = Gravity.CENTER
                            setTextColor(if (isNext) Color.parseColor("#FDE68A") else c["muted"]!!)
                        })
                        cardsRow.addView(card)
                    }
                    displayHost.addView(cardsRow)
                }
            }
        }
    }

    private fun showPrayerIqamahDialog(key: String, prayerLabel: String, fallback: Int) {
        if (key == "chourouq") return
        val picker = NumberPicker(this).apply {
            minValue = 0; maxValue = 90
            value = iqamahOffset(key, fallback).coerceIn(minValue, maxValue)
            wrapSelectorWheel = false
            setFormatter { value -> "$value min" }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 12, 24, 4)
            addView(TextView(this@MainActivity).apply {
                text = tr("Délai entre Adhan et Iqamah", "المدة بين الأذان والإقامة", "Delay between Adhan and Iqamah")
                textSize = sp(16f); gravity = Gravity.CENTER; setPadding(0, 0, 0, 8)
            })
            addView(picker)
        }
        AlertDialog.Builder(this)
            .setTitle(tr("Réglage — $prayerLabel", "إعداد — $prayerLabel", "Settings — $prayerLabel"))
            .setView(content)
            .setNegativeButton(tr("Annuler", "إلغاء", "Cancel"), null)
            .setPositiveButton(tr("Enregistrer", "حفظ", "Save")) { _, _ ->
                prefs.edit().putInt("iqamah_$key", picker.value).apply()
                writeBackupJson()
                lastMinuteRendered = ""
                updateClockAndPrayers()
                Toast.makeText(this, tr("Iqamah mise à jour", "تم تحديث الإقامة", "Iqamah updated"), Toast.LENGTH_SHORT).show()
            }
            .show()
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

        val readyApk = pendingApkFile
        if (readyApk != null && readyApk.exists() && readyApk.length() > 0L) {
            layout.addView(Button(this).apply {
                text = tr("Installer MAJ v$pendingApkVersion", "تثبيت التحديث v$pendingApkVersion", "Install update v$pendingApkVersion")
                setOnClickListener { triggerManualApkInstall(readyApk) }
            })
        }

        layout.addView(TextView(this).apply {
            text = tr(getString(R.string.settings_mosque_name), "اسم المسجد:", "Mosque name:")
            setTypeface(typeface, Typeface.BOLD)
        })
        val nameInput = EditText(this).apply {
            setText(prefs.getString("mosque_name", getString(R.string.default_mosque_name)))
        }
        layout.addView(nameInput)

        val wilayas = getAvailableWilayas()
        val currentWilaya = (prefs.getString("wilaya", "alger") ?: "alger").lowercase(Locale.US)
        layout.addView(TextView(this).apply {
            text = tr(getString(R.string.settings_wilaya_25), "المدينة / الولاية (25 ولاية):", "City / Wilaya (25 cities):")
            setTypeface(typeface, Typeface.BOLD); setPadding(0, 12, 0, 4)
        })
        val wilayaSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, wilayas)
            setSelection(wilayas.indexOf(currentWilaya).coerceAtLeast(0))
        }
        layout.addView(wilayaSpinner)

        val backgrounds = getAvailableBackgrounds()
        val currentBg = prefs.getString("bg_file", "none") ?: "none"
        layout.addView(TextView(this).apply {
            text = tr(getString(R.string.settings_background_black), "خلفية الشاشة (الافتراضي: أسود):", "Background (default: Black):")
            setTypeface(typeface, Typeface.BOLD); setPadding(0, 12, 0, 4)
        })
        val bgSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, backgrounds)
            setSelection(backgrounds.indexOf(currentBg).coerceAtLeast(0))
        }
        layout.addView(bgSpinner)

        val dynamicBgCheck = CheckBox(this).apply {
            text = tr("Fond dynamique (occasion + période)", "خلفية ديناميكية (مناسبة + وقت)", "Dynamic background (occasion + period)")
            isChecked = prefs.getBoolean("dynamic_bg_enabled", false)
        }
        layout.addView(dynamicBgCheck)

        layout.addView(TextView(this).apply {
            text = tr(getString(R.string.settings_hijri_size), "حجم خط التاريخ الهجري (sp):", "Hijri font size (sp):")
            setTypeface(typeface, Typeface.BOLD); setPadding(0, 12, 0, 4)
        })
        val hijriSizeInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(normalizeDigits(prefs.getInt("hijri_text_size_sp", 16).toString()))
        }
        layout.addView(hijriSizeInput)

        layout.addView(TextView(this).apply {
            text = tr("Échelle de police (0.7 - 1.4):", "مقياس الخط (0.7 - 1.4):", "Font scale (0.7 - 1.4):")
            setTypeface(typeface, Typeface.BOLD); setPadding(0, 12, 0, 4)
        })
        val fontScaleInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", prefs.getFloat("font_scale", 1.0f)))
        }
        layout.addView(fontScaleInput)

        val fullscreenCheck = CheckBox(this).apply {
            text = tr("Plein écran", "ملء الشاشة", "Fullscreen")
            isChecked = prefs.getBoolean("fullscreen_enabled", true)
        }
        layout.addView(fullscreenCheck)

        val manualCheck = CheckBox(this).apply {
            text = tr(getString(R.string.settings_manual_clock), "ضبط يدوي للتاريخ/الوقت (الحد الأدنى اليوم)", "Manual date/time (min today)")
            isChecked = prefs.getBoolean("manual_clock_enabled", false)
        }
        layout.addView(manualCheck)

        var chosenManualEpochMs = System.currentTimeMillis() + prefs.getLong("manual_offset_minutes", 0L) * 60_000L
        val pickDateBtn = Button(this).apply {
            text = tr(getString(R.string.settings_pick_datetime), "اختيار التاريخ والوقت", "Pick manual date/time")
            setOnClickListener {
                val nowFloor = startOfDayEpochMs(System.currentTimeMillis())
                val cal = Calendar.getInstance(tz).apply { timeInMillis = maxOf(chosenManualEpochMs, System.currentTimeMillis()) }
                DatePickerDialog(this@MainActivity, { _, y, m, d ->
                    TimePickerDialog(this@MainActivity, { _, h, min ->
                        val picked = Calendar.getInstance(tz).apply {
                            set(y, m, d, h, min, 0); set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        if (picked < nowFloor) {
                            Toast.makeText(this@MainActivity, tr(getString(R.string.settings_min_date_today), "الحد الأدنى: اليوم", "Min date: today"), Toast.LENGTH_SHORT).show()
                        } else {
                            chosenManualEpochMs = picked
                            text = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }.format(Date(picked))
                        }
                    }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                    datePicker.minDate = nowFloor
                }.show()
            }
        }
        layout.addView(pickDateBtn)

        val langs = arrayOf("ar", "fr", "en")
        var selectedLang = langCode()
        val langBtn = Button(this).apply {
            text = tr("Langue : ", "اللغة: ", "Language: ") + when (selectedLang) {
                "ar" -> "العربية"; "en" -> "English"; else -> "Français"
            }
            setOnClickListener {
                selectedLang = langs[(langs.indexOf(selectedLang) + 1) % langs.size]
                text = tr("Langue : ", "اللغة: ", "Language: ") + when (selectedLang) {
                    "ar" -> "العربية"; "en" -> "English"; else -> "Français"
                }
            }
        }
        layout.addView(langBtn)

        val themes = arrayOf("Sombre", "Blanc", "Emerald", "Miqaty")
        var selectedTheme = prefs.getString("theme", "Sombre") ?: "Sombre"
        val themeBtn = Button(this).apply {
            text = tr("Thème : ", "المظهر: ", "Theme: ") + themeDisplayLabel(selectedTheme)
            setOnClickListener {
                selectedTheme = themes[(themes.indexOf(selectedTheme) + 1) % themes.size]
                text = tr("Thème : ", "المظهر: ", "Theme: ") + themeDisplayLabel(selectedTheme)
            }
        }
        layout.addView(themeBtn)

        val modes = arrayOf("Cartes", "Tableau", "Tableau Radio")
        var selectedMode = prefs.getString("display_mode", "Cartes") ?: "Cartes"
        val modeBtn = Button(this).apply {
            text = tr("Affichage : ", "العرض: ", "Display: ") + modeDisplayLabel(selectedMode)
            setOnClickListener {
                selectedMode = modes[(modes.indexOf(selectedMode) + 1) % modes.size]
                text = tr("Affichage : ", "العرض: ", "Display: ") + modeDisplayLabel(selectedMode)
            }
        }
        layout.addView(modeBtn)

        layout.addView(TextView(this).apply {
            text = tr(getString(R.string.settings_phase_durations), "مدد (pre-adhan / reset):", "Durations (pre-adhan / reset):")
            setTypeface(typeface, Typeface.BOLD); setPadding(0, 14, 0, 4)
        })
        val preAdhanRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        preAdhanRow.addView(TextView(this).apply {
            text = "0. Pré-alerte Adhan (s)"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.6f)
        })
        val preAdhanEdit = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(normalizeDigits(phaseDurationSec("pre_adhan", 600).toString()))
            layoutParams = LinearLayout.LayoutParams(150, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        preAdhanRow.addView(preAdhanEdit)
        layout.addView(preAdhanRow)

        layout.addView(Button(this).apply {
            text = tr("↺ Réinitialiser les durées", "↺ إعادة تعيين المدد", "↺ Reset durations")
            setOnClickListener {
                val ed = prefs.edit()
                ed.remove("phase_pre_adhan")
                for (k in listOf("adhan_logo", "adhan_doua", "phone_reminder", "iqamah_countdown", "salat_logo", "after_salat_item")) ed.remove("phase_$k")
                for (k in listOf("fajr", "dohr", "asr", "maghrib", "icha")) ed.remove("iqamah_$k")
                ed.apply()
                Toast.makeText(this@MainActivity, tr("Durées réinitialisées", "تمت إعادة تعيين المدد", "Durations reset"), Toast.LENGTH_SHORT).show()
                lastCompletedCycleKey = ""
                updateClockAndPrayers()
            }
        })

        val timesVer = jsonFileVersion(downloadedScheduleFile())
        layout.addView(Button(this).apply {
            text = tr("تحميل Times-1448.json (v$timesVer)", "تحميل Times-1448.json (v$timesVer)", "Download Times-1448.json (v$timesVer)")
            setOnClickListener { downloadSchedulesFromGitHub(silentIfOffline = false) }
        })

        val douasVer = jsonFileVersion(downloadedDouasFile())
        val afterVer = jsonFileVersion(downloadedAfterSalatFile())
        layout.addView(Button(this).apply {
            text = tr(
                "تحميل الأذكار (v$douasVer) + أذكار بعد الصلاة (v$afterVer)",
                "تحميل الأذكار (v$douasVer) + أذكار بعد الصلاة (v$afterVer)",
                "Download Douas (v$douasVer) + After Salat (v$afterVer)"
            )
            setOnClickListener {
                downloadDouasFromGitHub(silentIfOffline = false)
                downloadAfterSalatFromGitHub(silentIfOffline = false)
            }
        })

        layout.addView(Button(this).apply {
            text = tr(getString(R.string.download_logos_bg), "تحميل الشعارات والخلفيات", "Download Logos + Backgrounds")
            setOnClickListener { downloadLogosFromGitHub(silentIfOffline = false) }
        })
        layout.addView(Button(this).apply {
            text = tr(getString(R.string.backup_save_json), "حفظ نسخة احتياطية JSON", "Save backup JSON")
            setOnClickListener {
                writeBackupJson()
                val msg = if (canWriteToDownloads()) sharedBackupFile().absolutePath else localBackupFile().absolutePath
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            }
        })
        layout.addView(Button(this).apply {
            text = tr(getString(R.string.check_apk_update), "التحقق من تحديث التطبيق", "Check APK update")
            setOnClickListener { checkForUpdates(quiet = false) }
        })
        layout.addView(Button(this).apply {
            text = tr("Autoriser stockage (Downloads)", "السماح بالتخزين (التنزيلات)", "Allow storage (Downloads)")
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) requestManageStoragePermission()
                else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    ActivityCompat.requestPermissions(
                        this@MainActivity,
                        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE),
                        REQ_STORAGE
                    )
                } else Toast.makeText(this@MainActivity, tr("Déjà autorisé", "مسموح مسبقاً", "Already granted"), Toast.LENGTH_SHORT).show()
            }
        })

        settingsDialogOpen = true
        settingsDialog = AlertDialog.Builder(this)
            .setTitle(tr(getString(R.string.settings_title), "الإعدادات", "Settings"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton(tr(getString(R.string.settings_save), "حفظ", "Save")) { _, _ ->
                val chosenWilaya = wilayas.getOrElse(wilayaSpinner.selectedItemPosition) { "alger" }
                val chosenBg = backgrounds.getOrElse(bgSpinner.selectedItemPosition) { "none" }
                val hijriSp: Int = (normalizeDigits(hijriSizeInput.text.toString()).trim().toIntOrNull() ?: 16).coerceIn(10, 32)
                val newScale: Float = (fontScaleInput.text.toString().toFloatOrNull() ?: 1.0f).coerceIn(0.7f, 1.4f)
                val nowFloor = startOfDayEpochMs(System.currentTimeMillis())
                val offsetMin: Long = if (manualCheck.isChecked) {
                    val clampedTarget = maxOf(chosenManualEpochMs, nowFloor)
                    ((clampedTarget - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                } else 0L

                val editor = prefs.edit()
                    .putBoolean("settings_initialized", true)
                    .putString("mosque_name", nameInput.text.toString().trim().ifEmpty { getString(R.string.default_mosque_name) })
                    .putString("wilaya", chosenWilaya)
                    .putString("bg_file", chosenBg)
                    .putBoolean("dynamic_bg_enabled", dynamicBgCheck.isChecked)
                    .putInt("hijri_text_size_sp", hijriSp)
                    .putFloat("font_scale", newScale)
                    .putBoolean("fullscreen_enabled", fullscreenCheck.isChecked)
                    .putBoolean("manual_clock_enabled", manualCheck.isChecked)
                    .putLong("manual_offset_minutes", offsetMin)
                    .putString("manual_min_date_iso", todayIsoDate())
                    .putString("lang", selectedLang)
                    .putString("theme", selectedTheme)
                    .putString("display_mode", selectedMode)

                val preAdhanVal = normalizeDigits(preAdhanEdit.text.toString()).trim().toIntOrNull() ?: 600
                editor.putInt("phase_pre_adhan", preAdhanVal.coerceIn(5, 3600))
                editor.apply()

                writeBackupJson()
                lastCompletedCycleKey = ""
                lastDynamicBgKey = ""
                applyLanguageDirection()
                applyBackground(dynamic = true)
                applyTheme()
                applyFullscreen()
                lastMinuteRendered = ""
                lastDouaTickMs = 0L
                updateClockAndPrayers()
            }
            .setNegativeButton(tr(getString(R.string.settings_close), "إغلاق", "Close"), null)
            .setOnDismissListener {
                settingsDialogOpen = false
                settingsDialog = null
            }
            .show()
    }

    private fun refreshSettingsDialogIfOpen() {
        if (settingsDialogOpen && settingsDialog?.isShowing == true) {
            settingsDialog?.dismiss()
            showSettingsDialog()
        }
    }

    private fun downloadSchedulesFromGitHub(silentIfOffline: Boolean) {
        val rawUrl = "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/schedules/Times-1448.json"
        if (!silentIfOffline) Toast.makeText(this, tr(getString(R.string.download_in_progress), "جاري التحميل...", "Downloading..."), Toast.LENGTH_SHORT).show()
        thread {
            try {
                val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 10000 }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val parsed = JSONObject(body)
                    if (parsed.optJSONArray("days") != null) {
                        downloadedScheduleFile().writeText(body)
                        runOnUiThread {
                            rootJson = parsed; lastMinuteRendered = ""
                            updateNetworkIndicator(); updateClockAndPrayers()
                            if (!silentIfOffline) Toast.makeText(this, tr(getString(R.string.schedules_updated), "تم تحديث المواقيت.", "Schedules updated."), Toast.LENGTH_LONG).show()
                            refreshSettingsDialogIfOpen()
                        }
                        return@thread
                    }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) runOnUiThread { Toast.makeText(this, getString(R.string.status_offline), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun downloadDouasFromGitHub(silentIfOffline: Boolean) {
        val rawUrl = "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/douas/default.json"
        thread {
            try {
                val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 10000 }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val parsed = JSONObject(body)
                    val items = parsed.optJSONArray("items")
                    if (items != null && items.length() > 0) {
                        downloadedDouasFile().writeText(body)
                        runOnUiThread {
                            douasArray = items
                            douasRotationSec = parsed.optInt("rotation_seconds", 25).coerceAtLeast(5)
                            lastDouaTickMs = 0L
                            updateNetworkIndicator()
                            rotateDouaIfNeeded(SystemClock.elapsedRealtime())
                            if (!silentIfOffline) Toast.makeText(this, tr(getString(R.string.douas_updated), "تم تحديث الأذكار.", "Douas updated."), Toast.LENGTH_LONG).show()
                            refreshSettingsDialogIfOpen()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) runOnUiThread { Toast.makeText(this, getString(R.string.status_offline), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun downloadAfterSalatFromGitHub(silentIfOffline: Boolean) {
        val rawUrl = "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/douas/after_salat.json"
        thread {
            try {
                val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 10000 }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val parsed = JSONObject(body)
                    val items = parsed.optJSONArray("items")
                    if (items != null && items.length() > 0) {
                        downloadedAfterSalatFile().writeText(body)
                        runOnUiThread {
                            afterSalatArray = items
                            afterSalatDefaultSec = parsed.optInt("default_duration_seconds", 15).coerceAtLeast(5)
                            if (!silentIfOffline) Toast.makeText(this, tr(getString(R.string.after_salat_updated), "تم تحديث أذكار بعد الصلاة.", "After Salat updated."), Toast.LENGTH_LONG).show()
                            refreshSettingsDialogIfOpen()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) runOnUiThread { Toast.makeText(this, getString(R.string.status_offline), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun downloadLogosFromGitHub(silentIfOffline: Boolean) {
        val files = listOf(
            "adhanlogo1.png", "adhanlogo2.png", "adhanlogo3.png", "adhanlogo4.png", "adhanlogo5.png",
            "salatlogo1.png", "background1.jpg", "background2.jpg", "background3.jpg",
            "bg_ramadan.jpg", "bg_eid_fitr.jpg", "bg_eid_adha.jpg", "bg_achoura.jpg",
            "bg_mawlid.jpg", "bg_new_hijri_year.jpg",
            "bg_fajr.jpg", "bg_morning.jpg", "bg_dhuhr.jpg", "bg_asr.jpg", "bg_maghrib.jpg", "bg_night.jpg"
        )
        thread {
            var okCount = 0
            val dir = logosDir().apply { mkdirs() }
            for (name in files) {
                try {
                    val conn = (URL("https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/logos/$name").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000; readTimeout = 10000
                    }
                    if (conn.responseCode == 200) {
                        val out = File(dir, name)
                        conn.inputStream.use { inp -> FileOutputStream(out).use { outS -> inp.copyTo(outS) } }
                        okCount++
                    }
                } catch (_: Exception) {}
            }
            if (!silentIfOffline) runOnUiThread {
                applyBackground(dynamic = true); applyTheme()
                Toast.makeText(this, normalizeDigits("Logos/BG: $okCount/${files.size}"), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun isRemoteVersionNewer(current: String, remote: String): Boolean {
        val cParts = normalizeDigits(current).split(".").map { it.toIntOrNull() ?: 0 }
        val rParts = normalizeDigits(remote).split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(cParts.size, rParts.size)
        for (i in 0 until maxLen) {
            val c = cParts.getOrElse(i) { 0 }
            val r = rParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun checkForUpdates(quiet: Boolean = false) {
        if (!quiet) Toast.makeText(this, tr(getString(R.string.checking_update), "جاري التحقق...", "Checking..."), Toast.LENGTH_SHORT).show()
        thread {
            try {
                val conn = (URL("https://api.github.com/repos/gcomptedz/Dz_Mosquee/releases/latest").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 8000; readTimeout = 8000
                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val latestTag = json.optString("tag_name", "").removePrefix("v").trim()
                    val current = currentVersionName().trim()
                    var apkUrl = ""
                    val assetsArr = json.optJSONArray("assets")
                    if (assetsArr != null) for (i in 0 until assetsArr.length()) {
                        val asset = assetsArr.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "").lowercase(Locale.US)
                        val dlUrl = asset.optString("browser_download_url", "")
                        if (name.endsWith(".apk") && dlUrl.isNotBlank()) { apkUrl = dlUrl; break }
                    }
                    runOnUiThread {
                        if (latestTag.isNotEmpty() && isRemoteVersionNewer(current, latestTag)) {
                            val existing = pendingApkFile
                            if (existing != null && existing.exists() && existing.length() > 0L && pendingApkVersion == latestTag) {
                                showReadyUpdateDialog(existing, current, latestTag)
                            } else if (apkUrl.isNotBlank()) {
                                if (canWriteToDownloads()) downloadApkInBackground(apkUrl, current, latestTag, quiet)
                                else requestDownloadPermission(apkUrl, current, latestTag, quiet)
                            } else if (!quiet) {
                                Toast.makeText(this, normalizeDigits("v$current -> v$latestTag"), Toast.LENGTH_LONG).show()
                            }
                        } else if (!quiet) {
                            Toast.makeText(this, normalizeDigits("v$current"), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!quiet) runOnUiThread { Toast.makeText(this, getString(R.string.status_offline), Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun requestDownloadPermission(apkUrl: String, current: String, latestTag: String, quiet: Boolean) {
        pendingApkUrl = apkUrl; pendingCurrentVersion = current
        pendingLatestTag = latestTag; pendingQuiet = quiet
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> requestManageStoragePermission()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE),
                REQ_STORAGE
            )
            else -> {
                pendingApkUrl = ""; pendingCurrentVersion = ""; pendingLatestTag = ""
                downloadApkInBackground(apkUrl, current, latestTag, quiet)
            }
        }
    }

    private var pendingApkUrl: String = ""
    private var pendingCurrentVersion: String = ""
    private var pendingLatestTag: String = ""
    private var pendingQuiet: Boolean = false

    private fun maybeResumePendingApkDownload() {
        if (pendingApkUrl.isNotBlank() && canWriteToDownloads()) {
            val url = pendingApkUrl; val cur = pendingCurrentVersion
            val tag = pendingLatestTag; val quiet = pendingQuiet
            pendingApkUrl = ""; pendingCurrentVersion = ""; pendingLatestTag = ""
            downloadApkInBackground(url, cur, tag, quiet)
        }
    }

    private fun downloadApkInBackground(apkUrl: String, currentVersion: String, latestTag: String, quiet: Boolean) {
        if (isDownloadingApk) return
        isDownloadingApk = true
        if (!quiet) Toast.makeText(this, tr(getString(R.string.download_in_progress), "جاري التحميل...", "Downloading..."), Toast.LENGTH_SHORT).show()
        thread {
            val dir = updatesDir().apply { mkdirs() }
            val finalFile = File(dir, "Dz_Mosquee-latest.apk")
            val tempFile = File(dir, "Dz_Mosquee-latest.apk.part")
            try {
                dir.listFiles()?.filter { it.isFile && it.name.startsWith("Dz_Mosquee-v") && it.name.endsWith(".apk") }?.forEach {
                    runCatching { it.delete() }
                }
            } catch (_: Exception) {}
            var success = false
            try {
                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000; readTimeout = 30000; instanceFollowRedirects = true
                }
                if (conn.responseCode == 200) {
                    conn.inputStream.use { inp ->
                        FileOutputStream(tempFile).use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) { val n = inp.read(buf); if (n <= 0) break; out.write(buf, 0, n) }
                            out.flush()
                        }
                    }
                    if (tempFile.length() > 100_000L) {
                        if (finalFile.exists()) finalFile.delete()
                        success = tempFile.renameTo(finalFile)
                    }
                }
            } catch (_: Exception) { success = false }
            finally { if (tempFile.exists()) tempFile.delete(); isDownloadingApk = false }

            runOnUiThread {
                if (success && finalFile.exists()) {
                    writeBackupJson()
                    pendingApkFile = finalFile; pendingApkVersion = latestTag
                    prefs.edit().putString("pending_apk_path", finalFile.absolutePath)
                        .putString("pending_apk_version", latestTag).apply()
                    showReadyUpdateDialog(finalFile, currentVersion, latestTag)
                } else if (!quiet) Toast.makeText(this, getString(R.string.status_offline), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showReadyUpdateDialog(apkFile: File, currentVersion: String, latestTag: String) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle(tr(getString(R.string.update_title), "تحديث جاهز", "Update ready"))
            .setMessage(normalizeDigits("v$currentVersion -> v$latestTag\n${apkFile.absolutePath}"))
            .setPositiveButton(tr("Installer", "تثبيت", "Install")) { _, _ -> triggerManualApkInstall(apkFile) }
            .setNegativeButton(tr(getString(R.string.update_later), "لاحقاً", "Later"), null)
            .show()
    }

    private fun triggerManualApkInstall(apkFile: File) {
        try {
            writeBackupJson()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!packageManager.canRequestPackageInstalls()) {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:$packageName")
                    })
                    Toast.makeText(this, tr("Autorisez l'installation puis relancez l'installation.", "يرجى السماح بالتثبيت ثم أعد المحاولة.", "Allow installs then retry."), Toast.LENGTH_LONG).show()
                    return
                }
            }

            val apkUri: Uri = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
                } else {
                    @Suppress("DEPRECATION")
                    Uri.fromFile(apkFile)
                }
            } catch (_: Exception) {
                val cacheUpdatesDir = File(cacheDir, "updates").apply { mkdirs() }
                val cacheCopy = File(cacheUpdatesDir, apkFile.name)
                try {
                    apkFile.inputStream().use { inp -> FileOutputStream(cacheCopy).use { out -> inp.copyTo(out) } }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        FileProvider.getUriForFile(this, "$packageName.fileprovider", cacheCopy)
                    } else {
                        @Suppress("DEPRECATION")
                        Uri.fromFile(cacheCopy)
                    }
                } catch (e2: Exception) {
                    Toast.makeText(this, "${getString(R.string.startup_error_prefix)} ${e2.message ?: ""}", Toast.LENGTH_LONG).show()
                    return
                }
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "${getString(R.string.startup_error_prefix)} ${e.message ?: ""}", Toast.LENGTH_LONG).show()
        }
    }
}

class AnalogClockView(context: Context) : View(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            invalidate()
            val delay = 1000L - (System.currentTimeMillis() % 1000L)
            handler.postDelayed(this, delay.coerceAtLeast(50L))
        }
    }

    private val paintBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111C30") }
    private val paintRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1"); style = Paint.Style.STROKE; strokeWidth = 6f
    }
    private val paintTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8A94A6"); strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
    }
    private val paintHour = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; strokeWidth = 10f; strokeCap = Paint.Cap.ROUND
    }
    private val paintMinute = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E5B842"); strokeWidth = 6f; strokeCap = Paint.Cap.ROUND
    }
    private val paintSecond = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444"); strokeWidth = 3f; strokeCap = Paint.Cap.ROUND
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.post(ticker)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f - 10f

        canvas.drawCircle(cx, cy, r, paintBg)
        canvas.drawCircle(cx, cy, r, paintRing)

        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30 - 90).toDouble())
            val inner = if (i % 3 == 0) r - 18f else r - 10f
            val x1 = cx + (cos(angle) * inner).toFloat()
            val y1 = cy + (sin(angle) * inner).toFloat()
            val x2 = cx + (cos(angle) * (r - 4f)).toFloat()
            val y2 = cy + (sin(angle) * (r - 4f)).toFloat()
            canvas.drawLine(x1, y1, x2, y2, paintTick)
        }

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)

        val hourAngle = Math.toRadians(((hour + minute / 60f + second / 3600f) * 30f - 90f).toDouble())
        val minuteAngle = Math.toRadians(((minute + second / 60f) * 6f - 90f).toDouble())
        val secondAngle = Math.toRadians((second * 6f - 90f).toDouble())

        canvas.drawLine(cx, cy, cx + (cos(hourAngle) * r * 0.45f).toFloat(), cy + (sin(hourAngle) * r * 0.45f).toFloat(), paintHour)
        canvas.drawLine(cx, cy, cx + (cos(minuteAngle) * r * 0.65f).toFloat(), cy + (sin(minuteAngle) * r * 0.65f).toFloat(), paintMinute)
        canvas.drawLine(cx, cy, cx + (cos(secondAngle) * r * 0.75f).toFloat(), cy + (sin(secondAngle) * r * 0.75f).toFloat(), paintSecond)
        canvas.drawLine(cx, cy, cx - (cos(secondAngle) * r * 0.15f).toFloat(), cy - (sin(secondAngle) * r * 0.15f).toFloat(), paintSecond)
        canvas.drawCircle(cx, cy, 8f, paintHour)
    }
}
