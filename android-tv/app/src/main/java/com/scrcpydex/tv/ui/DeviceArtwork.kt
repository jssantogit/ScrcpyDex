package com.scrcpydex.tv.ui

import java.util.Locale

/** Same exact model families as the desktop image resolver; no generic false match. */
internal object DeviceArtwork {
    private val models=mapOf("SM-S911" to ("Galaxy S23" to "s23.png"),"SM-S916" to ("Galaxy S23+" to "s23+.png"),
        "SM-S918" to ("Galaxy S23 Ultra" to "s23ultra.png"),"SM-S711" to ("Galaxy S23 FE" to "s23fe.png"),
        "SM-S921" to ("Galaxy S24" to "s24.png"),"SM-S926" to ("Galaxy S24+" to "s24+.png"),
        "SM-S928" to ("Galaxy S24 Ultra" to "s24ultra.png"),"SM-S721" to ("Galaxy S24 FE" to "s24fe.png"),
        "SM-S931" to ("Galaxy S25" to "s25.png"),"SM-S936" to ("Galaxy S25+" to "s25+.png"),
        "SM-S938" to ("Galaxy S25 Ultra" to "s25ultra.png"),"SM-S941" to ("Galaxy S26" to "s26.png"),
        "SM-S948" to ("Galaxy S26 Ultra" to "s26ultra.png"),"SM-S741" to ("Galaxy S26 FE" to "s26fe.png"))
    private fun match(value: String): Pair<String,String>? {
        val key=value.trim().uppercase(Locale.ROOT)
        return models.entries.firstOrNull { key.startsWith(it.key) && key.drop(it.key.length).all { ch -> ch in 'A'..'Z' || ch in '0'..'9' || ch=='/' } }?.value
            ?: models.values.firstOrNull { key==it.first.uppercase(Locale.ROOT) }
    }
    fun filename(value: String?): String?=value?.let { match(it)?.second }
    fun displayName(value: String): String=match(value)?.first ?: value
}
