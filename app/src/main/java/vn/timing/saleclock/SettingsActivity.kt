package vn.timing.saleclock

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.DropDownPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import dev.oneuiproject.oneui.ktx.onNewValue
import dev.oneuiproject.oneui.ktx.onNewValueUnsafe
import dev.oneuiproject.oneui.ktx.setSeekBarChangeListeners
import dev.oneuiproject.oneui.preference.ColorPickerPreference
import dev.oneuiproject.oneui.preference.HorizontalRadioPreference
import dev.oneuiproject.oneui.preference.SeekBarPreferencePro
import vn.timing.saleclock.databinding.ActivitySettingsBinding
import vn.timing.saleclock.settings.SettingsRepository
import vn.timing.saleclock.time.NtpClient
import vn.timing.saleclock.time.TimeRepository

/**
 * Fullscreen settings screen (Sudoku/Common-Utils architecture): a thin
 * AppCompatActivity hosting a [PreferenceFragmentCompat] built from
 * preferences_design.xml (verbatim Common-Utils design section) plus the
 * app's own countdown/color preferences, all persisted in sale_clock_prefs.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsRepository.init(applicationContext)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbarLayout.setTitle(getString(R.string.settings_title))
        // OneUI back affordance in the toolbar corner; handles onBackPressed.
        binding.toolbarLayout.showNavigationButtonAsBack = true

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(binding.settingsContainer.id, SettingsFragment())
                .commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {

        private val repoListener = { requireActivity().runOnUiThread { renderSyncState() } }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            preferenceManager.sharedPreferencesName = SettingsRepository.PREFS_NAME_PUBLIC
            setPreferencesFromResource(R.xml.preferences, rootKey)
            initDarkMode()
            initNtpPreferences()
            initCountdownPreferences()
            initColorPreferences()
        }

        override fun onResume() {
            super.onResume()
            TimeRepository.addListener(repoListener)
            renderSyncState()
        }

        override fun onPause() {
            TimeRepository.removeListener(repoListener)
            super.onPause()
        }
        /** Verbatim semantics of Common-Utils PreferenceUtils.initDarkMode(). */
        private fun initDarkMode() {
            val darkModePref =
                findPreference<HorizontalRadioPreference>(SettingsRepository.KEY_DARK_MODE)
                    ?: return
            val autoDarkModePref =
                findPreference<SwitchPreferenceCompat>(SettingsRepository.KEY_AUTO_DARK_MODE)
                    ?: return
            darkModePref.isEnabled = !autoDarkModePref.isChecked
            if (autoDarkModePref.isChecked) {
                darkModePref.value =
                    if (resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                    ) "1" else "0"
            }
            autoDarkModePref.onNewValue { followSystem ->
                darkModePref.isEnabled = !followSystem
                if (followSystem) {
                    darkModePref.value =
                        if (resources.configuration.uiMode and
                            android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                            android.content.res.Configuration.UI_MODE_NIGHT_YES
                        ) "1" else "0"
                }
                SettingsRepository.setDarkMode(
                    when {
                        followSystem -> null
                        darkModePref.value == "1" -> true
                        else -> false
                    }
                )
            }
            darkModePref.onNewValueUnsafe<String> { newValue ->
                // HorizontalRadioPreference.value's setter never invokes
                // onPreferenceChangeListener (Common-Utils comment).
                if (!autoDarkModePref.isChecked) {
                    SettingsRepository.setDarkMode(newValue == "1")
                }
            }
        }

        private fun initNtpPreferences() {
            val serverNames = arrayOf(
                getString(R.string.server_auto),
                getString(R.string.server_cloudflare),
                getString(R.string.server_google),
                getString(R.string.server_pool),
            )
            val serverValues =
                arrayOf(SettingsRepository.SERVER_AUTO) + NtpClient.servers

            findPreference<DropDownPreference>(KEY_SERVER)?.apply {
                entries = serverNames
                entryValues = serverValues
                value = TimeRepository.preferredServer ?: SettingsRepository.SERVER_AUTO
                onNewValueUnsafe<String> { newValue ->
                    SettingsRepository.setPreferredServer(newValue)
                    TimeRepository.setPreferredServer(
                        if (newValue == SettingsRepository.SERVER_AUTO) null else newValue
                    )
                    if (TimeRepository.timeSource == "ntp") {
                        Thread { TimeRepository.syncNowBlocking() }.start()
                    }
                }
            }

            findPreference<Preference>(KEY_BENCHMARK)?.setOnPreferenceClickListener {
                it.isEnabled = false
                it.summary = getString(R.string.benchmark_running)
                Thread {
                    val stats = TimeRepository.benchmarkBlocking()
                    requireActivity().runOnUiThread {
                        it.isEnabled = true
                        it.summary = if (stats.isEmpty()) getString(R.string.ntp_fallback)
                        else stats.joinToString("\n") { stat ->
                            getString(
                                R.string.benchmark_row,
                                stat.server.removePrefix("time.").removePrefix("pool."),
                                stat.minDelayMillis, stat.errorBoundMillis
                            )
                        }
                    }
                }.start()
                true
            }
        }

        private fun initCountdownPreferences() {
            findPreference<SwitchPreferenceCompat>(KEY_COUNTDOWN_ENABLED)?.apply {
                isChecked = SettingsRepository.load().countdownEnabled
                onNewValue { SettingsRepository.setCountdownEnabled(it) }
            }
            findPreference<SeekBarPreferencePro>(KEY_WINDOW)?.apply {
                max = SettingsRepository.MAX_WINDOW
                min = 1
                value = SettingsRepository.load().countdownWindowSeconds
                setSeekBarChangeListeners(
                    onProgress = { _, progress, fromUser ->
                        if (fromUser) SettingsRepository.setCountdownWindow(progress)
                    }
                )
            }
        }

        private fun initColorPreferences() {
            bindColorPicker(KEY_TIME_COLOR) { SettingsRepository.setTimeColor(it) }
            bindColorPicker(KEY_SECOND_COLOR) { SettingsRepository.setSecondColor(it) }
            bindColorPicker(KEY_BAR_COLOR) { SettingsRepository.setBarColor(it) }
            findPreference<Preference>(KEY_COLOR_RESET)?.setOnPreferenceClickListener {
                SettingsRepository.setTimeColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setSecondColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setBarColor(SettingsRepository.COLOR_DEFAULT)
                true
            }
        }

        private fun bindColorPicker(key: String, setter: (Int) -> Unit) {
            findPreference<ColorPickerPreference>(key)?.apply {
                setOnPreferenceChangeListener { _, newValue ->
                    setter(newValue as Int)
                    true
                }
            }
        }

        private fun renderSyncState() {
            // The NTP sync completes on a worker thread; the fragment may
            // already be detached (theme change recreates the activity).
            if (!isAdded) return
            findPreference<Preference>(KEY_SYNC_STATUS)?.let { pref ->
                pref.summary = when (val state = TimeRepository.lastSyncResult) {
                    is TimeRepository.SyncState.Syncing -> getString(R.string.ntp_syncing)
                    is TimeRepository.SyncState.Synced ->
                        getString(R.string.ntp_synced) +
                            " · " + TimeRepository.lastSyncServer +
                            " · offset " + state.offset + "ms" +
                            " · sai số ±" + state.errorBound + "ms"
                    is TimeRepository.SyncState.Failed -> getString(R.string.ntp_fallback)
                    TimeRepository.SyncState.Idle -> ""
                }
            }
        }

        companion object {
            private const val KEY_SERVER = "ntpServer"
            private const val KEY_SYNC_STATUS = "syncStatus"
            private const val KEY_BENCHMARK = "benchmark"
            private const val KEY_COUNTDOWN_ENABLED = "countdownEnabled"
            private const val KEY_WINDOW = "countdownWindow"
            private const val KEY_TIME_COLOR = "timeColor"
            private const val KEY_SECOND_COLOR = "secondColor"
            private const val KEY_BAR_COLOR = "barColor"
            private const val KEY_COLOR_RESET = "colorReset"
        }
    }
}
