package com.dz.mosquee

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class UpdatesManager(private val host: MainActivity) {

    var isDownloadingApk: Boolean = false
    var pendingApkFile: File? = null
    var pendingApkVersion: String = ""

    private var pendingApkUrl: String = ""
    private var pendingCurrentVersion: String = ""
    private var pendingLatestTag: String = ""
    private var pendingQuiet: Boolean = false

    fun loadPendingApkIfExists() {
        val savedPath = host.prefsRepo.prefs.getString("pending_apk_path", "") ?: ""
        val savedVersion = host.prefsRepo.prefs.getString("pending_apk_version", "") ?: ""
        if (savedPath.isNotBlank() && savedVersion.isNotBlank()) {
            val f = File(savedPath)
            if (f.exists() && f.length() > 0L &&
                host.isRemoteVersionNewer(host.currentVersionName(), savedVersion)
            ) {
                pendingApkFile = f
                pendingApkVersion = savedVersion
            } else {
                host.prefsRepo.prefs.edit()
                    .remove("pending_apk_path")
                    .remove("pending_apk_version")
                    .apply()
            }
        }
    }

    fun canWriteToDownloads(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Environment.isExternalStorageManager()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
            ContextCompat.checkSelfPermission(
                host,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        else -> true
    }

    fun updatesDir(): File = if (canWriteToDownloads()) {
        @Suppress("DEPRECATION")
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        File(File(dl, "Dz_Mosquee"), "updates").apply { mkdirs() }
    } else File(host.cacheDir, "updates").apply { mkdirs() }

    fun requestStoragePermissionForUser() {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                host.requestManageStoragePermission()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> ActivityCompat.requestPermissions(
                host,
                arrayOf(
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ),
                host.REQ_STORAGE
            )
            else -> Toast.makeText(
                host,
                host.tr("Already granted", "مسموح مسبقاً", "Already granted"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun checkForUpdates(quiet: Boolean = false) {
        if (!quiet) Toast.makeText(
            host,
            host.tr("Checking...", "جاري التحقق...", "Checking..."),
            Toast.LENGTH_SHORT
        ).show()
        thread {
            try {
                val conn = (URL("https://api.github.com/repos/gcomptedz/Dz_Mosquee/releases/latest")
                    .openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val latestTag = json.optString("tag_name", "").removePrefix("v").trim()
                    val current = host.currentVersionName().trim()
                    var apkUrl = ""
                    json.optJSONArray("assets")?.let { assetsArr ->
                        for (i in 0 until assetsArr.length()) {
                            val asset = assetsArr.optJSONObject(i) ?: continue
                            val name = asset.optString("name", "").lowercase(Locale.US)
                            val dlUrl = asset.optString("browser_download_url", "")
                            if (name.endsWith(".apk") && dlUrl.isNotBlank()) {
                                apkUrl = dlUrl
                                break
                            }
                        }
                    }
                    host.runOnUiThread {
                        if (latestTag.isNotEmpty() &&
                            host.isRemoteVersionNewer(current, latestTag)
                        ) {
                            val existing = pendingApkFile
                            if (existing != null && existing.exists() &&
                                existing.length() > 0L && pendingApkVersion == latestTag
                            ) {
                                showReadyUpdateDialog(existing, current, latestTag)
                            } else if (apkUrl.isNotBlank()) {
                                if (canWriteToDownloads())
                                    downloadApkInBackground(apkUrl, current, latestTag, quiet)
                                else requestDownloadPermission(apkUrl, current, latestTag, quiet)
                            } else if (!quiet) {
                                Toast.makeText(
                                    host,
                                    TimeUtils.normalizeDigits("v$current -> v$latestTag"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        } else if (!quiet) {
                            Toast.makeText(
                                host,
                                TimeUtils.normalizeDigits("v$current"),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!quiet) host.runOnUiThread {
                    Toast.makeText(
                        host,
                        host.getString(R.string.status_offline),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun requestDownloadPermission(
        apkUrl: String,
        current: String,
        latestTag: String,
        quiet: Boolean
    ) {
        pendingApkUrl = apkUrl
        pendingCurrentVersion = current
        pendingLatestTag = latestTag
        pendingQuiet = quiet
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                host.requestManageStoragePermission()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> ActivityCompat.requestPermissions(
                host,
                arrayOf(
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ),
                host.REQ_STORAGE
            )
            else -> {
                pendingApkUrl = ""
                pendingCurrentVersion = ""
                pendingLatestTag = ""
                downloadApkInBackground(apkUrl, current, latestTag, quiet)
            }
        }
    }

    fun maybeResumePendingApkDownload() {
        if (pendingApkUrl.isNotBlank() && canWriteToDownloads()) {
            val url = pendingApkUrl
            val cur = pendingCurrentVersion
            val tag = pendingLatestTag
            val quiet = pendingQuiet
            pendingApkUrl = ""
            pendingCurrentVersion = ""
            pendingLatestTag = ""
            downloadApkInBackground(url, cur, tag, quiet)
        }
    }

    fun downloadApkInBackground(
        apkUrl: String,
        currentVersion: String,
        latestTag: String,
        quiet: Boolean
    ) {
        if (isDownloadingApk) return
        isDownloadingApk = true
        if (!quiet) Toast.makeText(
            host,
            host.tr("Downloading...", "جاري التحميل...", "Downloading..."),
            Toast.LENGTH_SHORT
        ).show()
        thread {
            val dir = updatesDir().apply { mkdirs() }
            val finalFile = File(dir, "Dz_Mosquee-latest.apk")
            val tempFile = File(dir, "Dz_Mosquee-latest.apk.part")
            try {
                dir.listFiles()?.filter {
                    it.isFile && it.name.startsWith("Dz_Mosquee-v") && it.name.endsWith(".apk")
                }?.forEach { runCatching { it.delete() } }
            } catch (_: Exception) {}
            var success = false
            try {
                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode == 200) {
                    conn.inputStream.use { inp ->
                        FileOutputStream(tempFile).use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = inp.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                            out.flush()
                        }
                    }
                    if (tempFile.length() > 100_000L) {
                        if (finalFile.exists()) finalFile.delete()
                        success = tempFile.renameTo(finalFile)
                    }
                }
            } catch (_: Exception) {
                success = false
            } finally {
                if (tempFile.exists()) tempFile.delete()
                isDownloadingApk = false
            }
            host.runOnUiThread {
                if (success && finalFile.exists()) {
                    host.prefsRepo.writeBackupJson()
                    pendingApkFile = finalFile
                    pendingApkVersion = latestTag
                    host.prefsRepo.prefs.edit()
                        .putString("pending_apk_path", finalFile.absolutePath)
                        .putString("pending_apk_version", latestTag)
                        .apply()
                    showReadyUpdateDialog(finalFile, currentVersion, latestTag)
                } else if (!quiet) {
                    Toast.makeText(
                        host,
                        host.getString(R.string.status_offline),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun showReadyUpdateDialog(
        apkFile: File,
        currentVersion: String,
        latestTag: String
    ) {
        if (host.isFinishing || host.isDestroyed) return
        AlertDialog.Builder(host)
            .setTitle(host.tr("Update ready", "تحديث جاهز", "Update ready"))
            .setMessage(
                TimeUtils.normalizeDigits(
                    "v$currentVersion -> v$latestTag\n${apkFile.absolutePath}"
                )
            )
            .setPositiveButton(host.tr("Install", "تثبيت", "Install")) { _, _ ->
                triggerManualApkInstall(apkFile)
            }
            .setNegativeButton(host.tr("Later", "لاحقاً", "Later"), null)
            .show()
    }

    fun triggerManualApkInstall(apkFile: File) {
        try {
            host.prefsRepo.writeBackupJson()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!host.packageManager.canRequestPackageInstalls()) {
                    host.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${host.packageName}")
                    })
                    Toast.makeText(
                        host,
                        host.tr(
                            "Allow installs then retry.",
                            "يرجى السماح بالتثبيت ثم أعد المحاولة.",
                            "Allow installs then retry."
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                    return
                }
            }
            val apkUri: Uri = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(host, "${host.packageName}.fileprovider", apkFile)
                } else {
                    @Suppress("DEPRECATION")
                    Uri.fromFile(apkFile)
                }
            } catch (_: Exception) {
                val cacheUpdatesDir = File(host.cacheDir, "updates").apply { mkdirs() }
                val cacheCopy = File(cacheUpdatesDir, apkFile.name)
                apkFile.inputStream().use { inp ->
                    FileOutputStream(cacheCopy).use { out -> inp.copyTo(out) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(host, "${host.packageName}.fileprovider", cacheCopy)
                } else {
                    @Suppress("DEPRECATION")
                    Uri.fromFile(cacheCopy)
                }
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            host.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                host,
                "${host.getString(R.string.startup_error_prefix)} ${e.message ?: ""}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun downloadSchedulesFromGitHub(silentIfOffline: Boolean) {
        val rawUrl =
            "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/schedules/Times-1448.json"
        if (!silentIfOffline) Toast.makeText(
            host,
            host.tr("Downloading...", "جاري التحميل...", "Downloading..."),
            Toast.LENGTH_SHORT
        ).show()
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
                        host.prefsRepo.downloadedScheduleFile().writeText(body)
                        host.runOnUiThread {
                            host.scheduleRepo.rootJson = parsed
                            host.lastMinuteRendered = ""
                            host.updateNetworkIndicator()
                            host.updateClockAndPrayers()
                            if (!silentIfOffline) Toast.makeText(
                                host,
                                host.getString(R.string.schedules_updated),
                                Toast.LENGTH_LONG
                            ).show()
                            host.dialogs.refreshSettingsDialogIfOpen()
                        }
                        return@thread
                    }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) host.runOnUiThread {
                    Toast.makeText(
                        host,
                        host.getString(R.string.status_offline),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    fun downloadDouasFromGitHub(silentIfOffline: Boolean) {
        val rawUrl =
            "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/douas/default.json"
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
                        host.prefsRepo.downloadedDouasFile().writeText(body)
                        host.runOnUiThread {
                            host.scheduleRepo.douasArray = items
                            host.scheduleRepo.douasRotationSec =
                                parsed.optInt("rotation_seconds", 25).coerceAtLeast(5)
                            host.lastDouaTickMs = 0L
                            host.updateNetworkIndicator()
                            host.rotateDouaIfNeeded(SystemClock.elapsedRealtime())
                            if (!silentIfOffline) Toast.makeText(
                                host,
                                host.getString(R.string.douas_updated),
                                Toast.LENGTH_LONG
                            ).show()
                            host.dialogs.refreshSettingsDialogIfOpen()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) host.runOnUiThread {
                    Toast.makeText(
                        host,
                        host.getString(R.string.status_offline),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    fun downloadAfterSalatFromGitHub(silentIfOffline: Boolean) {
        val rawUrl =
            "https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/douas/after_salat.json"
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
                        host.prefsRepo.downloadedAfterSalatFile().writeText(body)
                        host.runOnUiThread {
                            host.scheduleRepo.afterSalatArray = items
                            host.scheduleRepo.afterSalatDefaultSec =
                                parsed.optInt("default_duration_seconds", 15)
                                    .coerceAtLeast(5)
                            if (!silentIfOffline) Toast.makeText(
                                host,
                                host.getString(R.string.after_salat_updated),
                                Toast.LENGTH_LONG
                            ).show()
                            host.dialogs.refreshSettingsDialogIfOpen()
                        }
                    }
                }
            } catch (_: Exception) {
                if (!silentIfOffline) host.runOnUiThread {
                    Toast.makeText(
                        host,
                        host.getString(R.string.status_offline),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    fun downloadLogosFromGitHub(silentIfOffline: Boolean) {
        val files = listOf(
            "adhanlogo1.png", "adhanlogo2.png", "adhanlogo3.png", "adhanlogo4.png",
            "adhanlogo5.png", "salatlogo1.png", "background1.jpg", "background2.jpg",
            "background3.jpg", "bg_ramadan.jpg", "bg_eid_fitr.jpg", "bg_eid_adha.jpg",
            "bg_achoura.jpg", "bg_mawlid.jpg", "bg_new_hijri_year.jpg", "bg_fajr.jpg",
            "bg_morning.jpg", "bg_dhuhr.jpg", "bg_asr.jpg", "bg_maghrib.jpg", "bg_night.jpg"
        )
        thread {
            var okCount = 0
            val dir = host.prefsRepo.logosDir().apply { mkdirs() }
            for (name in files) {
                try {
                    val conn = (URL("https://raw.githubusercontent.com/gcomptedz/Dz_Mosquee/main/logos/$name")
                        .openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000
                        readTimeout = 10000
                    }
                    if (conn.responseCode == 200) {
                        val out = File(dir, name)
                        conn.inputStream.use { inp ->
                            FileOutputStream(out).use { outS -> inp.copyTo(outS) }
                        }
                        okCount++
                    }
                } catch (_: Exception) {}
            }
            if (!silentIfOffline) host.runOnUiThread {
                host.bgManager.applyBackground(dynamic = true)
                host.applyTheme()
                Toast.makeText(
                    host,
                    TimeUtils.normalizeDigits("Logos/BG: $okCount/${files.size}"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
