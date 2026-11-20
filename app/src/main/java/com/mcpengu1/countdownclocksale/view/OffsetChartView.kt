package com.mcpengu1.countdownclocksale.view

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.icu.text.NumberFormat
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.mcpengu1.countdownclocksale.R
import com.mcpengu1.countdownclocksale.history.DriftAnalysis
import com.mcpengu1.countdownclocksale.history.SyncSample
import com.mcpengu1.countdownclocksale.time.TimeRepository
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The phone clock's offset from NTP (y, ms) over time (x): a line through
 * the syncs with a ±error-bound band, dashed verticals where the system
 * clock was stepped, and interactive touch/drag scrubbing to inspect any
 * sync sample. Time runs left to right in RTL locales too (charts aren't
 * mirrored). Colors come from the active SESL/OneUI theme.
 */
class OffsetChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private class PlotRun(
        val points: List<SyncSample>,
        val visiblePoints: List<SyncSample>,
    )

    private var runs: List<PlotRun> = emptyList()
    private var inRangeSamples: List<SyncSample> = emptyList()
    private var breakMillis: List<Long> = emptyList()
    private var fromMillis = 0L
    private var toMillis = 1L
    private var minOffsetMs = 0L
    private var maxOffsetMs = 0L
    private var medianErrorMs = 0.0

    /** Currently inspected sample (tap or horizontal drag); null when dismissed. */
    private var selectedSample: SyncSample? = null

    /** Formats `(headline, detail)` for the touch callout bubble. */
    var calloutFormatter: ((SyncSample) -> Pair<String, String>)? = null

    /**
     * 0..1: how much of the chart's time span has been revealed, left to
     * right — new data draws in instead of popping ([animateReveal]).
     */
    private var revealFraction = 1f

    /** The running reveal animator, cancelled by the next [setData]. */
    private var revealAnimator: ValueAnimator? = null

    private var lastPlotLeft = 0f
    private var lastPlotRight = 1f

    fun clearSelection() {
        if (selectedSample != null) {
            selectedSample = null
            invalidate()
        }
    }

    /** Populates the chart from a pre-computed [DriftAnalysis.ChartSlice]. */
    fun setData(slice: DriftAnalysis.ChartSlice, keepSelection: Boolean = true) {
        val segments = slice.segments.filter { it.isNotEmpty() }
        breakMillis = slice.breakMillis
        fromMillis = slice.fromMillis
        toMillis = max(slice.toMillis, fromMillis + 1)
        val visible = segments.flatten().filter { it.wallMillis in fromMillis..toMillis }
        inRangeSamples = visible
        if (visible.isNotEmpty()) {
            minOffsetMs = visible.minOf { it.offsetMs }
            maxOffsetMs = visible.maxOf { it.offsetMs }
            val sortedErrors = visible.map { it.errorBoundMs }.sorted()
            medianErrorMs = sortedErrors[(sortedErrors.size - 1) / 2].toDouble()
        }
        runs = segments.flatMap { segment ->
            segment.splitAtGaps().map { pts ->
                PlotRun(pts, pts.filter { it.wallMillis in fromMillis..toMillis })
            }
        }
        if (!keepSelection || selectedSample !in visible) {
            selectedSample = null
        }
        revealAnimator?.cancel()
        revealAnimator = null
        revealFraction = 1f
        invalidate()
    }

    /**
     * Draws the freshly set data in: a left-to-right wipe over [durationMs],
     * like the line being plotted. Respects system animator settings.
     */
    fun animateReveal(durationMs: Long = 400L) {
        revealAnimator?.cancel()
        revealAnimator = null
        if (inRangeSamples.isEmpty() || !ValueAnimator.areAnimatorsEnabled()) {
            revealFraction = 1f
            invalidate()
            return
        }
        revealFraction = 0f
        revealAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener {
                revealFraction = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (revealAnimator === animation) {
                        revealAnimator = null
                        revealFraction = 1f
                        invalidate()
                    }
                }
            })
            start()
        }
    }

    private val dp = resources.displayMetrics.density
    private val sp = dp * min(resources.configuration.fontScale, MAX_FONT_SCALE)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val locale = resources.configuration.locales[0]
    private val numbers = NumberFormat.getInstance(locale)

    private fun themeColor(attr: Int, fallback: Int = 0xFF808080.toInt()): Int {
        val a = context.obtainStyledAttributes(intArrayOf(attr))
        return a.getColor(0, fallback).also { a.recycle() }
    }

    private val night = resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val primary = themeColor(androidx.appcompat.R.attr.colorPrimary)
    private val textPrimary = themeColor(android.R.attr.textColorPrimary)
    private val textSecondary = themeColor(android.R.attr.textColorSecondary)
    private val cardSurface = themeColor(
        android.R.attr.colorBackground,
        if (night) 0xFF1F1F22.toInt() else 0xFFFAFAFF.toInt(),
    )
    private val subSurface = themeColor(androidx.appcompat.R.attr.roundedCornerColor, cardSurface)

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
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(primary, if (night) 0x55 else 0x38)
        style = Paint.Style.FILL
    }
    private val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cardSurface
        style = Paint.Style.FILL
    }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(primary, if (night) 0x58 else 0x2E)
        style = Paint.Style.FILL
    }
    /** Error whisker of a lone sync: the filled band would read as a broken bar. */
    private val whiskerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(primary, if (night) 0x8C else 0x59)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * dp
        strokeCap = Paint.Cap.ROUND
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(textSecondary, if (night) 0x30 else 0x24)
        strokeWidth = 1f * dp
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(textSecondary, if (night) 0x78 else 0x64)
        strokeWidth = 1.25f * dp
    }
    private val breakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(textSecondary, 0xA8)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * dp
        pathEffect = DashPathEffect(floatArrayOf(4f * dp, 4f * dp), 0f)
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(primary, if (night) 0x99 else 0x80)
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondary
        textSize = 11f * sp
        fontFeatureSettings = "tnum"
    }
    private val calloutBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(
            ColorUtils.blendARGB(cardSurface, subSurface, if (night) 0.45f else 0.6f),
            0xF2,
        )
        style = Paint.Style.FILL
    }
    private val calloutStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(textSecondary, if (night) 0x40 else 0x28)
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
    }
    private val calloutTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textPrimary
        textSize = 12.5f * sp
        isFakeBoldText = true
        fontFeatureSettings = "tnum"
    }
    private val calloutSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondary
        textSize = 11f * sp
        fontFeatureSettings = "tnum"
    }

    private val path = Path()
    private val band = Path()
    private val calloutRect = RectF()
    private val reusableDate = Date()

    /** Per-draw x-label formatter, cached by skeleton. */
    private var dateFormatter: SimpleDateFormat? = null
    private var dateSkeleton: String? = null
    private val timeDetailFormatter by lazy {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "Hms"), locale)
    }

    /** Y labels cached across frames without allocating wrapper keys. */
    private var cachedLo = Double.NaN
    private var cachedHi = Double.NaN
    private var cachedStep = Double.NaN
    private var cachedYLabels: List<Pair<Double, String>> = emptyList()

    init {
        contentDescription = context.getString(R.string.history_chart)
    }

    private var downX = 0f
    private var downY = 0f
    private var scrubbing = false
    private var scrolledVertically = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (inRangeSamples.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                scrubbing = false
                scrolledVertically = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (scrolledVertically) return false
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (!scrubbing) {
                    if (dy > touchSlop && dy > dx) {
                        scrolledVertically = true
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return false
                    }
                    if (dx > touchSlop) {
                        scrubbing = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                if (scrubbing) {
                    val nearest = nearestSample(event.x)
                    if (nearest != null && nearest != selectedSample) {
                        selectedSample = nearest
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        invalidate()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!scrubbing && !scrolledVertically) {
                    val nearest = nearestSample(event.x)
                    val tapDistance = nearest?.let { abs(plotX(it.wallMillis) - event.x) } ?: Float.MAX_VALUE
                    if (selectedSample != null && (nearest == selectedSample || tapDistance > TAP_DISMISS_SLOP_DP * dp)) {
                        selectedSample = null
                    } else if (nearest != null) {
                        selectedSample = nearest
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    performClick()
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun plotX(wall: Long): Float =
        lastPlotLeft + (lastPlotRight - lastPlotLeft) *
            ((wall - fromMillis).toFloat() / (toMillis - fromMillis))

    private fun nearestSample(touchX: Float): SyncSample? =
        inRangeSamples.minByOrNull { abs(plotX(it.wallMillis) - touchX) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (inRangeSamples.isEmpty()) return

        // Y range: visible offsets plus the median error bound, so a single
        // noisy sync's wide band can't flatten everything else.
        var lo = minOffsetMs - medianErrorMs
        var hi = maxOffsetMs + medianErrorMs
        if (hi - lo < MIN_Y_SPAN_MS) {
            val mid = (hi + lo) / 2
            lo = mid - MIN_Y_SPAN_MS / 2
            hi = mid + MIN_Y_SPAN_MS / 2
        }
        val pad = (hi - lo) * 0.1
        val step = niceStep((hi - lo + 2 * pad) / Y_TICKS)
        lo = floor((lo - pad) / step) * step
        hi = ceil((hi + pad) / step) * step

        if (lo != cachedLo || hi != cachedHi || step != cachedStep) {
            cachedLo = lo
            cachedHi = hi
            cachedStep = step
            cachedYLabels = generateSequence(lo) { it + step }
                .takeWhile { it <= hi + step / 2 }
                .map { raw ->
                    val clean = if (abs(raw) < step * 1e-6) 0.0 else raw
                    val formatted = if (clean > 0.0) "+${numbers.format(clean)}" else numbers.format(clean)
                    clean to formatted
                }
                .toList()
        }
        val yLabels = cachedYLabels

        var labelW = 0f
        for (i in yLabels.indices) {
            val w = labelPaint.measureText(yLabels[i].second)
            if (w > labelW) labelW = w
        }
        val fm = labelPaint.fontMetrics
        val xLabelH = fm.descent - fm.ascent
        val gridLeft = labelW + 8f * dp
        val gridRight = width - 4f * dp
        val dotInset = DOT_INSET_DP * dp
        val plotLeft = gridLeft + dotInset
        val plotRight = max(plotLeft + 1f, gridRight - dotInset)
        val top = -fm.ascent / 2 + 4f * dp
        // Bottom gridline label sits centered on its line: keep half a label
        // height clear above the x-axis timestamps so labels never collide.
        val bottom = height - 1.5f * xLabelH - 6f * dp
        if (gridRight <= gridLeft + 2 * dotInset || bottom <= top) return

        lastPlotLeft = plotLeft
        lastPlotRight = plotRight

        fun x(wall: Long) = plotLeft + (plotRight - plotLeft) * ((wall - fromMillis).toFloat() / (toMillis - fromMillis))
        fun y(ms: Double) = (bottom - (bottom - top) * ((ms - lo) / (hi - lo))).toFloat()

        // Grid + y labels.
        labelPaint.textAlign = Paint.Align.RIGHT
        for (i in yLabels.indices) {
            val (value, label) = yLabels[i]
            val gy = y(value)
            canvas.drawLine(gridLeft, gy, gridRight, gy, if (abs(value) < step / 2) zeroPaint else gridPaint)
            canvas.drawText(label, gridLeft - 6f * dp, gy - (fm.ascent + fm.descent) / 2, labelPaint)
        }

        // X labels: include seconds on short spans (no duplicate HH:mm ticks)
        // and step down tick count on narrow windows so labels never collide.
        val span = toMillis - fromMillis
        val skeleton = when {
            span <= SHORT_RANGE_MS -> "Hms"
            span <= 2 * DAY_MS -> "Hm"
            else -> "dM"
        }
        if (dateFormatter == null || dateSkeleton != skeleton) {
            dateSkeleton = skeleton
            dateFormatter = SimpleDateFormat(
                DateFormat.getBestDateTimePattern(locale, skeleton),
                locale,
            )
        }
        val dates = dateFormatter!!
        reusableDate.time = toMillis
        val sampleLabelW = labelPaint.measureText(dates.format(reusableDate))
        val gridW = gridRight - gridLeft
        val xTicks = when {
            gridW >= 4 * sampleLabelW + 36f * dp -> 3
            gridW >= 3 * sampleLabelW + 24f * dp -> 2
            else -> 1
        }
        val xBaseline = height - fm.descent - 2f * dp
        for (i in 0..xTicks) {
            val wall = fromMillis + span * i / xTicks
            val tx = when (i) {
                0 -> gridLeft
                xTicks -> gridRight
                else -> x(wall)
            }
            labelPaint.textAlign = when (i) {
                0 -> Paint.Align.LEFT
                xTicks -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            reusableDate.time = wall
            canvas.drawText(dates.format(reusableDate), tx, xBaseline, labelPaint)
        }

        val clipRight = if (revealFraction < 1f) {
            gridLeft + (gridRight - gridLeft) * revealFraction
        } else {
            gridRight
        }

        // Bands, lines and break verticals clip strictly to the plot box so
        // left-edge anchors and huge error bands terminate cleanly on the border.
        canvas.withClip(gridLeft, top, clipRight, bottom) {
            for (i in breakMillis.indices) {
                val bx = x(breakMillis[i])
                path.rewind()
                path.moveTo(bx, top)
                path.lineTo(bx, bottom)
                drawPath(path, breakPaint)
            }

            for (r in runs.indices) {
                val pts = runs[r].points
                if (pts.size == 1) {
                    val s = pts[0]
                    if (s.wallMillis !in fromMillis..toMillis) continue
                    val px = x(s.wallMillis)
                    drawLine(
                        px, y((s.offsetMs + s.errorBoundMs).toDouble()),
                        px, y((s.offsetMs - s.errorBoundMs).toDouble()), whiskerPaint,
                    )
                    continue
                }
                band.rewind()
                path.rewind()
                for (i in pts.indices) {
                    val s = pts[i]
                    val px = x(s.wallMillis)
                    val py = y(s.offsetMs.toDouble())
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    val upper = y((s.offsetMs + s.errorBoundMs).toDouble())
                    if (i == 0) band.moveTo(px, upper) else band.lineTo(px, upper)
                }
                for (i in pts.indices.reversed()) {
                    val s = pts[i]
                    band.lineTo(x(s.wallMillis), y((s.offsetMs - s.errorBoundMs).toDouble()))
                }
                band.close()
                drawPath(band, bandPaint)
                drawPath(path, linePaint)
            }
        }

        // Dots get vertical headroom so circles near top/bottom aren't sliced,
        // while still respecting the horizontal reveal wipe.
        canvas.withClip(gridLeft, 0f, clipRight, height.toFloat()) {
            for (r in runs.indices) {
                val vis = runs[r].visiblePoints
                if (vis.isEmpty()) continue
                val spanPx = x(vis.last().wallMillis) - x(vis.first().wallMillis)
                if (vis.size > 1 && spanPx < 5f * dp) {
                    val latest = vis.last()
                    drawCircle(x(latest.wallMillis), y(latest.offsetMs.toDouble()), 2.5f * dp, dotPaint)
                    continue
                }
                val spacing = spanPx / max(1, vis.size - 1)
                if (vis.size > 1 && spacing < MIN_DOT_SPACING_DP * dp) continue
                for (i in vis.indices) {
                    val s = vis[i]
                    drawCircle(x(s.wallMillis), y(s.offsetMs.toDouble()), 2.5f * dp, dotPaint)
                }
            }
        }

        // Interactive crosshair + callout for the inspected sample.
        val sel = selectedSample?.takeIf { revealFraction >= 1f } ?: return
        val sx = x(sel.wallMillis)
        val sy = y(sel.offsetMs.toDouble()).coerceIn(top, bottom)
        canvas.drawLine(sx, top, sx, bottom, crosshairPaint)
        canvas.drawCircle(sx, sy, 7f * dp, haloPaint)
        canvas.drawCircle(sx, sy, 4.5f * dp, dotRingPaint)
        canvas.drawCircle(sx, sy, 3.25f * dp, dotPaint)

        reusableDate.time = sel.wallMillis
        val formatted = calloutFormatter?.invoke(sel)
        val rawLine1 = formatted?.first
            ?: "${if (sel.offsetMs > 0) "+" else ""}${numbers.format(sel.offsetMs)} ms"
        val rawLine2 = formatted?.second
            ?: "±${numbers.format(sel.errorBoundMs)} ms · ${timeDetailFormatter.format(reusableDate)} · ${sel.server}"

        val padH = 10f * dp
        val padV = 6f * dp
        val lineGap = 2f * dp
        val maxTextW = max(40f * dp, gridRight - gridLeft - 2 * padH - 4f * dp)
        val line1 = TextUtils.ellipsize(rawLine1, calloutTitlePaint, maxTextW, TextUtils.TruncateAt.END).toString()
        val line2 = TextUtils.ellipsize(rawLine2, calloutSubPaint, maxTextW, TextUtils.TruncateAt.END).toString()

        val titleFm = calloutTitlePaint.fontMetrics
        val subFm = calloutSubPaint.fontMetrics
        val titleH = titleFm.descent - titleFm.ascent
        val subH = subFm.descent - subFm.ascent
        val boxW = max(calloutTitlePaint.measureText(line1), calloutSubPaint.measureText(line2)) + 2 * padH
        val boxH = padV * 2 + titleH + lineGap + subH

        val minBoxLeft = gridLeft + 2f * dp
        val maxBoxLeft = max(minBoxLeft, gridRight - 2f * dp - boxW)
        val boxLeft = (sx - boxW / 2f).coerceIn(minBoxLeft, maxBoxLeft)
        // Place the callout in the opposite vertical half from the selected dot
        // so the bubble never covers the point being inspected.
        val boxTop = if (sy > (top + bottom) / 2f) {
            top + 4f * dp
        } else {
            max(top + 4f * dp, bottom - boxH - 4f * dp)
        }
        calloutRect.set(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH)
        val radius = 12f * dp
        canvas.drawRoundRect(calloutRect, radius, radius, calloutBgPaint)
        canvas.drawRoundRect(calloutRect, radius, radius, calloutStrokePaint)

        val textX = if (layoutDirection == LAYOUT_DIRECTION_RTL) {
            calloutTitlePaint.textAlign = Paint.Align.RIGHT
            calloutSubPaint.textAlign = Paint.Align.RIGHT
            calloutRect.right - padH
        } else {
            calloutTitlePaint.textAlign = Paint.Align.LEFT
            calloutSubPaint.textAlign = Paint.Align.LEFT
            calloutRect.left + padH
        }
        val line1Y = boxTop + padV - titleFm.ascent
        val line2Y = line1Y + titleFm.descent + lineGap - subFm.ascent
        canvas.drawText(line1, textX, line1Y, calloutTitlePaint)
        canvas.drawText(line2, textX, line2Y, calloutSubPaint)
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
        if (raw <= 0.0 || !raw.isFinite()) return 1.0
        val magnitude = 10.0.pow(floor(log10(raw)))
        return listOf(1.0, 2.0, 5.0, 10.0).first { it * magnitude >= raw } * magnitude
    }

    private companion object {
        const val MIN_Y_SPAN_MS = 10.0
        const val Y_TICKS = 4
        const val SHORT_RANGE_MS = 5 * 60_000L
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val MIN_DOT_SPACING_DP = 8f
        const val DOT_INSET_DP = 4f
        const val TAP_DISMISS_SLOP_DP = 36f
        const val MAX_FONT_SCALE = 1.3f
        /** Five missed resyncs: the clock wasn't open in between. */
        const val GAP_MS = 5 * TimeRepository.RESYNC_INTERVAL_MS
    }
}
