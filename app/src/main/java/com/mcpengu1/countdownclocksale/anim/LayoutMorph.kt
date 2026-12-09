package com.mcpengu1.countdownclocksale.anim

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.TextView
import androidx.appcompat.util.SeslRoundedCorner
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MORPH_DURATION_MS = 400L
/** Old card contents fade out over [0, OUT_END], the live ones in over [IN_START, 1]. */
private const val OUT_END = 0.4f
private const val IN_START = 0.3f
/** A card resized by less than this keeps its live contents throughout (no frozen snapshot). */
private const val SAME_SIZE_TOLERANCE = 0.1f

/**
 * Container-transform-style relayout within one screen (Flex mode ↔ flat,
 * book posture's pages): [change] rearranges the layout and must leave it
 * settled (laid out, no pending passes), then everything animates from
 * where it was to where it is laid out — followed live, should the layout
 * keep moving (a sliding nav rail):
 *
 *  - [card] (a rounded card) morphs from its old bounds to its new ones —
 *    the container stretches, its old contents (a snapshot) fade out and
 *    its live contents fade in, each scaled uniformly to fit (no
 *    stretched text). The clock keeps ticking: the live contents are drawn
 *    every frame. Barely resized, it shows only the live contents.
 *  - [movers] move from their old bounds to their new ones (a button over
 *    the card, bare text under it): the background (a button's pill)
 *    stretches between the two, the text crossfades from its old wrapping
 *    to its new one, unscaled. One that moves into [card] becomes part of
 *    its live contents instead, its old look fading out where it was.
 *  - [crossfade] views fade from a snapshot of their old look.
 *
 * Card and movers are drawn in [root]'s overlay, clipped to [viewport] if
 * given (what a sliding nav rail leaves visible); its edges push the
 * movers along and squeeze the card rather than cut them. With an
 * [anchor] (a child of [card], e.g. the clock), the card shows only its
 * live contents, no fading snapshot (which reads as a reload): scaled and
 * placed so the anchor starts exactly where and as large as it was, then
 * eases into its new place and size. Returns the running animator (end()
 * jumps to the final layout) — or, [driven], one left unstarted for the
 * caller to move (setCurrentFraction(), linear: following a gesture, back
 * and forth) until it end()s it.
 */
fun morphLayout(
    root: ViewGroup,
    card: ViewGroup,
    movers: List<View>,
    crossfade: List<View>,
    viewport: View? = null,
    anchor: View? = null,
    driven: Boolean = false,
    change: () -> Unit,
): ValueAnimator {
    val cardFrom = card.boundsIn(root)
    val oldContents = if (anchor == null) card.contentsSnapshot() else null
    val anchorFrom = anchor?.let { AnchorState.of(it, card) }
    val moverFrom = movers.map { if (it.isShown) it.boundsIn(root) else null }
    val moverInCard = movers.map { it.isDescendantOf(card) }
    val moverLooks = movers.map { if (it.isShown) it.snapshot() else null }
    val moverTexts = movers.map { if (it.isShown) it.foregroundSnapshot() else null }
    val moverWrapping = movers.map { it.wrapping() }
    val oldLooks = crossfade.map { view -> view.snapshot()?.let { it to view.boundsIn(root) } }

    change()

    // Wrapped as before (a button's one line): no crossfade, which would
    // dim the text halfway.
    val oldTexts = movers.indices.map { i ->
        if (moverWrapping[i] != null && moverWrapping[i] == movers[i].wrapping()) {
            moverTexts[i]?.recycle()
            null
        } else moverTexts[i]
    }

    val joiningCard = movers.indices.filter { i ->
        !moverInCard[i] && moverLooks[i] != null && moverFrom[i] != null &&
            movers[i].isDescendantOf(card)
    }
    for (i in movers.indices) if (i !in joiningCard) moverLooks[i]?.recycle()
    return startMorph(
        root, card, cardFrom, oldContents, movers, moverFrom, oldTexts, moverInCard,
        looks = oldLooks.filterNotNull() + joiningCard.map { moverLooks[it]!! to moverFrom[it]!! },
        fadeIn = crossfade,
        viewport = viewport,
        anchor = if (anchor != null && anchorFrom != null) anchor to anchorFrom else null,
        driven = driven,
    )
}

