package com.mcpengu1.countdownclocksale

import android.animation.ValueAnimator
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.tabs.TabLayout
import dev.oneuiproject.oneui.delegates.AppBarAwareYTranslator
import dev.oneuiproject.oneui.delegates.ViewYTranslator
import dev.oneuiproject.oneui.ktx.addTab
import dev.oneuiproject.oneui.ktx.defaultSummaryColor
import dev.oneuiproject.oneui.ktx.selectTabAt
import dev.oneuiproject.oneui.ktx.seslSetFillHorizontalPaddingEnabled
import dev.oneuiproject.oneui.widget.CardItemView
import com.mcpengu1.countdownclocksale.anim.prepareActivityTransformationTo
import com.mcpengu1.countdownclocksale.anim.setCustomBackAnimation
import com.mcpengu1.countdownclocksale.databinding.ActivitySyncHistoryBinding
import com.mcpengu1.countdownclocksale.history.DriftAnalysis
import com.mcpengu1.countdownclocksale.history.SyncHistory
import com.mcpengu1.countdownclocksale.history.SyncSample
import com.mcpengu1.countdownclocksale.time.TimeRepository
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToLong
import dev.oneuiproject.oneui.design.R as designR

/**
 * Drawer → Sync history: how far and how fast the phone's own clock drifts
 * from NTP — why the app syncs at all. Reloads live when a sync lands while
 * this screen is open.
 */
class SyncHistoryActivity : AppCompatActivity(), ViewYTranslator by AppBarAwareYTranslator() {

