package vn.timing.saleclock

import android.app.Application
import vn.timing.saleclock.history.SyncHistory

class SaleClockApp : Application() {

    override fun onCreate() {
        super.onCreate()
        SyncHistory.install(this)
    }
}
