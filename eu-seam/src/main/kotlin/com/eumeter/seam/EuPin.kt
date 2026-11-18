package com.eumeter.seam

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.PersistableBundle
import com.eumeter.common.EuLink

/**
 * "PUT ON HOME" FROM ANY FAMILY APP (docs/INTEGRATION.md §3.1). Asks the
 * phone's home app to pin a shortcut to [link] — Android's own request, so
 * it works with any launcher, not only eumeter. The shortcut opens the link
 * in this app; eumeter, as the home app, also reads the link from the
 * shortcut's extras and keeps it as a family LINK tile, which the person's
 * other devices open in their own copy of the app.
 *
 * The home app asks the person; nothing is placed without their yes.
 */
object EuPin {
    /** The shortcut extra holding the family link (eumeter's PinShortcutActivity reads it). */
    const val EXTRA_LINK = "eu.link"

    /** True when the home app takes pin requests (eumeter does; most launchers do). */
    fun supported(ctx: Context): Boolean =
        runCatching { ctx.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true }.getOrDefault(false)

    /**
     * Asks to pin [link] under [label] with the app's [iconRes]. False when
     * the home app takes no pin requests (offer nothing then, or say so).
     */
    fun request(ctx: Context, link: EuLink, label: String, iconRes: Int): Boolean = runCatching {
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        val text = link.copy(label = label).format()
        val info = ShortcutInfo.Builder(ctx, "eu:" + Integer.toHexString(text.hashCode()) + ":" + link.kind + ":" + link.id.take(40))
            .setShortLabel(label.take(24).ifBlank { link.kind })
            .setLongLabel(label.take(60).ifBlank { link.kind })
            .setIcon(Icon.createWithResource(ctx, iconRes))
            .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(text)).setPackage(ctx.packageName))
            .setExtras(PersistableBundle().apply { putString(EXTRA_LINK, text) })
            .build()
        sm.requestPinShortcut(info, null)
    }.getOrDefault(false)
}
