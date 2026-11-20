package com.mcpengu1.countdownclocksale.anim

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Outline
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.ImageView
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.transition.platform.MaterialArcMotion
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.mcpengu1.countdownclocksale.R
import kotlin.math.roundToInt

/*
 * Sudoku-style motion, ported from Lemkinator/Common-Utils (Apache 2.0):
 * TransformationUtils, TransformToActivityUtils, PredictiveBackGestureUtils
 * and SplashUtils — minus Hilt/coroutines/single-launch plumbing.
 *
 *  - drawer row / header button grows into the opened screen
 *    (MaterialContainerTransform shared element on android.R.id.content)
 *  - predictive back shrinks + rounds the screen under the finger
 *  - splash icon plays its animation, then scales/fades out while the main
 *    screen scales in
 */

private const val TRANSITION_NAME_KEY = "saleclock.transitionName"
private const val DEFAULT_TRANSITION_NAME = "saleclockActivityTransition"
private const val TRANSFORM_DURATION_MS = 400L
private const val SPLASH_EXIT_DURATION_MS = 400L
private const val SPLASH_SCALE = 1.2f
/** Fallback if the icon animation never reports its end (it is ~1000ms). */
private const val SPLASH_ICON_TIMEOUT_MS = 2_000L
private const val MAX_BACK_CORNER_RADIUS_PX = 100f
/** Taps closer than this re-launch nothing (double tap on a drawer row). */
private const val LAUNCH_DEBOUNCE_MS = 600L

private var lastLaunchAt = 0L

private fun Activity.containerTransform() = MaterialContainerTransform().apply {
    addTarget(android.R.id.content)
    pathMotion = MaterialArcMotion()
    duration = TRANSFORM_DURATION_MS
    fadeMode = MaterialContainerTransform.FADE_MODE_CROSS
}

/** On the launching screen, before setContentView. */
fun AppCompatActivity.prepareActivityTransformationFrom() {
    window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
    setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
    window.sharedElementsUseOverlay = false
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) {
            if (isFinishing) {
                setExitSharedElementCallback(null as android.app.SharedElementCallback?)
                window.sharedElementExitTransition = null
                window.exitTransition = null
            }
        }
    })
}

/** On the opened screen, before super.onCreate. No-op if not launched by [transformToActivity]. */
fun AppCompatActivity.prepareActivityTransformationTo() {
    window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
    val name = intent.getStringExtra(TRANSITION_NAME_KEY) ?: return
    findViewById<View>(android.R.id.content).transitionName = name
    setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
    window.sharedElementEnterTransition = containerTransform()
    window.sharedElementReturnTransition = containerTransform()
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) {
            if (isFinishing) {
                setEnterSharedElementCallback(null as android.app.SharedElementCallback?)
                window.sharedElementEnterTransition = null
                window.sharedElementReturnTransition = null
            }
        }
    })
}

/**
 * Opens [intent] growing out of [view]; plain start if the view is gone
 * (e.g. drawer collapsed to a rail without that row).
 */
fun Activity.transformToActivity(view: View?, intent: Intent) {
    val now = SystemClock.elapsedRealtime()
    if (now - lastLaunchAt < LAUNCH_DEBOUNCE_MS) return
    lastLaunchAt = now
    if (view == null || !view.isAttachedToWindow) {
        startActivity(intent)
        return
    }
    // A pressed-state animator would be captured mid-ripple in the snapshot.
    val sla = view.stateListAnimator
    view.stateListAnimator = null
    view.postDelayed({ view.stateListAnimator = sla }, 1_000L)
    // One name per target: a screen that is itself transformed into (its
    // content carries the incoming name) can launch the next one without the
    // two shared elements colliding on return.
    val name = "$DEFAULT_TRANSITION_NAME.${intent.component?.className}"
    view.transitionName = name
    val options = ActivityOptions.makeSceneTransitionAnimation(this, view, name)
    startActivity(intent.putExtra(TRANSITION_NAME_KEY, name), options.toBundle())
}

private class BackOutlineProvider : ViewOutlineProvider() {
    var progress = 0f
    override fun getOutline(view: View, outline: Outline) {
        outline.setRoundRect(0, 0, view.width, view.height, progress * MAX_BACK_CORNER_RADIUS_PX)
    }
}

private val GestureInterpolator = PathInterpolator(0f, 0f, 0f, 1f)