/**
 * Where a card's [anchor] child sits (its center, relative to the card's
 * top-left) and how large it is drawn (a TextView's text size, else its
 * height).
 */
private class AnchorState(val centerX: Float, val centerY: Float, val size: Float) {
    companion object {
        fun of(anchor: View, card: View): AnchorState? {
            var x = anchor.left + anchor.width / 2f
            var y = anchor.top + anchor.height / 2f
            var p = anchor.parent
            while (p is View && p !== card) {
                x += p.left
                y += p.top
                p = p.parent
            }
            val size = (anchor as? TextView)?.textSize ?: anchor.height.toFloat()
            return if (p === card && size > 0f) AnchorState(x, y, size) else null
        }
    }
}

/**
 * The same morph into a layout that is already in place, from bounds the
 * views had elsewhere — the other screen of a foldable (in [root]
 * coordinates). [oldContents]: the old card's [contentsSnapshot], if there
 * is one (re-inflated in place); without it (recreated) the live contents
 * fill the container throughout.
 */
fun morphFrom(
    root: ViewGroup,
    card: ViewGroup,
    cardFrom: Rect,
    movers: List<Pair<View, Rect>>,
    oldContents: Bitmap? = null,
) =
    startMorph(
        root, card, cardFrom, oldContents,
        movers.map { it.first }, movers.map { it.second },
        moverTexts = movers.map { null }, moverInCard = movers.map { false },
        looks = emptyList(), fadeIn = emptyList(), viewport = null,
    )

/**
 * Runs the morph to the current (settled) layout. [moverTexts]: the
 * movers' old foregrounds, where they differ from the live ones;
 * [moverInCard]: which ones started in the card.
 * [looks]: old snapshots fading out where they were; [fadeIn]: views fading
 * in meanwhile. [driven]: not started (see morphLayout()).
 */
private fun startMorph(
    root: ViewGroup,
    card: ViewGroup,
    cardFrom: Rect,
    oldContents: Bitmap?,
    movers: List<View>,
    moverFrom: List<Rect?>,
    moverTexts: List<Bitmap?>,
    moverInCard: List<Boolean>,
    looks: List<Pair<Bitmap, Rect>>,
    fadeIn: List<View>,
    viewport: View?,
    anchor: Pair<View, AnchorState>? = null,
    driven: Boolean = false,
): ValueAnimator {
    val cardTo = card.boundsIn(root)
    val radius = card.resources.getDimension(androidx.appcompat.R.dimen.sesl_rounded_corner_radius)
    val color = (card.background as? ColorDrawable)?.color
    // Barely resized (the book posture's pages ↔ one page): the live
    // contents fit as they are — a snapshot would freeze the clock.
    val sameSize = !cardTo.isEmpty &&
        abs(cardFrom.width() - cardTo.width()) <= cardTo.width() * SAME_SIZE_TOLERANCE &&
        abs(cardFrom.height() - cardTo.height()) <= cardTo.height() * SAME_SIZE_TOLERANCE
    val cardContents = if (sameSize) null else oldContents
    if (cardContents == null) oldContents?.recycle()
    val clip = viewport?.let { { it.boundsIn(root) } }
    val anchorTo = anchor?.let { AnchorState.of(it.first, card) }
    val anchored = if (anchor != null && anchorTo != null) {
        Triple(anchor.first.childOf(card), anchor.second, anchorTo)
    } else null
    val container = if (color != null && !cardFrom.isEmpty && !cardTo.isEmpty) {
        CardMorphDrawable(root, card, RectF(cardFrom), cardContents, color, radius, clip, anchored)
    } else null
    val lookDrawables = looks.map { (bitmap, bounds) ->
        Pair(android.graphics.drawable.BitmapDrawable(root.resources, bitmap), bounds)
    }

    val moving = movers.indices.mapNotNull { i ->
        val view = movers[i]
        val from = moverFrom[i]
        if (from == null || !view.isShown || view.isDescendantOf(card)) {
            moverTexts[i]?.recycle()
            return@mapNotNull null
        }
        // Started in the card: its old look fades with the card's contents.
        val oldText = if (moverInCard[i] && cardContents != null) {
            moverTexts[i]?.recycle()
            null
        } else moverTexts[i]
        MoverMorphDrawable(root, view, RectF(from), oldText, fadeInLive = moverTexts[i] != null, clip)
    }

    // Bare text passes under the card (over it, it would run into the
    // card's text), a button over it (beneath, it would be cut square).
    val (over, under) = moving.partition { it.view.background != null }
    for (mover in under + listOfNotNull(container) + over) {
        mover.setBounds(0, 0, root.width, root.height)
        root.overlay.add(mover)
    }
    // Hidden, not transparent: a toolbar title's alpha follows its app bar.
    for (mover in moving) mover.view.visibility = View.INVISIBLE
    if (container != null) card.alpha = 0f
    for ((look, bounds) in lookDrawables) {
        look.bounds = bounds
        root.overlay.add(look)
    }
    for (view in fadeIn) view.alpha = 0f

    fun frame(t: Float) {
        container?.progress = t
        for (mover in moving) mover.progress = t
        for ((look, _) in lookDrawables) look.alpha = (255 * (1 - t / OUT_END).coerceIn(0f, 1f)).toInt()
        for (view in fadeIn) view.alpha = t
    }
    frame(0f)

    return ValueAnimator.ofFloat(0f, 1f).apply {
        duration = MORPH_DURATION_MS
        // Material standard easing, like the screen transforms; a gesture
        // brings its own.
        interpolator = if (driven) LinearInterpolator() else PathInterpolator(0.4f, 0f, 0.2f, 1f)
        addUpdateListener { frame(it.animatedValue as Float) }
        addListener(object : AnimatorListenerAdapter() {
            var done = false

            override fun onAnimationEnd(animation: Animator) {
                // end() again (or on one never started) notifies again.
                if (done) return
                done = true
                frame(1f)
                container?.let { root.overlay.remove(it) }
                for ((look, _) in lookDrawables) root.overlay.remove(look)
                for (mover in moving) {
                    root.overlay.remove(mover)
                    mover.view.visibility = View.VISIBLE
                    mover.recycle()
                }
                card.alpha = 1f
                cardContents?.recycle()
            }
        })
        if (!driven) start()
    }
}

