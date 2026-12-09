package com.mcpengu1.countdownclocksale.settings

import android.content.Context
import android.content.SharedPreferences
import com.mcpengu1.countdownclocksale.time.ClockFormat
import com.mcpengu1.countdownclocksale.time.TimeRepository
import java.util.concurrent.CopyOnWriteArrayList

/**
 * User-configurable appearance and countdown settings, persisted in prefs.
 *
 * Colors: 0 = "follow system/palette default", anything else is an ARGB int.
 */
data class ClockSettings(
    val timeColor: Int,
    /** HH / MM / SS digits; COLOR_DEFAULT = same as [timeColor]. */
    val hourColor: Int,
    val minuteColor: Int,
    val secondsColor: Int,
    /** Tenths/millis digits; COLOR_DEFAULT = same as [timeColor]. */
    val fractionColor: Int,
    val countdownSecondColor: Int,
    val countdownBarColor: Int,
    val countdownWindowSeconds: Int,
    val countdownEnabled: Boolean,
    /** ClockFormat.SECONDS / TENTHS / MILLIS. */
    val fractionDigits: Int,
    /** The ± error / sync age line under the clock. */
    val showAccuracy: Boolean,
    /** The card flashes at :00. */
    val flashAtZero: Boolean,
    /** The :00 flash; COLOR_DEFAULT = same as the countdown bar. */
    val flashColor: Int,
    /** Second of the minute (0..59) the periodic NTP resync runs at. */
    val resyncSecond: Int,
)

object SettingsRepository {

    private const val PREFS_NAME = "sale_clock_prefs"

    /** SharedPreferences file backing both the app and the settings fragment. */
    val PREFS_NAME_PUBLIC = PREFS_NAME

    // Keys below are written by PreferenceFragmentCompat itself (the fragment
    // persists straight into this file), so they must match preferences.xml.
    private const val KEY_TIME_COLOR = "timeColor"
    private const val KEY_HOUR_COLOR = "hourColor"
    private const val KEY_MINUTE_COLOR = "minuteColor"
    private const val KEY_SECONDS_COLOR = "secondsColor"
    private const val KEY_FRACTION_COLOR = "fractionColor"
    private const val KEY_SECOND_COLOR = "secondColor"
    private const val KEY_BAR_COLOR = "barColor"
    private const val KEY_FLASH_COLOR = "flashColor"
    private const val KEY_WINDOW = "countdownWindow"
    private const val KEY_COUNTDOWN_ENABLED = "countdownEnabled"
    private const val KEY_FRACTION_DIGITS = "clockFractionDigits"
    private const val KEY_SHOW_ACCURACY = "showAccuracy"
    private const val KEY_FLASH_AT_ZERO = "flashAtZero"
    private const val KEY_RESYNC_SECOND = "resyncSecond"

    // Pre-preference-fragment keys; migrated once in load().
    private const val LEGACY_KEY_TIME_COLOR = "time_color"
    private const val LEGACY_KEY_SECOND_COLOR = "countdown_second_color"
    private const val LEGACY_KEY_BAR_COLOR = "countdown_bar_color"
    private const val LEGACY_KEY_WINDOW = "countdown_window"
    private const val LEGACY_KEY_COUNTDOWN_ENABLED = "countdown_enabled"
    private const val LEGACY_KEY_SHOW_MS = "show_milliseconds"

    /** Written by the "useNtp" SwitchPreferenceCompat in preferences.xml. */
    const val KEY_USE_NTP = "useNtp"

    // Before the fix, opening Settings made ColorPickerPreference persist its
    // XML default (#FF8800 time color) — undo that once on upgrade.
    private const val KEY_COLOR_FIX_DONE = "colorDefaultsFixed"
    private const val BOGUS_TIME_COLOR = 0xFFFF8800.toInt()
    private const val BOGUS_GREEN = 0xFF17A34A.toInt()

