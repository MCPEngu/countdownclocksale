package com.mcpengu1.countdownclocksale

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.ViewGroup
import android.window.SplashScreen
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.util.SeslRoundedCorner
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.slidingpanelayout.widget.SlidingPaneLayout
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowMetricsCalculator
import dev.oneuiproject.oneui.layout.ToolbarLayout
import kotlinx.coroutines.launch
import com.mcpengu1.countdownclocksale.anim.CardFlash
import com.mcpengu1.countdownclocksale.anim.configureSplashScreen
import com.mcpengu1.countdownclocksale.anim.boundsIn
import com.mcpengu1.countdownclocksale.anim.contentsSnapshot
import com.mcpengu1.countdownclocksale.anim.morphFrom
import com.mcpengu1.countdownclocksale.anim.morphLayout
import com.mcpengu1.countdownclocksale.anim.prepareActivityTransformationFrom
import com.mcpengu1.countdownclocksale.anim.transformToActivity
import com.mcpengu1.countdownclocksale.databinding.ActivityMainBinding
import com.mcpengu1.countdownclocksale.settings.SettingsRepository
import com.mcpengu1.countdownclocksale.tile.ClockTileService
import com.mcpengu1.countdownclocksale.time.ClockFormat
import com.mcpengu1.countdownclocksale.time.CountdownCues
import com.mcpengu1.countdownclocksale.time.CountdownWindow
import com.mcpengu1.countdownclocksale.time.FramePacing
import com.mcpengu1.countdownclocksale.time.PipRequest
import com.mcpengu1.countdownclocksale.time.SyncBadge
import com.mcpengu1.countdownclocksale.time.TimeRepository