/** Bounds in [ancestor]'s coordinates, as drawn (transforms included). */
fun View.boundsIn(ancestor: View): Rect {
    val at = IntArray(2).also { getLocationInWindow(it) }
    val origin = IntArray(2).also { ancestor.getLocationInWindow(it) }
    val left = at[0] - origin[0]
    val top = at[1] - origin[1]
    return Rect(left, top, left + width, top + height)
}

/** This view's ancestor (or itself) that is a direct child of [parent]. */
private fun View.childOf(parent: View): View {
    var child: View = this
    while (child.parent !== parent) child = child.parent as View
    return child
}

private fun View.isDescendantOf(ancestor: View): Boolean {
    var p = parent
    while (p is View) {
        if (p === ancestor) return true
        p = p.parent
    }
    return false
}

private fun View.snapshot(): Bitmap? {
    if (width <= 0 || height <= 0 || !isShown) return null
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
}

/** A TextView's text and where its lines break; null for other views. */
private fun View.wrapping(): List<Any>? {
    val text = (this as? TextView)?.layout ?: return null
    return listOf(text.text.toString()) + (0 until text.lineCount).map { text.getLineEnd(it) }
}

/**
 * What a view draws over its background: a TextView's text (as laid out
 * now), any other view as a whole; in its own bounds.
 */
private fun View.foregroundSnapshot(): Bitmap? {
    if (width <= 0 || height <= 0) return null
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        drawForeground(Canvas(it))
    }
}

private fun View.drawForeground(canvas: Canvas) {
    if (this !is TextView) {
        draw(canvas)
        return
    }
    val text = layout ?: return
    paint.color = currentTextColor
    paint.drawableState = drawableState
    val innerHeight = height - extendedPaddingTop - extendedPaddingBottom
    val offset = when (gravity and Gravity.VERTICAL_GRAVITY_MASK) {
        Gravity.TOP -> 0
        Gravity.BOTTOM -> innerHeight - text.height
        else -> (innerHeight - text.height) / 2
    }.coerceAtLeast(0)
    canvas.save()
    canvas.translate(compoundPaddingLeft.toFloat(), (extendedPaddingTop + offset).toFloat())
    text.draw(canvas)
    canvas.restore()
}