    const val KEY_PREFERRED_SERVER = "preferred_ntp_server"
    const val SERVER_AUTO = "auto"
    /** Preferred-server value meaning "use [loadCustomServer]". */
    const val SERVER_CUSTOM = "custom"
    private const val KEY_CUSTOM_SERVER = "custom_ntp_server"

    const val DEFAULT_WINDOW = 3
    const val MAX_WINDOW = 10

    /** Semantic "no custom color" marker. */
    const val COLOR_DEFAULT = 0

    private var prefs: SharedPreferences? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun init(context: Context) {
        init(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    }

    /** Also the unit-test entry point (in-memory SharedPreferences). */
    fun init(preferences: SharedPreferences) {
        prefs = preferences
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun changed() {
        listeners.forEach { it() }
    }

    private fun fixColorDefaults(p: SharedPreferences) {
        if (p.getBoolean(KEY_COLOR_FIX_DONE, false)) return
        val editor = p.edit()
        if (p.getInt(KEY_TIME_COLOR, COLOR_DEFAULT) == BOGUS_TIME_COLOR) {
            editor.putInt(KEY_TIME_COLOR, COLOR_DEFAULT)
        }
        for (key in arrayOf(KEY_SECOND_COLOR, KEY_BAR_COLOR)) {
            if (p.getInt(key, COLOR_DEFAULT) == BOGUS_GREEN) editor.putInt(key, COLOR_DEFAULT)
        }
        editor.putBoolean(KEY_COLOR_FIX_DONE, true).apply()
    }

    /** One-shot rename of pre-preference-fragment keys to preferences.xml keys. */
    private fun migrateLegacyKeys(p: SharedPreferences) {
        if (!p.contains(LEGACY_KEY_TIME_COLOR) &&
            !p.contains(LEGACY_KEY_SECOND_COLOR) &&
            !p.contains(LEGACY_KEY_BAR_COLOR) &&
            !p.contains(LEGACY_KEY_WINDOW) &&
            !p.contains(LEGACY_KEY_COUNTDOWN_ENABLED) &&
            !p.contains(LEGACY_KEY_SHOW_MS)
        ) return
        val editor = p.edit()
        if (p.contains(LEGACY_KEY_TIME_COLOR)) {
            editor.putInt(KEY_TIME_COLOR, p.getInt(LEGACY_KEY_TIME_COLOR, COLOR_DEFAULT))
                .remove(LEGACY_KEY_TIME_COLOR)
        }
        if (p.contains(LEGACY_KEY_SECOND_COLOR)) {
            editor.putInt(KEY_SECOND_COLOR, p.getInt(LEGACY_KEY_SECOND_COLOR, COLOR_DEFAULT))
                .remove(LEGACY_KEY_SECOND_COLOR)
        }
        if (p.contains(LEGACY_KEY_BAR_COLOR)) {
            editor.putInt(KEY_BAR_COLOR, p.getInt(LEGACY_KEY_BAR_COLOR, COLOR_DEFAULT))
                .remove(LEGACY_KEY_BAR_COLOR)
        }
        if (p.contains(LEGACY_KEY_WINDOW)) {
            editor.putInt(KEY_WINDOW, p.getInt(LEGACY_KEY_WINDOW, DEFAULT_WINDOW))
                .remove(LEGACY_KEY_WINDOW)
        }
        if (p.contains(LEGACY_KEY_COUNTDOWN_ENABLED)) {
            editor.putBoolean(
                KEY_COUNTDOWN_ENABLED,
                p.getBoolean(LEGACY_KEY_COUNTDOWN_ENABLED, true)
            ).remove(LEGACY_KEY_COUNTDOWN_ENABLED)
        }
        if (p.contains(LEGACY_KEY_SHOW_MS)) {
            editor.putInt(
                KEY_FRACTION_DIGITS,
                if (p.getBoolean(LEGACY_KEY_SHOW_MS, true)) ClockFormat.MILLIS
                else ClockFormat.SECONDS
            ).remove(LEGACY_KEY_SHOW_MS)
        }
        editor.apply()
    }

    fun load(): ClockSettings {
        val p = prefs ?: return defaults()
        migrateLegacyKeys(p)
        fixColorDefaults(p)
        return ClockSettings(
            timeColor = p.getInt(KEY_TIME_COLOR, COLOR_DEFAULT),
            hourColor = p.getInt(KEY_HOUR_COLOR, COLOR_DEFAULT),
            minuteColor = p.getInt(KEY_MINUTE_COLOR, COLOR_DEFAULT),
            secondsColor = p.getInt(KEY_SECONDS_COLOR, COLOR_DEFAULT),
            fractionColor = p.getInt(KEY_FRACTION_COLOR, COLOR_DEFAULT),
            countdownSecondColor = p.getInt(KEY_SECOND_COLOR, COLOR_DEFAULT),
            countdownBarColor = p.getInt(KEY_BAR_COLOR, COLOR_DEFAULT),
            countdownWindowSeconds = p.getInt(KEY_WINDOW, DEFAULT_WINDOW)
                .coerceIn(1, MAX_WINDOW),
            countdownEnabled = p.getBoolean(KEY_COUNTDOWN_ENABLED, true),
            fractionDigits = ClockFormat.sanitize(
                p.getInt(KEY_FRACTION_DIGITS, ClockFormat.MILLIS)
            ),
            showAccuracy = p.getBoolean(KEY_SHOW_ACCURACY, true),
            flashAtZero = p.getBoolean(KEY_FLASH_AT_ZERO, true),
            flashColor = p.getInt(KEY_FLASH_COLOR, COLOR_DEFAULT),
            resyncSecond = p.getInt(KEY_RESYNC_SECOND, TimeRepository.DEFAULT_RESYNC_SECOND)
                .coerceIn(0, 59),
        )
    }

    fun setTimeColor(color: Int) {
        prefs?.edit()?.putInt(KEY_TIME_COLOR, color)?.apply()
        changed()
    }

    fun setHourColor(color: Int) {
        prefs?.edit()?.putInt(KEY_HOUR_COLOR, color)?.apply()
        changed()
    }

    fun setMinuteColor(color: Int) {
        prefs?.edit()?.putInt(KEY_MINUTE_COLOR, color)?.apply()
        changed()
    }

    fun setSecondsColor(color: Int) {
        prefs?.edit()?.putInt(KEY_SECONDS_COLOR, color)?.apply()
        changed()
    }

    fun setFractionColor(color: Int) {
        prefs?.edit()?.putInt(KEY_FRACTION_COLOR, color)?.apply()
        changed()
    }

    fun setSecondColor(color: Int) {
        prefs?.edit()?.putInt(KEY_SECOND_COLOR, color)?.apply()
        changed()
    }

    fun setBarColor(color: Int) {
        prefs?.edit()?.putInt(KEY_BAR_COLOR, color)?.apply()
        changed()
    }

    fun setFlashColor(color: Int) {
        prefs?.edit()?.putInt(KEY_FLASH_COLOR, color)?.apply()
        changed()
    }

    fun setCountdownWindow(seconds: Int) {
        prefs?.edit()?.putInt(KEY_WINDOW, seconds.coerceIn(1, MAX_WINDOW))?.apply()
        changed()
    }

    fun setCountdownEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_COUNTDOWN_ENABLED, enabled)?.apply()
        changed()
    }

