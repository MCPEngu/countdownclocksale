package com.mcpengu1.countdownclocksale.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Countdown sweep bar from the reference design: a light track with tick dots,
 * a green fill sweeping from the "N" mark to the "0" mark during the countdown
 * window, a leading dot at the current position, and the labels N … 1 0 under
 * their marks (3 2 1 0 for the default 3-second window).
 *
 * fraction: 0 → fill at "N" (window not started), 1 → fill reaches "0".
 */
class CountdownBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var fraction = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    /** Countdown window length in seconds; one label per second plus "0". */
    var windowSeconds: Int = 3
        set(value) {
            val clamped = value.coerceAtLeast(1)
            if (field == clamped) return
            field = clamped
            invalidate()
        }

    /** 0 = built-in green. */
    var fillColor: Int = 0xFF17A34A.toInt()
        set(value) {
            field = if (value == 0) 0xFF17A34A.toInt() else value
            fillPaint.color = field
            leadPaint.color = field
            invalidate()
        }

    private val dp = resources.displayMetrics.density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFDCE4DC.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4f * dp
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF17A34A.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4f * dp
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFCBD5CB.toInt()
        style = Paint.Style.FILL
    }
    private val leadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF17A34A.toInt()
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8A948A.toInt()
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 10f * dp
        val trackW = width - 2 * pad
        val trackY = height * 0.32f

        canvas.drawLine(pad, trackY, pad + trackW, trackY, trackPaint)

        // Tick dots every half second; whole-second (label) marks are bigger.
        val halfSteps = windowSeconds * 2
        for (i in 0..halfSteps) {
            val cx = pad + trackW * (i / halfSteps.toFloat())
            val r = if (i % 2 == 0) 3.5f * dp else 2.2f * dp
            canvas.drawCircle(cx, trackY, r, tickPaint)
        }

        val fillEnd = pad + trackW * fraction
        if (fraction > 0f) {
            canvas.drawLine(pad, trackY, fillEnd, trackY, fillPaint)
        }

        // Leading dot rides the edge of the fill (also sits on "3" at fraction 0).
        canvas.drawCircle(fillEnd, trackY, 4.5f * dp, leadPaint)

        // Labels N … 0 under fractions 0, 1/N, …, 1.
        labelPaint.textSize = 11f * dp
        val labelY = trackY + 16f * dp
        for (index in 0..windowSeconds) {
            val cx = pad + trackW * (index / windowSeconds.toFloat())
            canvas.drawText((windowSeconds - index).toString(), cx, labelY, labelPaint)
        }
    }
}
