package com.mcpengu1.countdownclocksale

import android.app.Application
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import com.mcpengu1.countdownclocksale.history.SyncHistory
import com.mcpengu1.countdownclocksale.settings.SettingsRepository
import com.mcpengu1.countdownclocksale.time.TimeRepository

class SaleClockApp : Application() {

    override fun onCreate() {
        super.onCreate()
        TimeRepository.monotonicNanos = SystemClock::elapsedRealtimeNanos
        SettingsRepository.init(this)
        SettingsRepository.loadDarkMode()?.let { SettingsRepository.setDarkMode(it) }
            ?: AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        SyncHistory.install(this)
    }
}
