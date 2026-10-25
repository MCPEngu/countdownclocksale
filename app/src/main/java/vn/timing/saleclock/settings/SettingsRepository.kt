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

    private const val KEY_TIME_COLOR = "time_color"
    private const val KEY_SECOND_COLOR = "countdown_second_color"
    private const val KEY_BAR_COLOR = "countdown_bar_color"
    private const val KEY_WINDOW = "countdown_window"
    private const val KEY_COUNTDOWN_ENABLED = "countdown_enabled"
    private const val KEY_SHOW_MS = "show_milliseconds"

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

    fun load(): ClockSettings {
        val p = prefs ?: return defaults()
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

    /** null = follow system (Sudoku app's autoDarkMode behavior). */
    fun loadDarkMode(): Boolean? {
        prefs ?: return null
        return when (prefs!!.getString(KEY_DARK_MODE, DARK_FOLLOW_SYSTEM)) {
            DARK_ON -> true
            DARK_OFF -> false
            else -> null
        }
    }

    fun setDarkMode(mode: Boolean?) {
        prefs?.edit()?.putString(
            KEY_DARK_MODE,
            when (mode) {
                true -> DARK_ON
                false -> DARK_OFF
                null -> DARK_FOLLOW_SYSTEM
            }
        )?.apply()
        // Same mechanism as Lemkinator/Sudoku via Common-Utils applyDarkMode().
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                true -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                false -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
                null -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    private const val KEY_DARK_MODE = "dark_mode"
    private const val DARK_FOLLOW_SYSTEM = "system"
    private const val DARK_ON = "on"
    private const val DARK_OFF = "off"

    private fun defaults() = ClockSettings(
        COLOR_DEFAULT, COLOR_DEFAULT, COLOR_DEFAULT,
        DEFAULT_WINDOW, true, true,
    )
}
