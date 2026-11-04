package vn.timing.saleclock

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.tabs.TabLayout
import vn.timing.saleclock.anim.prepareActivityTransformationTo
import vn.timing.saleclock.anim.setCustomBackAnimation
import vn.timing.saleclock.databinding.ActivitySyncHistoryBinding
import vn.timing.saleclock.history.DriftAnalysis
import vn.timing.saleclock.history.SyncHistory
import vn.timing.saleclock.history.SyncSample
import vn.timing.saleclock.time.TimeRepository
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Settings → Time → Sync history: how far and how fast the phone's own
 * clock drifts from NTP — why the app syncs at all. Reloads when a sync
 * lands (the clock behind keeps resyncing while this is open).
 */
class SyncHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySyncHistoryBinding
    private val units by lazy { LocalizedUnits(resources.configuration.locales[0]) }
    private var samples: List<SyncSample> = emptyList()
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

        binding.rangeTabs.apply {
            addTab(newTab().setText(units.hours(1)))
            addTab(newTab().setText(units.hours(24)))
            addTab(newTab().setText(R.string.history_range_all))
            savedInstanceState?.getInt(KEY_RANGE)?.let { getTabAt(it)?.select() }
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) = animateChart()
                override fun onTabUnselected(tab: TabLayout.Tab) = Unit
                override fun onTabReselected(tab: TabLayout.Tab) = Unit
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

    private fun reload() {
        val store = SyncHistory.store(this)
        SyncHistory.io.execute {
            val loaded = store.load()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                samples = loaded
                render()
            }
        }
    }

    /** True the first time content takes the place of the empty state. */
    private var firstContent = true

    private fun render() {
        val summary = DriftAnalysis.summarize(samples)
        val empty = summary.count == 0
        val showing = binding.historyContent.visibility == View.VISIBLE
        // First data arriving: the cards grow in instead of popping.
        if (!empty && !showing) {
            if (firstContent) {
                firstContent = false
                binding.historyContent.alpha = 0f
                binding.historyContent.animate().alpha(1f).setDuration(250L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f))
                    .start()
            }
        }
        binding.emptyText.visibility = if (empty) View.VISIBLE else View.GONE
        binding.historyContent.visibility = if (empty) View.GONE else View.VISIBLE
        if (empty) return

        binding.summaryCard.removeAllViews()
        val offset = summary.latestOffsetMs!!
        addRow(
            binding.summaryCard, getString(R.string.history_offset_label),
            when {
                offset > 0 -> getString(R.string.history_offset_behind, units.millis(offset))
                offset < 0 -> getString(R.string.history_offset_ahead, units.millis(-offset))
                else -> getString(R.string.history_offset_exact)
            }
        )
        val drift = summary.driftMsPerHour
        // Rounded to the shown precision: no "slower by 0 ms".
        val shownDrift = drift?.let { (it * 10).roundToLong() / 10.0 }
        addRow(
            binding.summaryCard, getString(R.string.history_drift_label),
            when {
                shownDrift == null -> getString(
                    R.string.history_not_enough, units.duration(DriftAnalysis.MIN_SPAN_MS)
                )
                // A growing offset: the phone's clock falls further behind.
                shownDrift > 0 -> getString(R.string.history_drift_slower, units.millis(shownDrift))
                shownDrift < 0 -> getString(R.string.history_drift_faster, units.millis(abs(shownDrift)))
                else -> getString(R.string.history_drift_none)
            }
        )
        addRow(binding.summaryCard, getString(R.string.history_count_label), units.number(summary.count))
        addRow(binding.summaryCard, getString(R.string.history_span_label), units.duration(summary.spanMs))
        addRow(
            binding.summaryCard, getString(R.string.history_error_label),
            "±" + units.millis(summary.meanErrorBoundMs!!.roundToLong())
        )

        binding.serversCard.removeAllViews()
        for (server in summary.servers) {
            addRow(
                binding.serversCard, server.server,
                getString(
                    R.string.history_server_detail,
                    units.millis(server.medianDelayMs), units.number(server.count)
                )
            )
        }
        renderChart(summary.segments)
        // Fresh data on screen: the chart plots itself in.
        binding.chart.animateReveal()
    }

    /**
     * A different range tab: the chart crossfades into the new span and
     * plots it in — not an instant swap, which reads as a glitch.
     */
    private fun animateChart() {
        if (binding.chart.visibility != View.VISIBLE) {
            renderChart()
            binding.chart.animateReveal()
            return
        }
        binding.chart.animate().alpha(0f).setDuration(120L).withEndAction {
            if (isDestroyed) return@withEndAction
            renderChart()
            if (binding.chart.visibility == View.VISIBLE) {
                binding.chart.animateReveal()
                binding.chart.animate().alpha(1f).setDuration(160L).start()
            } else {
                binding.chart.alpha = 1f
            }
        }.start()
    }

    private fun renderChart(segments: List<List<SyncSample>> = DriftAnalysis.segments(samples)) {
        val now = TimeRepository.nowMillis()
        val from = when (binding.rangeTabs.selectedTabPosition) {
            0 -> now - HOUR_MS
            1 -> now - 24 * HOUR_MS
            else -> segments.firstOrNull()?.firstOrNull()?.wallMillis ?: now
        }
        val shown = segments.map { segment -> segment.filter { it.wallMillis in from..now } }
            .filter { it.isNotEmpty() }
        binding.chart.setData(shown, from, now)
        binding.chart.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE
        binding.chartEmpty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun addRow(card: ViewGroup, title: String, value: String) {
        val row = layoutInflater.inflate(R.layout.item_history_row, card, false)
        row.findViewById<TextView>(R.id.rowTitle).text = title
        row.findViewById<TextView>(R.id.rowValue).text = value
        card.addView(row)
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setMessage(R.string.history_clear_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.history_clear) { _, _ ->
                val store = SyncHistory.store(this)
                SyncHistory.io.execute {
                    store.clear()
                    reload()
                }
            }
            .show()
    }

    private companion object {
        const val KEY_RANGE = "range"
        const val HOUR_MS = 3_600_000L
    }
}
