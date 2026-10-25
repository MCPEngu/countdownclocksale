package vn.timing.saleclock

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import vn.timing.saleclock.databinding.ActivityMainBinding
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

    private var showMilliseconds = true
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

        setupToolbar()
        setupTimeSourceToggle()
        setupCountdownToggle()
        setupMinimizeButton()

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
                getString(R.string.ntp_synced) + " (offset " + state.offset + " ms)"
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
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            Toast.makeText(this, R.string.app_name, Toast.LENGTH_SHORT).show()
            return
        }
        val params = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(4, 1))
            .build()
        try {
            enterPictureInPictureMode(params)
        } catch (_: IllegalStateException) {
            Toast.makeText(this, R.string.app_name, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPip: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        // In PiP show only the clock card; full settings return on expand.
        val inPipUi = if (isInPip) View.GONE else View.VISIBLE
        binding.toolbar.visibility = inPipUi
        binding.settingsSection.visibility = inPipUi
        binding.tapToAdjust.visibility = if (isInPip) View.GONE else View.VISIBLE
        binding.countdownBarHelper.visibility =
            if (isInPip) View.GONE else View.VISIBLE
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
        val totalSeconds = now / 1000
        val millis = (now % 1000).toInt()

        val h = (totalSeconds / 3600) % 24
        val m = (totalSeconds / 60) % 60
        val s = totalSeconds % 60

        val hh = h.toString().padStart(2, '0')
        val mm = m.toString().padStart(2, '0')
        val ss = s.toString().padStart(2, '0')

        if (showMilliseconds) {
            binding.clockText.text = getString(
                R.string.clock_hms_ms, hh, mm, ss, millis / 100
            )
        } else {
            binding.clockText.text = getString(R.string.clock_hms, hh, mm, ss)
        }

        // Countdown bar: fill over the last 3 seconds of every minute.
        if (countdownEnabled) {
            val secondsIntoMinute = totalSeconds % 60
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
