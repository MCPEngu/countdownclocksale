package com.mcpengu1.countdownclocksale

import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import com.mcpengu1.countdownclocksale.time.SyncBadge
import java.util.Locale

/**
 * Units and relative times in the app's language through ICU's own data —
 * every locale for free, plurals included, no translated strings. Pass the
 * activity's locale (resources.configuration.locales[0]): the per-app
 * language, unlike DateUtils' process default.
 */
class LocalizedUnits(locale: Locale) {

    private val uLocale = ULocale.forLocale(locale)
    private val oneDecimal = NumberFormat.getInstance(uLocale).apply {
        maximumFractionDigits = 1
    }
    private val short = MeasureFormat.getInstance(uLocale, MeasureFormat.FormatWidth.SHORT, oneDecimal)
    private val wide = MeasureFormat.getInstance(uLocale, MeasureFormat.FormatWidth.WIDE, oneDecimal)
    private val relative = RelativeDateTimeFormatter.getInstance(uLocale)

    /** "12 ms" (up to one decimal). */
    fun millis(ms: Number): String = short.format(Measure(ms, MeasureUnit.MILLISECOND))

    /** "1 hour" */
    fun hours(count: Int): String = wide.format(Measure(count, MeasureUnit.HOUR))

    fun number(value: Number): String = oneDecimal.format(value)

    /** "now", "30 seconds ago", "5 minutes ago", … — the largest whole unit. */
    fun ago(ageMs: Long): String {
        val unit = when {
            ageMs < SyncBadge.JUST_NOW_MS ->
                return relative.format(
                    RelativeDateTimeFormatter.Direction.PLAIN,
                    RelativeDateTimeFormatter.AbsoluteUnit.NOW,
                )
            ageMs < MINUTE -> RelativeDateTimeFormatter.RelativeUnit.SECONDS to SECOND
            ageMs < HOUR -> RelativeDateTimeFormatter.RelativeUnit.MINUTES to MINUTE
            ageMs < DAY -> RelativeDateTimeFormatter.RelativeUnit.HOURS to HOUR
            else -> RelativeDateTimeFormatter.RelativeUnit.DAYS to DAY
        }
        return relative.format(
            (ageMs / unit.second).toDouble(), RelativeDateTimeFormatter.Direction.LAST, unit.first
        )
    }

    /** "2 hours, 5 minutes" — the two largest units; seconds under a minute. */
    fun duration(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val measures = when {
            clamped < MINUTE -> listOf(Measure((clamped / SECOND).coerceAtLeast(1L), MeasureUnit.SECOND))
            clamped < HOUR -> listOf(Measure(clamped / MINUTE, MeasureUnit.MINUTE))
            clamped < DAY -> listOf(
                Measure(clamped / HOUR, MeasureUnit.HOUR), Measure(clamped % HOUR / MINUTE, MeasureUnit.MINUTE)
            )
            else -> listOf(
                Measure(clamped / DAY, MeasureUnit.DAY), Measure(clamped % DAY / HOUR, MeasureUnit.HOUR)
            )
        }.filterIndexed { i, m -> i == 0 || m.number.toLong() != 0L }
        return wide.formatMeasures(*measures.toTypedArray())
    }

    private companion object {
        const val SECOND = 1_000L
        const val MINUTE = 60 * SECOND
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}
