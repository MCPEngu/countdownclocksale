package vn.timing.saleclock

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import vn.timing.saleclock.databinding.ActivityMainBinding
import vn.timing.saleclock.settings.SettingsRepository
import vn.timing.saleclock.time.TimeRepository

/**
 * Main screen: clock card + "minimize" (PiP) button. The drawer is a simple
 * icon menu (Sudoku style); every customization lives in SettingsActivity,
 * reached from the drawer's "Cài đặt" entry.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val handler = Handler(Looper.getMainLooper())
    private var resyncRunner: Runnable? = null

    private var settings = SettingsRepository.load()
    private var pipSavedMilliseconds = true

    /** Second-of-minute the user pinned for sale hunting (null = none). */
    private var targetSecond: Int? = null

    private val ticker = object : Runnable {
        override fun run() {
            renderClock()
            // Schedule at next 50ms boundary to keep millis fresh without spinning the CPU.
            val now = System.currentTimeMillis()
            handler.postDelayed(this, 50 - (now % 50))
        }
    }

    private val settingsListener = { runOnUiThread { onSettingsChanged() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        SettingsRepository.init(applicationContext)
        SettingsRepository.addListener(settingsListener)
        settings = SettingsRepository.load()
        // Re-apply persisted night mode — setDefaultNightMode is process state,
        // lost on every restart otherwise (Sudoku/Common-Utils pattern).
        SettingsRepository.loadDarkMode()?.let { SettingsRepository.setDarkMode(it) }
            ?: androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            )

        setupDrawer()
        setupMinimizeButton()
        applyPipUiState()

        binding.tapToAdjust.setOnClickListener {
            SettingsRepository.setShowMilliseconds(!settings.showMilliseconds)
        }
        // Tap the clock itself → a OneUI-styled list popup with 00–59 seconds;
        // picking one starts a countdown anchor for that second (sale hunting).
        binding.clockText.setOnClickListener {
            showSecondsPopup()
        }

        renderClock()
    }

    /**
     * Drawer is a plain icon menu: one row ("Cài đặt") opening the fullscreen
     * settings screen. NavDrawerLayout wires the hamburger + header itself.
     */
    private fun setupDrawer() {
        binding.navigationView.setNavigationItemSelectedListener { item ->
            when (item.itemId) {
                R.id.menu_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    binding.drawerLayout.close()
                    true
                }
                else -> false
            }
        }
    }

    private fun onSettingsChanged() {
        val previousShowMs = settings.showMilliseconds
        settings = SettingsRepository.load()
        if (previousShowMs != settings.showMilliseconds) renderClock()
        applyPipUiState()
        renderClock()
    }

    private fun showSecondsPopup() {
        val labels = (0..59).map { it.toString().padStart(2, '0') }
        val currentSecond = java.util.Calendar.getInstance().get(java.util.Calendar.SECOND)

        val popup = androidx.appcompat.widget.ListPopupWindow(this)
        popup.setAdapter(
            ArrayAdapter(
                this, android.R.layout.simple_list_item_1, labels
            ).also { it.setDropDownViewResource(android.R.layout.simple_list_item_1) }
        )
        popup.width = dp(180)
        popup.horizontalOffset = dp(-40)
        popup.verticalOffset = dp(-((binding.clockText.height / 2) + 8))
        popup.anchorView = binding.clockText
        popup.isModal = true
        popup.setSelection(currentSecond)
        popup.setOnItemClickListener { _, _, position, _ ->
            targetSecond = position
            popup.dismiss()
            Toast.makeText(
                this, getString(R.string.target_second_set, position), Toast.LENGTH_SHORT
            ).show()
        }
        popup.show()
    }

    private fun setupMinimizeButton() {
        binding.minimizeButton.setOnClickListener { enterPip() }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (settings.countdownEnabled || settings.showMilliseconds) {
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
        binding.drawerLayout.close()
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
        binding.drawerLayout.appBarLayout.visibility = if (inPip) View.GONE else View.VISIBLE
        if (inPip) {
            // The user may have scrolled; PiP frames the clock card.
            binding.scroll.scrollTo(0, 0)
            binding.clockCard.setPadding(
                binding.clockCard.paddingLeft, dp(10),
                binding.clockCard.paddingRight, dp(10)
            )
            // Show ms in PiP like the reference (seconds black, ms orange).
            pipSavedMilliseconds = settings.showMilliseconds
            settings = settings.copy(showMilliseconds = true)
            binding.clockText.textSize = 26f
            binding.clockText.setSingleLine(true)
            binding.countdownBar.visibility = View.VISIBLE
        } else {
            settings = settings.copy(showMilliseconds = pipSavedMilliseconds)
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
        SettingsRepository.removeListener(settingsListener)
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
        val window = settings.countdownWindowSeconds
        val anchor = targetSecond
        val anchorSecond = anchor ?: 0
        val windowStart = (anchorSecond - window + 60) % 60
        val inWindow = settings.countdownEnabled && when (anchor) {
            null -> s >= 60 - window && s < 60
            else -> if (anchorSecond >= window - 1) s >= windowStart && s < anchorSecond
                    else s >= windowStart || s < anchorSecond
        }
        val secondsIntoWindow = when {
            !inWindow -> 0
            anchor == null -> s - (60 - window)
            else -> ((s - windowStart) + 60) % 60
        }

        if (settings.showMilliseconds) {
            val hms = "$hh:$mm:$ss"
            val text = android.text.SpannableString("$hms.${millis.toString().padStart(3, '0')}")

            // Time color (custom or default primary).
            if (settings.timeColor != SettingsRepository.COLOR_DEFAULT) {
                text.setSpan(
                    android.text.style.ForegroundColorSpan(settings.timeColor),
                    0, hms.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            text.setSpan(
                android.text.style.ForegroundColorSpan(
                    androidx.core.content.ContextCompat.getColor(this, R.color.ms_accent)
                ),
                hms.length + 1, text.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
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
        } else {
            val text = android.text.SpannableString(getString(R.string.clock_hms, hh, mm, ss))
            if (settings.timeColor != SettingsRepository.COLOR_DEFAULT) {
                text.setSpan(
                    android.text.style.ForegroundColorSpan(settings.timeColor),
                    0, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            if (inWindow) {
                val secondColor = if (settings.countdownSecondColor !=
                    SettingsRepository.COLOR_DEFAULT
                ) settings.countdownSecondColor
                else androidx.core.content.ContextCompat.getColor(this, R.color.countdown_green)
                text.setSpan(
                    android.text.style.ForegroundColorSpan(secondColor),
                    text.length - 2, text.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            binding.clockText.text = text
        }

        // Countdown sweep: N → 0 across the last N seconds before the anchor
        // (or the minute end when no anchor is pinned).
        binding.countdownBar.fillColor = settings.countdownBarColor
        if (inWindow) {
            val fraction = (secondsIntoWindow + millis / 1000f) / window
            binding.countdownBar.fraction = fraction
            binding.countdownBar.visibility = View.VISIBLE
        } else {
            binding.countdownBar.fraction = 0f
            // In PiP the bar is part of the card (like the reference);
            // on the main screen it only appears during the countdown.
            binding.countdownBar.visibility =
                if (isInPictureInPictureMode) View.VISIBLE else View.INVISIBLE
        }
    }
}
