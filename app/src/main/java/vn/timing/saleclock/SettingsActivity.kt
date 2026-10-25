package vn.timing.saleclock

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SeslSeekBar
import androidx.core.content.ContextCompat
import androidx.picker3.app.SeslColorPickerDialog
import vn.timing.saleclock.databinding.ActivitySettingsBinding
import vn.timing.saleclock.settings.SettingsRepository
import vn.timing.saleclock.time.NtpClient
import vn.timing.saleclock.time.TimeRepository

/**
 * Fullscreen settings screen (OneUI preferences style): NTP server, countdown
 * window, colors and dark mode — reached from the drawer's "Cài đặt" entry.
 * Dark mode applies process-wide via AppCompatDelegate, so the main screen
 * picks it up on return; radios here re-check from prefs on resume.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var settings = SettingsRepository.load()

    private lateinit var serverNames: Array<String>
    private lateinit var serverValues: Array<String>

    private val repoListener = { runOnUiThread { renderSyncState() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsRepository.init(applicationContext)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbarLayout.setTitle(getString(R.string.settings_title))
        // OneUI back affordance in the toolbar corner; handles onBackPressed.
        binding.toolbarLayout.showNavigationButtonAsBack = true

        TimeRepository.addListener(repoListener)

        setupServerPicker()
        setupCountdown()
        setupColors()
        setupDarkMode()

        renderSyncState()
    }

    override fun onResume() {
        super.onResume()
        // Dark mode change may have recreated the activity; reflect stored value.
        settings = SettingsRepository.load()
        applyDarkModeState()
        renderSyncState()
    }

    override fun onDestroy() {
        TimeRepository.removeListener(repoListener)
        super.onDestroy()
    }

    private fun setupServerPicker() {
        serverNames = arrayOf(
            getString(R.string.server_auto),
            getString(R.string.server_cloudflare),
            getString(R.string.server_google),
            getString(R.string.server_pool),
        )
        serverValues = arrayOf(SettingsRepository.SERVER_AUTO) + NtpClient.servers

        binding.serverSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, serverNames
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        binding.serverSpinner.setSelection(
            serverValues.indexOf(TimeRepository.preferredServer ?: SettingsRepository.SERVER_AUTO)
        )
        binding.serverSpinner.onItemSelectedListener =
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
                        if (TimeRepository.timeSource == "ntp") {
                            Thread { TimeRepository.syncNowBlocking() }.start()
                        }
                    }
                }

                override fun onNothingSelected(p: AdapterView<*>?) {}
            }

        binding.benchmarkButton.setOnClickListener { launchBenchmark() }
    }

    private fun setupCountdown() {
        binding.countdownSwitch.addOnSwitchChangeListener(
            object : androidx.appcompat.widget.SeslSwitchBar.OnSwitchChangeListener {
                override fun onSwitchChanged(
                    switchView: androidx.appcompat.widget.SwitchCompat, isChecked: Boolean
                ) {
                    SettingsRepository.setCountdownEnabled(isChecked)
                }
            }
        )
        binding.countdownSwitch.setChecked(settings.countdownEnabled)

        binding.windowSeek.max = SettingsRepository.MAX_WINDOW - 1 // min 1s
        binding.windowSeek.progress = settings.countdownWindowSeconds - 1
        binding.windowSeek.setOnSeekBarChangeListener(
            object : SeslSeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    seekBar: SeslSeekBar, progress: Int, fromUser: Boolean
                ) {
                    if (fromUser) {
                        val seconds = progress + 1
                        binding.windowValue.text =
                            getString(R.string.countdown_window_value, seconds)
                        SettingsRepository.setCountdownWindow(seconds)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeslSeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeslSeekBar) {}
            }
        )
        binding.windowValue.text = getString(
            R.string.countdown_window_value, settings.countdownWindowSeconds
        )
    }

    private fun setupColors() {
        binding.timeColorButton.setOnClickListener {
            showColorPicker(settings.timeColor, SettingsRepository::setTimeColor)
        }
        binding.secondColorButton.setOnClickListener {
            showColorPicker(settings.countdownSecondColor, SettingsRepository::setSecondColor)
        }
        binding.barColorButton.setOnClickListener {
            showColorPicker(settings.countdownBarColor, SettingsRepository::setBarColor)
        }
        binding.resetColorsButton.setOnClickListener {
            SettingsRepository.setTimeColor(SettingsRepository.COLOR_DEFAULT)
            SettingsRepository.setSecondColor(SettingsRepository.COLOR_DEFAULT)
            SettingsRepository.setBarColor(SettingsRepository.COLOR_DEFAULT)
        }
    }

    private fun showColorPicker(current: Int, setter: (Int) -> Unit) {
        val initial = if (current == SettingsRepository.COLOR_DEFAULT)
            ContextCompat.getColor(this, R.color.ms_accent) else current
        val dialog = SeslColorPickerDialog(
            this,
            SeslColorPickerDialog.OnColorSetListener { color -> setter(color) },
            initial, intArrayOf(), false
        ).apply {
            setNewColor(initial)
            show()
        }
    }

    private fun setupDarkMode() {
        // Sudoku design-picker semantics: the "theo hệ thống" switch overrides
        // the Light/Dark radios; radios are disabled while it is on.
        binding.darkModeSystem.addOnSwitchChangeListener(
            object : androidx.appcompat.widget.SeslSwitchBar.OnSwitchChangeListener {
                override fun onSwitchChanged(
                    switchView: androidx.appcompat.widget.SwitchCompat, isChecked: Boolean
                ) {
                    SettingsRepository.setDarkMode(if (isChecked) null else false)
                    binding.darkModeOff.isChecked = true
                    setThemeOptionsEnabled(enabled = !isChecked)
                }
            }
        )
        binding.darkModeOff.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                SettingsRepository.setDarkMode(false)
                binding.darkModeSystem.setChecked(false)
                highlightThemeOption(isDark = false)
            }
        }
        binding.darkModeOn.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                SettingsRepository.setDarkMode(true)
                binding.darkModeSystem.setChecked(false)
                highlightThemeOption(isDark = true)
            }
        }
        // Whole tile is tappable, like the Sudoku preview.
        binding.lightOption.setOnClickListener { binding.darkModeOff.isChecked = true }
        binding.darkOption.setOnClickListener { binding.darkModeOn.isChecked = true }
        applyDarkModeState()
    }

    /** Reflects stored prefs into the picker without re-firing listeners. */
    private fun applyDarkModeState() {
        val darkMode = SettingsRepository.loadDarkMode()
        val followSystem = darkMode == null
        binding.darkModeSystem.setChecked(followSystem)
        if (followSystem) {
            binding.darkModeOff.isChecked = true
        } else {
            binding.darkModeOn.isChecked = darkMode == true
        }
        setThemeOptionsEnabled(enabled = !followSystem)
        highlightThemeOption(isDark = darkMode == true)
    }

    private fun setThemeOptionsEnabled(enabled: Boolean) {
        binding.darkModeOff.isEnabled = enabled
        binding.darkModeOn.isEnabled = enabled
        binding.lightOption.isEnabled = enabled
        binding.darkOption.isEnabled = enabled
        binding.lightOption.alpha = if (enabled) 1f else 0.4f
        binding.darkOption.alpha = if (enabled) 1f else 0.4f
    }

    private fun highlightThemeOption(isDark: Boolean) {
        val active = ContextCompat.getColor(this, R.color.theme_option_active)
        val inactive = ContextCompat.getColor(this, R.color.theme_option_inactive)
        binding.lightLabel.setTextColor(if (isDark) inactive else active)
        binding.darkLabel.setTextColor(if (isDark) active else inactive)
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

    private fun renderSyncState() {
        val text = when (val state = TimeRepository.lastSyncResult) {
            is TimeRepository.SyncState.Syncing -> getString(R.string.ntp_syncing)
            is TimeRepository.SyncState.Synced ->
                getString(R.string.ntp_synced) +
                    " · " + TimeRepository.lastSyncServer +
                    " · offset " + state.offset + "ms" +
                    " · sai số ±" + state.errorBound + "ms"
            is TimeRepository.SyncState.Failed -> getString(R.string.ntp_fallback)
            TimeRepository.SyncState.Idle -> ""
        }
        binding.syncStatus.text = text
    }
}
