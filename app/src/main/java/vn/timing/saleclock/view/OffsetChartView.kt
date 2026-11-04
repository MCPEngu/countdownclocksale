package vn.timing.saleclock.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.icu.text.NumberFormat
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import vn.timing.saleclock.history.SyncSample
import vn.timing.saleclock.time.TimeRepository
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * The phone clock's offset from NTP (y, ms) over time (x): a line through
 * the syncs with a ±error-bound band, dashed verticals where the system
 * clock was stepped (a new segment). Time runs left to right in RTL
 * locales too (charts aren't mirrored). Colors from the theme.
 */
class OffsetChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var segments: List<List<SyncSample>> = emptyList()
    private var fromMillis = 0L
    private var toMillis = 0L

    /**
     * 0..1: how much of the chart's time span has been revealed, left to
     * right — new data draws in instead of popping (animateReveal()).
     */
    private var revealFraction = 1f

    /** The running reveal animator, cancelled by the next setData(). */
    private var revealAnimator: android.animation.ValueAnimator? = null

    /** @param segments syncs split at clock steps (DriftAnalysis), within [from]..[to]. */
    fun setData(segments: List<List<SyncSample>>, from: Long, to: Long) {
        this.segments = segments.filter { it.isNotEmpty() }
        fromMillis = from
        toMillis = max(to, from + 1)
        revealAnimator?.cancel()
        revealAnimator = null
        invalidate()
    }

    /**
     * Draws the freshly set data in: a left-to-right wipe over [durationMs],
     * like the line being plotted. A single sync (one dot) fades in instead.
     */
    fun animateReveal(durationMs: Long = 400L) {
        revealAnimator?.cancel()
        if (segments.isEmpty()) return
        val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = android.view.animation.DecelerateInterpolator(1.5f)
            addUpdateListener {
                revealFraction = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (revealAnimator === animation) {
                        revealAnimator = null
                        revealFraction = 1f
                        invalidate()
                    }
                }
            })
            start()
        }
        revealAnimator = animator
    }

    private val dp = resources.displayMetrics.density
    private val locale = resources.configuration.locales[0]
    private val numbers = NumberFormat.getInstance(locale)

    private fun themeColor(attr: Int): Int {
        val a = context.obtainStyledAttributes(intArrayOf(attr))
        return a.getColor(0, 0xFF808080.toInt()).also { a.recycle() }
    }

    private val night = resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val primary = themeColor(androidx.appcompat.R.attr.colorPrimary)
    private val textColor = themeColor(android.R.attr.textColorSecondary)

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = primary
        style = Paint.Style.STROKE
        strokeWidth = 2f * dp
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = primary
        style = Paint.Style.FILL
    }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // A fainter tint vanishes on the dark background.
        color = ColorUtils.setAlphaComponent(primary, if (night) 0x60 else 0x33)
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(textColor, 0x30)
        strokeWidth = 1f * dp
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(textColor, 0x70)
        strokeWidth = 1f * dp
    }
    private val breakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(textColor, 0xA0)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * dp
        pathEffect = DashPathEffect(floatArrayOf(4f * dp, 4f * dp), 0f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textSize = 11f * dp
    }

    private val path = Path()
    private val band = Path()

    /** Per-draw x-label formatter, cached between frames (see onDraw). */
    private var dateFormatter: SimpleDateFormat? = null
    private var dateFormatterLong: Boolean? = null

    /** Y labels for the current lo..hi range, cached between frames. */
    private var yLabelCache: Pair<Pair<Double, Double>, List<Pair<Double, String>>>? = null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val samples = segments.flatten()
        if (samples.isEmpty()) return

        // Y range: the offsets plus a typical (median) error bound, so one
        // sloppy sync's huge band can't flatten everything else; bands
        // reaching further are clipped to the plot.
        val typicalError = samples.map { it.errorBoundMs }.sorted()[(samples.size - 1) / 2]
        var lo = samples.minOf { it.offsetMs } - typicalError.toDouble()
        var hi = samples.maxOf { it.offsetMs } + typicalError.toDouble()
        if (hi - lo < MIN_Y_SPAN_MS) {
            val mid = (hi + lo) / 2
            lo = mid - MIN_Y_SPAN_MS / 2
            hi = mid + MIN_Y_SPAN_MS / 2
        }
        val pad = (hi - lo) * 0.1
        val step = niceStep((hi - lo + 2 * pad) / Y_TICKS)
        lo = floor((lo - pad) / step) * step
        hi = ceil((hi + pad) / step) * step

        val yLabels = yLabelCache?.takeIf { it.first == lo to hi }?.second ?: run {
            val computed = generateSequence(lo) { it + step }.takeWhile { it <= hi + step / 2 }
                .map { it to numbers.format(it) }.toList()
            yLabelCache = (lo to hi) to computed
            computed
        }
        val labelW = yLabels.maxOf { labelPaint.measureText(it.second) }
        val fm = labelPaint.fontMetrics
        val left = labelW + 8f * dp
        val right = width - 8f * dp
        val top = -fm.ascent / 2 + 2f * dp
        val bottom = height - (fm.descent - fm.ascent) - 6f * dp
        if (right <= left || bottom <= top) return

        fun x(wall: Long) = left + (right - left) * ((wall - fromMillis).toFloat() / (toMillis - fromMillis))
        fun y(ms: Double) = (bottom - (bottom - top) * ((ms - lo) / (hi - lo))).toFloat()

        // Grid + y labels.
        labelPaint.textAlign = Paint.Align.RIGHT
        for ((value, label) in yLabels) {
            val gy = y(value)
            canvas.drawLine(left, gy, right, gy, if (abs(value) < step / 2) zeroPaint else gridPaint)
            canvas.drawText(label, left - 6f * dp, gy - (fm.ascent + fm.descent) / 2, labelPaint)
        }

        // X labels: time of day, or the date over longer ranges. Formatters
        // cached per (pattern, data generation): onDraw runs every frame
        // during the reveal animation — no per-frame ICU lookups.
        val longRange = toMillis - fromMillis > 2 * DAY_MS
        if (dateFormatter == null || dateFormatterLong != longRange) {
            dateFormatterLong = longRange
            dateFormatter = SimpleDateFormat(
                DateFormat.getBestDateTimePattern(locale, if (longRange) "dM" else "Hm"), locale
            )
        }
        val dates = dateFormatter!!
        for (i in 0..X_TICKS) {
            val wall = fromMillis + (toMillis - fromMillis) * i / X_TICKS
            labelPaint.textAlign = when (i) {
                0 -> Paint.Align.LEFT
                X_TICKS -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(dates.format(Date(wall)), x(wall), height - fm.descent - 2f * dp, labelPaint)
        }

        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        if (revealFraction < 1f) {
            // New data sweeps in left to right; already-seen range keeps
            // drawing normally (invalidations just redraw it).
            canvas.clipRect(left, top, left + (right - left) * revealFraction, bottom)
        }
        segments.forEachIndexed { index, segment ->
            // Dashed line halfway between the step's two syncs.
            if (index > 0) {
                val bx = (x(segments[index - 1].last().wallMillis) + x(segment.first().wallMillis)) / 2
                path.rewind()
                path.moveTo(bx, top)
                path.lineTo(bx, bottom)
                canvas.drawPath(path, breakPaint)
            }
            // The clock wasn't open between far-apart syncs: no line across
            // the gap (it would pretend to know the offset there).
            for (run in segment.splitAtGaps()) {
                if (run.size == 1) {
                    val s = run.first()
                    val px = x(s.wallMillis)
                    canvas.drawRect(
                        px - 1.5f * dp, y((s.offsetMs + s.errorBoundMs).toDouble()),
                        px + 1.5f * dp, y((s.offsetMs - s.errorBoundMs).toDouble()), bandPaint
                    )
                    continue
                }
                band.rewind()
                path.rewind()
                run.forEachIndexed { i, s ->
                    val px = x(s.wallMillis)
                    val py = y(s.offsetMs.toDouble())
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    val upper = y((s.offsetMs + s.errorBoundMs).toDouble())
                    if (i == 0) band.moveTo(px, upper) else band.lineTo(px, upper)
                }
                for (s in run.asReversed()) {
                    band.lineTo(x(s.wallMillis), y((s.offsetMs - s.errorBoundMs).toDouble()))
                }
                band.close()
                canvas.drawPath(band, bandPaint)
                canvas.drawPath(path, linePaint)
            }
            // Dots while far enough apart to tell (single syncs always).
            for (run in segment.splitAtGaps()) {
                val spacing = (x(run.last().wallMillis) - x(run.first().wallMillis)) /
                    max(1, run.size - 1)
                if (run.size > 1 && spacing < MIN_DOT_SPACING_DP * dp) continue
                for (s in run) {
                    canvas.drawCircle(x(s.wallMillis), y(s.offsetMs.toDouble()), 2.5f * dp, dotPaint)
                }
            }
        }
        canvas.restore()
    }

    private fun List<SyncSample>.splitAtGaps(): List<List<SyncSample>> {
        val runs = mutableListOf(mutableListOf(first()))
        for (s in drop(1)) {
            if (s.wallMillis - runs.last().last().wallMillis > GAP_MS) runs.add(mutableListOf())
            runs.last().add(s)
        }
        return runs
    }

    /** 1, 2 or 5 × 10ⁿ, at least [raw]. */
    private fun niceStep(raw: Double): Double {
        val magnitude = 10.0.pow(floor(log10(raw)))
        return listOf(1.0, 2.0, 5.0, 10.0).first { it * magnitude >= raw } * magnitude
    }

    private companion object {
        const val MIN_Y_SPAN_MS = 10.0
        const val Y_TICKS = 4
        const val X_TICKS = 3
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val MIN_DOT_SPACING_DP = 8f
        /** Five missed resyncs: the clock wasn't open in between. */
        const val GAP_MS = 5 * TimeRepository.RESYNC_INTERVAL_MS
    }
}
