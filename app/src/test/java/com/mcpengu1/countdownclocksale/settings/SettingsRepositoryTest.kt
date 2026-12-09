package com.mcpengu1.countdownclocksale.settings

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.mcpengu1.countdownclocksale.time.ClockFormat

class SettingsRepositoryTest {

    private lateinit var prefs: FakeSharedPreferences
    private var changes = 0
    private val listener: () -> Unit = { changes++ }

    @Before
    fun setUp() {
        prefs = FakeSharedPreferences()
        SettingsRepository.init(prefs)
        SettingsRepository.addListener(listener)
    }

    @After
    fun tearDown() = SettingsRepository.removeListener(listener)

    @Test
    fun freshInstall_hasDefaults() {
        val s = SettingsRepository.load()
        assertEquals(SettingsRepository.COLOR_DEFAULT, s.timeColor)
        assertEquals(SettingsRepository.COLOR_DEFAULT, s.hourColor)
        assertEquals(SettingsRepository.COLOR_DEFAULT, s.minuteColor)
        assertEquals(SettingsRepository.COLOR_DEFAULT, s.secondsColor)
        assertEquals(SettingsRepository.COLOR_DEFAULT, s.fractionColor)
        assertEquals(SettingsRepository.COLOR_DEFAULT, s.countdownSecondColor)
        assertEquals(SettingsRepository.COLOR_DEFAULT, s.countdownBarColor)
        assertEquals(SettingsRepository.DEFAULT_WINDOW, s.countdownWindowSeconds)
        assertTrue(s.countdownEnabled)
        assertEquals(ClockFormat.MILLIS, s.fractionDigits)
        assertTrue(s.showAccuracy)
        assertTrue("flash at :00 on by default", s.flashAtZero)
        assertTrue(SettingsRepository.loadUseNtp())
        assertNull(SettingsRepository.loadPreferredServer())
        assertNull("follow system by default", SettingsRepository.loadDarkMode())
    }

    @Test
    fun setters_persistAndNotify() {
        SettingsRepository.setTimeColor(0xFF112233.toInt())
        SettingsRepository.setHourColor(0xFFAA0000.toInt())
        SettingsRepository.setMinuteColor(0xFF00AA00.toInt())
        SettingsRepository.setSecondsColor(0xFF0000AA.toInt())
        SettingsRepository.setFractionColor(0xFFFF8800.toInt())
        SettingsRepository.setSecondColor(0xFF445566.toInt())
        SettingsRepository.setBarColor(0xFF778899.toInt())
        SettingsRepository.setCountdownWindow(7)
        SettingsRepository.setCountdownEnabled(false)
        SettingsRepository.setFractionDigits(ClockFormat.TENTHS)
        SettingsRepository.setUseNtp(false)
        SettingsRepository.setShowAccuracy(false)
        SettingsRepository.setFlashAtZero(false)
        assertEquals(13, changes)
        val s = SettingsRepository.load()
        assertEquals(0xFF112233.toInt(), s.timeColor)
        assertEquals(0xFFAA0000.toInt(), s.hourColor)
        assertEquals(0xFF00AA00.toInt(), s.minuteColor)
        assertEquals(0xFF0000AA.toInt(), s.secondsColor)
        assertEquals(0xFFFF8800.toInt(), s.fractionColor)
        assertEquals(0xFF445566.toInt(), s.countdownSecondColor)
        assertEquals(0xFF778899.toInt(), s.countdownBarColor)
        assertEquals(7, s.countdownWindowSeconds)
        assertFalse(s.countdownEnabled)
        assertFalse(s.showAccuracy)
        assertFalse(s.flashAtZero)
        assertEquals(ClockFormat.TENTHS, s.fractionDigits)
        assertFalse(SettingsRepository.loadUseNtp())
    }

    @Test
    fun countdownWindow_isClampedOnWriteAndRead() {
        SettingsRepository.setCountdownWindow(0)
        assertEquals(1, SettingsRepository.load().countdownWindowSeconds)
        SettingsRepository.setCountdownWindow(99)
        assertEquals(SettingsRepository.MAX_WINDOW, SettingsRepository.load().countdownWindowSeconds)
        // A value written straight by the seek bar preference is clamped too.
        prefs.values["countdownWindow"] = 42
        assertEquals(SettingsRepository.MAX_WINDOW, SettingsRepository.load().countdownWindowSeconds)
    }

    @Test
    fun preferredServer_autoMeansNull() {
        SettingsRepository.setPreferredServer("time.google.com")
        assertEquals("time.google.com", SettingsRepository.loadPreferredServer())
        SettingsRepository.setPreferredServer(SettingsRepository.SERVER_AUTO)
        assertNull(SettingsRepository.loadPreferredServer())
    }

    @Test
    fun customServerChoice_resolvesToStoredHost() {
        SettingsRepository.setPreferredServer(SettingsRepository.SERVER_CUSTOM)
        assertNull("custom without a host = auto", SettingsRepository.loadPreferredServer())
        SettingsRepository.setCustomServer("ntp.example.vn")
        assertEquals("ntp.example.vn", SettingsRepository.loadCustomServer())
        assertEquals("ntp.example.vn", SettingsRepository.loadPreferredServer())
        assertEquals(SettingsRepository.SERVER_CUSTOM, SettingsRepository.loadServerChoice())
        SettingsRepository.setCustomServer(null)
        assertNull(SettingsRepository.loadCustomServer())
    }

