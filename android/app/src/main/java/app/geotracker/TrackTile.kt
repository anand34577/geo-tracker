package app.geotracker

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.geotracker.ui.granted

/** Quick Settings tile: start or stop recording without opening the app. */
class TrackTile : TileService() {
    override fun onStartListening() = draw()

    override fun onClick() {
        when {
            TrackingService.state.value.running -> TrackingService.stop(this)
            // Android only lets a tile start location recording with the "all the time" permission.
            granted(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) && runCatching { TrackingService.start(this) }.getOrDefault(false) -> {}
            else -> open()
        }
        draw()
    }

    private fun draw() = qsTile?.run {
        state = if (TrackingService.state.value.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        updateTile()
    } ?: Unit

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
    }
}