/** The card's visible children without its background and corners. */
fun ViewGroup.contentsSnapshot(): Bitmap? {
    if (width <= 0 || height <= 0) return null
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        drawChildren(Canvas(it))
    }
}

private fun ViewGroup.drawChildren(canvas: Canvas) {
    for (i in 0 until childCount) {
        val child = getChildAt(i)
        if (child.visibility != View.VISIBLE) continue
        canvas.save()
        canvas.translate(child.left + child.translationX, child.top + child.translationY)
        child.draw(canvas)
        canvas.restore()
    }
}

/**
 * The card in flight: a smooth-cornered container interpolated between the
 * two bounds, holding the old contents (fading out) and the live ones
 * (fading in, or all along without old ones), each centered and scaled to
 * fit — or, with an [anchor] (the card's child holding it, its state
 * before and after), the live ones alone: the anchor moves and resizes
 * continuously, the other children follow it unscaled.
 */
private class CardMorphDrawable(
    private val root: View,
    private val card: ViewGroup,
    private val from: RectF,
    private val oldContents: Bitmap?,
    color: Int,
    private val radius: Float,
    private val clip: (() -> Rect)?,
    private val anchor: Triple<View, AnchorState, AnchorState>?,
) : Drawable() {

    var progress = 0f
        set(value) {
            field = value
            invalidateSelf()
        }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val t = progress
        // Where the card is laid out now, not when the morph started.
        rect.lerp(from, card.boundsIn(root), t)
        canvas.save()
        clip?.invoke()?.let { visible ->
            // Squeezed by a sliding nav rail's edge, not cut square.
            rect.left = maxOf(rect.left, visible.left.toFloat())
            rect.right = maxOf(rect.left, minOf(rect.right, visible.right.toFloat()))
            canvas.clipRect(visible)
        }
        if (rect.isEmpty) {
            canvas.restore()
            return
        }
        val path = SeslRoundedCorner.getSmoothCornerRectPath(radius, rect.width(), rect.height())
        canvas.translate(rect.left, rect.top)
        canvas.clipPath(path)
        canvas.drawPath(path, fill)

        val outAlpha = 1f - (t / OUT_END).coerceIn(0f, 1f)
        if (oldContents != null && outAlpha > 0f) {
            bitmapPaint.alpha = (255 * outAlpha).toInt()
            // Its own size: from another screen, [from] is a mapped rect.
            fit(canvas, oldContents.width.toFloat(), oldContents.height.toFloat()) {
                canvas.drawBitmap(oldContents, 0f, 0f, bitmapPaint)
            }
        }
        if (anchor != null) {
            drawAnchored(canvas, anchor.first, anchor.second, anchor.third, t)
            canvas.restore()
            return
        }
        val inAlpha =
            if (oldContents == null) 1f else ((t - IN_START) / (1f - IN_START)).coerceIn(0f, 1f)
        if (inAlpha > 0f) {
            val w = card.width.toFloat()
            val h = card.height.toFloat()
            fit(canvas, w, h) {
                canvas.saveLayerAlpha(0f, 0f, w, h, (255 * inAlpha).toInt())
                card.drawChildren(canvas)
                canvas.restore()
            }
        }
        canvas.restore()
    }

    /**
     * The live contents around the anchor: its center goes from where it
     * was in the old card to where it is in the new one (relative to the
     * card in flight), its size from the old to the new — never wider than
     * the card in flight allows (squeezed by a nav rail). The other
     * children keep their size (scaled, small text would visibly grow or
     * shrink) unless wider than the card in flight, centered in it, and
     * keep their distance from the anchor's [holder] above or below it.
     */
    private fun drawAnchored(
        canvas: Canvas, holder: View, from: AnchorState, to: AnchorState, t: Float,
    ) {
        val w = card.width.toFloat()
        if (w <= 0f) return
        val scale = minOf(lerp(from.size / to.size, 1f, t), rect.width() / w)
        val centerY = lerp(from.centerY, to.centerY, t)
        // How far the holder's edges move from where they are laid out.
        val above = centerY - scale * (to.centerY - holder.top) - holder.top
        val below = centerY + scale * (holder.bottom - to.centerY) - holder.bottom
        val dx = (rect.width() - w) / 2
        // Laid out for the wider card it is becoming: shrunk to fit this one.
        val room = rect.width() - card.paddingLeft - card.paddingRight
        for (i in 0 until card.childCount) {
            val child = card.getChildAt(i)
            if (child === holder || child.visibility != View.VISIBLE || child.width == 0) continue
            val fit = minOf(1f, room / child.width)
            canvas.save()
            canvas.translate(
                child.left + child.translationX + dx,
                child.top + child.translationY + if (child.top < holder.top) above else below,
            )
            canvas.scale(fit, fit, child.width / 2f, if (child.top < holder.top) child.height.toFloat() else 0f)
            child.draw(canvas)
            canvas.restore()
        }
        canvas.save()
        canvas.translate(lerp(from.centerX, to.centerX, t), centerY)
        canvas.scale(scale, scale)
        canvas.translate(-to.centerX + holder.left, -to.centerY + holder.top)
        holder.draw(canvas)
        canvas.restore()
    }

    /** Draws a [w]×[h] content centered in the current rect, scaled to fit. */
    private inline fun fit(canvas: Canvas, w: Float, h: Float, draw: () -> Unit) {
        val scale = minOf(rect.width() / w, rect.height() / h)
        canvas.save()
        canvas.translate((rect.width() - w * scale) / 2, (rect.height() - h * scale) / 2)
        canvas.scale(scale, scale)
        draw()
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * A mover in flight (the real view is invisible): its own background
 * stretched over bounds interpolated from [from] to where it is laid out,
 * its old foreground ([oldText], fading out) and live one (fading in if
 * [fadeInLive], else shown throughout) centered on them, unscaled — the
 * same text, only wrapped differently.
 */
private class MoverMorphDrawable(
    private val root: View,
    val view: View,
    private val from: RectF,
    private val oldText: Bitmap?,
    private val fadeInLive: Boolean,
    private val clip: (() -> Rect)?,
) : Drawable() {

    var progress = 0f
        set(value) {
            field = value
            invalidateSelf()
        }

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val viewBounds = Rect()

    override fun draw(canvas: Canvas) {
        val t = progress
        rect.lerp(from, view.boundsIn(root), t)
        canvas.save()
        clip?.invoke()?.let { visible ->
            // Pushed along by a sliding nav rail's edge, not cut by it.
            val dx = (visible.left - rect.left).coerceAtLeast(0f) -
                (rect.right - visible.right).coerceAtLeast(0f)
            rect.offset(dx, 0f)
            canvas.clipRect(visible)
        }
        view.background?.let { background ->
            // The view's own drawable (keeps its tint), lent for this frame.
            background.copyBounds(viewBounds)
            background.setBounds(
                rect.left.roundToInt(), rect.top.roundToInt(),
                rect.right.roundToInt(), rect.bottom.roundToInt(),
            )
            background.draw(canvas)
            background.bounds = viewBounds
            canvas.clipRect(rect)
        }
        val outAlpha = 1f - (t / OUT_END).coerceIn(0f, 1f)
        if (oldText != null && outAlpha > 0f) {
            bitmapPaint.alpha = (255 * outAlpha).toInt()
            canvas.drawBitmap(
                oldText,
                rect.centerX() - oldText.width / 2f, rect.centerY() - oldText.height / 2f,
                bitmapPaint,
            )
        }
        val inAlpha = if (fadeInLive) ((t - IN_START) / (1f - IN_START)).coerceIn(0f, 1f) else 1f
        if (inAlpha > 0f) {
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            canvas.translate(rect.centerX() - w / 2, rect.centerY() - h / 2)
            canvas.saveLayerAlpha(0f, 0f, w, h, (255 * inAlpha).toInt())
            view.drawForeground(canvas)
            canvas.restore()
        }
        canvas.restore()
    }

    fun recycle() = oldText?.recycle()

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private fun lerp(from: Float, to: Float, t: Float) = from + (to - from) * t

private fun RectF.lerp(from: RectF, to: Rect, t: Float) = set(
    from.left + (to.left - from.left) * t, from.top + (to.top - from.top) * t,
    from.right + (to.right - from.right) * t, from.bottom + (to.bottom - from.bottom) * t,
)
