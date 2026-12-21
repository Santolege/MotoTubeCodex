package com.mototube.app.data

import java.util.Locale
import java.math.BigDecimal

data class LikeReading(val total: Long, val approximate: Boolean)

object StudioRules {
    val audioRates = listOf(64, 128, 192)
    fun audioIndex(rate: Int) = audioRates.indexOf(rate).let { if (it < 0) 1 else it }

    private val compact = Regex("""^(\d+(?:[.,]\d+)?)\s*(k|тыс|тис|m|млн|b|млрд)\.?(?:\s+.*)?$""")
    private val exact = Regex("""^(\d{1,3}(?:[ ,.]\d{3})+|\d+)(?:\s+(?:likes?|лайк[а-яії]*|вподоб[а-яії]*))?$""")

    fun parseLikes(raw: String, includesOwnLike: Boolean): LikeReading? {
        val text = raw.lowercase(Locale.ROOT).replace('\u00a0',' ').replace('\u202f',' ').trim()
        val scaled = compact.matchEntire(text)
        if (scaled != null) {
            val power = when(scaled.groupValues[2]) {
                "k","тыс","тис" -> 3
                "m","млн" -> 6
                else -> 9
            }
            val count = runCatching {
                BigDecimal(scaled.groupValues[1].replace(',','.')).movePointRight(power).longValueExact()
            }.getOrNull() ?: return null
            // A rounded display cannot tell us whether one viewer just reacted.
            return LikeReading(count,true)
        }
        val digits = exact.matchEntire(text)?.groupValues?.get(1) ?: return null
        val count = digits.filter { it.isDigit() }.toLongOrNull() ?: return null
        return LikeReading(if (includesOwnLike) (count-1).coerceAtLeast(0) else count,false)
    }
}
