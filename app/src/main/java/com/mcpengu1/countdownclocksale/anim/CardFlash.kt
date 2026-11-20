package com.mcpengu1.countdownclocksale.anim

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.annotation.ColorInt

/**
 * The clock card's flash at the minute boundary, for peripheral vision
 * (split screen, PiP over the shopping app): the card's background lights
 * up in the countdown color and fades out: full strength in the very frame
 * it is started in (MainActivity starts it in the frame that first shows
 * :00 — no attack ramp to lag behind), ease-out decay.
 *
 * Layered onto the background, not the card's overlay: RoundedLinearLayout
 * masks its corners after drawing the children (drawOverEdge), so an
 * overlay would paint over the mask — square corners — and over the clock
 * text. Under the mask it takes the card's exact shape (none in PiP).
 * The background is swapped back at the end; [cancel] before anything
 * reads it (the layout morphs take the card's color from it).
 */
class CardFlash(private val card: View) {

    private var animator: Animator? = null
    private var original: Drawable? = null

    /** Skipped with animations turned off ("Remove animations"). */
    fun flash(@ColorInt color: Int) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        cancel()
        val base = card.background
        val glow = ColorDrawable(color).apply { alpha = PEAK_ALPHA }
        original = base
        card.background = if (base != null) LayerDrawable(arrayOf(base, glow)) else glow
        animator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = DECAY_MS
            interpolator = LinearInterpolator()
            addUpdateListener {
                val left = it.animatedValue as Float
                glow.alpha = (PEAK_ALPHA * left * left).toInt()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = restore()
            })
            start()
        }
    }

    /** Ends a running flash, the card's own background back in place. */
    fun cancel() {
        animator?.cancel()
    }

    private fun restore() {
        animator = null
        card.background = original
        original = null
    }

    private companion object {
        const val DECAY_MS = 300L
        /** ~60% of the countdown color. */
        const val PEAK_ALPHA = 153
    }
}