/**
 * Predictive back per the Android motion spec: [animatedView] shrinks to 90%,
 * follows the finger and rounds its corners; release finishes with the
 * shared-element return (container transform back into the drawer row).
 * Makes the window translucent so the previous screen shows behind.
 */
fun AppCompatActivity.setCustomBackAnimation(animatedView: View) {
    window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    window.setBackgroundDrawableResource(R.color.transparent_window_bg)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setTranslucent(true)
    val margin = resources.getDimension(R.dimen.predictive_back_margin)
    val outline = BackOutlineProvider()
    animatedView.clipToOutline = true
    animatedView.outlineProvider = outline
    var initialTouchY = -1f
    onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = finishAfterTransition()

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            val progress = GestureInterpolator.getInterpolation(backEvent.progress)
            if (initialTouchY < 0f) initialTouchY = backEvent.touchY
            val progressY = GestureInterpolator.getInterpolation(
                (backEvent.touchY - initialTouchY) / animatedView.height
            )
            val maxX = animatedView.width / 20 - margin
            animatedView.translationX =
                progress * maxX * if (backEvent.swipeEdge == BackEventCompat.EDGE_LEFT) 1 else -1
            animatedView.translationY = progressY * (animatedView.height / 20 - margin)
            val scale = 1f - 0.1f * progress
            animatedView.scaleX = scale
            animatedView.scaleY = scale
            outline.progress = progress
            animatedView.invalidateOutline()
        }

        override fun handleOnBackCancelled() {
            initialTouchY = -1f
            animatedView.translationX = 0f
            animatedView.translationY = 0f
            animatedView.scaleX = 1f
            animatedView.scaleY = 1f
            outline.progress = 0f
            animatedView.invalidateOutline()
        }
    })
}

/**
 * Splash exit. The system splash shows the static icon (One UI Home's
 * preloaded splash draws no animated icons), so the icon animation plays here
 * on the handed-over icon view; then the splash scales up and fades out while
 * [root] scales down from 1.2× and fades in.
 */
fun configureSplashScreen(splashScreen: SplashScreen, root: View) {
    splashScreen.setOnExitAnimationListener { splash ->
        val interpolator = AccelerateDecelerateInterpolator()
        val out = ObjectAnimator.ofPropertyValuesHolder(
            splash.view,
            PropertyValuesHolder.ofFloat(View.ALPHA, 0f),
            PropertyValuesHolder.ofFloat(View.SCALE_X, SPLASH_SCALE),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, SPLASH_SCALE),
        ).apply {
            this.interpolator = interpolator
            duration = SPLASH_EXIT_DURATION_MS
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = splash.remove()
            })
        }
        val into = ObjectAnimator.ofPropertyValuesHolder(
            root,
            PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_X, SPLASH_SCALE, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, SPLASH_SCALE, 1f),
        ).apply {
            this.interpolator = interpolator
            duration = SPLASH_EXIT_DURATION_MS
        }
        var exited = false
        val exit = Runnable {
            if (exited) return@Runnable
            exited = true
            out.start()
            into.start()
        }
        if (!playSplashIcon(splash.iconViewOrNull(), exit)) exit.run()
    }
}

/** Null for a solid-colour splash (the compat getter would throw). */
private fun SplashScreenViewProvider.iconViewOrNull(): ImageView? =
    runCatching { iconView as? ImageView }.getOrNull()

/**
 * Swaps the splash icon for ic_splash_animated (first frame == the static
 * icon), plays it and runs [then] when it ends. False if there is no icon.
 */
private fun playSplashIcon(icon: ImageView?, then: Runnable): Boolean {
    if (icon == null || icon.width == 0) return false
    val anim = AppCompatResources.getDrawable(icon.context, R.drawable.ic_splash_animated)
        as? AnimatedVectorDrawable ?: return false
    // 12+ draws the splash icon 1.5× the icon view (108dp-in-72dp, like an
    // adaptive icon) and clips it; the compat splash fills the view.
    val drawn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) icon.width * 1.5f else icon.width.toFloat()
    icon.scaleType = ImageView.ScaleType.FIT_XY
    icon.setImageDrawable(InsetDrawable(anim, ((icon.width - drawn) / 2).roundToInt()))
    anim.registerAnimationCallback(object : Animatable2.AnimationCallback() {
        override fun onAnimationEnd(drawable: Drawable) {
            icon.post(then)
        }
    })
    anim.start()
    icon.postDelayed(then, SPLASH_ICON_TIMEOUT_MS)
    return true
}