    fun setFractionDigits(digits: Int) {
        prefs?.edit()?.putInt(KEY_FRACTION_DIGITS, ClockFormat.sanitize(digits))?.apply()
        changed()
    }

    fun setShowAccuracy(show: Boolean) {
        prefs?.edit()?.putBoolean(KEY_SHOW_ACCURACY, show)?.apply()
        changed()
    }

    fun setFlashAtZero(flash: Boolean) {
        prefs?.edit()?.putBoolean(KEY_FLASH_AT_ZERO, flash)?.apply()
        changed()
    }

    fun setResyncSecond(second: Int) {
        prefs?.edit()?.putInt(KEY_RESYNC_SECOND, second.coerceIn(0, 59))?.apply()
        changed()
    }

    fun loadUseNtp(): Boolean = prefs?.getBoolean(KEY_USE_NTP, true) ?: true

    fun setUseNtp(useNtp: Boolean) {
        prefs?.edit()?.putBoolean(KEY_USE_NTP, useNtp)?.apply()
        changed()
    }

    fun setPreferredServer(server: String) {
        prefs?.edit()?.putString(KEY_PREFERRED_SERVER, server)?.apply()
        changed()
    }

    /** Raw choice: SERVER_AUTO, SERVER_CUSTOM or a built-in host. */
    fun loadServerChoice(): String =
        prefs?.getString(KEY_PREFERRED_SERVER, SERVER_AUTO) ?: SERVER_AUTO

