package vn.timing.saleclock.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * User-configurable appearance and countdown settings, persisted in prefs.
 *
 * Colors: 0 = "follow system/palette default", anything else is an ARGB int.
 */
data class ClockSettings(
    val timeColor: Int,
    val countdownSecondColor: Int,
    val countdownBarColor: Int,
    val countdownWindowSeconds: Int,
    val countdownEnabled: Boolean,
    val showMilliseconds: Boolean,
)

object SettingsRepository {

    private const val PREFS_NAME = "sale_clock_prefs"

    /** SharedPreferences file backing both the app and the settings fragment. */
    val PREFS_NAME_PUBLIC = PREFS_NAME

    // Keys below are written by PreferenceFragmentCompat itself (the fragment
    // persists straight into this file), so they must match preferences.xml.
    private const val KEY_TIME_COLOR = "timeColor"
    private const val KEY_SECOND_COLOR = "secondColor"
    private const val KEY_BAR_COLOR = "barColor"
    private const val KEY_WINDOW = "countdownWindow"
    private const val KEY_COUNTDOWN_ENABLED = "countdownEnabled"
    private const val KEY_SHOW_MS = "show_milliseconds"

    // Pre-preference-fragment keys; migrated once in load().
    private const val LEGACY_KEY_TIME_COLOR = "time_color"
    private const val LEGACY_KEY_SECOND_COLOR = "countdown_second_color"
    private const val LEGACY_KEY_BAR_COLOR = "countdown_bar_color"
    private const val LEGACY_KEY_WINDOW = "countdown_window"
    private const val LEGACY_KEY_COUNTDOWN_ENABLED = "countdown_enabled"

    const val KEY_PREFERRED_SERVER = "preferred_ntp_server"
    const val SERVER_AUTO = "auto"

    const val DEFAULT_WINDOW = 3
    const val MAX_WINDOW = 10

    /** Semantic "no custom color" marker. */
    const val COLOR_DEFAULT = 0

    private var prefs: SharedPreferences? = null
    private val listeners = mutableListOf<() -> Unit>()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun changed() {
        listeners.toList().forEach { it() }
    }

    /** One-shot rename of pre-preference-fragment keys to preferences.xml keys. */
    private fun migrateLegacyKeys(p: SharedPreferences) {
        if (!p.contains(LEGACY_KEY_TIME_COLOR) &&
            !p.contains(LEGACY_KEY_SECOND_COLOR) &&
            !p.contains(LEGACY_KEY_BAR_COLOR) &&
            !p.contains(LEGACY_KEY_WINDOW) &&
            !p.contains(LEGACY_KEY_COUNTDOWN_ENABLED)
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
        editor.apply()
    }

    fun load(): ClockSettings {
        val p = prefs ?: return defaults()
        migrateLegacyKeys(p)
        return ClockSettings(
            timeColor = p.getInt(KEY_TIME_COLOR, COLOR_DEFAULT),
            countdownSecondColor = p.getInt(KEY_SECOND_COLOR, COLOR_DEFAULT),
            countdownBarColor = p.getInt(KEY_BAR_COLOR, COLOR_DEFAULT),
            countdownWindowSeconds = p.getInt(KEY_WINDOW, DEFAULT_WINDOW)
                .coerceIn(1, MAX_WINDOW),
            countdownEnabled = p.getBoolean(KEY_COUNTDOWN_ENABLED, true),
            showMilliseconds = p.getBoolean(KEY_SHOW_MS, true),
        )
    }

    fun setTimeColor(color: Int) {
        prefs?.edit()?.putInt(KEY_TIME_COLOR, color)?.apply()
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

    fun setCountdownWindow(seconds: Int) {
        prefs?.edit()?.putInt(KEY_WINDOW, seconds.coerceIn(1, MAX_WINDOW))?.apply()
        changed()
    }

    fun setCountdownEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_COUNTDOWN_ENABLED, enabled)?.apply()
        changed()
    }

    fun setShowMilliseconds(show: Boolean) {
        prefs?.edit()?.putBoolean(KEY_SHOW_MS, show)?.apply()
        changed()
    }

    fun setPreferredServer(server: String) {
        prefs?.edit()?.putString(KEY_PREFERRED_SERVER, server)?.apply()
        changed()
    }

    fun loadPreferredServer(): String? {
        val saved = prefs?.getString(KEY_PREFERRED_SERVER, SERVER_AUTO) ?: SERVER_AUTO
        return if (saved == SERVER_AUTO) null else saved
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
        COLOR_DEFAULT, COLOR_DEFAULT, COLOR_DEFAULT,
        DEFAULT_WINDOW, true, true,
    )
}
