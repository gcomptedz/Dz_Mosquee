package com.dz.mosquee

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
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
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())

    lateinit var prefsRepo: PrefsRepository
    lateinit var scheduleRepo: ScheduleRepository
    lateinit var bgManager: BackgroundManager
    lateinit var overlayController: OverlayController
    lateinit var displayRenderer: DisplayRenderer
    lateinit var dialogs: DialogsAndSettings
    lateinit var updatesManager: UpdatesManager

    val REQ_STORAGE = 1001
    val REQ_MANAGE_STORAGE = 1002

    lateinit var rootFrame: FrameLayout
    lateinit var mainRoot: LinearLayout
    lateinit var mainBg: LinearLayout
    lateinit var bottomBar: LinearLayout
    lateinit var overlayContainer: LinearLayout
    lateinit var overlayTitle: TextView
    lateinit var overlayImage: ImageView
    lateinit var overlayText: TextView
    lateinit var overlaySubText: TextView
    lateinit var overlayPrayerBar: LinearLayout

    lateinit var durationsContainer: LinearLayout
    lateinit var durationsSummary: TextView
    lateinit var durationsEditHost: LinearLayout
    lateinit var durationsEditBtn: Button
    lateinit var durationsBackBtn: Button
    var durationsEditing = false
    val phaseEdits = mutableMapOf<String, EditText>()
    val iqamahEdits = mutableMapOf<String, EditText>()
    var lastDurationsClickMs = 0L

    lateinit var clockRowContainer: LinearLayout
    lateinit var clockText: TextView
    lateinit var secondsText: TextView
    lateinit var dateText: TextView
    lateinit var hijriText: TextView
    lateinit var mosqueText: TextView
    lateinit var nextPrayerLabel: TextView
    lateinit var nextPrayerCountdown: TextView
    lateinit var nextCard: LinearLayout
    lateinit var displayHost: LinearLayout
    lateinit var alertText: TextView
    lateinit var bannerText: TextView
    lateinit var versionBadge: TextView
    lateinit var statusDot: View
    lateinit var settingsBtn: Button
    lateinit var menuBtn: Button
    lateinit var durationsBtn: Button
    lateinit var prayerEditBtn: Button
    var prayerEditMode = false

    var lastMinuteRendered = ""
    var lastDouaTickMs = 0L
    var douasIndex = 0
    val bootRefMs = SystemClock.elapsedRealtime()
    var fallbackStartEpochMs = 0L
    var lastDynamicBgKey = ""
    var settingsDialogOpen = false
    var settingsDialog: AlertDialog? = null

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

            prefsRepo = PrefsRepository(this) { currentVersionName() }
            scheduleRepo = ScheduleRepository(this, prefsRepo)
            updatesManager = UpdatesManager(this)

            scheduleRepo.loadLocalSchedules()
            scheduleRepo.loadLocalDouas()
            scheduleRepo.loadLocalAfterSalat()
            updatesManager.loadPendingApkIfExists()
            ensureMinManualClockFloor()

            // 1) Créer les vues
            buildUi()

            // 2) Créer les managers après buildUi (les listeners dans buildUi utilisent dialogs/updatesManager)
            //    → on initialise les managers AVANT buildUi ? Non : les listeners sont attachés dans buildUi,
            //    mais ils sont exécutés plus tard (clic). Donc on peut initialiser après, tant que l'utilisateur
            //    ne clique pas avant la fin de onCreate.
            bgManager = BackgroundManager(this, prefsRepo, scheduleRepo, rootFrame)
            overlayController = OverlayController(
                this, overlayContainer, overlayTitle, overlayImage,
                overlayText, overlaySubText, overlayPrayerBar
            )
            displayRenderer = DisplayRenderer(this)
            dialogs = DialogsAndSettings(this)

            // 3) Initialiser l'état visuel + le reste
            applyLanguageDirection()
            applyTheme()
            bgManager.applyBackground(dynamic = true)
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

            val firstInstallDone = prefsRepo.prefs.getBoolean("initial_fetch_done", false)
            if (!firstInstallDone &&
                (!prefsRepo.downloadedScheduleFile().exists() || !prefsRepo.downloadedDouasFile().exists())) {
                prefsRepo.prefs.edit().putBoolean("initial_fetch_done", true).apply()
                updatesManager.downloadSchedulesFromGitHub(silentIfOffline = true)
                updatesManager.downloadDouasFromGitHub(silentIfOffline = true)
                updatesManager.downloadAfterSalatFromGitHub(silentIfOffline = true)
                updatesManager.downloadLogosFromGitHub(silentIfOffline = true)
            }

            val lastCheckMs = prefsRepo.prefs.getLong("last_update_check_ms", 0L)
            val oneDayMs = 24L * 60L * 60L * 1000L
            if (isNetworkConnected() && System.currentTimeMillis() - lastCheckMs > oneDayMs) {
                prefsRepo.prefs.edit().putLong("last_update_check_ms", System.currentTimeMillis()).apply()
                updatesManager.checkForUpdates(quiet = true)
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

    // ============ HELPERS PARTAGÉS ============

    fun langCode(): String = prefsRepo.prefs.getString("lang", "ar") ?: "ar"
    fun isArabic(): Boolean = langCode() == "ar"
    fun tr(fr: String, ar: String, en: String): String = when (langCode()) {
        "ar" -> ar; "en" -> en; else -> fr
    }
    fun sp(base: Float): Float = prefsRepo.sp(base)

    fun currentVersionName(): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            TimeUtils.normalizeDigits(info.versionName ?: "1.0.0")
        } catch (_: Exception) { "1.0.0" }
    }

    @Suppress("DEPRECATION")
    fun isNetworkConnected(): Boolean {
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

    fun updateNetworkIndicator() {
        val online = isNetworkConnected()
        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (online) Color.parseColor("#22C55E") else Color.parseColor("#EF4444"))
        }
    }

    fun isRemoteVersionNewer(current: String, remote: String): Boolean {
        val cParts = TimeUtils.normalizeDigits(current).split(".").map { it.toIntOrNull() ?: 0 }
        val rParts = TimeUtils.normalizeDigits(remote).split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(cParts.size, rParts.size)
        for (i in 0 until maxLen) {
            val c = cParts.getOrElse(i) { 0 }
            val r = rParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun showPrayerIqamahDialog(key: String, prayerLabel: String, fallback: Int) {
        dialogs.showPrayerIqamahDialog(key, prayerLabel, fallback)
    }

    fun showSettingsDialog() { dialogs.showSettingsDialog() }
    fun showDurationsScreen() { dialogs.showDurationsScreen() }
    fun toggleDurationsEditing() { dialogs.toggleDurationsEditing() }

    // ============ BACKUP 1ER LANCEMENT ============

    private fun handleFirstLaunchBackup() {
        if (prefsRepo.prefs.getBoolean("first_launch_backup_checked", false)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                prefsRepo.applyBackupOrNothing()
                prefsRepo.prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
                refreshAfterBackup()
            } else requestManageStoragePermission()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                prefsRepo.applyBackupOrNothing()
                prefsRepo.prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
                refreshAfterBackup()
            } else ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ),
                REQ_STORAGE
            )
        } else {
            prefsRepo.applyBackupOrNothing()
            prefsRepo.prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
            refreshAfterBackup()
        }
    }

    private fun refreshAfterBackup() {
        applyLanguageDirection()
        bgManager.applyBackground(dynamic = true)
        applyTheme()
        lastMinuteRendered = ""
        updateClockAndPrayers()
    }

    fun requestManageStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivityForResult(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    },
                    REQ_MANAGE_STORAGE
                )
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                    Toast.makeText(this, "Impossible d'ouvrir les paramètres", Toast.LENGTH_LONG).show()
                    prefsRepo.prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (!prefsRepo.prefs.getBoolean("first_launch_backup_checked", false)) {
                if (ok) {
                    prefsRepo.applyBackupOrNothing()
                    refreshAfterBackup()
                }
                prefsRepo.prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
            } else updatesManager.maybeResumePendingApkDownload()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MANAGE_STORAGE) {
            if (!prefsRepo.prefs.getBoolean("first_launch_backup_checked", false)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
                    prefsRepo.applyBackupOrNothing()
                    refreshAfterBackup()
                }
                prefsRepo.prefs.edit().putBoolean("first_launch_backup_checked", true).apply()
            } else updatesManager.maybeResumePendingApkDownload()
        }
    }

    private fun ensureMinManualClockFloor() {
        if (!prefsRepo.prefs.getBoolean("manual_clock_enabled", false)) return
        val systemNow = System.currentTimeMillis()
        val effective = systemNow + prefsRepo.prefs.getLong("manual_offset_minutes", 0L) * 60_000L
        if (effective < TimeUtils.startOfDayEpochMs(systemNow)) {
            prefsRepo.prefs.edit()
                .putLong("manual_offset_minutes", 0L)
                .putBoolean("manual_clock_enabled", false)
                .apply()
        }
    }

    // ============ TÉLÉCOMMANDE ============

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) { showSettingsDialog(); return true }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            event?.startTracking()
            if (durationsContainer.visibility == View.VISIBLE && !durationsEditing) {
                toggleDurationsEditing()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (durationsContainer.visibility == View.VISIBLE) {
                if (!durationsEditing) toggleDurationsEditing()
                return true
            }
            showSettingsDialog()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    // ============ PLEIN ÉCRAN ============

    fun applyFullscreen() {
        val enabled = prefsRepo.prefs.getBoolean("fullscreen_enabled", true)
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
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (enabled)
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            else View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    // ============ THÈME / LANGUE ============

    fun themeColors(): Map<String, Int> = when (prefsRepo.prefs.getString("theme", "Sombre")) {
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

    fun applyTheme() {
        val c = themeColors()
        val hasBg = !(prefsRepo.prefs.getString("bg_file", "") ?: "").isBlank() &&
                prefsRepo.prefs.getString("bg_file", "") != "none"
        mainBg.setBackgroundColor(if (hasBg) Color.parseColor("#88000000") else c["bg"]!!)
        bottomBar.setBackgroundColor(c["bg"]!!)
        overlayContainer.setBackgroundColor(Color.parseColor("#050B18"))
        durationsContainer.setBackgroundColor(c["bg"]!!)
        hijriText.setTextColor(c["accent"]!!)
        hijriText.textSize = sp(prefsRepo.prefs.getInt("hijri_text_size_sp", 16).toFloat())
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

        val city = (prefsRepo.prefs.getString("wilaya", "alger") ?: "alger")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        val modeLabel = modeDisplayLabel(prefsRepo.prefs.getString("display_mode", "Cartes") ?: "Cartes")
        versionBadge.text = TimeUtils.normalizeDigits("$city • $modeLabel • v${currentVersionName()}")
        versionBadge.setTextColor(c["muted"]!!)
    }

    fun modeDisplayLabel(mode: String): String = when (mode) {
        "TV Mosquée" -> tr(getString(R.string.mode_tv), "شاشة المسجد", "Mosque TV")
        "Tableau" -> tr(getString(R.string.mode_table), "جدول", "Table")
        "Tableau Radio" -> tr("Mosque Table", "جدول المسجد", "Mosque Table")
        else -> tr(getString(R.string.mode_cards), "بطاقات", "Cards")
    }

    fun themeDisplayLabel(theme: String): String = when (theme) {
        "Blanc" -> tr(getString(R.string.theme_light), "أبيض", "White")
        "Emerald" -> tr(getString(R.string.theme_emerald), "زمردي", "Emerald")
        "Miqaty" -> tr("Miqaty", "ميقاتي", "Miqaty")
        else -> tr(getString(R.string.theme_dark), "داكن", "Dark")
    }

    fun applyLanguageDirection() {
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

    // ============ BUILD UI ============

    private fun roundIconButton(symbol: String, sizeDp: Int, onClick: () -> Unit): Button =
        Button(this).apply {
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

        // --- TopBar ---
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

        // --- Ligne horloge + prochaine prière ---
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        secondsText = TextView(this).apply {
            textSize = sp(38f); setTypeface(typeface, Typeface.BOLD)
            setPadding(6, 0, 0, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        nextPrayerLabel = TextView(this).apply {
            textSize = sp(13f); gravity = Gravity.CENTER
        }
        nextCard.addView(nextPrayerCountdown)
        nextCard.addView(nextPrayerLabel)
        clockRowContainer.addView(nextCard)

        mainBg.addView(clockRowContainer)

        // --- Host cartes ---
        displayHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        mainBg.addView(displayHost)

        // --- Bandeau doua ---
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

        // --- BottomBar ---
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
            Toast.makeText(
                this@MainActivity,
                if (prayerEditMode) tr("Sélectionnez une prière", "اختر صلاة", "Select a prayer")
                else tr("Mode édition terminé", "انتهى وضع التعديل", "Edit finished"),
                Toast.LENGTH_SHORT
            ).show()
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

        // --- Overlay ---
        overlayContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(40, 28, 40, 24)
            visibility = View.GONE
            alpha = 0f
            isClickable = true
            isFocusable = true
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
            gravity = Gravity.CENTER
            visibility = View.GONE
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

        // --- Écran Durées ---
        durationsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, 28, 40, 24)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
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
            if (!durationsEditing) toggleDurationsEditing()
            true
        }
        durationsContainer.setOnLongClickListener {
            if (!durationsEditing) toggleDurationsEditing()
            true
        }

        rootFrame.addView(overlayContainer)
        rootFrame.addView(durationsContainer)
        setContentView(rootFrame)
    }

    // ============ BOUCLE PRINCIPALE ============

    fun updateClockAndPrayers() {
        val elapsed = SystemClock.elapsedRealtime()
        rotateDouaIfNeeded(elapsed)

        val systemNowMs = System.currentTimeMillis()
        val lastMs = prefsRepo.prefs.getLong("last_known_epoch_ms", 0L)
        val regressed = lastMs > 0L && systemNowMs < (lastMs - 5 * 60 * 1000L)

        val baseMs = if (regressed) {
            if (fallbackStartEpochMs == 0L) fallbackStartEpochMs = lastMs
            fallbackStartEpochMs + (elapsed - bootRefMs)
        } else {
            fallbackStartEpochMs = 0L
            if (systemNowMs > 1_700_000_000_000L)
                prefsRepo.prefs.edit().putLong("last_known_epoch_ms", systemNowMs).apply()
            systemNowMs
        }

        val manualEnabled = prefsRepo.prefs.getBoolean("manual_clock_enabled", false)
        val manualOffsetMin = prefsRepo.prefs.getLong("manual_offset_minutes", 0L)
        val effectiveMs = if (manualEnabled) {
            val candidate = baseMs + manualOffsetMin * 60_000L
            val minFloor = TimeUtils.startOfDayEpochMs(baseMs)
            if (candidate < minFloor) minFloor else candidate
        } else baseMs

        val now = Date(effectiveMs)
        val hhmm = TimeUtils.normalizeDigits(
            SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = Constants.TZ }.format(now)
        )
        val ss = TimeUtils.normalizeDigits(
            SimpleDateFormat("ss", Locale.US).apply { timeZone = Constants.TZ }.format(now)
        )
        clockText.text = hhmm
        secondsText.text = ss

        val isoDate = TimeUtils.normalizeDigits(
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = Constants.TZ }.format(now)
        )
        val dateLocale = when (langCode()) {
            "ar" -> Locale("ar"); "en" -> Locale.ENGLISH; else -> Locale.FRENCH
        }
        dateText.text = TimeUtils.normalizeDigits(
            SimpleDateFormat("EEEE d MMMM yyyy", dateLocale).apply { timeZone = Constants.TZ }.format(now)
        )
        mosqueText.text = prefsRepo.prefs.getString("mosque_name", getString(R.string.default_mosque_name))

        val days = scheduleRepo.rootJson?.optJSONArray("days")
        var matchedDay: JSONObject? = null
        if (days != null) for (i in 0 until days.length()) {
            val item = days.optJSONObject(i)
            if (item != null && item.optString("date") == isoDate) { matchedDay = item; break }
        }

        if (prefsRepo.prefs.getBoolean("dynamic_bg_enabled", false)) {
            val key = bgManager.hijriOccasionKey(matchedDay) + "|" +
                    bgManager.dayPeriodKey(
                        java.util.Calendar.getInstance(Constants.TZ)
                            .apply { timeInMillis = effectiveMs }
                            .get(java.util.Calendar.HOUR_OF_DAY)
                    )
            if (key != lastDynamicBgKey) {
                lastDynamicBgKey = key
                bgManager.applyBackground(dynamic = true)
            }
        }

        val missingDateMsg = if (matchedDay == null) {
            TimeUtils.normalizeDigits(
                tr(
                    "${getString(R.string.missing_schedule_date)} ($isoDate)",
                    "لا توجد مواقيت لـ $isoDate في Times-1448.json",
                    "No schedule found for $isoDate in Times-1448.json"
                )
            )
        } else ""

        if (missingDateMsg.isNotBlank() || regressed) {
            alertText.visibility = View.VISIBLE
            alertText.text = when {
                regressed -> tr(
                    getString(R.string.clock_regression_alert),
                    "تنبيه الساعة: تم رصد تاريخ سابق (وضع احتياطي)",
                    "CLOCK ALERT: earlier system date detected (fallback mode)"
                )
                else -> missingDateMsg
            }
        } else alertText.visibility = View.GONE

        val wilaya = (prefsRepo.prefs.getString("wilaya", "alger") ?: "alger").lowercase(Locale.US)
        val offsetObj = scheduleRepo.rootJson?.optJSONObject("wilaya_offsets_minutes")
            ?.optJSONObject(wilaya)

        fun adjustedTime(key: String): String {
            val raw = scheduleRepo.readTime(matchedDay, key)
            val off = offsetObj?.optInt(key, 0) ?: 0
            return if (off == 0 || raw == "--:--") raw else TimeUtils.addMinutes(raw, off)
        }

        val prayers = listOf(
            Triple("fajr", tr(getString(R.string.prayer_fajr), "الفجر", "FAJR"), adjustedTime("fajr")),
            Triple("chourouq", tr(getString(R.string.prayer_chourouq), "الشروق", "SUNRISE"), adjustedTime("chourouq")),
            Triple("dohr", tr(getString(R.string.prayer_dohr), "الظهر", "DHUHR"), adjustedTime("dohr")),
            Triple("asr", tr(getString(R.string.prayer_asr), "العصر", "ASR"), adjustedTime("asr")),
            Triple("maghrib", tr(getString(R.string.prayer_maghrib), "المغرب", "MAGHRIB"), adjustedTime("maghrib")),
            Triple("icha", tr(getString(R.string.prayer_icha), "العشاء", "ISHA"), adjustedTime("icha"))
        )

        overlayController.updatePrayerOverlay(effectiveMs, hhmm, prayers)
        hijriText.text = buildHijriLabel(matchedDay)

        val nowMin = TimeUtils.parseTimeToMinutes(hhmm) ?: 0
        var nextIdx = -1; var diffMin = -1
        for (i in prayers.indices) {
            val pMin = TimeUtils.parseTimeToMinutes(prayers[i].third) ?: continue
            if (pMin > nowMin) { nextIdx = i; diffMin = pMin - nowMin; break }
        }

        if (nextIdx != -1) {
            val h = diffMin / 60; val m = diffMin % 60
            nextPrayerLabel.text = tr(
                "Next prayer • ${prayers[nextIdx].second}",
                "الصلاة القادمة • ${prayers[nextIdx].second}",
                "Next prayer • ${prayers[nextIdx].second}"
            )
            nextPrayerCountdown.text = TimeUtils.normalizeDigits(
                if (h > 0) String.format(Locale.US, "%d:%02d", h, m)
                else String.format(Locale.US, "%02d:%02d", 0, m)
            )
        } else {
            val fajrMin = TimeUtils.parseTimeToMinutes(prayers[0].third) ?: 0
            val minsLeft = (24 * 60 - nowMin) + fajrMin
            val h = minsLeft / 60; val m = minsLeft % 60
            nextPrayerLabel.text = tr(
                "Next prayer • Fajr (tomorrow)",
                "الصلاة القادمة • الفجر غداً",
                "Next prayer • Fajr (tomorrow)"
            )
            nextPrayerCountdown.text = TimeUtils.normalizeDigits(
                if (h > 0) String.format(Locale.US, "%d:%02d", h, m)
                else String.format(Locale.US, "%02d:%02d", 0, m)
            )
        }

        val mode = prefsRepo.prefs.getString("display_mode", "Cartes") ?: "Cartes"
        clockRowContainer.visibility =
            if (mode == "Tableau" || mode == "Tableau Radio") View.GONE else View.VISIBLE

        if (hhmm == lastMinuteRendered && displayHost.childCount > 0) return
        lastMinuteRendered = hhmm
        displayRenderer.render(prayers, nextIdx)
    }

    private fun buildHijriLabel(day: JSONObject?): String {
        if (day == null) return TimeUtils.normalizeDigits(
            tr(getString(R.string.hijri_fallback), "الجزائر — 1448 هـ", "Algeria — 1448 AH")
        )
        val existing = when (langCode()) {
            "ar" -> day.optString("hijri_label_ar", "")
            "en" -> day.optString("hijri_label_en", "")
            else -> day.optString("hijri_label_fr", "")
        }
        if (existing.isNotBlank()) return TimeUtils.normalizeDigits(existing)
        val dayNum = day.optInt("hijri_day", 0)
        val monthAr = day.optString("hijri_month_ar", "")
        val monthEn = day.optString("hijri_month_en", "")
        if (dayNum > 0 && (monthAr.isNotBlank() || monthEn.isNotBlank())) {
            return when (langCode()) {
                "ar" -> TimeUtils.normalizeDigits("$dayNum $monthAr 1448 هـ")
                "en" -> TimeUtils.normalizeDigits("$dayNum $monthEn 1448 AH")
                else -> TimeUtils.normalizeDigits("$dayNum $monthAr 1448")
            }
        }
        val hijriIso = day.optString("hijri", "")
        return if (hijriIso.isNotBlank()) TimeUtils.normalizeDigits(hijriIso)
        else TimeUtils.normalizeDigits(
            tr(getString(R.string.hijri_fallback), "الجزائر — 1448 هـ", "Algeria — 1448 AH")
        )
    }

    fun rotateDouaIfNeeded(nowElapsedMs: Long) {
        val arr = scheduleRepo.douasArray ?: return
        if (arr.length() == 0) return
        if (lastDouaTickMs == 0L ||
            nowElapsedMs - lastDouaTickMs >= scheduleRepo.douasRotationSec * 1000L) {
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
}
