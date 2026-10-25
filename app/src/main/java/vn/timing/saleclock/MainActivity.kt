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
import androidx.core.content.ContextCompat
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
            // Widest legal ratio → matches the reference floating clock card.
            .setAspectRatio(android.util.Rational(239, 100))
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
     * PiP mimics the reference floating clock: a wide card holding only the
     * clock line and the countdown bar beneath it. Everything else — toolbar,
     * helpers, settings — is hidden. Safe to call any time.
     */
    private fun applyPipUiState() {
        val inPip = isInPictureInPictureMode
        val inPipUi = if (inPip) View.GONE else View.VISIBLE
        binding.settingsSection.visibility = inPipUi
        binding.tapToAdjust.visibility = inPipUi
        binding.countdownBarHelper.visibility = inPipUi
        // The collapsing app bar draws the clipped title in PiP; hide it for
        // the bare-card look.
        binding.toolbar.appBarLayout.visibility = if (inPip) View.GONE else View.VISIBLE
        if (inPip) {
            // The user may have scrolled to settings; PiP frames the clock card.
            binding.scroll.scrollTo(0, 0)
            binding.clockCard.setPadding(
                binding.clockCard.paddingLeft, dp(10),
                binding.clockCard.paddingRight, dp(10)
            )
            // Show ms in PiP like the reference (seconds black, ms orange).
            pipSavedMilliseconds = showMilliseconds
            showMilliseconds = true
            binding.clockText.textSize = 26f
            binding.clockText.setSingleLine(true)
            binding.countdownBar.visibility = View.VISIBLE
        } else {
            showMilliseconds = pipSavedMilliseconds
            binding.clockText.textSize = 44f
            binding.clockText.setSingleLine(false)
            binding.clockCard.setPadding(
                binding.clockCard.paddingLeft, dp(24),
                binding.clockCard.paddingRight, dp(24)
            )
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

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
            val hms = "$hh:$mm:$ss"
            val text = android.text.SpannableString("$hms.${millis.toString().padStart(3, '0')}")
            text.setSpan(
                android.text.style.ForegroundColorSpan(
                    ContextCompat.getColor(this, R.color.ms_accent)
                ),
                hms.length + 1, text.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            // During the countdown window the running second turns green.
            if (countdownEnabled && cal.get(java.util.Calendar.SECOND) >= 57) {
                text.setSpan(
                    android.text.style.ForegroundColorSpan(0xFF17A34A.toInt()),
                    hms.length - 2, hms.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            binding.clockText.text = text
        } else {
            binding.clockText.text = getString(R.string.clock_hms, hh, mm, ss)
        }

        // Countdown sweep: 3 → 0 across the last three seconds of the minute.
        if (countdownEnabled) {
            val secondsIntoMinute = cal.get(java.util.Calendar.SECOND)
            val countdownWindow = 3
            if (secondsIntoMinute >= 60 - countdownWindow) {
                val elapsed = secondsIntoMinute - (60 - countdownWindow)
                val fraction = (elapsed + millis / 1000f) / countdownWindow
                binding.countdownBar.fraction = fraction
                binding.countdownBar.visibility = View.VISIBLE
            } else {
                binding.countdownBar.fraction = 0f
                // In PiP the bar is part of the card (like the reference);
                // on the main screen it only appears during the countdown.
                binding.countdownBar.visibility =
                    if (isInPictureInPictureMode) View.VISIBLE else View.INVISIBLE
            }
        } else if (isInPictureInPictureMode) {
            binding.countdownBar.visibility = View.VISIBLE
        }
    }
}