    /** Host to pin, or null for auto (also when "custom" has no host yet). */
    fun loadPreferredServer(): String? = when (val saved = loadServerChoice()) {
        SERVER_AUTO -> null
        SERVER_CUSTOM -> loadCustomServer()
        else -> saved
    }

    fun loadCustomServer(): String? =
        prefs?.getString(KEY_CUSTOM_SERVER, null)?.takeIf { it.isNotEmpty() }

    /** @param host an already-normalized host, or null to clear it. */
    fun setCustomServer(host: String?) {
        prefs?.edit()?.putString(KEY_CUSTOM_SERVER, host.orEmpty())?.apply()
        changed()
    }

    // Dark mode, Sudoku/Common-Utils scheme: the autoDarkMode switch overrides
    // the darkMode radio ("0" light / "1" dark). PreferenceFragmentCompat writes
    // these keys itself, so they must stay in sync with preferences_design.xml.
    const val KEY_DARK_MODE = "darkMode"
    const val KEY_AUTO_DARK_MODE = "autoDarkMode"
    private const val LEGACY_KEY_DARK_MODE = "dark_mode"
    private const val LEGACY_DARK_FOLLOW_SYSTEM = "system"
    private const val LEGACY_DARK_ON = "on"
    private const val LEGACY_DARK_OFF = "off"

    /** null = follow system (Sudoku app's autoDarkMode behavior). */
    fun loadDarkMode(): Boolean? {
        val p = prefs ?: return null
        migrateLegacyDarkMode(p)
        return if (p.getBoolean(KEY_AUTO_DARK_MODE, true)) null
        else p.getString(KEY_DARK_MODE, "0") == "1"
    }

    fun setDarkMode(mode: Boolean?) {
        prefs?.edit()
            ?.putBoolean(KEY_AUTO_DARK_MODE, mode == null)
            ?.putString(KEY_DARK_MODE, if (mode == true) "1" else "0")
            ?.apply()
        // Same mechanism as Lemkinator/Sudoku via Common-Utils applyDarkMode().
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                true -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                false -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
                null -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    private fun migrateLegacyDarkMode(p: SharedPreferences) {
        if (p.contains(KEY_AUTO_DARK_MODE)) return
        when (p.getString(LEGACY_KEY_DARK_MODE, LEGACY_DARK_FOLLOW_SYSTEM)) {
            LEGACY_DARK_ON -> p.edit()
                .putBoolean(KEY_AUTO_DARK_MODE, false)
                .putString(KEY_DARK_MODE, "1")
                .apply()
            LEGACY_DARK_OFF -> p.edit()
                .putBoolean(KEY_AUTO_DARK_MODE, false)
                .putString(KEY_DARK_MODE, "0")
                .apply()
            else -> p.edit().putBoolean(KEY_AUTO_DARK_MODE, true).apply()
        }
        p.edit().remove(LEGACY_KEY_DARK_MODE).apply()
    }

    private fun defaults() = ClockSettings(
        COLOR_DEFAULT, COLOR_DEFAULT, COLOR_DEFAULT, COLOR_DEFAULT,
        COLOR_DEFAULT, COLOR_DEFAULT, COLOR_DEFAULT,
        DEFAULT_WINDOW, true, ClockFormat.MILLIS, true, true, COLOR_DEFAULT,
        TimeRepository.DEFAULT_RESYNC_SECOND,
    )
}
