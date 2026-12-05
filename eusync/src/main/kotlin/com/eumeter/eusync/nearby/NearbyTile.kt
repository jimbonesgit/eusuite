package com.eumeter.eusync.nearby

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.eumeter.common.LinkFrames

/**
 * The quick-settings tile "Send clipboard to computer": lit while the
 * clipboard channel carries, dim while it doesn't (a tap then says why),
 * unavailable while Nearby is off. A tap opens [ClipActivity] for a moment.
 */
class NearbyTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val home = NearbyLink.home(this)
        val st = NearbyLink.state.value ?: NearbyLink.session(this).state
        tile.state = when {
            !home.on || !home.channelOn(LinkFrames.CLIP) -> Tile.STATE_UNAVAILABLE
            LinkFrames.CLIP in st.chs -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = NearbyLink.peer(this)
        tile.updateTile()
        if (home.on) NearbyLink.poke(this)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val i = Intent(this, ClipActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7330, i, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}
