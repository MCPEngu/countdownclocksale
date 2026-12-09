package com.mcpengu1.countdownclocksale.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import com.mcpengu1.countdownclocksale.MainActivity
import com.mcpengu1.countdownclocksale.R
import com.mcpengu1.countdownclocksale.time.PipRequest

/**
 * Quick Settings tile "Floating clock": one tap from the shade → the clock
 * floats in PiP over whatever app is open (plan 04). The tile launches
 * MainActivity with the launcher intent — the only intent that finds the
 * existing task instead of stacking a second one (AGENTS.md) — and asks it
 * out-of-band (PipRequest, same process) to enter PiP when it shows.
 */
class ClockTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { launch() }
        } else {
            launch()
        }
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launch() {
        PipRequest.request()
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(this, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    /** ACTIVE while MainActivity is in PiP, else INACTIVE (plan 04). */
    private fun updateTile() {
        qsTile?.let {
            it.state = if (MainActivity.inPip) android.service.quicksettings.Tile.STATE_ACTIVE
            else android.service.quicksettings.Tile.STATE_INACTIVE
            it.updateTile()
        }
    }

    companion object {
        /** Where this service lives, for requestListeningState() callers. */
        fun componentName(context: android.content.Context) =
            ComponentName(context, ClockTileService::class.java)
    }
}