    @Test
    fun legacyKeys_areMigratedOnce() {
        prefs.values["time_color"] = 0xFF0000FF.toInt()
        prefs.values["countdown_window"] = 5
        prefs.values["countdown_enabled"] = false
        val s = SettingsRepository.load()
        assertEquals(0xFF0000FF.toInt(), s.timeColor)
        assertEquals(5, s.countdownWindowSeconds)
        assertFalse(s.countdownEnabled)
        assertFalse(prefs.contains("time_color"))
        assertFalse(prefs.contains("countdown_window"))
        assertFalse(prefs.contains("countdown_enabled"))
    }

    @Test
    fun legacyShowMilliseconds_becomesFractionDigits() {
        prefs.values["show_milliseconds"] = false
        assertEquals(ClockFormat.SECONDS, SettingsRepository.load().fractionDigits)
        assertFalse(prefs.contains("show_milliseconds"))
        prefs.values.clear()
        prefs.values["show_milliseconds"] = true
        assertEquals(ClockFormat.MILLIS, SettingsRepository.load().fractionDigits)
    }

    @Test
    fun fractionDigits_invalidValueFallsBackToMillis() {
        SettingsRepository.setFractionDigits(2)
        assertEquals(ClockFormat.MILLIS, SettingsRepository.load().fractionDigits)
        prefs.values["clockFractionDigits"] = 7
        assertEquals(ClockFormat.MILLIS, SettingsRepository.load().fractionDigits)
    }

    @Test
    fun colorPersistedByPickerDefault_isResetOnce() {
        // What the old ColorPickerPreference wrote just by opening Settings.
        prefs.values["timeColor"] = 0xFFFF8800.toInt()
        prefs.values["secondColor"] = 0xFF17A34A.toInt()
        prefs.values["barColor"] = 0xFF17A34A.toInt()
        assertEquals(SettingsRepository.COLOR_DEFAULT, SettingsRepository.load().timeColor)
        assertEquals(SettingsRepository.COLOR_DEFAULT, SettingsRepository.load().countdownBarColor)
        // After the one-shot fix, a deliberately chosen orange sticks.
        SettingsRepository.setTimeColor(0xFFFF8800.toInt())
        assertEquals(0xFFFF8800.toInt(), SettingsRepository.load().timeColor)
    }

    @Test
    fun customColors_surviveTheColorFix() {
        prefs.values["timeColor"] = 0xFF123456.toInt()
        assertEquals(0xFF123456.toInt(), SettingsRepository.load().timeColor)
    }

    @Test
    fun darkMode_autoSwitchOverridesRadio() {
        prefs.values["autoDarkMode"] = true
        prefs.values["darkMode"] = "1"
        assertNull(SettingsRepository.loadDarkMode())
        prefs.values["autoDarkMode"] = false
        assertEquals(true, SettingsRepository.loadDarkMode())
        prefs.values["darkMode"] = "0"
        assertEquals(false, SettingsRepository.loadDarkMode())
    }

    @Test
    fun legacyDarkMode_isMigrated() {
        for ((legacy, expected) in listOf("on" to true, "off" to false, "system" to null)) {
            prefs.values.clear()
            prefs.values["dark_mode"] = legacy
            assertEquals(legacy, expected, SettingsRepository.loadDarkMode())
            assertFalse(prefs.contains("dark_mode"))
        }
    }

    @Test
    fun perSegmentColorsAndCues_persistClampAndNotifyListeners() {
        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        SettingsRepository.addListener(listener)
        try {
            SettingsRepository.setHourColor(0xFF112233.toInt())
            SettingsRepository.setMinuteColor(0xFF223344.toInt())
            SettingsRepository.setSecondsColor(0xFF334455.toInt())
            SettingsRepository.setFractionColor(0xFF445566.toInt())
            SettingsRepository.setSecondColor(0xFF556677.toInt())
            SettingsRepository.setBarColor(0xFF667788.toInt())
            SettingsRepository.setFlashColor(0xFF778899.toInt())
            SettingsRepository.setShowAccuracy(false)
            SettingsRepository.setFlashAtZero(false)
            SettingsRepository.setResyncSecond(99) // clamped to 59
            SettingsRepository.setUseNtp(false)

            val loaded = SettingsRepository.load()
            assertEquals(0xFF112233.toInt(), loaded.hourColor)
            assertEquals(0xFF223344.toInt(), loaded.minuteColor)
            assertEquals(0xFF334455.toInt(), loaded.secondsColor)
            assertEquals(0xFF445566.toInt(), loaded.fractionColor)
            assertEquals(0xFF556677.toInt(), loaded.countdownSecondColor)
            assertEquals(0xFF667788.toInt(), loaded.countdownBarColor)
            assertEquals(0xFF778899.toInt(), loaded.flashColor)
            assertFalse(loaded.showAccuracy)
            assertFalse(loaded.flashAtZero)
            assertEquals(59, loaded.resyncSecond)
            assertFalse(SettingsRepository.loadUseNtp())
            assertEquals(11, notifications)
        } finally {
            SettingsRepository.removeListener(listener)
        }
    }
}
