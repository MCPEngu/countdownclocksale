package com.mcpengu1.countdownclocksale

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.os.LocaleListCompat
import androidx.preference.DropDownPreference
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import dev.oneuiproject.oneui.ktx.onNewValue
import dev.oneuiproject.oneui.ktx.onNewValueUnsafe
import dev.oneuiproject.oneui.preference.ColorPickerPreference
import dev.oneuiproject.oneui.preference.HorizontalRadioPreference
import dev.oneuiproject.oneui.preference.SeekBarPreferencePro
import com.mcpengu1.countdownclocksale.anim.prepareActivityTransformationFrom
import com.mcpengu1.countdownclocksale.anim.prepareActivityTransformationTo
import com.mcpengu1.countdownclocksale.anim.setCustomBackAnimation
import com.mcpengu1.countdownclocksale.anim.transformToActivity
import com.mcpengu1.countdownclocksale.databinding.ActivitySettingsBinding
import com.mcpengu1.countdownclocksale.settings.SettingsRepository
import com.mcpengu1.countdownclocksale.tile.ClockTileService
import com.mcpengu1.countdownclocksale.time.NtpClient
import com.mcpengu1.countdownclocksale.time.TimeRepository
import java.text.Collator
import java.util.Locale

/**
 * Fullscreen settings screen (Sudoku/Common-Utils architecture): a thin
 * AppCompatActivity hosting a [PreferenceFragmentCompat] built from
 * preferences_design.xml (verbatim Common-Utils design section) plus the
 * app's own countdown/color preferences, all persisted in sale_clock_prefs.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        // Also a launcher: "About app" grows out of its row. Before ...To,
        // whose findViewById installs the decor (requestFeature would throw).
        prepareActivityTransformationFrom()
        prepareActivityTransformationTo()
        super.onCreate(savedInstanceState)
        SettingsRepository.init(applicationContext)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setCustomBackAnimation(binding.root)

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

        private val repoListener = { activity?.runOnUiThread { renderSyncState() } ?: Unit }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            preferenceManager.sharedPreferencesName = SettingsRepository.PREFS_NAME_PUBLIC
            setPreferencesFromResource(R.xml.preferences, rootKey)
            initDarkMode()
            initLanguage()
            initQuickSettingsPreference()
            initNtpPreferences()
            initCountdownPreferences()
            initColorPreferences()
            initSupportPreferences()
        }

        override fun onResume() {
            super.onResume()
            TimeRepository.addListener(repoListener)
            renderSyncState()
            renderLanguage()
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

        /**
         * App language: "system" or one of R.array.app_locale_tags, each
         * named in its own language. AppCompatDelegate stores the choice
         * (LocaleManager on Android 13+, autoStoreLocales below) and
         * recreates the activities.
         */
        private fun initLanguage() {
            findPreference<DropDownPreference>(KEY_LANGUAGE)?.apply {
                // Root collation: the same order whatever language is active.
                val collator = Collator.getInstance(Locale.ROOT)
                val languages = resources.getStringArray(R.array.app_locale_tags)
                    .map { tag ->
                        val locale = Locale.forLanguageTag(tag)
                        tag to locale.getDisplayName(locale)
                            .replaceFirstChar { it.titlecase(locale) }
                    }
                    .sortedWith { a, b -> collator.compare(a.second, b.second) }
                entries = arrayOf(getString(R.string.language_system)) +
                    languages.map { it.second }
                entryValues = arrayOf(LANGUAGE_SYSTEM) + languages.map { it.first }
                onNewValueUnsafe<String> { tag ->
                    AppCompatDelegate.setApplicationLocales(
                        if (tag == LANGUAGE_SYSTEM) LocaleListCompat.getEmptyLocaleList()
                        else LocaleListCompat.forLanguageTags(tag)
                    )
                    true
                }
            }
        }

        /**
         * Shows the current app locale. Runs in onResume: the language can
         * also change from system Settings, and the non-persistent dropdown
         * would otherwise restore its stale value from saved state.
         */
        private fun renderLanguage() {
            findPreference<DropDownPreference>(KEY_LANGUAGE)?.apply {
                val current = AppCompatDelegate.getApplicationLocales()[0]
                value = current?.let { locale ->
                    matchLanguage(locale, entryValues.drop(1).map { it.toString() })
                } ?: LANGUAGE_SYSTEM
            }
        }

        /**
         * The offered tag for [locale]: exact match first (normalized, so
         * legacy iw/in equal he/id), else the first tag of its language.
         * A locale set from system Settings may carry a region we don't list.
         */
        private fun matchLanguage(locale: Locale, tags: List<String>): String? {
            val wanted = locale.toLanguageTag()
            return tags.firstOrNull { Locale.forLanguageTag(it).toLanguageTag() == wanted }
                ?: tags.firstOrNull { Locale.forLanguageTag(it).language == locale.language }
        }

        /**
         * "Add to Quick Settings": the system's add-tile prompt
         * (StatusBarManager.requestAddTileService, Android 13+; the row is
         * hidden below — plan 04). A rejection (tile already added, user
         * cancelled) just closes the prompt.
         */
        private fun initQuickSettingsPreference() {
            val pref = findPreference<Preference>(KEY_ADD_TILE) ?: return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                pref.isVisible = false
                return
            }
            pref.setOnPreferenceClickListener {
                val statusBar = requireContext()
                    .getSystemService(android.app.StatusBarManager::class.java)
                statusBar?.requestAddTileService(
                    ComponentName(requireContext(), ClockTileService::class.java),
                    getString(R.string.tile_label),
                    android.graphics.drawable.Icon.createWithResource(
                        requireContext(), R.drawable.ic_tile_clock
                    ),
                    requireContext().mainExecutor,
                ) { result ->
                    if (result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED) {
                        context?.let { ctx ->
                            Toast.makeText(ctx, R.string.add_tile_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                true
            }
        }

        private fun initNtpPreferences() {
            findPreference<SwitchPreferenceCompat>(SettingsRepository.KEY_USE_NTP)?.apply {
                isChecked = SettingsRepository.loadUseNtp()
                onNewValue { useNtp ->
                    TimeRepository.timeSource =
                        if (useNtp) TimeRepository.SOURCE_NTP else TimeRepository.SOURCE_SYSTEM
                    SettingsRepository.setUseNtp(useNtp)
                    // Back on NTP: the kept offset is as old as the switch was
                    // off. MainActivity can't tell (the source is already NTP
                    // when it hears of the change), so resync here.
                    if (useNtp) Thread { TimeRepository.syncNowBlocking() }.start()
                    renderSyncState()
                }
            }

            findPreference<DropDownPreference>(KEY_SERVER)?.apply {
                entryValues = arrayOf(SettingsRepository.SERVER_AUTO) +
                    NtpClient.servers + SettingsRepository.SERVER_CUSTOM
                value = SettingsRepository.loadServerChoice()
                onNewValueUnsafe<String> { newValue ->
                    if (newValue == SettingsRepository.SERVER_CUSTOM &&
                        SettingsRepository.loadCustomServer() == null
                    ) {
                        // Nothing to pin yet: ask for the host; saving it
                        // selects "custom" (see the custom server listener).
                        findPreference<EditTextPreference>(KEY_CUSTOM_SERVER)
                            ?.let { preferenceManager.showDialog(it) }
                        false
                    } else {
                        selectServer(newValue)
                        true
                    }
                }
            }

            findPreference<EditTextPreference>(KEY_CUSTOM_SERVER)?.apply {
                text = SettingsRepository.loadCustomServer()
                setOnBindEditTextListener { editText ->
                    editText.isSingleLine = true
                    editText.hint = getString(R.string.custom_server_hint)
                    editText.inputType = InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_URI
                    editText.setSelection(editText.text.length)
                }
                onNewValueUnsafe<String> { input ->
                    val host = NtpClient.normalizeHost(input)
                    if (input.isNotBlank() && host == null) {
                        Toast.makeText(
                            requireContext(), R.string.custom_server_invalid,
                            Toast.LENGTH_SHORT
                        ).show()
                        return@onNewValueUnsafe false
                    }
                    SettingsRepository.setCustomServer(host)
                    TimeRepository.setCustomServer(host)
                    text = host
                    when {
                        // A fresh host is what the user wants to use now.
                        host != null -> selectServer(SettingsRepository.SERVER_CUSTOM)
                        // Cleared while pinned: nothing left to pin, go auto.
                        SettingsRepository.loadServerChoice() ==
                            SettingsRepository.SERVER_CUSTOM ->
                            selectServer(SettingsRepository.SERVER_AUTO)
                        else -> renderServerEntries()
                    }
                    // text is already set (normalized); skip the raw persist.
                    false
                }
            }
            renderServerEntries()

            findPreference<SeekBarPreferencePro>(KEY_RESYNC_SECOND)?.apply {
                max = 59
                min = 0
                value = SettingsRepository.load().resyncSecond
                setValueFormatter { ":%02d".format(Locale.ROOT, it) }
                onNewValueUnsafe<Int> {
                    SettingsRepository.setResyncSecond(it)
                    renderResyncSecond(it)
                }
            }
            renderResyncSecond()

            findPreference<SwitchPreferenceCompat>(KEY_SHOW_ACCURACY)?.apply {
                isChecked = SettingsRepository.load().showAccuracy
                onNewValue { SettingsRepository.setShowAccuracy(it) }
            }

            findPreference<Preference>(KEY_BENCHMARK)?.setOnPreferenceClickListener {
                benchmarkRunning = true
                it.isEnabled = false
                it.summary = getString(R.string.benchmark_running)
                Thread {
                    val stats = TimeRepository.benchmarkBlocking()
                    activity?.runOnUiThread {
                        benchmarkRunning = false
                        if (!isAdded) return@runOnUiThread
                        it.isEnabled = TimeRepository.isNtp
                        val best = stats.firstOrNull()
                        if (best == null) {
                            it.summary = getString(R.string.ntp_fallback)
                            return@runOnUiThread
                        }
                        // Pin the winner: its min-delay sample came from
                        // several tries, so it beats auto's single shot.
                        selectServer(
                            if (best.server == TimeRepository.customServer &&
                                best.server !in NtpClient.servers
                            ) SettingsRepository.SERVER_CUSTOM
                            else best.server
                        )
                        it.summary = (
                            listOf(getString(R.string.benchmark_picked, best.server)) +
                                stats.map { stat ->
                                    getString(
                                        R.string.benchmark_row,
                                        stat.server.removePrefix("time.").removePrefix("pool."),
                                        stat.minDelayMillis, stat.errorBoundMillis
                                    )
                                }
                            ).joinToString("\n")
                    }
                }.start()
                true
            }
        }

        private var benchmarkRunning = false

        /**
         * Persists and applies a server choice (SERVER_AUTO, SERVER_CUSTOM or
         * a built-in host), shows it in the dropdown and resyncs.
         */
        private fun selectServer(choice: String) {
            SettingsRepository.setPreferredServer(choice)
            TimeRepository.setPreferredServer(SettingsRepository.loadPreferredServer())
            renderServerEntries(choice)
            // Old results name the old winner; the benchmark re-sets it after.
            findPreference<Preference>(KEY_BENCHMARK)?.summary =
                getString(R.string.benchmark_summary)
            if (TimeRepository.isNtp) {
                Thread { TimeRepository.syncNowBlocking() }.start()
            }
        }

        /** Dropdown labels; the custom entry shows its host once one is set. */
        private fun renderServerEntries(choice: String = SettingsRepository.loadServerChoice()) {
            val custom = SettingsRepository.loadCustomServer()
            findPreference<DropDownPreference>(KEY_SERVER)?.apply {
                entries = arrayOf(
                    getString(R.string.server_auto),
                    getString(R.string.server_cloudflare),
                    getString(R.string.server_google),
                    getString(R.string.server_pool),
                    custom?.let { getString(R.string.server_custom_with_host, it) }
                        ?: getString(R.string.server_custom),
                )
                // Re-set so the "%s" summary picks up a relabeled entry.
                value = choice
            }
            findPreference<EditTextPreference>(KEY_CUSTOM_SERVER)?.summary =
                custom ?: getString(R.string.custom_server_empty)
        }

        /**
         * Summary of the resync second: when it runs, or a warning (in the
         * badge's warn color) when a slow sync could still land during the
         * countdown and make the clock jump. Arguments override the stored
         * values (preference listeners run before they are persisted).
         */
        private fun renderResyncSecond(
            second: Int? = null,
            window: Int? = null,
            countdownEnabled: Boolean? = null,
        ) {
            val pref = findPreference<SeekBarPreferencePro>(KEY_RESYNC_SECOND) ?: return
            val settings = SettingsRepository.load()
            val s = second ?: settings.resyncSecond
            val w = window ?: settings.countdownWindowSeconds
            val enabled = countdownEnabled ?: settings.countdownEnabled
            pref.summary = if (TimeRepository.resyncHitsCountdown(s, w, enabled)) {
                SpannableString(getString(R.string.resync_second_warning, 60 - w)).apply {
                    setSpan(
                        ForegroundColorSpan(requireContext().getColor(R.color.badge_warn)),
                        0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
            } else {
                getString(R.string.resync_second_summary, s)
            }
        }

        private fun initCountdownPreferences() {
            findPreference<SwitchPreferenceCompat>(KEY_COUNTDOWN_ENABLED)?.apply {
                isChecked = SettingsRepository.load().countdownEnabled
                onNewValue {
                    SettingsRepository.setCountdownEnabled(it)
                    renderResyncSecond(countdownEnabled = it)
                }
            }
            findPreference<SeekBarPreferencePro>(KEY_WINDOW)?.apply {
                max = SettingsRepository.MAX_WINDOW
                min = 1
                value = SettingsRepository.load().countdownWindowSeconds
                // The +/- buttons only go through callChangeListener (the
                // seek bar's onProgressChanged sees fromUser = false), so
                // listen at the preference level to catch drags and buttons.
                onNewValueUnsafe<Int> {
                    SettingsRepository.setCountdownWindow(it)
                    renderResyncSecond(window = it)
                }
            }
            findPreference<SwitchPreferenceCompat>(KEY_FLASH_AT_ZERO)?.apply {
                isChecked = SettingsRepository.load().flashAtZero
                onNewValue { SettingsRepository.setFlashAtZero(it) }
            }
        }

        /**
         * The color pickers are android:persistent="false": ColorPickerPreference
         * persists whatever it shows on attach, which used to overwrite the
         * "0 = default" marker with a concrete color the first time Settings
         * opened. SettingsRepository stays the only writer; the pickers just
         * display the stored color, or the color the clock really uses.
         */
        private fun initColorPreferences() {
            bindColorPicker(KEY_TIME_COLOR) {
                SettingsRepository.setTimeColor(it)
                // Default hour/minute/seconds/fraction colors follow the time
                // color; keep their swatches in sync.
                showStoredColors()
            }
            bindColorPicker(KEY_HOUR_COLOR) { SettingsRepository.setHourColor(it) }
            bindColorPicker(KEY_MINUTE_COLOR) { SettingsRepository.setMinuteColor(it) }
            bindColorPicker(KEY_SECONDS_COLOR) { SettingsRepository.setSecondsColor(it) }
            bindColorPicker(KEY_FRACTION_COLOR) { SettingsRepository.setFractionColor(it) }
            bindColorPicker(KEY_SECOND_COLOR) { SettingsRepository.setSecondColor(it) }
            bindColorPicker(KEY_BAR_COLOR) {
                SettingsRepository.setBarColor(it)
                // The default flash color follows the bar color.
                showStoredColors()
            }
            bindColorPicker(KEY_FLASH_COLOR) { SettingsRepository.setFlashColor(it) }
            showStoredColors()
            findPreference<Preference>(KEY_COLOR_RESET)?.setOnPreferenceClickListener {
                SettingsRepository.setTimeColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setHourColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setMinuteColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setSecondsColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setFractionColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setSecondColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setBarColor(SettingsRepository.COLOR_DEFAULT)
                SettingsRepository.setFlashColor(SettingsRepository.COLOR_DEFAULT)
                showStoredColors()
                true
            }
        }

        /** Guards the picker listeners while the code (not the user) sets values. */
        private var showingStoredColors = false

        private fun showStoredColors() {
            val stored = SettingsRepository.load()
            val attrs = requireContext().obtainStyledAttributes(
                intArrayOf(android.R.attr.textColorPrimary)
            )
            val primaryText = attrs.getColor(0, android.graphics.Color.BLACK)
            attrs.recycle()
            val green = androidx.core.content.ContextCompat.getColor(
                requireContext(), R.color.countdown_green
            )
            showingStoredColors = true
            val timeColor = stored.timeColor.orDefault(primaryText)
            findPreference<ColorPickerPreference>(KEY_TIME_COLOR)?.value = timeColor
            findPreference<ColorPickerPreference>(KEY_HOUR_COLOR)?.value =
                stored.hourColor.orDefault(timeColor)
            findPreference<ColorPickerPreference>(KEY_MINUTE_COLOR)?.value =
                stored.minuteColor.orDefault(timeColor)
            findPreference<ColorPickerPreference>(KEY_SECONDS_COLOR)?.value =
                stored.secondsColor.orDefault(timeColor)
            findPreference<ColorPickerPreference>(KEY_FRACTION_COLOR)?.value =
                stored.fractionColor.orDefault(timeColor)
            findPreference<ColorPickerPreference>(KEY_SECOND_COLOR)?.value =
                stored.countdownSecondColor.orDefault(green)
            val barColor = stored.countdownBarColor.orDefault(green)
            findPreference<ColorPickerPreference>(KEY_BAR_COLOR)?.value = barColor
            findPreference<ColorPickerPreference>(KEY_FLASH_COLOR)?.value =
                stored.flashColor.orDefault(barColor)
            showingStoredColors = false
        }

        private fun Int.orDefault(default: Int) =
            if (this == SettingsRepository.COLOR_DEFAULT) default else this

        private fun bindColorPicker(key: String, setter: (Int) -> Unit) {
            findPreference<ColorPickerPreference>(key)?.apply {
                setOnPreferenceChangeListener { _, newValue ->
                    if (!showingStoredColors) setter(newValue as Int)
                    true
                }
            }
        }

        /**
         * "Report a bug" / "Contact": compose an email to R.string.support_email.
         * "About app" opens AboutActivity growing out of its row.
         */
        private fun initSupportPreferences() {
            val email = getString(R.string.support_email)
            findPreference<Preference>(KEY_REPORT_BUG)?.setOnPreferenceClickListener {
                sendEmail(
                    email, getString(R.string.report_bug),
                    getString(R.string.report_bug_describe) + "\n\n\n" +
                        getString(R.string.report_bug_steps) + "\n\n\n---\n" +
                        bugReportInfo()
                )
                true
            }
            findPreference<Preference>(KEY_CONTACT)?.apply {
                if (email.isNotBlank()) summary = email
                setOnPreferenceClickListener {
                    sendEmail(email, getString(R.string.contact), body = null)
                    true
                }
            }
            findPreference<Preference>(KEY_ABOUT)?.setOnPreferenceClickListener { pref ->
                requireActivity().transformToActivity(
                    rowView(pref), Intent(requireContext(), AboutActivity::class.java)
                )
                true
            }
        }

        /** The bound row of [pref], null if scrolled out (plain start then). */
        private fun rowView(pref: Preference): View? {
            val position = (listView.adapter as? PreferenceGroup.PreferencePositionCallback)
                ?.getPreferenceAdapterPosition(pref) ?: return null
            return listView.findViewHolderForAdapterPosition(position)?.itemView
        }

        private fun sendEmail(email: String, topic: String, body: String?) {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                if (email.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    getString(R.string.email_subject, getString(R.string.app_name), topic)
                )
                body?.let { putExtra(Intent.EXTRA_TEXT, it) }
            }
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(requireContext(), R.string.no_email_app, Toast.LENGTH_SHORT).show()
            }
        }

        /** Device + app state appended to bug reports (English: read by the developer). */
        private fun bugReportInfo(): String {
            val context = requireContext()
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            val time = if (TimeRepository.isNtp) {
                "NTP ${TimeRepository.lastSyncServer ?: "-"} ${TimeRepository.lastSyncResult}"
            } else {
                "system"
            }
            return getString(
                R.string.bug_report_info,
                "${pkg.versionName} (${PackageInfoCompat.getLongVersionCode(pkg)})",
                "${Build.MANUFACTURER} ${Build.MODEL}",
                "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                resources.configuration.locales[0].toLanguageTag(),
                time,
            )
        }

        private fun renderSyncState() {
            // The NTP sync completes on a worker thread; the fragment may
            // already be detached (theme change recreates the activity).
            if (!isAdded) return
            findPreference<Preference>(KEY_SYNC_STATUS)?.let { pref ->
                pref.summary = when (val state = TimeRepository.lastSyncResult) {
                    is TimeRepository.SyncState.Syncing -> getString(R.string.ntp_syncing)
                    is TimeRepository.SyncState.Synced ->
                        getString(
                            R.string.ntp_synced_detail, TimeRepository.lastSyncServer,
                            state.offset, state.errorBound
                        )
                    is TimeRepository.SyncState.Failed ->
                        if (state.keptOffset) getString(R.string.ntp_failed_kept_offset)
                        else getString(R.string.ntp_fallback)
                    TimeRepository.SyncState.Idle -> ""
                }.takeIf { TimeRepository.isNtp } ?: getString(R.string.source_system_summary)
            }
            // Server choice and benchmark only matter while the clock uses NTP.
            for (key in arrayOf(KEY_SERVER, KEY_CUSTOM_SERVER, KEY_BENCHMARK, KEY_RESYNC_SECOND)) {
                findPreference<Preference>(key)?.let { pref ->
                    // Leave the benchmark row disabled while it is running.
                    if (key != KEY_BENCHMARK || !benchmarkRunning) {
                        pref.isEnabled = TimeRepository.isNtp
                    }
                }
            }
        }

        companion object {
            private const val KEY_LANGUAGE = "appLanguage"
            private const val LANGUAGE_SYSTEM = "system"
            private const val KEY_ADD_TILE = "addTile"
            private const val KEY_SERVER = "ntpServer"
            private const val KEY_CUSTOM_SERVER = "customNtpServer"
            private const val KEY_SYNC_STATUS = "syncStatus"
            private const val KEY_BENCHMARK = "benchmark"
            private const val KEY_SHOW_ACCURACY = "showAccuracy"
            private const val KEY_RESYNC_SECOND = "resyncSecond"
            private const val KEY_COUNTDOWN_ENABLED = "countdownEnabled"
            private const val KEY_WINDOW = "countdownWindow"
            private const val KEY_FLASH_AT_ZERO = "flashAtZero"
            private const val KEY_TIME_COLOR = "timeColor"
            private const val KEY_HOUR_COLOR = "hourColor"
            private const val KEY_MINUTE_COLOR = "minuteColor"
            private const val KEY_SECONDS_COLOR = "secondsColor"
            private const val KEY_FRACTION_COLOR = "fractionColor"
            private const val KEY_SECOND_COLOR = "secondColor"
            private const val KEY_BAR_COLOR = "barColor"
            private const val KEY_FLASH_COLOR = "flashColor"
            private const val KEY_COLOR_RESET = "colorReset"
            private const val KEY_REPORT_BUG = "reportBug"
            private const val KEY_CONTACT = "contact"
            private const val KEY_ABOUT = "about"
        }
    }
}
