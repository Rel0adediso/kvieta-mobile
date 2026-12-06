package com.kvieta.companion.focus

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.kvieta.companion.MainActivity
import com.kvieta.companion.R

class FocusTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val session = runCatching { FocusStore(this).read().active }.getOrNull()
        val running = session?.let { it.running && it.remaining(readFocusClock(this)) > 0 } == true
        qsTile?.apply {
            label = getString(R.string.focus_heading)
            state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            contentDescription = getString(R.string.focus_phone_nav)
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::openFocus) else openFocus()
    }

    private fun openFocus() {
        val intent = Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_PHONE_FOCUS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            openFocusBeforeAndroid14(intent)
        }
    }

    // The PendingIntent overload is available starting with Android 14.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openFocusBeforeAndroid14(intent: Intent) = startActivityAndCollapse(intent)
}
