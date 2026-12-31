package com.dz.mosquee

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DisplayRenderer(private val host: MainActivity) {

    fun render(prayers: List<Triple<String, String, String>>, nextIdx: Int) {
        val c = host.themeColors()
        val mode = host.prefsRepo.prefs.getString("display_mode", "Cartes") ?: "Cartes"
        if (host.displayHost.childCount > 0) {
            host.displayHost.animate().cancel()
            host.displayHost.animate().alpha(0f).setDuration(180L).withEndAction {
                host.displayHost.removeAllViews()
                build(prayers, nextIdx, c, mode)
                host.displayHost.alpha = 0f
                host.displayHost.animate().alpha(1f).setDuration(250L).start()
            }.start()
        } else build(prayers, nextIdx, c, mode)
    }

    private fun build(
        prayers: List<Triple<String, String, String>>, nextIdx: Int,
        c: Map<String, Int>, mode: String
    ) {
        val isRtl = host.isArabic()
        val isLandscape = host.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        when (mode) {
            "Tableau Radio" -> buildTableauRadio(prayers, nextIdx, c, isRtl)
            "Tableau" -> buildTableau(prayers, nextIdx, c, isRtl)
            else -> buildCards(prayers, nextIdx, c, isLandscape)
        }
    }

    private fun buildTableauRadio(
        prayers: List<Triple<String, String, String>>, nextIdx: Int,
        c: Map<String, Int>, isRtl: Boolean
    ) {
        val rootRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0A4A5A")); cornerRadius = 16f
                setStroke(2, Color.parseColor("#E5B842"))
            }
            setPadding(18, 14, 18, 14)
            layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

        val leftCol = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.42f)
        }
        for (k in Constants.fivePrayerKeys) {
            val p = prayers.firstOrNull { it.first == k } ?: continue
            val box = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#0B2238")); cornerRadius = 8f
                    setStroke(1, Color.parseColor("#4FA3C7"))
                }
                setPadding(10, 8, 10, 8)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 4, 0, 4) }
                setOnClickListener {
                    if (host.prayerEditMode) host.showPrayerIqamahDialog(k, p.second, Constants.defaultsIqamah[k] ?: 10)
                }
            }
            val timeTxt = TextView(host).apply {
                text = TimeUtils.normalizeDigits(p.third)
                textSize = host.sp(28f); setTypeface(host.typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#B8FF9A")); gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            val nameTxt = TextView(host).apply {
                text = p.second; textSize = host.sp(20f); setTypeface(host.typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#DCEFFF")); gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            box.addView(timeTxt); box.addView(nameTxt)
            leftCol.addView(box)
        }
        rootRow.addView(leftCol)

        val rightCol = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.58f)
            setPadding(18, 0, 0, 0)
        }
        rightCol.addView(TextView(host).apply {
            text = host.prefsRepo.prefs.getString("mosque_name", "Mosquée")
            textSize = host.sp(20f); setTypeface(host.typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#DCEFFF")); gravity = Gravity.CENTER
        })
        val nowDate = Date()
        val dateLocale = when (host.langCode()) { "ar" -> Locale("ar"); "en" -> Locale.ENGLISH; else -> Locale.FRENCH }
        rightCol.addView(TextView(host).apply {
            text = TimeUtils.normalizeDigits(SimpleDateFormat("d MMMM yyyy", dateLocale)
                .apply { timeZone = Constants.TZ }.format(nowDate))
            textSize = host.sp(16f); setTypeface(host.typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#DCEFFF")); gravity = Gravity.CENTER
        })
        val hijriStr = host.hijriText.text.toString()
        if (hijriStr.isNotBlank()) rightCol.addView(TextView(host).apply {
            text = hijriStr; textSize = host.sp(16f); setTypeface(host.typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFE07A")); gravity = Gravity.CENTER
        })

        val nowSec = (System.currentTimeMillis() / 1000L) % 86400L
        val nowMin = TimeUtils.parseTimeToMinutes(
            TimeUtils.normalizeDigits(SimpleDateFormat("HH:mm", Locale.US)
                .apply { timeZone = Constants.TZ }.format(nowDate))
        ) ?: 0
        var labelCountdown = host.tr("الوقت المتبقي للإقامة", "الوقت المتبقي للإقامة", "Time left for Iqamah")
        var countdownSec = 0L
        var foundIqamah = false
        for (k in Constants.fivePrayerKeys) {
            val p = prayers.firstOrNull { it.first == k } ?: continue
            val adhanMin = TimeUtils.parseTimeToMinutes(p.third) ?: continue
            val iqMin = adhanMin + host.prefsRepo.iqamahOffset(k, Constants.defaultsIqamah[k] ?: 10)
            if (nowMin in adhanMin until iqMin) {
                val iqEpoch = TimeUtils.startOfDayEpochMs(System.currentTimeMillis()) + iqMin * 60_000L
                countdownSec = ((iqEpoch - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                foundIqamah = true; break
            }
        }
        if (!foundIqamah && nextIdx != -1) {
            val nextAdhanMin = TimeUtils.parseTimeToMinutes(prayers[nextIdx].third) ?: nowMin
            val diffMin = (nextAdhanMin - nowMin).coerceAtLeast(0)
            countdownSec = diffMin * 60L - (nowSec % 60L)
            labelCountdown = host.tr("الوقت المتبقي للأذان", "الوقت المتبقي للأذان", "Time left for Adhan")
        }

        rightCol.addView(TextView(host).apply {
            text = labelCountdown; textSize = host.sp(18f); setTypeface(host.typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFE07A")); gravity = Gravity.CENTER; setPadding(0, 8, 0, 4)
        })
        val cdBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#071826")); cornerRadius = 12f
                setStroke(2, Color.parseColor("#1F4E66"))
            }
            setPadding(24, 12, 24, 12)
        }
        cdBox.addView(TextView(host).apply {
            text = TimeUtils.formatMmSs(countdownSec)
            textSize = host.sp(78f); setTypeface(host.typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#22FF44")); gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        })
        rightCol.addView(cdBox)
        rightCol.addView(TextView(host).apply {
            text = TimeUtils.normalizeDigits(SimpleDateFormat("HH:mm:ss", Locale.US)
                .apply { timeZone = Constants.TZ }.format(nowDate))
            textSize = host.sp(32f); setTypeface(host.typeface, Typeface.BOLD)
            setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, 8, 0, 0)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        })
        rootRow.addView(rightCol)
        host.displayHost.addView(rootRow)
    }

    private fun buildTableau(
        prayers: List<Triple<String, String, String>>, nextIdx: Int,
        c: Map<String, Int>, isRtl: Boolean
    ) {
        val row = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(c["card"]!!); cornerRadius = 16f; setStroke(2, c["border"]!!)
            }
            setPadding(16, 12, 16, 12)
        }
        val leftPanel = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.35f)
        }
        val analogView = AnalogClockView(host).apply {
            layoutParams = LinearLayout.LayoutParams(
                (190 * host.resources.displayMetrics.density).toInt(),
                (190 * host.resources.displayMetrics.density).toInt()
            )
        }
        leftPanel.addView(analogView)
        val now = Date()
        val dateLocale = when (host.langCode()) { "ar" -> Locale("ar"); "en" -> Locale.ENGLISH; else -> Locale.FRENCH }
        leftPanel.addView(TextView(host).apply {
            text = TimeUtils.normalizeDigits(SimpleDateFormat("d MMMM yyyy • EEEE", dateLocale)
                .apply { timeZone = Constants.TZ }.format(now))
            textSize = host.sp(12f); gravity = Gravity.CENTER; setTextColor(c["muted"]!!)
            setPadding(0, 6, 0, 0)
        })
        row.addView(leftPanel)

        val rightPanel = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.65f)
            setPadding(16, 0, 0, 0)
        }
        if (nextIdx != -1) {
            val nowMin = TimeUtils.parseTimeToMinutes(
                TimeUtils.normalizeDigits(SimpleDateFormat("HH:mm", Locale.US)
                    .apply { timeZone = Constants.TZ }.format(now))
            ) ?: 0
            val rem = ((TimeUtils.parseTimeToMinutes(prayers[nextIdx].third) ?: 0) - nowMin).coerceAtLeast(0)
            rightPanel.addView(TextView(host).apply {
                text = if (isRtl) "${prayers[nextIdx].second} للأذان • ${TimeUtils.normalizeDigits("$rem min")}"
                       else "Adhan ${prayers[nextIdx].second} in • ${TimeUtils.normalizeDigits("$rem min")}"
                textSize = host.sp(20f); setTypeface(host.typeface, Typeface.BOLD)
                gravity = Gravity.CENTER; setTextColor(c["accent"]!!); setPadding(0, 6, 0, 10)
            })
        }

        val table = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(c["bg"]!!); cornerRadius = 12f; setStroke(1, c["border"]!!)
            }
            setPadding(10, 8, 10, 8)
            layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        val header = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(4, 4, 4, 8)
        }
        val cols = if (isRtl) listOf("الصلاة", "الأذان", "الإقامة", "المتبقي")
                   else listOf("Salah", "Adhan", "Iqamah", "Time left")
        for (h in cols) header.addView(TextView(host).apply {
            text = h; textSize = host.sp(13f); setTypeface(host.typeface, Typeface.BOLD)
            setTextColor(c["muted"]!!); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        table.addView(header)

        val nowMin = TimeUtils.parseTimeToMinutes(
            TimeUtils.normalizeDigits(SimpleDateFormat("HH:mm", Locale.US)
                .apply { timeZone = Constants.TZ }.format(Date()))
        ) ?: 0

        for (i in prayers.indices) {
            val key = prayers[i].first
            val adhan = prayers[i].third
            val isNext = i == nextIdx
            val iq = if (key == "chourouq" || adhan == "--:--") "—"
            else TimeUtils.normalizeDigits(TimeUtils.addMinutes(adhan,
                host.prefsRepo.iqamahOffset(key, Constants.defaultsIqamah[key] ?: 10)))
            val leftTxt = TimeUtils.parseTimeToMinutes(adhan)?.let { pMin ->
                val d = pMin - nowMin
                if (d < 0) "—" else "${d}m"
            } ?: "—"

            val tr = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(4, 6, 4, 6)
                if (isNext) background = GradientDrawable().apply {
                    setColor(c["card"]!!); cornerRadius = 8f; setStroke(2, c["accent"]!!)
                }
            }
            val rowColor = if (isNext) c["accent"]!! else c["text"]!!
            val vals = listOf(prayers[i].second, TimeUtils.normalizeDigits(adhan), iq, leftTxt)
            for ((idx, v) in vals.withIndex()) tr.addView(TextView(host).apply {
                text = v; textSize = host.sp(if (idx == 0) 15f else 14f)
                setTypeface(host.typeface, if (idx == 0 || isNext) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(rowColor); gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                if (idx == 1 || idx == 2) layoutDirection = View.LAYOUT_DIRECTION_LTR
                setOnClickListener {
                    if (host.prayerEditMode && key != "chourouq")
                        host.showPrayerIqamahDialog(key, prayers[i].second, Constants.defaultsIqamah[key] ?: 10)
                }
            })
            table.addView(tr)
            if (i < prayers.lastIndex) table.addView(View(host).apply {
                setBackgroundColor(c["border"]!!)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            })
        }
        rightPanel.addView(table)
        row.addView(rightPanel)
        host.displayHost.addView(row)
    }

    private fun buildCards(
        prayers: List<Triple<String, String, String>>, nextIdx: Int,
        c: Map<String, Int>, isLandscape: Boolean
    ) {
        val rows = if (isLandscape) listOf(prayers) else listOf(prayers.take(3), prayers.drop(3))
        for (group in rows) {
            val cardsRow = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, 4, 0, 4)
            }
            for (i in group.indices) {
                val globalIdx = prayers.indexOfFirst { it.first == group[i].first }
                val key = group[i].first
                val isNext = globalIdx == nextIdx
                val bg = GradientDrawable().apply {
                    if (isNext) { setColor(Color.parseColor("#2563EB")); cornerRadius = 16f }
                    else { setColor(Color.parseColor("#CC101827")); cornerRadius = 16f; setStroke(1, Color.parseColor("#334155")) }
                }
                val card = LinearLayout(host).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    background = bg; setPadding(8, 10, 8, 10)
                    isClickable = true; isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { setMargins(4, 0, 4, 0) }
                    setOnClickListener {
                        if (host.prayerEditMode && key != "chourouq")
                            host.showPrayerIqamahDialog(key, group[i].second, Constants.defaultsIqamah[key] ?: 10)
                    }
                    setOnLongClickListener {
                        if (key != "chourouq") {
                            host.showPrayerIqamahDialog(key, group[i].second, Constants.defaultsIqamah[key] ?: 10); true
                        } else false
                    }
                }
                if (host.prayerEditMode) card.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#CC101827")); cornerRadius = 16f
                    setStroke((2 * host.resources.displayMetrics.density).toInt(), Color.parseColor("#E5B842"))
                }
                card.addView(TextView(host).apply {
                    text = group[i].second; textSize = host.sp(14f); gravity = Gravity.CENTER
                    setTypeface(host.typeface, Typeface.BOLD)
                    setTextColor(if (isNext) Color.WHITE else Color.parseColor("#CBD5E1"))
                })
                card.addView(TextView(host).apply {
                    text = TimeUtils.normalizeDigits(group[i].third); textSize = host.sp(26f)
                    gravity = Gravity.CENTER; setTypeface(host.typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE); setPadding(0, 2, 0, 0)
                })
                val iqText = if (key == "chourouq") "" else {
                    val adhan = group[i].third
                    if (adhan == "--:--") ""
                    else if (isNext) TimeUtils.normalizeDigits(TimeUtils.addMinutes(adhan,
                        host.prefsRepo.iqamahOffset(key, Constants.defaultsIqamah[key] ?: 10)))
                    else {
                        val m = host.prefsRepo.iqamahOffset(key, Constants.defaultsIqamah[key] ?: 10)
                        TimeUtils.normalizeDigits(host.tr("+${m}m", "+${m}د", "+${m}m"))
                    }
                }
                card.addView(TextView(host).apply {
                    text = iqText; textSize = host.sp(12f); gravity = Gravity.CENTER
                    setTextColor(if (isNext) Color.parseColor("#FDE68A") else c["muted"]!!)
                })
                cardsRow.addView(card)
            }
            host.displayHost.addView(cardsRow)
        }
    }
}
