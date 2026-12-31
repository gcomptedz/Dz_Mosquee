package com.dz.mosquee

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OverlayController(
    private val host: MainActivity,
    private val container: LinearLayout,
    private val title: TextView,
    private val image: ImageView,
    private val text: TextView,
    private val subText: TextView,
    private val prayerBar: LinearLayout
) {
    var activePrayerKey: String = ""
    var activePrayerLabel: String = ""
    var activeAdhanEpochMs: Long = 0L
    var activeIqamahEpochMs: Long = 0L
    var lastCompletedCycleKey: String = ""

    fun showOverlayWithFade() {
        if (container.visibility != View.VISIBLE) {
            container.alpha = 0f
            container.visibility = View.VISIBLE
            container.animate().alpha(1f).setDuration(250L).start()
        } else if (container.alpha < 1f) {
            container.alpha = 1f
        }
        host.mainRoot.visibility = View.INVISIBLE
    }

    fun hideOverlay() {
        if (container.visibility != View.GONE) {
            container.animate().cancel()
            container.alpha = 0f
            container.visibility = View.GONE
        }
        host.mainRoot.visibility = View.VISIBLE
    }

    private fun renderPrayerBar(
        prayers: List<Triple<String, String, String>>,
        activeKey: String
    ) {
        val fivePrayers = Constants.fivePrayerKeys.mapNotNull { key ->
            prayers.firstOrNull { it.first == key }
        }.reversed()

        prayerBar.removeAllViews()
        prayerBar.visibility = View.VISIBLE

        for (p in fivePrayers) {
            val isActive = p.first == activeKey
            val pill = TextView(host).apply {
                text = TimeUtils.normalizeDigits(p.third)
                textSize = host.sp(24f)
                setTypeface(Typeface.DEFAULT_BOLD)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setPadding(18, 10, 18, 10)
                if (isActive) {
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#2563EB"))
                        cornerRadius = 18f
                    }
                } else {
                    background = null
                }
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply { setMargins(8, 0, 8, 0) }
            }
            prayerBar.addView(pill)
        }
    }

    fun updatePrayerOverlay(
        nowMs: Long,
        currentHhmm: String,
        prayers: List<Triple<String, String, String>>
    ) {
        val d0 = host.prefsRepo.phaseDurationSec("pre_adhan", 600)
        val d1 = host.prefsRepo.phaseDurationSec("adhan_logo", 90)
        val d2 = host.prefsRepo.phaseDurationSec("adhan_doua", 120)
        val d3 = host.prefsRepo.phaseDurationSec("phone_reminder", 60)
        val d4Countdown = host.prefsRepo.phaseDurationSec("iqamah_countdown", 120)
        val d5Salat = host.prefsRepo.phaseDurationSec("salat_logo", 420)
        val d6PerDoua = host.prefsRepo.phaseDurationSec(
            "after_salat_item",
            host.scheduleRepo.afterSalatDefaultSec
        )

        val arrAfter = host.scheduleRepo.afterSalatArray
        val afterCount = arrAfter?.length() ?: 0
        val d6Total = if (afterCount > 0) afterCount * d6PerDoua else d6PerDoua

        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .apply { timeZone = Constants.TZ }
            .format(Date(nowMs))

        var matchedPhase: PrayerPhase = PrayerPhase.NONE
        var matchedKey = ""
        var matchedLabel = ""
        var matchedAdhanMs = 0L
        var matchedIqamahMs = 0L

        for (key in Constants.fivePrayerKeys) {
            val pTriple = prayers.firstOrNull { it.first == key } ?: continue
            val adhanMs = TimeUtils.epochForTodayTime(nowMs, pTriple.third) ?: continue
            val iqamahMs = adhanMs +
                host.prefsRepo.iqamahOffset(key, Constants.defaultsIqamah[key] ?: 10) * 60_000L
            val cycleId = "$dayKey-$key"
            if (cycleId == lastCompletedCycleKey) continue

            val end1 = adhanMs + d1 * 1000L
            val end2 = end1 + d2 * 1000L
            val end3 = end2 + d3 * 1000L
            val start4 = iqamahMs - d4Countdown * 1000L
            val end5 = iqamahMs + d5Salat * 1000L
            val end6 = end5 + d6Total * 1000L

            when {
                nowMs in (adhanMs - d0 * 1000L) until adhanMs ->
                    matchedPhase = PrayerPhase.PRE_ADHAN
                nowMs in adhanMs until end1 ->
                    matchedPhase = PrayerPhase.ADHAN_LOGO
                nowMs in end1 until end2 ->
                    matchedPhase = PrayerPhase.ADHAN_DOUA
                nowMs in end2 until end3 ->
                    matchedPhase = PrayerPhase.PHONE_REMINDER
                nowMs in start4 until iqamahMs ->
                    matchedPhase = PrayerPhase.IQAMAH_COUNTDOWN
                nowMs in iqamahMs until end5 ->
                    matchedPhase = PrayerPhase.SALAT_LOGO
                nowMs in end5 until end6 ->
                    matchedPhase = PrayerPhase.AFTER_SALAT_DOUAS
                nowMs >= end6 && nowMs < end6 + 10_000L ->
                    lastCompletedCycleKey = cycleId
            }

            if (matchedPhase != PrayerPhase.NONE) {
                matchedKey = key
                matchedLabel = pTriple.second
                matchedAdhanMs = adhanMs
                matchedIqamahMs = iqamahMs
                break
            }
        }

        if (matchedPhase == PrayerPhase.NONE) {
            hideOverlay()
            activePrayerKey = ""
            return
        }

        activePrayerKey = matchedKey
        activePrayerLabel = matchedLabel
        activeAdhanEpochMs = matchedAdhanMs
        activeIqamahEpochMs = matchedIqamahMs

        container.setBackgroundColor(Color.parseColor("#050B18"))
        showOverlayWithFade()

        when (matchedPhase) {
            PrayerPhase.PRE_ADHAN -> {
                image.visibility = View.GONE
                prayerBar.visibility = View.VISIBLE
                subText.visibility = View.VISIBLE
                subText.textSize = host.sp(24f)
                title.text = host.tr(
                    "Adhan $matchedLabel dans :",
                    "أذان $matchedLabel بعد:",
                    "$matchedLabel Adhan in:"
                )
                val remSec = ((matchedAdhanMs - nowMs) / 1000L).coerceAtLeast(0L)
                text.textSize = host.sp(136f)
                text.text = TimeUtils.formatMmSs(remSec)
                subText.text = TimeUtils.normalizeDigits(currentHhmm)
                renderPrayerBar(prayers, matchedKey)
            }

            PrayerPhase.ADHAN_LOGO -> {
                image.visibility = View.GONE
                title.text = host.tr(
                    "Adhan $matchedLabel",
                    "أذان $matchedLabel",
                    "Adhan $matchedLabel"
                )
                text.textSize = host.sp(116f)
                text.text = host.tr("Adhan", "الأذان", "Adhan")
                subText.visibility = View.VISIBLE
                subText.textSize = host.sp(26f)
                subText.text = TimeUtils.normalizeDigits(currentHhmm)
                renderPrayerBar(prayers, matchedKey)
            }

            PrayerPhase.ADHAN_DOUA -> {
                image.visibility = View.GONE
                prayerBar.visibility = View.GONE
                subText.visibility = View.VISIBLE
                subText.textSize = host.sp(24f)
                title.text = host.tr(
                    "Supplication after Adhan",
                    "دعاء بعد الأذان",
                    "Supplication after Adhan"
                )
                text.textSize = host.sp(30f)
                text.text =
                    "اللَّهُمَّ رَبَّ هَذِهِ الدَّعْوَةِ التَّامَّةِ وَالصَّلَاةِ الْقَائِمَةِ آتِ مُحَمَّداً الْوَسِيلَةَ وَالْفَضِيلَةَ"
                val iqamahSec = ((activeIqamahEpochMs - nowMs) / 1000L).coerceAtLeast(0L)
                val iqamahClock = TimeUtils.formatMmSs(iqamahSec)
                subText.text = host.tr(
                    "Iqamah dans $iqamahClock",
                    "الإقامة بعد $iqamahClock",
                    "Iqamah in $iqamahClock"
                )
            }

            PrayerPhase.PHONE_REMINDER -> {
                image.visibility = View.GONE
                prayerBar.visibility = View.GONE
                title.text = host.tr(
                    "IMPORTANT REMINDER",
                    "تنبيه مهم",
                    "IMPORTANT REMINDER"
                )
                text.textSize = host.sp(34f)
                text.text = host.tr(
                    "Please turn off or silence your phone",
                    "يرجى إغلاق الهاتف أو وضعه على الصامت",
                    "Please turn off or silence your phone"
                )
                subText.text = ""
                subText.visibility = View.GONE
            }

            PrayerPhase.IQAMAH_COUNTDOWN -> {
                image.visibility = View.GONE
                title.text = host.tr(
                    "Iqamah $matchedLabel dans :",
                    "إقامة صلاة $matchedLabel بعد :",
                    "$matchedLabel Iqamah in :"
                )
                val remSec = ((activeIqamahEpochMs - nowMs) / 1000L).coerceAtLeast(0L)
                text.textSize = host.sp(136f)
                text.text = TimeUtils.formatMmSs(remSec)
                subText.text = ""
                subText.visibility = View.GONE
                renderPrayerBar(prayers, matchedKey)
            }

            PrayerPhase.SALAT_LOGO -> {
                prayerBar.visibility = View.GONE
                subText.visibility = View.VISIBLE
                subText.textSize = host.sp(26f)
                title.text =
                    "${host.tr("PRAYER IN PROGRESS", "الصلاة الآن", "PRAYER IN PROGRESS")} — $matchedLabel"
                val bmp = host.bgManager.loadLogoBitmap("salatlogo1.png")
                if (bmp != null) {
                    image.visibility = View.VISIBLE
                    image.setImageBitmap(bmp)
                    text.text = ""
                } else {
                    image.visibility = View.GONE
                    text.textSize = host.sp(64f)
                    text.text = "إقامة الصلاة"
                }
                val remSec = ((activeIqamahEpochMs + d5Salat * 1000L - nowMs) / 1000L)
                    .coerceAtLeast(0L)
                subText.text = TimeUtils.formatMmSs(remSec)
            }

            PrayerPhase.AFTER_SALAT_DOUAS -> {
                image.visibility = View.GONE
                prayerBar.visibility = View.GONE
                subText.visibility = View.VISIBLE
                subText.textSize = host.sp(22f)
                val elapsedAfterMs =
                    (nowMs - (activeIqamahEpochMs + d5Salat * 1000L)).coerceAtLeast(0L)
                val idx = if (afterCount > 0)
                    ((elapsedAfterMs / (d6PerDoua * 1000L)).toInt() % afterCount)
                else 0
                val item = arrAfter?.optJSONObject(idx)
                val titleStr = when (host.langCode()) {
                    "ar" -> item?.optString("title_ar", "أذكار بعد الصلاة").orEmpty()
                    "en" -> item?.optString("title_en", "After Prayer").orEmpty()
                    else -> item?.optString("title_fr", "After Salat").orEmpty()
                }
                val ar = item?.optString("ar", "").orEmpty()
                val sub = when (host.langCode()) {
                    "ar" -> ""
                    "en" -> item?.optString("en", "").orEmpty()
                    else -> item?.optString("fr", "").orEmpty()
                }
                title.text = titleStr
                text.textSize = host.sp(32f)
                text.text = ar
                subText.text = if (sub.isNotEmpty())
                    "$sub  •  ${TimeUtils.normalizeDigits("${idx + 1}/$afterCount")}"
                else
                    TimeUtils.normalizeDigits("${idx + 1}/$afterCount")
            }

            PrayerPhase.NONE -> Unit
        }
    }
}
