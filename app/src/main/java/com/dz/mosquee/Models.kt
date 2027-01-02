package com.dz.mosquee

import java.util.TimeZone

enum class PrayerPhase {
    NONE, PRE_ADHAN, ADHAN_LOGO, ADHAN_DOUA, PHONE_REMINDER,
    IQAMAH_COUNTDOWN, SALAT_LOGO, AFTER_SALAT_DOUAS
}

object Constants {
    val TZ: TimeZone = TimeZone.getTimeZone("Africa/Algiers")

    val defaultWilayas = listOf(
        "adrar", "chlef", "laghouat", "oum el bouaghi", "batna",
        "bejaia", "biskra", "bechar", "blida", "bouira",
        "tamanrasset", "tebessa", "tlemcen", "tiaret", "tizi ouzou",
        "alger", "djelfa", "jijel", "setif", "saida",
        "skikda", "sidi bel abbes", "annaba", "guelma", "constantine",
        "mascara", "mostaganem", "oran", "souk ahras"
    )

    val defaultBackgrounds = listOf("background1.jpg", "background2.jpg", "background3.jpg")

    val defaultsIqamah = mapOf(
        "fajr" to 20, "dohr" to 10, "asr" to 10, "maghrib" to 5, "icha" to 10
    )

    val fivePrayerKeys = listOf("fajr", "dohr", "asr", "maghrib", "icha")
}