    private lateinit var binding: ActivitySyncHistoryBinding
    private val locale by lazy { resources.configuration.locales[0] }
    private val units by lazy { LocalizedUnits(locale) }
    private val calloutTimeFormat by lazy {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "Hms"), locale)
    }

    private var samples: List<SyncSample> = emptyList()
    private var loadedOnce = false
    private var clearDialog: AlertDialog? = null

    private val syncListener = {
        if (TimeRepository.lastSyncResult is TimeRepository.SyncState.Synced) reload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prepareActivityTransformationTo()
        super.onCreate(savedInstanceState)
        binding = ActivitySyncHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setCustomBackAnimation(binding.root)
        binding.toolbarLayout.showNavigationButtonAsBack = true
        binding.emptyText.translateYWithAppBar(binding.toolbarLayout.appBarLayout, this)

        binding.scroll.apply {
            seslSetFillHorizontalPaddingEnabled(true)
            seslSetGoToTopEnabled(true)
            seslSetHoverScrollEnabled(true)
        }

        binding.chart.calloutFormatter = ::formatSampleCallout

        binding.rangeTabs.apply {
            addTab(units.hours(1))
            addTab(units.hours(24))
            addTab(R.string.history_range_all)
            savedInstanceState?.getInt(KEY_RANGE)?.let { selectTabAt(it) }
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) = animateChart()
                override fun onTabUnselected(tab: TabLayout.Tab) = Unit
                override fun onTabReselected(tab: TabLayout.Tab) = binding.chart.clearSelection()
            })
        }
        binding.clearButton.setOnClickListener { confirmClear() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_RANGE, binding.rangeTabs.selectedTabPosition)
    }

    override fun onStart() {
        super.onStart()
        TimeRepository.addListener(syncListener)
        reload()
    }

    override fun onStop() {
        TimeRepository.removeListener(syncListener)
        super.onStop()
    }

    override fun onDestroy() {
        clearDialog?.dismiss()
        clearDialog = null
        super.onDestroy()
    }

    private fun reload() {
        val store = SyncHistory.store(this)
        SyncHistory.io.execute {
            val loaded = store.load()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (loadedOnce && loaded == samples) return@runOnUiThread
                val initial = !loadedOnce
                val wasEmpty = samples.none { !it.isBreak }
                loadedOnce = true
                samples = loaded
                render(initial = initial, revealChart = initial || wasEmpty)
            }
        }
    }

    private fun render(initial: Boolean, revealChart: Boolean) {
        val summary = DriftAnalysis.summarize(samples)
        val empty = summary.count == 0
        if (empty) {
            binding.chart.clearSelection()
            binding.historyContent.animate().cancel()
            binding.emptyText.animate().cancel()
            if (binding.historyContent.isVisible && !initial && ValueAnimator.areAnimatorsEnabled()) {
                binding.historyContent.animate().alpha(0f).setDuration(150L).withEndAction {
                    if (isDestroyed) return@withEndAction
                    binding.historyContent.visibility = View.GONE
                    binding.historyContent.alpha = 1f
                    binding.emptyText.alpha = 0f
                    binding.emptyText.visibility = View.VISIBLE
                    binding.emptyText.animate().alpha(1f).setDuration(200L).start()
                }.start()
            } else {
                binding.historyContent.visibility = View.GONE
                binding.historyContent.alpha = 1f
                binding.emptyText.alpha = 1f
                binding.emptyText.visibility = View.VISIBLE
            }
            return
        }

        val wasShowing = binding.historyContent.isVisible
        binding.emptyText.animate().cancel()
        binding.emptyText.visibility = View.GONE
        binding.historyContent.animate().cancel()
        binding.historyContent.visibility = View.VISIBLE
        if (!wasShowing && !initial && ValueAnimator.areAnimatorsEnabled()) {
            binding.historyContent.alpha = 0f
            binding.historyContent.animate().alpha(1f).setDuration(250L)
                .setInterpolator(DecelerateInterpolator(1.5f))
                .start()
        } else {
            binding.historyContent.alpha = 1f
        }

        val offset = summary.latestOffsetMs!!
        val drift = summary.driftMsPerHour
        // Rounded to the shown precision: no "slower by 0 ms".
        val shownDrift = drift?.let { (it * 10).roundToLong() / 10.0 }
        val summaryRows = buildList {
            add(
                getString(R.string.history_offset_label) to when {
                    offset > 0 -> getString(R.string.history_offset_behind, units.millis(offset))
                    offset < 0 -> getString(R.string.history_offset_ahead, units.millis(-offset))
                    else -> getString(R.string.history_offset_exact)
                }
            )
            add(
                getString(R.string.history_drift_label) to when {
                    shownDrift == null -> getString(
                        R.string.history_not_enough, units.duration(DriftAnalysis.MIN_SPAN_MS)
                    )
                    shownDrift > 0 -> getString(R.string.history_drift_slower, units.millis(shownDrift))
                    shownDrift < 0 -> getString(R.string.history_drift_faster, units.millis(abs(shownDrift)))
                    else -> getString(R.string.history_drift_none)
                }
            )
            add(getString(R.string.history_count_label) to units.number(summary.count))
            // One sync has no span; "0 minutes" reads as broken data.
            if (summary.count >= 2) {
                add(getString(R.string.history_span_label) to units.duration(summary.spanMs))
            }
            add(
                getString(R.string.history_error_label) to
                    "±" + units.millis(summary.meanErrorBoundMs!!.roundToLong())
            )
        }
        bindRows(binding.summaryCard, summaryRows)

        val serverRows = summary.servers.map { server ->
            server.server to getString(
                R.string.history_server_detail,
                units.millis(server.medianDelayMs),
                units.number(server.count),
            )
        }
        bindRows(binding.serversCard, serverRows)

        renderChart(keepSelection = !revealChart)
        if (revealChart) {
            binding.chart.animateReveal()
        }
    }

    /**
     * Switching range tabs: crossfade the fixed-height chart frame and sweep
     * the new curve in — cancellation-safe across rapid tab taps.
     */
    private fun animateChart() {
        binding.chartFrame.animate().cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            binding.chartFrame.alpha = 1f
            renderChart(keepSelection = false)
            return
        }
        binding.chartFrame.animate().alpha(0f).setDuration(110L).withEndAction {
            if (isDestroyed) return@withEndAction
            renderChart(keepSelection = false)
            if (binding.chart.isVisible) {
                binding.chart.animateReveal()
            }
            binding.chartFrame.animate().alpha(1f).setDuration(160L).start()
        }.start()
    }

    private fun renderChart(keepSelection: Boolean = true) {
        val rangeMs = when (binding.rangeTabs.selectedTabPosition) {
            0 -> HOUR_MS
            1 -> 24 * HOUR_MS
            else -> null
        }
        val slice = DriftAnalysis.chartSlice(samples, rangeMs, TimeRepository.nowMillis())
        binding.chart.setData(slice, keepSelection = keepSelection)
        binding.chart.visibility = if (slice.isEmpty) View.GONE else View.VISIBLE
        binding.chartEmpty.visibility = if (slice.isEmpty) View.VISIBLE else View.GONE
    }

    private fun formatSampleCallout(sample: SyncSample): Pair<String, String> {
        val headline = when {
            sample.offsetMs > 0 -> getString(R.string.history_offset_behind, units.millis(sample.offsetMs))
            sample.offsetMs < 0 -> getString(R.string.history_offset_ahead, units.millis(-sample.offsetMs))
            else -> getString(R.string.history_offset_exact)
        }
        val time = calloutTimeFormat.format(Date(sample.wallMillis))
        val detail = getString(R.string.accuracy_badge, units.millis(sample.errorBoundMs), time) +
            " · " + sample.server
        return headline to detail
    }

    /**
     * Populates [card] with OneUI [CardItemView] rows (SESL paddings, list
     * typography, tabular numbers and inset dividers), reusing existing views
     * so live background resyncs don't cause layout or scroll jumps.
     */
    private fun bindRows(card: ViewGroup, rows: List<Pair<String, String>>) {
        while (card.childCount > rows.size) {
            card.removeViewAt(card.childCount - 1)
        }
        rows.forEachIndexed { index, (title, summary) ->
            val item = (card.getChildAt(index) as? CardItemView) ?: CardItemView(this).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                isClickable = false
                isFocusable = false
                findViewById<View>(designR.id.cardview_container)?.background = null
                getSummaryView().apply {
                    setTextColor(defaultSummaryColor)
                    fontFeatureSettings = "tnum"
                }
                card.addView(this)
            }
            item.showTopDivider = index > 0
            item.title = title
            item.summary = summary
        }
    }

    private fun confirmClear() {
        if (clearDialog?.isShowing == true) return
        clearDialog = AlertDialog.Builder(this)
            .setMessage(R.string.history_clear_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.history_clear) { _, _ ->
                val store = SyncHistory.store(this)
                SyncHistory.io.execute {
                    store.clear()
                    reload()
                }
            }
            .create()
            .also { dialog ->
                dialog.show()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(
                    getColor(designR.color.oui_des_functional_red_color)
                )
            }
    }

    private companion object {
        const val KEY_RANGE = "range"
        const val HOUR_MS = 3_600_000L
    }
}
