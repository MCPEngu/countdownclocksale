package vn.timing.saleclock

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import vn.timing.saleclock.databinding.ActivityMainBinding
import vn.timing.saleclock.time.NtpClient
import vn.timing.saleclock.time.TimeRepository

/**
 * Main screen: big HH:mm:ss.mmm clock, time-source selector, 3s countdown bar,
 * and the button that enters picture-in-picture (the "minimized clock").
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val handler = Handler(Looper.getMainLooper())
    private var msAnimator: ValueAnimator? = null
    private var resyncRunner: Runnable? = null
    private lateinit var serverNames: Array<String>
    private lateinit var serverValues: Array<String>

    private val NTP_SERVERS = NtpClient.servers

    private var showMilliseconds = true
    private var pipSavedMilliseconds = true
    private var countdownEnabled = true

    private val ticker = object : Runnable {
        override fun run() {
            renderClock()
            // Schedule at next 50ms boundary to keep millis fresh without spinning the CPU.
            val now = System.currentTimeMillis()
            handler.postDelayed(this, 50 - (now % 50))
        }
    }

    private val repoListener = { runOnUiThread { renderSyncState() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        TimeRepository.addListener(repoListener)
        TimeRepository.init(applicationContext)

        setupToolbar()
        setupTimeSourceToggle()
        setupServerPicker()
        setupCountdownToggle()
        setupMinimizeButton()
        // Entering PiP recreates the activity (no configChanges), so the new
        // instance must apply the compact layout itself.
        applyPipUiState()

        binding.tapToAdjust.setOnClickListener {
            showMilliseconds = !showMilliseconds
            renderClock()
        }

        renderSyncState()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbar.toolbar)
        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(false)
            title = getString(R.string.clock_title)
        }
    }

    private fun setupTimeSourceToggle() {
        fun syncUi() {
            val isNtp = TimeRepository.timeSource == "ntp"
            binding.sourceNtp.isSelected = isNtp
            binding.sourceSystem.isSelected = !isNtp
            binding.sourceNtp.alpha = if (isNtp) 1f else 0.55f
            binding.sourceSystem.alpha = if (isNtp) 0.55f else 1f
        }

        binding.sourceNtp.setOnClickListener {
            TimeRepository.timeSource = "ntp"
            syncUi()
            launchNtpSync()
        }
        binding.sourceSystem.setOnClickListener {
            TimeRepository.timeSource = "system"
            syncUi()
        }
        syncUi()
    }

    private fun setupServerPicker() {
        serverNames = arrayOf(
            getString(R.string.server_auto),
            getString(R.string.server_cloudflare),
            getString(R.string.server_google),
            getString(R.string.server_pool),
        )
        // Index 0 = auto; 1..3 map to NtpClient.servers[0..2]
        serverValues = arrayOf(TimeRepository.SERVER_AUTO) + NTP_SERVERS

        binding.serverSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, serverNames
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        binding.serverSpinner.setSelection(
            serverValues.indexOf(TimeRepository.preferredServer ?: TimeRepository.SERVER_AUTO)
        )
        binding.serverSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val value = serverValues[pos]
                if (value != (TimeRepository.preferredServer ?: TimeRepository.SERVER_AUTO)) {
                    TimeRepository.setPreferredServer(value)
                    if (TimeRepository.timeSource == "ntp") launchNtpSync()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        binding.benchmarkButton.setOnClickListener { launchBenchmark() }
    }

    private fun launchBenchmark() {
        binding.benchmarkButton.isEnabled = false
        binding.benchmarkResult.text = getString(R.string.benchmark_running)
        Thread {
            val stats = TimeRepository.benchmarkBlocking()
            runOnUiThread {
                binding.benchmarkButton.isEnabled = true
                binding.benchmarkResult.text = if (stats.isEmpty()) {
                    getString(R.string.ntp_fallback)
                } else {
                    stats.joinToString("\n") { stat ->
                        getString(
                            R.string.benchmark_row,
                            stat.server.removePrefix("time.").removePrefix("pool."),
                            stat.minDelayMillis, stat.errorBoundMillis
                        )
                    }
                }
            }
        }.start()
    }

    private fun setupCountdownToggle() {
        binding.countdownSwitch.addOnSwitchChangeListener { _, isChecked ->
            countdownEnabled = isChecked
            binding.countdownBar.visibility =
                if (isChecked) View.VISIBLE else View.INVISIBLE
        }
        binding.countdownSwitch.setChecked(true)
    }

    private fun setupMinimizeButton() {
        binding.minimizeButton.setOnClickListener { enterPip() }
    }

    private fun launchNtpSync() {
        Thread {
            TimeRepository.syncNowBlocking()
        }.start()
    }

    private fun renderSyncState() {
        val text = when (val state = TimeRepository.lastSyncResult) {
            is TimeRepository.SyncState.Syncing -> getString(R.string.ntp_syncing)
            is TimeRepository.SyncState.Synced -> {
                getString(R.string.ntp_synced) +
                    " · " + TimeRepository.lastSyncServer +
                    " · offset " + state.offset + "ms" +
                    " · sai số ±" + state.errorBound + "ms"
            }
            is TimeRepository.SyncState.Failed -> getString(R.string.ntp_fallback)
            TimeRepository.SyncState.Idle -> ""
        }
        binding.syncStatus.text = text
        if (TimeRepository.lastSyncResult is TimeRepository.SyncState.Failed) {
            TimeRepository.timeSource = "system"
            binding.sourceSystem.performClick()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (countdownEnabled || showMilliseconds) {
            enterPip()
        }
    }

    private fun enterPip() {
        if (!packageManager.hasSystemFeature(
                android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            Toast.makeText(this, R.string.pip_note, Toast.LENGTH_SHORT).show()
            return
        }
        val params = android.app.PictureInPictureParams.Builder()
            // System rejects ratios outside ~0.42–2.39.
            .setAspectRatio(android.util.Rational(3, 4))
            .build()
        try {
            enterPictureInPictureMode(params)
        } catch (_: IllegalStateException) {
            Toast.makeText(this, R.string.pip_note, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPip: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        applyPipUiState()
    }

    /**
     * PiP shows only the clock card with compact HH:mm:ss; the main window
     * keeps the full settings and millisecond clock. Safe to call any time.
     * NOTE: binding.toolbar is the ToolbarLayout ROOT — never hide it here,
     * a hidden root renders as a blank white PiP window.
     */
    private fun applyPipUiState() {
        val inPip = isInPictureInPictureMode
        val inPipUi = if (inPip) View.GONE else View.VISIBLE
        binding.settingsSection.visibility = inPipUi
        binding.tapToAdjust.visibility = if (inPip) View.GONE else View.VISIBLE
        binding.countdownBarHelper.visibility = inPipUi
        if (inPip) {
            // The user may have scrolled to settings; PiP frames the clock card.
            binding.scroll.scrollTo(0, 0)
            pipSavedMilliseconds = showMilliseconds
            showMilliseconds = false
            binding.clockText.textSize = 14f
            binding.clockText.setSingleLine(true)
        } else {
            showMilliseconds = pipSavedMilliseconds
            binding.clockText.textSize = 44f
            binding.clockText.setSingleLine(false)
        }
    }

    override fun onStart() {
        super.onStart()
        handler.post(ticker)
        // Device clocks (especially virtualized ones) can slew several ms per
        // second; a minute-old offset is no longer ms-accurate. Resync forever.
        resyncRunner = object : Runnable {
            override fun run() {
                Thread {
                    TimeRepository.syncNowBlocking()
                }.start()
                handler.postDelayed(this, 60_000)
            }
        }
        resyncRunner?.run()
    }

    override fun onStop() {
        handler.removeCallbacks(ticker)
        resyncRunner?.let { handler.removeCallbacks(it) }
        super.onStop()
    }

    override fun onDestroy() {
        msAnimator?.cancel()
        TimeRepository.removeListener(repoListener)
        super.onDestroy()
    }

    private fun renderClock() {
        val now = TimeRepository.nowMillis()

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

        if (showMilliseconds) {
            binding.clockText.text = getString(
                R.string.clock_hms_ms, hh, mm, ss, millis
            )
        } else {
            binding.clockText.text = getString(R.string.clock_hms, hh, mm, ss)
        }

        // Countdown bar: fill over the last 3 seconds of every minute.
        if (countdownEnabled) {
            val secondsIntoMinute = cal.get(java.util.Calendar.SECOND)
            val countdownWindow = 3
            if (secondsIntoMinute >= 60 - countdownWindow) {
                val remaining = 60 - secondsIntoMinute - 1
                val fraction = (remaining * 1000 + (1000 - millis)).toFloat() /
                    (countdownWindow * 1000)
                binding.countdownBar.progress = (fraction * 100).toInt().coerceIn(0, 100)
                binding.countdownBar.visibility = View.VISIBLE
            } else {
                binding.countdownBar.progress = 0
                binding.countdownBar.visibility = View.INVISIBLE
            }
        }
    }
}
