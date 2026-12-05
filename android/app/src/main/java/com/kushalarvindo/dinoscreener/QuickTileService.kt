package com.kushalarvindo.dinoscreener

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat

internal fun syncExternalControlSurfaces(context: Context, refreshWidget: Boolean = true) {
    requestQuickTileSync(context)
    if (refreshWidget) {
        DeskWidgetProvider.requestSync(context)
    }
}

internal fun requestQuickTileSync(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, QuickTileService::class.java))
        }
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, DeskTileService::class.java))
        }
    }
}

@RequiresApi(Build.VERSION_CODES.N)
class QuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile(this, qsTile)
    }

    override fun onClick() {
        super.onClick()
        val p = prefs()
        val next = DeskAccessPolicy.cycleStep(
            p.getBoolean("qsActive", true),
            mode(),
            p.getInt("lastClockMode", DeskAccessPolicy.MODE_DINO)
        )
        p.edit().apply {
            putBoolean("qsActive", next[0] == 1)
            putInt("mode", next[1])
            putInt("lastClockMode", next[2])
        }.apply()
        syncTile(this, qsTile)
        syncExternalControlSurfaces(this)
    }

    companion object {
        private val tileLabels = listOf("Flip Clock", "Rotary", "Dino", "Ambient")
        private val tileIcons = listOf(
            R.drawable.ic_qs_flip,
            R.drawable.badge_rotary,
            R.drawable.badge_dino,
            R.drawable.badge_ambient
        )

        fun requestSync(context: Context) = syncExternalControlSurfaces(context, refreshWidget = false)

        fun syncTile(context: Context, tile: Tile?) {
            if (tile == null) return
            val active = context.prefs().getBoolean("qsActive", true)
            val m = context.mode()
            val modeName = if (active) tileLabels[m] else "Off"
            val iconRes = if (active) tileIcons[m] else R.drawable.badge_dino
            tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.icon = Icon.createWithResource(context, iconRes)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.label = "DinoScreener"
                tile.subtitle = modeName
            } else {
                tile.label = if (active) "Dino: $modeName" else "Dino: Off"
            }
            tile.updateTile()
        }
    }
}

@RequiresApi(Build.VERSION_CODES.N)
class DeskTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile(this, qsTile)
    }

    override fun onClick() {
        super.onClick()
        val p = prefs()
        val restored = DeskAccessPolicy.prepareExplicitDeskLaunch(p.getBoolean("qsActive", true), mode())
        if (!p.getBoolean("qsActive", true)) {
            p.edit()
                .putBoolean("qsActive", restored[0] == 1)
                .putInt("mode", restored[1])
                .apply()
            syncExternalControlSurfaces(this)
        }
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val lockedNow = isLocked || (km?.isKeyguardLocked == true)
        val launch = Desk.launchIntent(this, overLockScreen = lockedNow, explicitLaunch = true)
        val requestCode = if (lockedNow) Desk.REQUEST_TILE_LAUNCH + 10 else Desk.REQUEST_TILE_LAUNCH
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                requestCode,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            TileServiceCompat.startActivityAndCollapse(
                this,
                PendingIntentActivityWrapper(
                    this,
                    requestCode,
                    launch,
                    PendingIntent.FLAG_UPDATE_CURRENT,
                    false
                )
            )
        }
    }

    companion object {
        private val tileLabels = listOf("Flip Clock", "Rotary", "Dino", "Ambient")

        fun syncTile(context: Context, tile: Tile?) {
            if (tile == null) return
            val active = context.prefs().getBoolean("qsActive", true)
            val modeName = if (active) tileLabels[context.mode()] else "Ready"
            tile.state = Tile.STATE_INACTIVE
            tile.icon = Icon.createWithResource(context, R.drawable.ic_desk_duotone)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.label = "Desk mode"
                tile.subtitle = modeName
            } else {
                tile.label = "Desk mode"
            }
            tile.updateTile()
        }
    }
}
