package vn.timing.saleclock

import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SeslSeekBar
import androidx.core.content.ContextCompat
import androidx.picker3.app.SeslColorPickerDialog
import vn.timing.saleclock.databinding.ActivityMainBinding
import vn.timing.saleclock.settings.SettingsRepository
import vn.timing.saleclock.time.NtpClient
import vn.timing.saleclock.time.TimeRepository
import vn.timing.saleclock.view.CountdownBarView

/**
 * Main screen: clock card + "minimize" (PiP) button. Everything else lives in
 * the navigation drawer: NTP server picker, benchmark, countdown window size
 * and the three configurable colors.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val drawer: android.view.View get() = binding.drawerContent
    private val drawerServerSpinner: android.widget.Spinner get() = drawer.findViewById(R.id.serverSpinner)
    private val drawerBenchmarkButton: android.widget.Button get() = drawer.findViewById(R.id.benchmarkButton)
    private val drawerBenchmarkResult: android.widget.TextView get() = drawer.findViewById(R.id.benchmarkResult)
    private val drawerCountdownSwitch: androidx.appcompat.widget.SeslSwitchBar get() = drawer.findViewById(R.id.countdownSwitch)
    private val drawerWindowSeek: androidx.appcompat.widget.SeslSeekBar get() = drawer.findViewById(R.id.windowSeek)
    private val drawerWindowValue: android.widget.TextView get() = drawer.findViewById(R.id.windowValue)
    private val drawerTimeColorButton: android.widget.Button get() = drawer.findViewById(R.id.timeColorButton)
    private val drawerSecondColorButton: android.widget.Button get() = drawer.findViewById(R.id.secondColorButton)
    private val drawerBarColorButton: android.widget.Button get() = drawer.findViewById(R.id.barColorButton)
    private val drawerSyncStatus: android.widget.TextView get() = drawer.findViewById(R.id.syncStatus)

    private val handler = Handler(Looper.getMainLooper())
    private var resyncRunner: Runnable? = null
    private lateinit var serverNames: Array<String>
    private lateinit var serverValues: Array<String>

    private val NTP_SERVERS = NtpClient.servers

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

    private val repoListener = { runOnUiThread { renderSyncState() } }
    private val settingsListener = { runOnUiThread { onSettingsChanged() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        TimeRepository.addListener(repoListener)
        SettingsRepository.init(applicationContext)
        SettingsRepository.addListener(settingsListener)
        settings = SettingsRepository.load()
        TimeRepository.setPreferredServer(
            SettingsRepository.loadPreferredServer()
        )
        // Re-apply persisted night mode — setDefaultNightMode is process state,
        // lost on every restart otherwise (Sudoku/Common-Utils pattern).
        SettingsRepository.loadDarkMode()?.let { SettingsRepository.setDarkMode(it) }
            ?: androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            )

        setupToolbar()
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

        renderSyncState()
    }

    private fun setupToolbar() {
        // DrawerLayout supplies its own hamburger navigation button; keep the
        // action bar out of the way so the icon stays tappable.
        binding.toolbar.setNavigationButtonOnClickListener {
            binding.toolbar.open()
        }
        setupOverflowMenu()
    }

    /** 3-dot button pinned to the toolbar's right edge (My Files style). */
    private fun setupOverflowMenu() {
        binding.toolbar.post {
            try {
                val appbar = window.decorView as android.view.ViewGroup
                val more = androidx.appcompat.widget.AppCompatImageButton(this).apply {
                    setBackgroundResource(android.R.color.transparent)
                    setImageResource(R.drawable.ic_more_vert)
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                    contentDescription = getString(R.string.settings_title)
                }
                val statusH = resources.displayMetrics.let {
                    val id = resources.getIdentifier("status_bar_height", "dimen", "android")
                    if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
                }
                appbar.addView(
                    more,
                    android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.END
                    ).apply { topMargin = statusH + dp(2) }
                )
                android.util.Log.d("MoreMenu", "added to decor")
                more.setOnClickListener { anchor ->
                    androidx.appcompat.widget.PopupMenu(this, anchor).apply {
                        inflate(R.menu.menu_main)
                        setOnMenuItemClickListener { item ->
                            when (item.itemId) {
                                R.id.menuitem_dark_follow_system -> {
                                    SettingsRepository.setDarkMode(null); true
                                }
                                R.id.menuitem_dark_on -> {
                                    SettingsRepository.setDarkMode(true); true
                                }
                                R.id.menuitem_dark_off -> {
                                    SettingsRepository.setDarkMode(false); true
                                }
                                R.id.menuitem_settings -> {
                                    binding.toolbar.open(); true
                                }
                                else -> false
                            }
                        }
                        show()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("MoreMenu", "setup failed", e)
            }
        }
    }

    private fun setupDrawer() {

        // NTP server picker
        serverNames = arrayOf(
            getString(R.string.server_auto),
            getString(R.string.server_cloudflare),
            getString(R.string.server_google),
            getString(R.string.server_pool),
        )
        serverValues = arrayOf(SettingsRepository.SERVER_AUTO) + NTP_SERVERS

        drawerServerSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, serverNames
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        drawerServerSpinner.setSelection(
            serverValues.indexOf(TimeRepository.preferredServer ?: SettingsRepository.SERVER_AUTO)
        )
        drawerServerSpinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    val value = serverValues[pos]
                    val current = TimeRepository.preferredServer
                        ?: SettingsRepository.SERVER_AUTO
                    if (value != current) {
                        SettingsRepository.setPreferredServer(value)
                        TimeRepository.setPreferredServer(
                            if (value == SettingsRepository.SERVER_AUTO) null else value
                        )
                        if (TimeRepository.timeSource == "ntp") launchNtpSync()
                    }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }

        drawerBenchmarkButton.setOnClickListener { launchBenchmark() }

        // Countdown switch + window seek
        drawerCountdownSwitch.addOnSwitchChangeListener(
            object : androidx.appcompat.widget.SeslSwitchBar.OnSwitchChangeListener {
                override fun onSwitchChanged(
                    switchView: androidx.appcompat.widget.SwitchCompat, isChecked: Boolean
                ) {
                    SettingsRepository.setCountdownEnabled(isChecked)
                }
            }
        )
        drawerCountdownSwitch.setChecked(settings.countdownEnabled)

        drawerWindowSeek.max = SettingsRepository.MAX_WINDOW - 1 // min 1s
        drawerWindowSeek.progress = settings.countdownWindowSeconds - 1
        drawerWindowSeek.setOnSeekBarChangeListener(
            object : SeslSeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeslSeekBar, progress: Int, fromUser: Boolean
                ) {
                    if (fromUser) {
                        val seconds = progress + 1
                        drawerWindowValue.text =
                            getString(R.string.countdown_window_value, seconds)
                        SettingsRepository.setCountdownWindow(seconds)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeslSeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeslSeekBar) {}
            }
        )
        drawerWindowValue.text = getString(
            R.string.countdown_window_value, settings.countdownWindowSeconds
        )

        // Colors
        drawerTimeColorButton.setOnClickListener {
            showColorPicker(
                settings.timeColor,
                SettingsRepository::setTimeColor,
                drawerTimeColorButton
            )
        }
        drawerSecondColorButton.setOnClickListener {
            showColorPicker(
                settings.countdownSecondColor,
                SettingsRepository::setSecondColor,
                drawerSecondColorButton
            )
        }
        drawerBarColorButton.setOnClickListener {
            showColorPicker(
                settings.countdownBarColor,
                SettingsRepository::setBarColor,
                drawerBarColorButton
            )
        }
    }

    private fun showColorPicker(
        current: Int,
        setter: (Int) -> Unit,
        button: android.widget.Button,
    ) {
        val initial = if (current == SettingsRepository.COLOR_DEFAULT)
            ContextCompat.getColor(this, R.color.ms_accent) else current
        val listener = SeslColorPickerDialog.OnColorSetListener { color ->
            setter(color)
            updateColorButtonLabel(button, color)
        }
        val dialog = SeslColorPickerDialog(
            this, listener, initial, intArrayOf(), false
        ).apply {
            setNewColor(initial)
            show()
        }
    }

    private fun updateColorButtonLabel(button: android.widget.Button, color: Int) {
        // Visual feedback: tint the button text with the chosen color.
        button.setTextColor(
            if (color == SettingsRepository.COLOR_DEFAULT)
                ContextCompat.getColor(this, android.R.color.primary_text_dark)
            else color
        )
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

    private fun launchBenchmark() {
        drawerBenchmarkButton.isEnabled = false
        drawerBenchmarkResult.text = getString(R.string.benchmark_running)
        Thread {
            val stats = TimeRepository.benchmarkBlocking()
            runOnUiThread {
                drawerBenchmarkButton.isEnabled = true
                drawerBenchmarkResult.text = if (stats.isEmpty()) {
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
        drawerSyncStatus.text = text
        if (TimeRepository.lastSyncResult is TimeRepository.SyncState.Failed) {
            TimeRepository.timeSource = "system"
        }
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
        binding.toolbar.close()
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
        TimeRepository.removeListener(repoListener)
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
                    ContextCompat.getColor(this, R.color.ms_accent)
                ),
                hms.length + 1, text.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            // During the countdown window the running second turns green/custom.
            if (inWindow) {
                val secondColor = if (settings.countdownSecondColor !=
                    SettingsRepository.COLOR_DEFAULT
                ) settings.countdownSecondColor
                else ContextCompat.getColor(this, R.color.countdown_green)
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
                else ContextCompat.getColor(this, R.color.countdown_green)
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
