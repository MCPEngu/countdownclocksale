package com.mcpengu1.countdownclocksale

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.mcpengu1.countdownclocksale.history.SyncHistory
import com.mcpengu1.countdownclocksale.settings.SettingsRepository

class SaleClockApp : Application() {

    override fun onCreate() {
        super.onCreate()
        SettingsRepository.init(this)
        SettingsRepository.loadDarkMode()?.let { SettingsRepository.setDarkMode(it) }
            ?: AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        SyncHistory.install(this)
    }
}
