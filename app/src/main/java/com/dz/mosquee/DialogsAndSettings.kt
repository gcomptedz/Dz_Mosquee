package com.dz.mosquee

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class DialogsAndSettings(private val host: MainActivity) {

    // ============================================================
    // ÉCRAN DURÉES
    // ============================================================
    private fun durationSummaryText(): String {
        val p = listOf(
            host.tr("Logo Adhan", "شعار الأذان", "Adhan logo") to
                    host.prefsRepo.phaseDurationSec("adhan_logo", 90),
            host.tr("Doua Adhan", "دعاء الأذان", "Adhan doua") to
                    host.prefsRepo.phaseDurationSec("adhan_doua", 120),
            host.tr("Téléphone", "الهاتف", "Phone") to
                    host.prefsRepo.phaseDurationSec("phone_reminder", 60),
            host.tr("Chrono Iqamah", "عد الإقامة", "Iqamah chrono") to
                    host.prefsRepo.phaseDurationSec("iqamah_countdown", 120),
            host.tr("Salat logo", "شعار الصلاة", "Salat logo") to
                    host.prefsRepo.phaseDurationSec("salat_logo", 420),
            host.tr("Doua/item", "ذكر/عنصر", "Doua/item") to
                    host.prefsRepo.phaseDurationSec(
                        "after_salat_item",
                        host.scheduleRepo.afterSalatDefaultSec
                    )
        )
        val i = Constants.fivePrayerKeys.map {
            "${it.uppercase(Locale.US)} +${
                host.prefsRepo.iqamahOffset(it, Constants.defaultsIqamah[it] ?: 10)
            }${host.tr("m", "د", "m")}"
        }
        val sb = StringBuilder()
        sb.append(host.tr("Phases (sec) : ", "المراحل (ثانية): ", "Phases (sec): "))
        sb.append(p.joinToString(" • ") { "${it.first}=${it.second}" })
        sb.append("\n")
        sb.append(host.tr("Iqamah (min) : ", "الإقامة (دقيقة): ", "Iqamah (min): "))
        sb.append(i.joinToString(" • "))
        sb.append("\n\n")
        sb.append(
            host.tr(
                "(Double-clic ou appui long pour modifier)",
                "(انقر مرتين أو اضغط مطولاً للتعديل)",
                "(Double-click or long-press to edit)"
            )
        )
        return sb.toString()
    }

    fun showDurationsScreen() {
        host.durationsEditing = false
        host.durationsEditBtn.text = host.tr("✏️ Modifier", "✏️ تعديل", "✏️ Edit")
        host.durationsSummary.text = durationSummaryText()
        host.durationsSummary.visibility = View.VISIBLE
        host.durationsEditHost.removeAllViews()
        host.durationsContainer.visibility = View.VISIBLE
        host.mainRoot.visibility = View.GONE
        host.lastDurationsClickMs = 0L
    }

    fun toggleDurationsEditing() {
        host.durationsEditing = !host.durationsEditing
        if (host.durationsEditing) {
            host.durationsEditBtn.text = host.tr("✔ Enregistrer", "✔ حفظ", "✔ Save")
            host.durationsSummary.visibility = View.GONE
            host.durationsEditHost.removeAllViews()
            host.phaseEdits.clear()
            host.iqamahEdits.clear()

            val phaseDefs = listOf(
                Triple("adhan_logo", host.tr("Logo Adhan", "شعار الأذان", "Adhan logo"), 90),
                Triple("adhan_doua", host.tr("Doua Adhan", "دعاء الأذان", "Adhan doua"), 120),
                Triple("phone_reminder", host.tr("Téléphone", "الهاتف", "Phone"), 60),
                Triple("iqamah_countdown", host.tr("Chrono Iqamah", "عد الإقامة", "Iqamah chrono"), 120),
                Triple("salat_logo", host.tr("Salat logo", "شعار الصلاة", "Salat logo"), 420),
                Triple("after_salat_item", host.tr("Doua/item", "ذكر/عنصر", "Doua/item"), 15)
            )
            for ((k, lbl, def) in phaseDefs) {
                val row = buildStepperRow(
                    lbl,
                    host.prefsRepo.phaseDurationSec(k, def),
                    5,
                    3600
                ) { newVal ->
                    host.phaseEdits[k]?.setText(newVal.toString())
                }
                (row.tag as? EditText)?.let { host.phaseEdits[k] = it }
                host.durationsEditHost.addView(row)
            }

            for ((k, def) in Constants.defaultsIqamah) {
                val row = buildStepperRow(
                    "Iqamah ${k.uppercase(Locale.US)}",
                    host.prefsRepo.iqamahOffset(k, def),
                    0,
                    90
                ) { newVal ->
                    host.iqamahEdits[k]?.setText(newVal.toString())
                }
                (row.tag as? EditText)?.let { host.iqamahEdits[k] = it }
                host.durationsEditHost.addView(row)
            }
        } else {
            val editor = host.prefsRepo.prefs.edit()
            for ((k, et) in host.phaseEdits) {
                val v = TimeUtils.normalizeDigits(et.text.toString()).trim().toIntOrNull() ?: 15
                editor.putInt("phase_$k", v.coerceIn(5, 3600))
            }
            for ((k, et) in host.iqamahEdits) {
                val v = TimeUtils.normalizeDigits(et.text.toString()).trim().toIntOrNull() ?: 10
                editor.putInt("iqamah_$k", v.coerceIn(0, 90))
            }
            editor.apply()
            host.prefsRepo.writeBackupJson()
            host.overlayController.lastCompletedCycleKey = ""
            host.durationsEditBtn.text = host.tr("✏️ Modifier", "✏️ تعديل", "✏️ Edit")
            host.durationsSummary.visibility = View.VISIBLE
            host.durationsSummary.text = durationSummaryText()
            host.durationsEditHost.removeAllViews()
            host.lastMinuteRendered = ""
            host.updateClockAndPrayers()
        }
    }

    private fun buildStepperRow(
        label: String,
        initial: Int,
        min: Int,
        max: Int,
        onChanged: (Int) -> Unit
    ): LinearLayout {
        val c = host.themeColors()
        val row = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 6)
        }
        val tv = TextView(host).apply {
            text = label
            textSize = host.sp(16f)
            setTextColor(c["text"]!!)
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        val minus = Button(host).apply {
            text = "−"
            textSize = host.sp(18f)
            layoutParams = LinearLayout.LayoutParams(
                64,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                val cur = TimeUtils.normalizeDigits(
                    (row.tag as? EditText)?.text?.toString() ?: "0"
                ).toIntOrNull() ?: 0
                val nv = (cur - 1).coerceIn(min, max)
                (row.tag as? EditText)?.setText(nv.toString())
                onChanged(nv)
            }
        }
        val et = EditText(host).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(initial.toString())
            textSize = host.sp(16f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                120,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val plus = Button(host).apply {
            text = "+"
            textSize = host.sp(18f)
            layoutParams = LinearLayout.LayoutParams(
                64,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                val cur = TimeUtils.normalizeDigits(
                    (row.tag as? EditText)?.text?.toString() ?: "0"
                ).toIntOrNull() ?: 0
                val nv = (cur + 1).coerceIn(min, max)
                (row.tag as? EditText)?.setText(nv.toString())
                onChanged(nv)
            }
        }
        row.tag = et
        row.addView(tv)
        row.addView(minus)
        row.addView(et)
        row.addView(plus)
        return row
    }

    // ============================================================
    // DIALOG IQAMAH (clic sur carte)
    // ============================================================
    fun showPrayerIqamahDialog(key: String, prayerLabel: String, fallback: Int) {
        if (key == "chourouq") return
        val picker = NumberPicker(host).apply {
            minValue = 0
            maxValue = 90
            value = host.prefsRepo.iqamahOffset(key, fallback).coerceIn(minValue, maxValue)
            wrapSelectorWheel = false
            setFormatter { value -> "$value min" }
        }
        val content = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 12, 24, 4)
            addView(TextView(host).apply {
                text = host.tr(
                    "Délai entre Adhan et Iqamah",
                    "المدة بين الأذان والإقامة",
                    "Delay between Adhan and Iqamah"
                )
                textSize = host.sp(16f)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 8)
            })
            addView(picker)
        }
        AlertDialog.Builder(host)
            .setTitle(host.tr("Réglage — $prayerLabel", "إعداد — $prayerLabel", "Settings — $prayerLabel"))
            .setView(content)
            .setNegativeButton(host.tr("Annuler", "إلغاء", "Cancel"), null)
            .setPositiveButton(host.tr("Enregistrer", "حفظ", "Save")) { _, _ ->
                host.prefsRepo.prefs.edit().putInt("iqamah_$key", picker.value).apply()
                host.prefsRepo.writeBackupJson()
                host.lastMinuteRendered = ""
                host.updateClockAndPrayers()
                Toast.makeText(
                    host,
                    host.tr("Iqamah mise à jour", "تم تحديث الإقامة", "Iqamah updated"),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .show()
    }

    // ============================================================
    // DIALOG PARAMÈTRES
    // ============================================================
    fun showSettingsDialog() {
        val layout = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 16)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.JELLY_BEAN_MR1) {
                layoutDirection = if (host.isArabic()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            }
        }

        val readyApk = host.updatesManager.pendingApkFile
        if (readyApk != null && readyApk.exists() && readyApk.length() > 0L) {
            layout.addView(Button(host).apply {
                text = host.tr(
                    "Installer MAJ v${host.updatesManager.pendingApkVersion}",
                    "تثبيت التحديث v${host.updatesManager.pendingApkVersion}",
                    "Install update v${host.updatesManager.pendingApkVersion}"
                )
                setOnClickListener { host.updatesManager.triggerManualApkInstall(readyApk) }
            })
        }

        layout.addView(TextView(host).apply {
            text = host.tr("Mosque name:", "اسم المسجد:", "Mosque name:")
            setTypeface(Typeface.DEFAULT_BOLD)
        })
        val nameInput = EditText(host).apply {
            setText(host.prefsRepo.prefs.getString("mosque_name", "Mosquée"))
        }
        layout.addView(nameInput)

        val wilayas = host.scheduleRepo.getAvailableWilayas()
        val currentWilaya = (host.prefsRepo.prefs.getString("wilaya", "alger") ?: "alger")
            .lowercase(Locale.US)
        layout.addView(TextView(host).apply {
            text = host.tr(
                "City / Wilaya:",
                "المدينة / الولاية:",
                "City / Wilaya:"
            )
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, 12, 0, 4)
        })
        val wilayaSpinner = Spinner(host).apply {
            adapter = ArrayAdapter(
                host,
                android.R.layout.simple_spinner_dropdown_item,
                wilayas
            )
            setSelection(wilayas.indexOf(currentWilaya).coerceAtLeast(0))
        }
        layout.addView(wilayaSpinner)

        val backgrounds = host.scheduleRepo.getAvailableBackgrounds()
        val currentBg = host.prefsRepo.prefs.getString("bg_file", "none") ?: "none"
        layout.addView(TextView(host).apply {
            text = host.tr("Background:", "خلفية الشاشة:", "Background:")
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, 12, 0, 4)
        })
        val bgSpinner = Spinner(host).apply {
            adapter = ArrayAdapter(
                host,
                android.R.layout.simple_spinner_dropdown_item,
                backgrounds
            )
            setSelection(backgrounds.indexOf(currentBg).coerceAtLeast(0))
        }
        layout.addView(bgSpinner)

        val dynamicBgCheck = CheckBox(host).apply {
            text = host.tr(
                "Fond dynamique (occasion + période)",
                "خلفية ديناميكية (مناسبة + وقت)",
                "Dynamic background"
            )
            isChecked = host.prefsRepo.prefs.getBoolean("dynamic_bg_enabled", false)
        }
        layout.addView(dynamicBgCheck)

        layout.addView(TextView(host).apply {
            text = host.tr(
                "Hijri font size (sp):",
                "حجم خط التاريخ الهجري (sp):",
                "Hijri font size (sp):"
            )
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, 12, 0, 4)
        })
        val hijriSizeInput = EditText(host).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(
                TimeUtils.normalizeDigits(
                    host.prefsRepo.prefs.getInt("hijri_text_size_sp", 16).toString()
                )
            )
        }
        layout.addView(hijriSizeInput)

        layout.addView(TextView(host).apply {
            text = host.tr(
                "Échelle de police (0.7 - 1.4):",
                "مقياس الخط (0.7 - 1.4):",
                "Font scale:"
            )
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, 12, 0, 4)
        })
        val fontScaleInput = EditText(host).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", host.prefsRepo.fontScale()))
        }
        layout.addView(fontScaleInput)

        val fullscreenCheck = CheckBox(host).apply {
            text = host.tr("Plein écran", "ملء الشاشة", "Fullscreen")
            isChecked = host.prefsRepo.prefs.getBoolean("fullscreen_enabled", true)
        }
        layout.addView(fullscreenCheck)

        val manualCheck = CheckBox(host).apply {
            text = host.tr(
                "Manual date/time",
                "ضبط يدوي للتاريخ/الوقت",
                "Manual date/time"
            )
            isChecked = host.prefsRepo.prefs.getBoolean("manual_clock_enabled", false)
        }
        layout.addView(manualCheck)

        var chosenManualEpochMs = System.currentTimeMillis() +
                host.prefsRepo.prefs.getLong("manual_offset_minutes", 0L) * 60_000L
        val pickDateBtn = Button(host).apply {
            text = host.tr(
                "Pick manual date/time",
                "اختيار التاريخ والوقت",
                "Pick manual date/time"
            )
            setOnClickListener {
                val nowFloor = TimeUtils.startOfDayEpochMs(System.currentTimeMillis())
                val cal = Calendar.getInstance(Constants.TZ).apply {
                    timeInMillis = maxOf(chosenManualEpochMs, System.currentTimeMillis())
                }
                DatePickerDialog(host, { _, y, m, d ->
                    TimePickerDialog(host, { _, h, min ->
                        val picked = Calendar.getInstance(Constants.TZ).apply {
                            set(y, m, d, h, min, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        if (picked < nowFloor) {
                            Toast.makeText(
                                host,
                                host.tr(
                                    "Min date: today",
                                    "الحد الأدنى: اليوم",
                                    "Min date: today"
                                ),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            chosenManualEpochMs = picked
                            text = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                                .apply { timeZone = Constants.TZ }
                                .format(Date(picked))
                        }
                    }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                    datePicker.minDate = nowFloor
                }.show()
            }
        }
        layout.addView(pickDateBtn)

        val langs = arrayOf("ar", "fr", "en")
        var selectedLang = host.langCode()
        val langBtn = Button(host).apply {
            text = host.tr("Langue : ", "اللغة: ", "Language: ") + when (selectedLang) {
                "ar" -> "العربية"
                "en" -> "English"
                else -> "Français"
            }
            setOnClickListener {
                selectedLang = langs[(langs.indexOf(selectedLang) + 1) % langs.size]
                text = host.tr("Langue : ", "اللغة: ", "Language: ") + when (selectedLang) {
                    "ar" -> "العربية"
                    "en" -> "English"
                    else -> "Français"
                }
            }
        }
        layout.addView(langBtn)

        val themes = arrayOf("Sombre", "Blanc", "Emerald", "Miqaty")
        var selectedTheme = host.prefsRepo.prefs.getString("theme", "Sombre") ?: "Sombre"
        val themeBtn = Button(host).apply {
            text = host.tr("Thème : ", "المظهر: ", "Theme: ") + host.themeDisplayLabel(selectedTheme)
            setOnClickListener {
                selectedTheme = themes[(themes.indexOf(selectedTheme) + 1) % themes.size]
                text = host.tr("Thème : ", "المظهر: ", "Theme: ") + host.themeDisplayLabel(selectedTheme)
            }
        }
        layout.addView(themeBtn)

        val modes = arrayOf("Cartes", "Tableau", "Tableau Radio")
        var selectedMode = host.prefsRepo.prefs.getString("display_mode", "Cartes") ?: "Cartes"
        val modeBtn = Button(host).apply {
            text = host.tr("Affichage : ", "العرض: ", "Display: ") + host.modeDisplayLabel(selectedMode)
            setOnClickListener {
                selectedMode = modes[(modes.indexOf(selectedMode) + 1) % modes.size]
                text = host.tr("Affichage : ", "العرض: ", "Display: ") + host.modeDisplayLabel(selectedMode)
            }
        }
        layout.addView(modeBtn)

        layout.addView(TextView(host).apply {
            text = host.tr(
                "Durations (pre-adhan / reset):",
                "مدد (pre-adhan / reset):",
                "Durations:"
            )
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, 14, 0, 4)
        })
        val preAdhanRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        preAdhanRow.addView(TextView(host).apply {
            text = "0. Pré-alerte Adhan (s)"
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.6f
            )
        })
        val preAdhanEdit = EditText(host).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(
                TimeUtils.normalizeDigits(
                    host.prefsRepo.phaseDurationSec("pre_adhan", 600).toString()
                )
            )
            layoutParams = LinearLayout.LayoutParams(
                150,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        preAdhanRow.addView(preAdhanEdit)
        layout.addView(preAdhanRow)

        layout.addView(Button(host).apply {
            text = host.tr("↺ Reset durations", "↺ إعادة تعيين المدد", "↺ Reset durations")
            setOnClickListener {
                val ed = host.prefsRepo.prefs.edit()
                ed.remove("phase_pre_adhan")
                for (k in listOf(
                    "adhan_logo", "adhan_doua", "phone_reminder",
                    "iqamah_countdown", "salat_logo", "after_salat_item"
                )) ed.remove("phase_$k")
                for (k in Constants.fivePrayerKeys) ed.remove("iqamah_$k")
                ed.apply()
                Toast.makeText(
                    host,
                    host.tr(
                        "Durées réinitialisées",
                        "تمت إعادة تعيين المدد",
                        "Durations reset"
                    ),
                    Toast.LENGTH_SHORT
                ).show()
                host.overlayController.lastCompletedCycleKey = ""
                host.updateClockAndPrayers()
            }
        })

        val timesVer = host.prefsRepo.jsonFileVersion(host.prefsRepo.downloadedScheduleFile())
        layout.addView(Button(host).apply {
            text = host.tr(
                "تحميل Times-1448.json (v$timesVer)",
                "تحميل Times-1448.json (v$timesVer)",
                "Download Times-1448.json (v$timesVer)"
            )
            setOnClickListener { host.updatesManager.downloadSchedulesFromGitHub(false) }
        })

        val douasVer = host.prefsRepo.jsonFileVersion(host.prefsRepo.downloadedDouasFile())
        val afterVer = host.prefsRepo.jsonFileVersion(host.prefsRepo.downloadedAfterSalatFile())
        layout.addView(Button(host).apply {
            text = host.tr(
                "تحميل الأذكار (v$douasVer) + أذكار بعد الصلاة (v$afterVer)",
                "تحميل الأذكار (v$douasVer) + أذكار بعد الصلاة (v$afterVer)",
                "Download Douas (v$douasVer) + After Salat (v$afterVer)"
            )
            setOnClickListener {
                host.updatesManager.downloadDouasFromGitHub(false)
                host.updatesManager.downloadAfterSalatFromGitHub(false)
            }
        })

        layout.addView(Button(host).apply {
            text = host.tr(
                "Download Logos + Backgrounds",
                "تحميل الشعارات والخلفيات",
                "Download Logos + Backgrounds"
            )
            setOnClickListener { host.updatesManager.downloadLogosFromGitHub(false) }
        })
        layout.addView(Button(host).apply {
            text = host.tr(
                "Save backup JSON",
                "حفظ نسخة احتياطية JSON",
                "Save backup JSON"
            )
            setOnClickListener {
                host.prefsRepo.writeBackupJson()
                val msg = if (host.updatesManager.canWriteToDownloads())
                    host.prefsRepo.sharedBackupFile().absolutePath
                else host.prefsRepo.localBackupFile().absolutePath
                Toast.makeText(host, msg, Toast.LENGTH_LONG).show()
            }
        })
        layout.addView(Button(host).apply {
            text = host.tr(
                "Check APK update",
                "التحقق من تحديث التطبيق",
                "Check APK update"
            )
            setOnClickListener { host.updatesManager.checkForUpdates(quiet = false) }
        })
        layout.addView(Button(host).apply {
            text = host.tr(
                "Allow storage (Downloads)",
                "السماح بالتخزين (التنزيلات)",
                "Allow storage"
            )
            setOnClickListener { host.updatesManager.requestStoragePermissionForUser() }
        })

        host.settingsDialogOpen = true
        host.settingsDialog = AlertDialog.Builder(host)
            .setTitle(host.tr("Settings", "الإعدادات", "Settings"))
            .setView(ScrollView(host).apply { addView(layout) })
            .setPositiveButton(host.tr("Save", "حفظ", "Save")) { _, _ ->
                val chosenWilaya = wilayas.getOrElse(wilayaSpinner.selectedItemPosition) { "alger" }
                val chosenBg = backgrounds.getOrElse(bgSpinner.selectedItemPosition) { "none" }
                val hijriSp = (TimeUtils.normalizeDigits(hijriSizeInput.text.toString())
                    .trim().toIntOrNull() ?: 16).coerceIn(10, 32)
                val newScale = (fontScaleInput.text.toString().toFloatOrNull() ?: 1.0f)
                    .coerceIn(0.7f, 1.4f)
                val nowFloor = TimeUtils.startOfDayEpochMs(System.currentTimeMillis())
                val offsetMin: Long = if (manualCheck.isChecked) {
                    val clampedTarget = maxOf(chosenManualEpochMs, nowFloor)
                    ((clampedTarget - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                } else 0L

                val editor = host.prefsRepo.prefs.edit()
                    .putBoolean("settings_initialized", true)
                    .putString("mosque_name", nameInput.text.toString().trim().ifEmpty { "Mosquée" })
                    .putString("wilaya", chosenWilaya)
                    .putString("bg_file", chosenBg)
                    .putBoolean("dynamic_bg_enabled", dynamicBgCheck.isChecked)
                    .putInt("hijri_text_size_sp", hijriSp)
                    .putFloat("font_scale", newScale)
                    .putBoolean("fullscreen_enabled", fullscreenCheck.isChecked)
                    .putBoolean("manual_clock_enabled", manualCheck.isChecked)
                    .putLong("manual_offset_minutes", offsetMin)
                    .putString("manual_min_date_iso", TimeUtils.todayIsoDate())
                    .putString("lang", selectedLang)
                    .putString("theme", selectedTheme)
                    .putString("display_mode", selectedMode)

                val preAdhanVal = TimeUtils.normalizeDigits(preAdhanEdit.text.toString())
                    .trim().toIntOrNull() ?: 600
                editor.putInt("phase_pre_adhan", preAdhanVal.coerceIn(5, 3600))
                editor.apply()

                host.prefsRepo.writeBackupJson()
                host.overlayController.lastCompletedCycleKey = ""
                host.lastDynamicBgKey = ""
                host.applyLanguageDirection()
                host.bgManager.applyBackground(dynamic = true)
                host.applyTheme()
                host.applyFullscreen()
                host.lastMinuteRendered = ""
                host.lastDouaTickMs = 0L
                host.updateClockAndPrayers()
            }
            .setNegativeButton(host.tr("Close", "إغلاق", "Close"), null)
            .setOnDismissListener {
                host.settingsDialogOpen = false
                host.settingsDialog = null
            }
            .show()
    }

    fun refreshSettingsDialogIfOpen() {
        if (host.settingsDialogOpen && host.settingsDialog?.isShowing == true) {
            host.settingsDialog?.dismiss()
            showSettingsDialog()
        }
    }
}