/**
 * Main screen: clock card + "minimize" (PiP) button. The drawer is a simple
 * icon menu (Sudoku style): "Lịch sử đồng bộ" → SyncHistoryActivity and
 * "Cài đặt" → SettingsActivity, each grown out of the tapped row (container
 * transform). About is opened from Settings.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val handler = Handler(Looper.getMainLooper())
    private var resyncRunner: Runnable? = null

    private var settings = SettingsRepository.load()

    /**
     * The hinge while the foldable is half open (Samsung Flex mode), else
     * null: horizontal = tabletop, vertical = book. What the layout shows;
     * a new [reportedFold] lands here through applyPosture().
     */
    private var flexFold: FoldingFeature? = null

    /** Latest posture from WindowManager. */
    private var reportedFold: FoldingFeature? = null

    /** Running Flex mode ↔ flat transition (morphPosture()). */
    private var postureMorph: Animator? = null

    /** Inside settleLayout(): a book page change is part of a morph already. */
    private var settling = false

    /** Book posture shows two pages; null until laid out after applyPipUiState(). */
    private var bookSplit: Boolean? = null

    /** Overrides layoutBook()'s choice of two pages or one. */
    private var forcedSplit: Boolean? = null

    /**
     * The nav rail (inner screen): how far open (0–1), and where its slide
     * is heading (1 opening, -1 closing, 0 at rest). It resizes the content
     * every frame of the slide.
     */
    private var railOffset = 0f
    private var railHeading = 0

    /**
     * Book posture: the pages' widths with the nav rail closed, from the
     * last pass at rest. Its pane is narrowest then (wider while it slides
     * or rests open).
     */
    private var closedStartPage = -1
    private var closedEndPage = -1

    /**
     * The nav rail (outside book posture): the scroll view's width with the
     * rail closed and open, measured at rest; 0 until seen.
     */
    private var railClosedWidth = 0
    private var railOpenWidth = 0

    /**
     * The card's morph following the nav rail's slide (followNavRail()),
     * moved by the rail's offset — however slowly it is dragged, held or
     * turned back — from [from] to [to] (0 or 1). [fromWidth]: the
     * content's width where it started.
     */
    private class RailMorph(val animator: ValueAnimator, val from: Float, val to: Float, val fromWidth: Int) {
        fun follow(offset: Float) = animator.setCurrentFraction(((offset - from) / (to - from)).coerceIn(0f, 1f))
    }
    private var railMorph: RailMorph? = null

    /** The nav rail's content pane (app bar and content): what its slide leaves visible. */
    private var railPane: View? = null

    /** The toolbar title's own start margin (the book posture moves the title off the hinge). */
    private var titleMargin = 0

    /** [screenShortSide] the views were inflated for (bindViews()). */
    private var boundScreen = 0

    /** The configuration the views last saw (onConfigurationChanged()). */
    private lateinit var lastConfig: Configuration

    /** PiP when last configured (onConfigurationChanged()). */
    private var boundInPip = false

    /** A recreate() is queued (relaunch()). */
    private var recreating = false

    /** False until the first posture report: no transition on launch. */
    private var postureKnown = false

    /**
     * Window shorter than the normal screen can use (a squeezed pop-up or
     * split-screen: the manifest's PiP-sized minHeight allows ~108dp). Fixed
     * per instance; crossing the line recreates the activity.
     */
    private var shortWindow = false

    /** Launched by restartIntoPip(): goes into PiP once the old task is gone. */
    private var pipOnLaunch = false

    /**
     * Launched by the Quick Settings tile (PipRequest, consumed once): goes
     * into PiP as soon as this instance has focus — the task is the regular
     * one, no handover wait needed.
     */
    private var pipOnTileLaunch = false

    /** This instance's task is being replaced (restartIntoPip()). */
    private var handingOver = false

    /** PiP's card-only UI: in PiP, or in a [shortWindow]. */
    private val compactUi get() = isInPictureInPictureMode || shortWindow

    /**
     * The clock is drawn for the moment its frame reaches the screen (see
     * FramePacing): woken a frame before each 50 ms step of NTP time, it
     * watches the vsyncs and draws on the first frame presented at or
     * after the step. Not every frame: idle vsyncs without a redraw are
     * cheap, a text layout 120 times a second isn't.
     */
    private val ticker = Runnable { requestClockFrame() }

    private var ticking = false

    /** The step the next drawn frame must reach (FramePacing.nextStep). */
    private var nextStep = Long.MIN_VALUE

    /** NTP time the last drawn frame was presented at. */
    private var lastPresent = Long.MIN_VALUE

    private val choreographer by lazy { android.view.Choreographer.getInstance() }

    private val vsyncCallback by lazy {
        if (Build.VERSION.SDK_INT >= 33) {
            android.view.Choreographer.VsyncCallback { data ->
                onClockFrame(data.preferredFrameTimeline.expectedPresentationTimeNanos)
            }
        } else null
    }

    /** Before Android 13 the presentation time is unknown: drawn as rendered. */
    private val frameCallback = android.view.Choreographer.FrameCallback { onClockFrame(null) }

    /** The card's flash at :00; bound to the current card (bindViews()). */
    private lateinit var cardFlash: CardFlash

    private val settingsListener = { runOnUiThread { onSettingsChanged() } }

    /** Sync results arrive on the worker thread; a new offset moves the seconds. */
    private val syncListener = {
        runOnUiThread {
            renderBadge()
            // Stepped back: draw from the new time on, don't wait to catch up.
            nextStep = Long.MIN_VALUE
        }
    }

    private val units by lazy { LocalizedUnits(resources.configuration.locales[0]) }

    /** Whole second of uptime the badge was last rendered in (its age ticks per second). */
    private var badgeSecond = -1L

    // smallestScreenSize is handled manually via rebindForNewScreen() so
    // fold/unfold switches between drawer and nav rail without a blank frame.
    @android.annotation.SuppressLint("AdaptNavDrawerLayoutIssue")
    override fun onCreate(savedInstanceState: Bundle?) {
        // Manifest theme is AppTheme.Starting; this swaps in OneUITheme.
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        prepareActivityTransformationFrom()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        pipOnLaunch = savedInstanceState == null && pipOnNextLaunch
        pipOnNextLaunch = false
        // The QS tile set the process-wide request right before launching:
        // consumed here on cold start (skips splash, enters PiP on focus) or
        // in onWindowFocusChanged/onResume on warm start.
        pipOnTileLaunch = savedInstanceState == null && !pipOnLaunch && PipRequest.consumeIfFresh()
        inPip = isInPictureInPictureMode
        if (inPip) updateTileState(this)
        // Straight into PiP: no animated splash icon in front of it.
        if (!pipOnLaunch && !pipOnTileLaunch) configureSplashScreen(splashScreen, binding.root)

        SettingsRepository.init(applicationContext)
        SettingsRepository.addListener(settingsListener)
        settings = SettingsRepository.load()
        TimeRepository.timeSource =
            if (SettingsRepository.loadUseNtp()) TimeRepository.SOURCE_NTP
            else TimeRepository.SOURCE_SYSTEM
        TimeRepository.resyncSecond = settings.resyncSecond
        // Pinned server survives restarts; must be set before the first sync.
        TimeRepository.setCustomServer(SettingsRepository.loadCustomServer())
        TimeRepository.setPreferredServer(SettingsRepository.loadPreferredServer())
        // Re-apply persisted night mode — setDefaultNightMode is process state,
        // lost on every restart otherwise (Sudoku/Common-Utils pattern).
        SettingsRepository.loadDarkMode()?.let { SettingsRepository.setDarkMode(it) }
            ?: androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            )

        bindViews()
        // Entering PiP relaunches; moving it to the other screen doesn't.
        if (isInPictureInPictureMode) pipScreen = boundScreen
        // The hinge split depends on where the content ends up in the window
        // (app bar, nav rail), known only after a full layout pass. On the
        // decor view: it outlives re-inflated content (rebindForNewScreen()).
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener {
            layoutFlex()
            // Laid out again right away, not a frame late: while the nav rail
            // slides, the content changes width every frame, and a split one
            // frame behind would shake the card against the hinge.
            if (flexFold != null && !compactUi && window.decorView.isLayoutRequested) {
                settleLayout()
            }
        }
        observeFoldPosture()
        // Relaunched onto the other screen anyway (a fold together with a
        // change the manifest doesn't handle): morph from the saved bounds.
        savedInstanceState?.getIntArray(KEY_OTHER_SCREEN)
            ?.takeIf { it.size == SCREEN_STATE_SIZE && it[0] != boundScreen }
            ?.let { morphFromOtherScreen(it) }

        renderClock()
    }

    /**
     * Sets up the inflated views — in onCreate, and again for the other
     * screen of a foldable (rebindForNewScreen()).
     */
    private fun bindViews() {
        cardFlash = CardFlash(binding.clockCard)
        fastFrames = false // a new clock view: no vote yet
        setupDrawer()
        setupMinimizeButton()
        shortWindow = isShortWindow()
        boundScreen = screenShortSide()
        boundInPip = isInPictureInPictureMode
        lastConfig = Configuration(resources.configuration)
        applyPipUiState()
        renderCountdownHelper()
        renderBadge()

        // Tapping the clock (or the hint under it) cycles the precision:
        // seconds → tenths → milliseconds.
        val cyclePrecision = View.OnClickListener {
            SettingsRepository.setFractionDigits(ClockFormat.next(settings.fractionDigits))
        }
        binding.clockText.setOnClickListener(cyclePrecision)
        binding.tapToAdjust.setOnClickListener(cyclePrecision)
        // Window sizes vary — PiP (pinch-resizable), fold/unfold, nav rail
        // open/closed, split screen, pop-up view: refit the clock whenever
        // the card's box changes. Posted — never resize mid-layout.
        binding.clockCard.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) binding.clockCard.post { fitClockText() }
        }
        // Only the height changes when a split-screen divider moves vertically.
        binding.scroll.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
            if (b - t != ob - ot) binding.scroll.post { fitClockText() }
        }
        // Crossing the short-window line recreates: like PiP, the compact card
        // must be set up before the first layout — an app bar hidden later
        // leaves its stale frame in the scrolling behavior (a bar-sized gap).
        binding.root.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
            if (b - t != ob - ot && !isInPictureInPictureMode && !recreating &&
                isShortWindow() != shortWindow
            ) {
                shortWindow = !shortWindow // later passes: already handled
                binding.root.post { recreate() }
            }
        }
    }

    /**
     * Fold/unfold doesn't relaunch (the manifest handles the size changes):
     * the activity stays and keeps ticking while the screen switches under
     * it, no blank frame. NavDrawerLayout only picks drawer or nav rail when
     * inflated, so the views are inflated again for the new screen, then
     * morph from the old ones. The other changes in that set keep their old
     * behavior: a relaunch where the system relaunched (rotation, PiP —
     * whose card-only UI must be set up before the first layout —, size
     * class), nothing for a plain resize (split-screen divider; see the
     * short-window check).
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val old = lastConfig
        lastConfig = Configuration(newConfig)
        val wasInPip = boundInPip
        boundInPip = isInPictureInPictureMode
        when {
            // Already updated: the PiP mode change is dispatched first.
            isInPictureInPictureMode != wasInPip -> relaunch()
            screenShortSide() != boundScreen ||
                isTabletLayout(old) != isTabletLayout(newConfig) -> rebindForNewScreen()
            old.diff(newConfig) and RELAUNCH_CHANGES != 0 -> relaunch()
        }
    }

    /**
     * recreate() for a configuration change the system used to relaunch for.
     * Unlike that relaunch it is queued: this instance still gets a layout
     * pass at the new size first, which must not queue another one (the
     * short-window check, leaving PiP).
     */
    private fun relaunch() {
        recreating = true
        recreate()
    }

    /**
     * Re-inflates for the other screen; the card and the button morph over —
     * only if the screen switched while the app was on it. "Continue apps on
     * cover screen" set to "Swipe up"/"Never" can lock the screen first:
     * the change then arrives while stopped (held back until visible again)
     * and the app just shows up laid out for the cover screen on unlock.
     */
    @android.annotation.SuppressLint("AdaptNavDrawerLayoutIssue")
    private fun rebindForNewScreen() {
        postureMorph?.end()
        cardFlash.cancel()
        val old = binding
        val visible = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        val saved = if (visible) screenState() else null
        val oldContents = if (visible) old.clockCard.contentsSnapshot() else null
        // Its back callback outlives the detached layout while the drawer
        // (or an opened nav rail) is open.
        old.drawerLayout.setDrawerOpen(false, animate = false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // A freshly inflated nav rail starts expanded (a launch restores it
        // collapsed); the old drawer was closed above.
        binding.drawerLayout.setDrawerOpen(false, animate = false)
        bindViews()
        renderClock()
        if (saved != null) morphFromOtherScreen(saved, oldContents) else oldContents?.recycle()
    }

    /**
     * A relaunch onto the other screen (when it still happens) restores
     * the views from scratch; remembers where the card and the button were.
     */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        screenState()?.let { outState.putIntArray(KEY_OTHER_SCREEN, it) }
    }

    /**
     * The screen (short side) and density, the root's size and the card's
     * and the button's bounds in it — for [morphFromOtherScreen].
     */
    private fun screenState(): IntArray? {
        val root = binding.drawerLayout
        if (root.width == 0) return null
        val card = binding.clockCard.boundsIn(root)
        val button = binding.minimizeButton.boundsIn(root)
        return intArrayOf(
            boundScreen, resources.displayMetrics.densityDpi, root.width, root.height,
            card.left, card.top, card.right, card.bottom,
            button.left, button.top, button.right, button.bottom,
        )
    }

    /**
     * After a fold/unfold, the card and the button grow (unfold) or shrink
     * (fold) from their size on the other screen, from the same relative
     * place, into this screen's layout — the same morph as Flex mode, so
     * opening the phone visibly carries the clock over. [oldContents]: the
     * old card's contents, when it was re-inflated in place.
     */
    private fun morphFromOtherScreen(saved: IntArray, oldContents: Bitmap? = null) {
        val root = binding.drawerLayout
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                if (compactUi || root.width == 0 || root !== binding.drawerLayout) {
                    oldContents?.recycle()
                    return true
                }
                settleLayout()
                // The morph takes the card's color from its background.
                cardFlash.cancel()
                // Same physical size (dp) — but no bigger than this window
                // (folding: the inner screen's card is wider than the cover
                // screen) — and the same place relative to the window.
                val sizeScale = resources.displayMetrics.densityDpi.toFloat() / saved[1]
                fun mapped(at: Int): Rect {
                    val w = minOf((saved[at + 2] - saved[at]) * sizeScale, root.width.toFloat())
                    val h = minOf((saved[at + 3] - saved[at + 1]) * sizeScale, root.height.toFloat())
                    val cx = ((saved[at] + saved[at + 2]) / 2f / saved[2] * root.width)
                        .coerceIn(w / 2, root.width - w / 2)
                    val cy = ((saved[at + 1] + saved[at + 3]) / 2f / saved[3] * root.height)
                        .coerceIn(h / 2, root.height - h / 2)
                    return Rect(
                        (cx - w / 2).toInt(), (cy - h / 2).toInt(),
                        (cx + w / 2).toInt(), (cy + h / 2).toInt(),
                    )
                }
                postureMorph = morphFrom(
                    root, binding.clockCard, mapped(4),
                    listOf(binding.minimizeButton to mapped(8)), oldContents,
                )
                return true
            }
        })
    }

    /** NavDrawerLayout's nav rail mode (DeviceLayoutUtil.isTabletLayout()). */
    private fun isTabletLayout(config: Configuration) = config.smallestScreenWidthDp >= 600

    /** The display's short side (px): tells the cover screen from the inner one. */
    private fun screenShortSide() =
        WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(this).bounds
            .let { minOf(it.width(), it.height()) }

    /**
     * Samsung Flex mode (foldable half open): the clock card on one side of
     * the hinge, the controls on the other — tabletop (hinge horizontal):
     * clock in the upper half standing up like a desk clock, controls in the
     * lower half lying on the table; book (hinge vertical, e.g. a Fold half
     * open in portrait): two pages. Folding doesn't change the configuration,
     * so this follows the posture live (Jetpack WindowManager, as Samsung's
     * Flex mode guide recommends).
     */
    private fun observeFoldPosture() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity)
                    .windowLayoutInfo(this@MainActivity)
                    .collect { info ->
                        val fold = info.displayFeatures
                            .filterIsInstance<FoldingFeature>()
                            .firstOrNull { it.state == FoldingFeature.State.HALF_OPENED }
                        if (fold != reportedFold) {
                            reportedFold = fold
                            // Unfolded half open: the first report can land
                            // during the unfold morph — morph on from there.
                            val animate = postureKnown || morphing()
                            if (animate && !compactUi) morphPosture() else applyPosture()
                        }
                        postureKnown = true
                    }
            }
        }
    }

    /**
     * Shows the latest posture. The layout (layoutFlex() runs after every
     * pass) only follows [flexFold], so a transition shows no half-changed
     * frames.
     */
    private fun applyPosture() {
        flexFold = reportedFold
        applyPipUiState()
    }

    /**
     * Samsung's Flex mode guide asks for a visible transition into and out
     * of Flex mode: the clock card morphs from where it was into its new
     * place and size (container transform), the button and the precision
     * hint slide over, the app bar (title collapsing/expanding) crossfades.
     * The new layout takes a few passes (layoutFlex(), the clock fit), so it
     * is settled synchronously before the first frame — the morph starts
     * from the final positions, and no half-changed frame is ever drawn. A
     * new posture mid-way jumps the running morph to its end first.
     */
    private fun morphPosture() =
        morphRelayout(crossfade = listOf(binding.drawerLayout.appBarLayout)) { applyPosture() }

    /**
     * The posture morph for any [change] that rearranges the Flex mode
     * layout — also the book posture's two pages ↔ one page as the nav rail
     * opens or closes (the app bar slides with the rail: no crossfade; the
     * rail covers what it slides over: clipped to the scroll view).
     */
    private fun morphRelayout(
        crossfade: List<View> = emptyList(),
        viewport: View? = null,
        // The title moves too, unless the app bar crossfades — or it just
        // slides with the nav rail's pane.
        moveTitle: Boolean = crossfade.isEmpty(),
        root: ViewGroup = binding.drawerLayout,
        anchor: View? = null,
        driven: Boolean = false,
        change: () -> Unit = {},
    ): ValueAnimator {
        postureMorph?.end()
        cardFlash.cancel()
        return morphLayout(
            root = root,
            card = binding.clockCard,
            movers = listOf(binding.minimizeButton, binding.tapToAdjust) +
                listOfNotNull(toolbarTitle().takeIf { moveTitle }),
            crossfade = crossfade,
            viewport = viewport,
            anchor = anchor,
            driven = driven,
        ) {
            change()
            settleLayout()
        }.also { postureMorph = it }
    }

    /** A posture morph is on screen (the real card hidden). */
    private fun morphing() = postureMorph?.isRunning == true || railMorph != null

    /**
     * Runs the layout passes a posture change needs right now instead of
     * over the next frames: layoutFlex() (normally after each pass) and the
     * clock fit (normally posted from the card's size change) can each ask
     * for another pass.
     */
    private fun settleLayout() {
        val decor = window.decorView
        val exactly = View.MeasureSpec.EXACTLY
        settling = true
        try {
            repeat(SETTLE_PASSES) {
                decor.measure(
                    View.MeasureSpec.makeMeasureSpec(decor.width, exactly),
                    View.MeasureSpec.makeMeasureSpec(decor.height, exactly),
                )
                decor.layout(decor.left, decor.top, decor.right, decor.bottom)
                layoutFlex()
                fitClockText()
                if (!decor.isLayoutRequested) return
            }
        } finally {
            settling = false
        }
    }

    /**
     * Drawer is a plain icon menu (Sudoku): Sync history and Settings rows
     * (About lives in Settings). The drawer stays open so the screen can shrink
     * back into its row on return.
     */
    private fun setupDrawer() {
        binding.navigationView.setNavigationItemSelectedListener { item ->
            when (item.itemId) {
                R.id.menu_sync_history ->
                    open(SyncHistoryActivity::class.java, findViewById(R.id.menu_sync_history))
                R.id.menu_settings -> open(SettingsActivity::class.java, findViewById(R.id.menu_settings))
                else -> return@setNavigationItemSelectedListener false
            }
            true
        }
        binding.drawerLayout.apply {
            setNavRailContentMinSideMargin(14)
            closeNavRailOnBack = true
        }
        titleMargin = binding.drawerLayout.toolbar.titleMarginStart
        watchNavRail()
    }

    /**
     * Follows the nav rail's slide (the book posture lays out for where it
     * ends). Its SlidingPaneLayout directly: NavDrawerLayout's drawer state
     * listener doesn't report the rail.
     */
    private fun watchNavRail() {
        railOffset = 0f
        railHeading = 0
        railClosedWidth = 0
        railOpenWidth = 0
        closedStartPage = -1
        closedEndPage = -1
        var pane: View = binding.scroll
        var parent = pane.parent
        // Re-inflated for the other screen, the decor view is attached: its
        // parent is the ViewRootImpl, not a View.
        while (parent is View && parent !is SlidingPaneLayout) {
            pane = parent
            parent = parent.parent
        }
        railPane = pane.takeIf { parent is SlidingPaneLayout }
        (parent as? SlidingPaneLayout)?.addPanelSlideListener(object : SlidingPaneLayout.PanelSlideListener {
            override fun onPanelSlide(panel: View, slideOffset: Float) {
                val heading = when {
                    slideOffset == 0f || slideOffset == 1f -> 0
                    slideOffset > railOffset -> 1
                    slideOffset < railOffset -> -1
                    else -> railHeading
                }
                // Before the rail resizes the pane for this offset. Turning
                // back, the running morph just runs backward.
                if (heading != 0 && heading != railHeading && railMorph == null) {
                    followNavRail(opening = heading > 0)
                }
                railMorph?.follow(slideOffset)
                val settled = heading == 0 && railHeading != 0
                railHeading = heading
                railOffset = slideOffset
                if (settled) {
                    endRailMorph(slideOffset)
                    unpinContentWidth()
                }
            }

            override fun onPanelOpened(panel: View) = onPanelSlide(panel, 1f)
            override fun onPanelClosed(panel: View) = onPanelSlide(panel, 0f)
        })
    }

    /**
     * The nav rail starts sliding: the content takes its final width at
     * once, anchored at the end — the rail slides over (or uncovers) the
     * difference — and the card and the controls morph there, instead of
     * being squeezed every frame (the clock text refitting a frame late,
     * the helper rewrapping mid-slide). The morph keeps pace with the rail
     * (railMorph), not a clock: a slow drag would leave the card there
     * long before the rail. Book posture lays out its pages itself
     * (layoutBook()).
     */
    private fun followNavRail(opening: Boolean) {
        val scroll = binding.scroll
        if (compactUi || scroll.width == 0 || railPane == null ||
            flexFold?.orientation == FoldingFeature.Orientation.VERTICAL ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) return
        // Where it starts from is at rest: measured. Where it ends, as
        // measured last time there (the pane isn't exactly a slide range
        // narrower open).
        val range = binding.drawerLayout.getNavRailSlideRange()
        val width = if (opening) {
            if (railHeading == 0) railClosedWidth = scroll.width
            railOpenWidth.takeIf { it > 0 } ?: (railClosedWidth - range)
        } else {
            if (railHeading == 0) railOpenWidth = scroll.width
            railClosedWidth.takeIf { it > 0 } ?: (railOpenWidth + range)
        }
        if (width <= 0 || binding.content.layoutParams.width == width) return
        val from = railOffset
        val fromWidth = binding.content.width
        val animator = morphRailContent { pinContentWidth(width) }
        val morph = RailMorph(animator, from, if (opening) 1f else 0f, fromWidth)
        railMorph = morph
        animator.addListener(object : AnimatorListenerAdapter() {
            // Also ended by any other morph, or by onStop().
            override fun onAnimationEnd(animation: Animator) {
                if (railMorph === morph) railMorph = null
            }
        })
    }

    /**
     * The nav rail came to rest at [offset]: where the morph was heading,
     * or back where it started — the content takes its old width again
     * first, where the morph shows it.
     */
    private fun endRailMorph(offset: Float) {
        val morph = railMorph ?: return
        if (offset != morph.to) {
            pinContentWidth(morph.fromWidth.takeIf { it > 0 })
            settleLayout()
        }
        morph.animator.end()
    }

    /**
     * The nav rail came to rest: the content follows the scroll view's
     * width again. The same width as pinned, unless the end width was a
     * guess (the first slide that way): then it morphs over.
     */
    private fun unpinContentWidth() {
        val pinned = binding.content.layoutParams.width
        if (pinned < 0) return
        // The rail resizes the pane for its last offset only after this
        // listener: measured after the next pass (and not from inside it —
        // the morph lays out).
        val scroll = binding.scroll
        scroll.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                scroll.viewTreeObserver.removeOnGlobalLayoutListener(this)
                scroll.post {
                    if (scroll !== binding.scroll || railHeading != 0 ||
                        binding.content.layoutParams.width != pinned
                    ) return@post
                    if (railOffset == 0f) railClosedWidth = scroll.width else railOpenWidth = scroll.width
                    if (scroll.width == pinned || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        pinContentWidth(null)
                    } else {
                        morphRailContent(driven = false) { pinContentWidth(null) }
                    }
                }
            }
        })
    }

    /**
     * The card and the controls morph into the [change]d layout, under the
     * nav rail (the title just slides with the rail's pane), the clock
     * live and continuous throughout — no fading snapshot, which looked
     * like the screen reloading on every tap. Drawn by the
     * rail's SlidingPaneLayout: its slide callback runs mid-draw (its
     * computeScroll()), before it records itself but after the drawer
     * layout did — an overlay there would miss the first frame, the real
     * views already hidden.
     */
    private fun morphRailContent(driven: Boolean = true, change: () -> Unit) = morphRelayout(
        viewport = railPane,
        moveTitle = false,
        root = railPane?.parent as? ViewGroup ?: binding.drawerLayout,
        anchor = binding.clockText,
        driven = driven,
        change = change,
    )

    /**
     * Fixes the content's width (px; null: the scroll view's, as normal),
     * anchored at the end — what a sliding nav rail covers or uncovers.
     */
    private fun pinContentWidth(width: Int?) {
        val lp = binding.content.layoutParams as FrameLayout.LayoutParams
        val w = width ?: FrameLayout.LayoutParams.MATCH_PARENT
        if (lp.width == w) return
        lp.width = w
        lp.gravity = if (width == null) Gravity.NO_GRAVITY else Gravity.END
        binding.content.layoutParams = lp
    }

    private fun open(cls: Class<*>, from: View?) =
        transformToActivity(from, Intent(this, cls))

    private fun onSettingsChanged() {
        settings = SettingsRepository.load()
        val wasNtp = TimeRepository.isNtp
        TimeRepository.timeSource =
            if (SettingsRepository.loadUseNtp()) TimeRepository.SOURCE_NTP
            else TimeRepository.SOURCE_SYSTEM
        if (!wasNtp && TimeRepository.isNtp) Thread { TimeRepository.syncNowBlocking() }.start()
        if (TimeRepository.resyncSecond != settings.resyncSecond) {
            TimeRepository.resyncSecond = settings.resyncSecond
            // The pending resync was timed for the old second.
            if (ticking) resyncRunner?.let {
                handler.removeCallbacks(it)
                handler.postDelayed(it, TimeRepository.millisUntilResync())
            }
        }
        nextStep = Long.MIN_VALUE
        renderCountdownHelper()
        showBadge()
        renderBadge()
        fitClockText()
        renderClock()
    }

    /** Hidden where only the bare card fits (PiP, a short window), or turned off. */
    private fun showBadge() {
        val visibility =
            if (compactUi || !settings.showAccuracy) View.GONE else View.VISIBLE
        if (binding.syncBadge.visibility != visibility) binding.syncBadge.visibility = visibility
    }

    /**
     * The accuracy line: "±12 ms · 30 seconds ago", amber once the offset
     * is stale or the last sync failed, red with no offset at all.
     */
    private fun renderBadge() {
        badgeSecond = android.os.SystemClock.uptimeMillis() / 1000
        val badge = binding.syncBadge
        if (badge.visibility != View.VISIBLE) return
        val state = SyncBadge.compute(
            TimeRepository.lastSyncResult, TimeRepository.isNtp,
            TimeRepository.millisSinceSuccess(), TimeRepository.lastSuccessErrorBound,
        )
        val text = when (state.kind) {
            SyncBadge.Kind.SYNCED -> getString(
                R.string.accuracy_badge, units.millis(state.errorBoundMs!!), units.ago(state.ageMs!!)
            )
            SyncBadge.Kind.SYNCING -> getString(R.string.accuracy_syncing)
            SyncBadge.Kind.FAILED_KEPT -> getString(
                R.string.accuracy_failed_kept, units.ago(state.ageMs!!)
            )
            SyncBadge.Kind.FAILED_NONE -> getString(R.string.accuracy_failed_none)
            SyncBadge.Kind.SYSTEM -> getString(R.string.accuracy_system)
        }
        // Unchanged text skips the relayout setText would request.
        if (badge.text.toString() != text) badge.text = text
        val color = when (state.level) {
            SyncBadge.Level.NORMAL -> null
            SyncBadge.Level.WARN -> R.color.badge_warn
            SyncBadge.Level.ERROR -> R.color.badge_error
        }
        badge.setTextColor(
            color?.let { androidx.core.content.ContextCompat.getColorStateList(this, it) }
                ?: badgeDefaultColor
        )
    }

    private val badgeDefaultColor by lazy {
        obtainStyledAttributes(intArrayOf(android.R.attr.textColorSecondary))
            .let { a -> a.getColorStateList(0).also { a.recycle() } }
            ?: android.content.res.ColorStateList.valueOf(android.graphics.Color.GRAY)
    }

    private fun renderCountdownHelper() {
        binding.countdownBarHelper.text =
            getString(R.string.countdown_bar_helper, settings.countdownWindowSeconds)
        binding.countdownBarHelper.visibility =
            if (compactUi || !settings.countdownEnabled) View.GONE else View.VISIBLE
    }

    /** PiP only from this button — Home/Recents leave the app normally. */
    private fun setupMinimizeButton() {
        binding.minimizeButton.setOnClickListener { enterPip() }
    }

    private fun enterPip() {
        if (!packageManager.hasSystemFeature(
                android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            Toast.makeText(this, R.string.pip_note, Toast.LENGTH_SHORT).show()
            return
        }
        binding.drawerLayout.close()
        // One UI sizes PiP as a fraction of the screen's largest PiP and
        // keeps that fraction: on a display change, and on the next entry
        // (PipReentryState, saved whenever PiP exits). The cover screen's
        // minimum is already ~80% of its largest, so PiP last entered there
        // comes back ~560×234dp on the inner screen. Only a fresh task
        // starts at the minimal size. (Unfolding while in PiP scales it up
        // too, but a pinned activity can't start one: background launch.)
        if (pipScreen in 1 until screenShortSide()) restartIntoPip() else startPip()
    }

    private fun startPip() {
        val params = android.app.PictureInPictureParams.Builder()
            // Widest legal ratio → matches the reference floating clock card.
            .setAspectRatio(android.util.Rational(239, 100))
            .build()
        try {
            enterPictureInPictureMode(params)
        } catch (_: IllegalStateException) {
            Toast.makeText(this, R.string.pip_note, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * PiP at its default size on this screen: the system forgets the size it
     * kept (see enterPip()) once the task last in PiP is removed, so this
     * task hands over to a fresh one that enters PiP once this one is gone.
     */
    private fun restartIntoPip() {
        pipScreen = 0
        pipOnNextLaunch = true
        handingOver = true
        oldTaskGone = false
        // Launcher intent: the launcher icon must still find the new task.
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        val options = ActivityOptions.makeCustomAnimation(this, 0, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            options.splashScreenStyle = SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR
        }
        startActivity(intent, options.toBundle())
        finishAndRemoveTask()
    }

    override fun onPictureInPictureModeChanged(
        isInPip: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        inPip = isInPip
        updateTileState(this)
        applyPipUiState()
    }

    /**
     * PiP mimics the reference floating clock: a wide card holding only the
     * clock line and the countdown bar beneath it. Everything else — toolbar,
     * helpers, settings — is hidden. A [shortWindow] gets the same card.
     * Flex mode keeps the toolbar and controls: the card holds the clock,
     * the bar and its "the bar runs here" helper; the precision hint joins
     * the button on the other side of the hinge (see [layoutFlex]). Safe to
     * call any time.
     */
    private fun applyPipUiState() {
        val compact = compactUi
        val flex = !compact && flexFold != null
        val fullUi = if (compact) View.GONE else View.VISIBLE
        binding.settingsSection.visibility = fullUi
        binding.tapToAdjust.visibility = fullUi
        binding.countdownBarHelper.visibility =
            if (compact || !settings.countdownEnabled) View.GONE else View.VISIBLE
        showBadge()
        // Samsung: controls go on the half that lies flat / beside the clock,
        // not on the tilted content half.
        placePrecisionHint(withControls = flex)
        // The collapsing app bar draws the clipped title in PiP; hide it for
        // the bare-card look.
        binding.drawerLayout.appBarLayout.visibility = if (compact) View.GONE else View.VISIBLE
        // Flex mode: an expanded title would eat the upper half (tabletop;
        // a Flip's is portrait) or sit across the hinge (book). Re-enabling
        // leaves the app bar expanded; restore ToolbarLayout's own default
        // (collapsed in landscape).
        if (binding.drawerLayout.isExpandable == flex) {
            binding.drawerLayout.isExpandable = !flex
            if (!flex) {
                binding.drawerLayout.setExpanded(false, false)
            }
        }
        // The PiP window is only ~258×108dp and rounds its own corners, so the
        // card fills it edge to edge; the main screen's side padding, top
        // margin and card corners would otherwise push the bar out the bottom.
        // ToolbarLayout also frames the content with its own rounded corners
        // and a 10dp edge inset (the argument is dp despite its @Px label).
        binding.drawerLayout.mainRoundedCorners =
            if (compact) ToolbarLayout.MainRoundedCorners.NONE else ToolbarLayout.MainRoundedCorners.ALL
        binding.drawerLayout.setEdgeInsetHorizontal(if (compact) 0f else 10f)
        val side = if (compact) 0 else dp(CONTENT_SIDE_DP)
        binding.content.setPadding(side, 0, side, 0)
        // Normal flow: card above controls. Book posture redoes this as two
        // pages once laid out (layoutBook()), and moves the title off the hinge.
        setContentPanes(split = false)
        bookSplit = null
        binding.drawerLayout.toolbar.let {
            if (it.titleMarginStart != titleMargin) it.titleMarginStart = titleMargin
        }
        (binding.clockCard.layoutParams as LinearLayout.LayoutParams).apply {
            if (compact) topMargin = 0
            // Tabletop: sized to the hinge by layoutTabletop() once laid out.
            height = if (compact) LinearLayout.LayoutParams.MATCH_PARENT
            else LinearLayout.LayoutParams.WRAP_CONTENT
        }.also { binding.clockCard.layoutParams = it }
        (binding.settingsSection.layoutParams as LinearLayout.LayoutParams).topMargin = 0
        binding.clockCard.gravity =
            if (compact || flex) Gravity.CENTER_VERTICAL else Gravity.NO_GRAVITY
        binding.clockCard.roundedCorners =
            if (compact) SeslRoundedCorner.ROUNDED_CORNER_NONE else SeslRoundedCorner.ROUNDED_CORNER_ALL
        (binding.countdownBar.layoutParams as LinearLayout.LayoutParams).topMargin =
            dp(if (compact) 4 else 12)
        // The user may have scrolled; PiP and Flex mode frame the clock card.
        if (compact || flex) binding.scroll.scrollTo(0, 0)
        if (compact) {
            binding.clockCard.setPadding(dp(12), dp(6), dp(12), dp(6))
            binding.clockText.setSingleLine(true)
        } else {
            binding.clockText.setSingleLine(false)
            binding.clockCard.setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        binding.content.requestLayout()
        // Sized to the card once laid out — see fitClockText(); the Flex
        // split follows from the next layout pass (layoutFlex()).
        fitClockText()
    }

    /**
     * Moves the "tap here to change the time unit" hint between the clock
     * card (normal) and the controls, above the button (Flex mode). Same
     * view, same click listener, same string.
     */
    private fun placePrecisionHint(withControls: Boolean) {
        val hint = binding.tapToAdjust
        val parent = if (withControls) binding.settingsSection else binding.clockCard
        if (hint.parent === parent) return
        (hint.parent as ViewGroup).removeView(hint)
        // Card: right under the clock line and its accuracy badge.
        parent.addView(
            hint, if (withControls) 0 else parent.indexOfChild(binding.syncBadge) + 1
        )
    }

    /**
     * Flex mode placement after each layout pass (positions relative to the
     * hinge are only known then). Only touches the layout when a value
     * changes, so it settles.
     */
    private fun layoutFlex() {
        val fold = flexFold
        if (fold == null || compactUi) return
        if (fold.orientation == FoldingFeature.Orientation.HORIZONTAL) layoutTabletop(fold.bounds)
        else layoutBook(fold.bounds)
    }

    /**
     * Tabletop: the clock card ends just above the hinge, the controls
     * (precision hint + button) sit centered in the lower half. Falls back
     * to the normal flow when the card can't fit above the hinge.
     */
    private fun layoutTabletop(fold: Rect) {
        val card = binding.clockCard
        val controls = binding.settingsSection
        val cardTop = contentOrigin()[1] + card.top
        // Visible bottom of the content: above the navigation bar/taskbar.
        val visible = Rect()
        var cardHeight = fold.top - dp(FLEX_HINGE_GAP_DP) - cardTop
        var controlsMargin = 0
        if (cardHeight >= dp(TABLETOP_MIN_CARD_DP) && binding.scroll.getGlobalVisibleRect(visible)) {
            val controlsTop = fold.bottom + (visible.bottom - fold.bottom - controls.height) / 2
            // The controls start right under the card.
            controlsMargin = (controlsTop - cardTop - cardHeight).coerceAtLeast(0)
        } else {
            cardHeight = LinearLayout.LayoutParams.WRAP_CONTENT
        }

        val cardLp = card.layoutParams as LinearLayout.LayoutParams
        if (cardLp.height != cardHeight) {
            cardLp.height = cardHeight
            card.layoutParams = cardLp
        }
        val controlsLp = controls.layoutParams as LinearLayout.LayoutParams
        if (controlsLp.topMargin != controlsMargin) {
            controlsLp.topMargin = controlsMargin
            controls.layoutParams = controlsLp
        }
    }

    /**
     * Book (hinge vertical — a Fold half open in portrait): two pages. The
     * clock card takes the wider one (the nav rail narrows the other), the
     * controls the other, both clear of the hinge. When one page is too
     * narrow (nav rail expanded), everything moves to the wider page.
     * While the rail slides, this is judged by the page it leaves, as soon
     * as it starts: closing, the start page already has its final width
     * (reaching behind the rail, which uncovers it). Changing between two
     * pages and one morphs, like a posture change.
     */
    private fun layoutBook(fold: Rect) {
        val content = binding.content
        val left = contentOrigin()[0]
        val rtl = content.layoutDirection == View.LAYOUT_DIRECTION_RTL
        // Hinge edges measured from the content's start edge.
        val hingeStart = if (rtl) left + content.width - fold.right else fold.left - left
        val hingeEnd = if (rtl) left + content.width - fold.left else fold.right - left
        val side = dp(CONTENT_SIDE_DP)
        val gap = dp(FLEX_HINGE_GAP_DP)
        val startPage = hingeStart - gap - side
        val endPage = content.width - side - hingeEnd - gap
        val finalStartPage = when (railHeading) {
            // Only decides one page or two: the rest is laid out as it goes.
            1 -> startPage - ((1 - railOffset) * binding.drawerLayout.getNavRailSlideRange()).toInt()
            // The rail's travel isn't exactly the content's: measured at rest.
            -1 -> if (closedStartPage >= 0) closedStartPage
                else startPage + (railOffset * binding.drawerLayout.getNavRailSlideRange()).toInt()
            else -> startPage.also {
                if (railOffset == 0f) {
                    closedStartPage = it
                    closedEndPage = endPage
                }
            }
        }
        // The card's page keeps the closed rail's width, at the hinge (the
        // rest pads the far side): it would wrap its text differently
        // as soon as the rail moves.
        val cardAtEnd = endPage >= finalStartPage
        val endSlack = if (cardAtEnd && closedEndPage in 0 until endPage) endPage - closedEndPage else 0
        val split = forcedSplit ?: (hingeEnd > 0 && hingeStart < content.width &&
            minOf(finalStartPage, endPage) >= dp(BOOK_MIN_PAGE_DP))
        val shown = bookSplit
        if (shown != null && shown != split && !settling &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) {
            // The rail has resized the content since the old pages were laid
            // out: lay them out at this width first, so the morph starts from
            // where they are now. Comes back here from settleLayout() twice.
            forcedSplit = shown
            settleLayout()
            forcedSplit = null
            morphRelayout(viewport = railPane ?: binding.scroll, anchor = binding.clockText)
            return
        }
        // Laid out again for the morph's start (above): the controls' page
        // keeps its width, reaching behind the rail (anchored at the end) —
        // narrowed, it would rewrap the hint the frame the morph starts.
        val keptStart = binding.settingsSection.layoutParams.width
            .takeIf { forcedSplit == true && cardAtEnd && it > 0 }
        setContentPanes(
            split, cardAtEnd,
            startWidth = keptStart ?: maxOf(startPage, finalStartPage, 0),
            endWidth = (endPage - endSlack).coerceAtLeast(0),
            between = hingeEnd - hingeStart + 2 * gap,
            endMargin = endSlack,
        )
        bookSplit = split
        when {
            // Two pages, or the hinge is outside the content (the window
            // sits on one side of it).
            split || hingeEnd <= 0 || hingeStart >= content.width ->
                content.setPaddingRelativeIfChanged(side, side)
            // Normal flow, padded onto the wider page.
            cardAtEnd -> content.setPaddingRelativeIfChanged(hingeEnd + gap, side + endSlack)
            else -> content.setPaddingRelativeIfChanged(side, content.width - hingeStart + gap)
        }
        placeTitle(fold, withCard = !split && cardAtEnd && hingeEnd > 0 && hingeStart < content.width)
    }

    /**
     * Book posture: the toolbar title clear of the hinge — moved to the end
     * page, level with the card, when the card is there alone ([withCard]:
     * nav rail open) or when the title would cross the hinge.
     */
    private fun placeTitle(fold: Rect, withCard: Boolean) {
        val toolbar = binding.drawerLayout.toolbar
        val title = toolbarTitle() ?: return
        if (title.width == 0) return
        val rtl = toolbar.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val width = window.decorView.width
        val at = IntArray(2).also { title.getLocationInWindow(it) }
        // Measured from the window's start edge.
        val start = if (rtl) width - at[0] - title.width else at[0]
        val hingeStart = if (rtl) width - fold.right else fold.left
        val hingeEnd = if (rtl) width - fold.left else fold.right
        val gap = dp(FLEX_HINGE_GAP_DP)
        val ownStart = start - (toolbar.titleMarginStart - titleMargin)
        val crosses = ownStart < hingeEnd + gap && ownStart + title.width > hingeStart - gap
        val margin =
            if (withCard || crosses) titleMargin + hingeEnd + gap - ownStart else titleMargin
        if (toolbar.titleMarginStart != margin) toolbar.titleMarginStart = margin
    }

    /** The toolbar's title view (Toolbar keeps it private). */
    private fun toolbarTitle(): TextView? {
        val toolbar = binding.drawerLayout.toolbar
        return (0 until toolbar.childCount).map { toolbar.getChildAt(it) }
            .firstOrNull { it is TextView && it.text == toolbar.title } as TextView?
    }

    /**
     * The content's laid-out top-left in window coordinates. Not
     * getLocationInWindow() on the content or its children: that includes
     * transforms (the posture morph slides the controls), and the layout
     * must follow where views are laid out, not where they are drawn.
     */
    private fun contentOrigin(): IntArray {
        val origin = IntArray(2).also { binding.scroll.getLocationInWindow(it) }
        origin[0] += binding.content.left - binding.scroll.scrollX
        origin[1] += binding.content.top - binding.scroll.scrollY
        return origin
    }

    private fun View.setPaddingRelativeIfChanged(start: Int, end: Int) {
        if (paddingStart != start || paddingEnd != end) setPaddingRelative(start, 0, end, 0)
    }

    /**
     * [split]: card and controls side by side ([startWidth] | [between] |
     * [endWidth] | [endMargin]), the card on the end page if [cardAtEnd];
     * otherwise the normal vertical flow (card 16dp below the app bar).
     * Only touches what differs.
     */
    private fun setContentPanes(
        split: Boolean,
        cardAtEnd: Boolean = true,
        startWidth: Int = 0,
        endWidth: Int = 0,
        between: Int = 0,
        endMargin: Int = 0,
    ) {
        val content = binding.content
        val card = binding.clockCard
        val controls = binding.settingsSection
        val first = if (split && cardAtEnd) controls else card
        if (content.getChildAt(0) !== first) {
            content.removeView(first)
            content.addView(first, 0)
        }
        val orientation = if (split) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (content.orientation != orientation) {
            content.orientation = orientation
            // Anchored at the end: a closing nav rail uncovers a start page
            // that is wider than the content yet (layoutBook()).
            content.gravity =
                if (split) Gravity.CENTER_VERTICAL or Gravity.END else Gravity.NO_GRAVITY
        }
        val match = LinearLayout.LayoutParams.MATCH_PARENT
        for ((view, width, endMargin) in listOf(
            Triple(first, if (split) startWidth else match, if (split) between else 0),
            Triple(content.getChildAt(1), if (split) endWidth else match, if (split) endMargin else 0),
        )) {
            val lp = view.layoutParams as LinearLayout.LayoutParams
            if (lp.width != width || lp.marginEnd != endMargin) {
                lp.width = width
                lp.marginEnd = endMargin
                view.layoutParams = lp
            }
        }
        // Side by side, the card sits level with the controls.
        val cardTop = if (split) 0 else dp(16)
        (card.layoutParams as LinearLayout.LayoutParams).let { lp ->
            if (lp.topMargin != cardTop) {
                lp.topMargin = cardTop
                card.layoutParams = lp
            }
        }
    }

    /**
     * Clock text size for the card's current box. No-op before layout.
     *
     * PiP and tabletop: the largest text that fits beside the countdown
     * bar's slot, for the current precision.
     *
     * Otherwise the width decides, sized for the widest (millisecond) clock
     * so tapping through precisions never resizes it: [CLOCK_TEXT_SP] on
     * phones, growing on unfolded/wide windows (up to [CLOCK_MAX_SCALE]×, and
     * only as far as the height allows), shrinking — never wrapping
     * mid-number — in narrow split-screen or pop-up windows.
     */
    private fun fitClockText() {
        val card = binding.clockCard
        val availW = card.width - card.paddingLeft - card.paddingRight
        if (availW <= 0) return
        // Fill only a card whose height doesn't follow the text (compact:
        // match_parent; tabletop: pixels from layoutTabletop()) — a
        // wrap_content card would shrink a little on every pass.
        val fill = compactUi || card.layoutParams.height > 0
        val probe = android.text.TextPaint(binding.clockText.paint).apply { textSize = 100f }
        // Tabular digits → any time is as wide; per px of text size.
        val w = android.text.Layout.getDesiredWidth(
            clockSample(if (fill) settings.fractionDigits else 3), probe
        ) / 100f
        // 0.95: headroom for glyph overhang/rounding.
        val oneLine = availW * 0.95f / w
        val px = if (fill) {
            // Everything else the card shows: the bar, and in tabletop its
            // helper line.
            var others = 0
            for (i in 0 until card.childCount) {
                val child = card.getChildAt(i)
                if (child === binding.clockText || child.visibility == View.GONE) continue
                val lp = child.layoutParams as LinearLayout.LayoutParams
                others += child.height + lp.topMargin + lp.bottomMargin
            }
            val availH = card.height - card.paddingTop - card.paddingBottom - others
            if (availH <= 0) return
            val h = probe.fontMetrics.let { it.descent - it.ascent } / 100f
            minOf(oneLine, availH * 0.95f / h)
        } else {
            val base = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, CLOCK_TEXT_SP, resources.displayMetrics
            )
            // Grow only into spare height: the card (countdown bar included)
            // and the button must still fit the viewport — cover screen in
            // landscape, top/bottom split screen. The scroll view's height is
            // the viewport with the app bar collapsed; the content's own
            // height can't be used (fillViewport stretches it).
            val h = probe.fontMetrics.let { it.descent - it.ascent } / 100f
            // Book posture's two pages: the controls sit beside the card.
            val below = if (binding.content.orientation == LinearLayout.VERTICAL) {
                binding.clockCard.bottom + binding.settingsSection.height
            } else {
                binding.clockCard.height
            }
            val contentAtBase = below - binding.clockText.height + base * h
            val tallest = base + maxOf(0f, binding.scroll.height - contentAtBase) / h
            minOf(
                maxOf(base, availW * CLOCK_WIDTH_FILL / w),
                base * CLOCK_MAX_SCALE, tallest, oneLine
            )
        }
        if (binding.clockText.textSize != px) {
            binding.clockText.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        }
    }

    /** "00:00:00[.0…]" with [renderClock]'s smaller fraction digits. */
    private fun clockSample(fractionDigits: Int): CharSequence {
        val fraction = "0".repeat(fractionDigits)
        val sample = android.text.SpannableString(
            if (fraction.isEmpty()) "00:00:00" else "00:00:00.$fraction"
        )
        if (fraction.isNotEmpty()) {
            sample.setSpan(
                android.text.style.RelativeSizeSpan(FRACTION_SCALE),
                9, sample.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return sample
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Whole window (caption included), so the compact card can't change it. */
    private fun isShortWindow() =
        WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(this)
            .bounds.height() < dp(SHORT_WINDOW_DP)

    override fun onResume() {
        super.onResume()
        // Preferences can be persisted by the settings fragment without going
        // through SettingsRepository's listeners; never render stale values.
        // onResume, not onStart: Settings/About are translucent (predictive
        // back), so this activity is only paused behind them.
        onSettingsChanged()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // If the task was already running and brought forward, onNewIntent
        // is delivered before focus; focus gain will consume the request.
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A tile request can arrive at cold start (pipOnTileLaunch set in
        // onCreate) or at any focus gain (warm start: PipRequest.consumeIfFresh()).
        // While already in PiP the tap means nothing (plan 04) — ignored.
        if (hasFocus && !isInPictureInPictureMode && (pipOnTileLaunch || PipRequest.consumeIfFresh())) {
            pipOnTileLaunch = false
            enterPip()
            return
        }
        if (!hasFocus || !pipOnLaunch) return
        pipOnLaunch = false
        // The old task is removed only once its activity is destroyed — after
        // this one shows up — and SystemUI forgets the kept size a moment
        // later (task-removed callback). Entering before that keeps it.
        var entered = false
        val enter = Runnable {
            if (entered || isFinishing || isDestroyed) return@Runnable
            entered = true
            startPip()
        }
        val settle = Runnable { handler.postDelayed(enter, PIP_HANDOVER_SETTLE_MS) }
        if (oldTaskGone) settle.run() else onOldTaskGone = settle
        handler.postDelayed(enter, PIP_HANDOVER_TIMEOUT_MS)
    }

    override fun onStart() {
        super.onStart()
        ticking = true
        nextStep = Long.MIN_VALUE
        requestClockFrame()
        TimeRepository.addListener(syncListener)
        renderBadge()
        // Device clocks (especially virtualized ones) can slew several ms per
        // second; a minute-old offset is no longer ms-accurate. Resync forever,
        // once a minute at the chosen second (:40 by default) so the offset is
        // fresh for the countdown and :00.
        resyncRunner = object : Runnable {
            override fun run() {
                if (TimeRepository.isNtp) {
                    Thread {
                        TimeRepository.syncNowBlocking()
                    }.start()
                }
                handler.postDelayed(this, TimeRepository.millisToResyncSecond())
            }
        }
        // Only resync when due: a theme/language change recreates this
        // activity and must not trigger a fresh NTP query.
        resyncRunner?.let {
            handler.postDelayed(it, TimeRepository.millisUntilResync())
        }
    }

    override fun onStop() {
        ticking = false
        handler.removeCallbacks(ticker)
        vsyncCallback?.let { if (Build.VERSION.SDK_INT >= 33) choreographer.removeVsyncCallback(it) }
        choreographer.removeFrameCallback(frameCallback)
        cardFlash.cancel()
        TimeRepository.removeListener(syncListener)
        resyncRunner?.let { handler.removeCallbacks(it) }
        // Never come back to a screen caught mid-transition: finish it.
        postureMorph?.end()
        super.onStop()
    }

    override fun onDestroy() {
        if (handingOver) {
            oldTaskGone = true
            onOldTaskGone?.run()
            onOldTaskGone = null
        }
        // A task dismissed while in PiP may never get the final
        // mode-changed(false): don't leave the tile saying ACTIVE.
        // Skip on configuration/relaunch transitions (e.g. entering PiP).
        if (inPip && !isChangingConfigurations && !recreating) {
            inPip = false
            updateTileState(this)
        }
        SettingsRepository.removeListener(settingsListener)
        super.onDestroy()
    }

    private fun requestClockFrame() {
        if (!ticking) return
        val callback = vsyncCallback
        if (callback != null && Build.VERSION.SDK_INT >= 33) {
            choreographer.postVsyncCallback(callback)
        } else {
            choreographer.postFrameCallback(frameCallback)
        }
    }

    /**
     * A vsync: draws the clock if this frame, presented at [presentNanos]
     * (System.nanoTime() base), reaches the next step; else waits for the
     * next frame. The flash goes into the same frame as the new :00.
     */
    private fun onClockFrame(presentNanos: Long?) {
        if (!ticking) return
        val now = TimeRepository.nowMillis()
        val latency = presentNanos?.let { (it - System.nanoTime()) / 1_000_000 }
            ?.coerceIn(0L, MAX_FRAME_LATENCY_MS) ?: 0L
        val present = now + latency
        if (!FramePacing.shouldDraw(present, nextStep)) {
            requestClockFrame()
            return
        }
        renderClock(present)
        FramePacing.startedSecond(present, lastPresent)?.let {
            logLatency(it, now, present, presentNanos)
            onSecondShown(it)
        }
        lastPresent = present
        nextStep = FramePacing.nextStep(present)
        handler.postDelayed(ticker, FramePacing.wakeDelay(now, latency, nextStep))
    }

    /**
     * Off unless `adb shell setprop log.tag.ClockLatency DEBUG`: one line per
     * second — when the first frame of it was rendered and is expected on
     * screen, relative to the NTP second. `expectedPresent` (System.nanoTime
     * base) matches `dumpsys SurfaceFlinger --latency <layer>` rows, which
     * give when it really reached the screen (AGENTS.md: "Luồng giây").
     */
    private fun logLatency(secondOfMinute: Int, now: Long, present: Long, presentNanos: Long?) {
        if (!android.util.Log.isLoggable(LATENCY_TAG, android.util.Log.DEBUG)) return
        val boundary = Math.floorDiv(present, 1000L) * 1000
        android.util.Log.d(
            LATENCY_TAG,
            "flip s=$secondOfMinute render=${now - boundary}ms present=+${present - boundary}ms " +
                "latency=${present - now}ms expectedPresent=$presentNanos",
        )
    }

    /**
     * This frame is the first to show a new second. At :00 the card flashes
     * in it — not while a morph draws the card in an overlay (the real one
     * is transparent).
     */
    private fun onSecondShown(secondOfMinute: Int) {
        val cue = CountdownCues.cueFor(
            secondOfMinute, settings.countdownWindowSeconds, settings.countdownEnabled
        )
        if (cue != CountdownCues.Cue.FINAL || !settings.flashAtZero) return
        if (morphing()) return
        cardFlash.flash(
            when {
                settings.flashColor != SettingsRepository.COLOR_DEFAULT -> settings.flashColor
                settings.countdownBarColor != SettingsRepository.COLOR_DEFAULT -> settings.countdownBarColor
                else -> androidx.core.content.ContextCompat.getColor(this, R.color.countdown_green)
            }
        )
    }

    private var fastFrames = false

    /**
     * Android 15+: the clock votes for the display's fastest refresh rate
     * around :00 only (battery), see FramePacing.isCritical().
     */
    private fun requestFastFrames(fast: Boolean) {
        if (fast == fastFrames || Build.VERSION.SDK_INT < 35) return
        fastFrames = fast
        binding.clockText.requestedFrameRate =
            if (fast) View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            else View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
    }

    /** @param now the NTP time to show — the frame's presentation time from the ticker. */
    private fun renderClock(now: Long = TimeRepository.nowMillis()) {

        // Device's own timezone so the clock matches the status bar.
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = now
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val m = cal.get(java.util.Calendar.MINUTE)
        val s = cal.get(java.util.Calendar.SECOND)
        val millis = cal.get(java.util.Calendar.MILLISECOND)

        val hh = h.toString().padStart(2, '0')
        val mm = m.toString().padStart(2, '0')
        val ss = s.toString().padStart(2, '0')
        val window = settings.countdownWindowSeconds
        val countdown = CountdownWindow.compute(s, millis, window, settings.countdownEnabled)
        val inWindow = countdown.inWindow
        requestFastFrames(FramePacing.isCritical(s, millis, window))

        val hms = "$hh:$mm:$ss"
        val fraction = ClockFormat.fraction(millis, settings.fractionDigits)
        val text = android.text.SpannableString(
            if (fraction.isEmpty()) hms else "$hms.$fraction"
        )
        // Time color (custom or default primary) covers the fraction too.
        if (settings.timeColor != SettingsRepository.COLOR_DEFAULT) {
            text.setSpan(
                android.text.style.ForegroundColorSpan(settings.timeColor),
                0, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        // Per-part HH / MM / SS colors override the time color (colons keep it).
        for ((color, start) in arrayOf(
            settings.hourColor to 0,
            settings.minuteColor to 3,
            settings.secondsColor to 6,
        )) {
            if (color != SettingsRepository.COLOR_DEFAULT) {
                text.setSpan(
                    android.text.style.ForegroundColorSpan(color),
                    start, start + 2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        // Fraction digits smaller than the seconds; the dot stays full size.
        if (fraction.isNotEmpty()) {
            if (settings.fractionColor != SettingsRepository.COLOR_DEFAULT) {
                text.setSpan(
                    android.text.style.ForegroundColorSpan(settings.fractionColor),
                    hms.length + 1, text.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            text.setSpan(
                android.text.style.RelativeSizeSpan(FRACTION_SCALE),
                hms.length + 1, text.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        // During the countdown window the running second turns green/custom.
        if (inWindow) {
            val secondColor = if (settings.countdownSecondColor !=
                SettingsRepository.COLOR_DEFAULT
            ) settings.countdownSecondColor
            else androidx.core.content.ContextCompat.getColor(this, R.color.countdown_green)
            text.setSpan(
                android.text.style.ForegroundColorSpan(secondColor),
                hms.length - 2, hms.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        binding.clockText.text = text
        if (android.os.SystemClock.uptimeMillis() / 1000 != badgeSecond) renderBadge()

        // Countdown sweep: N → 0 across the last N seconds of the minute.
        binding.countdownBar.fillColor = settings.countdownBarColor
        binding.countdownBar.windowSeconds = window
        if (inWindow) {
            binding.countdownBar.fraction = countdown.fraction
            binding.countdownBar.visibility = View.VISIBLE
        } else {
            binding.countdownBar.fraction = 0f
            // Only during the countdown, in PiP too. INVISIBLE keeps its slot
            // so the clock doesn't jump when the bar appears.
            binding.countdownBar.visibility = View.INVISIBLE
        }
    }

    companion object {
        /** [screenShortSide] PiP last ran on (0: none / reset), process-wide. */
        private var pipScreen = 0

        /** This process's activity is in PiP right now (read by the QS tile). */
        internal var inPip = false
            private set

        /**
         * The tile re-reads [inPip] when asked (QS tile state). Context only
         * here for requestListeningState(); called from the instances.
         */
        private fun updateTileState(context: android.content.Context) {
            android.service.quicksettings.TileService.requestListeningState(
                context.applicationContext, ClockTileService.componentName(context)
            )
        }

        /** The next MainActivity is restartIntoPip()'s. */
        private var pipOnNextLaunch = false

        /** restartIntoPip()'s old instance is destroyed (its task removed). */
        private var oldTaskGone = true

        /** The new instance's wait for [oldTaskGone]. */
        private var onOldTaskGone: Runnable? = null

        /** SystemUI hears of the removed task after this (~15ms measured). */
        private const val PIP_HANDOVER_SETTLE_MS = 150L

        /** Enter PiP anyway if the old instance outlives this. */
        private const val PIP_HANDOVER_TIMEOUT_MS = 1500L

        private const val LATENCY_TAG = "ClockLatency"

        /** Above this a vsync's expected presentation time is not believed (ms). */
        private const val MAX_FRAME_LATENCY_MS = 100L

        /** Fraction digits drawn smaller than HH:mm:ss, like the reference. */
        private const val FRACTION_SCALE = 0.6f
        /** Main-screen clock size on a phone-width card (activity_main.xml). */
        private const val CLOCK_TEXT_SP = 44f
        /** Wide cards: the millisecond clock spans this much of the width (≈ phone look). */
        private const val CLOCK_WIDTH_FILL = 0.75f
        private const val CLOCK_MAX_SCALE = 2f
        /** Main screen's side padding (activity_main.xml). */
        private const val CONTENT_SIDE_DP = 20
        /** Flex mode: nothing sits closer to the hinge (Samsung: keep the crease clear). */
        private const val FLEX_HINGE_GAP_DP = 24
        /** Below this the upper half is too short for the tabletop layout. */
        private const val TABLETOP_MIN_CARD_DP = 120
        /** Book posture: narrower pages put everything on the wider one. */
        private const val BOOK_MIN_PAGE_DP = 200
        /** Most layout passes a posture change takes (settleLayout()). */
        private const val SETTLE_PASSES = 4
        /** Below the system's usual minimal window size (220dp) → compact card. */
        private const val SHORT_WINDOW_DP = 220
        /** Saved card/button bounds for the fold ↔ unfold morph. */
        private const val KEY_OTHER_SCREEN = "otherScreen"
        private const val SCREEN_STATE_SIZE = 12
        /**
         * Handled by the manifest but relaunched as before (the system did:
         * rotation, size class, density). Plain size changes aren't.
         */
        private const val RELAUNCH_CHANGES = ActivityInfo.CONFIG_ORIENTATION or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_DENSITY
    }
}
