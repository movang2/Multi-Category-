package com.example

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.utils.SleepLockTimerManager

class SleepLockTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val state = SleepLockTimerManager.getState(this)
        val mode = if (state.isActive) SleepLockActivity.MODE_STATUS else SleepLockActivity.MODE_SETUP

        val launchIntent = Intent(this, SleepLockActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(SleepLockActivity.EXTRA_MODE, mode)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                SleepLockActivity.TILE_LAUNCH_REQUEST_CODE,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launchIntent)
        }
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val state = SleepLockTimerManager.getState(this)

        tile.icon = Icon.createWithResource(this, R.drawable.ic_notif_sleep)
        tile.label = getString(R.string.sleep_lock_tile_label)
        tile.state = if (state.isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (state.isActive) {
                "Khóa ${SleepLockTimerManager.formatTimeHHmm(state.targetLockTimeMs)}"
            } else {
                "Hẹn giờ hôm nay"
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            tile.stateDescription = if (state.isActive) {
                "Đang hẹn khóa màn hình lúc ${SleepLockTimerManager.formatTimeHHmm(state.targetLockTimeMs)}"
            } else {
                "Chưa bật hẹn giờ đi ngủ hôm nay"
            }
        }

        tile.updateTile()
    }
}
