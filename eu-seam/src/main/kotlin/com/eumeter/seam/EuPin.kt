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

    // ── THE WAYS ONTO A GRID (Jim, 2026-11-22: "eu apps should always get a direct route to grid. if
    //    eumeter isnt home app, there should be add to eumeter as well as add to home") ──

    /** eumeter's own ask for a family link, started by a family app (app/family/PinLinkActivity; FAMILY_SEAM keeps every other signer out). */
    const val ACTION_PIN_LINK = "com.eumeter.app.family.PIN_LINK"

    enum class Route { HOME, EUMETER }

    /** One way to put a thing on a grid, with the words its menu item says. */
    data class Way(val route: Route, val label: String)

    const val PUT_ON_HOME = "Put on home"
    const val ADD_TO_HOME = "Add to home"
    const val ADD_TO_EUMETER = "Add to eumeter"

    /**
     * WHICH WAYS TO OFFER (plain, tested): eumeter IS the home app, or isn't
     * on the phone → the one "Put on home" as always (the home app's pin
     * request). eumeter is installed but another launcher is the home →
     * BOTH: "Add to eumeter" (straight onto eumeter's grid, eumeter asking
     * as its pin flow does) and "Add to home" (the launcher's shortcut).
     */
    fun waysFor(homeTakesPins: Boolean, eumeterTakesLinks: Boolean, eumeterIsHome: Boolean): List<Way> = when {
        eumeterTakesLinks && !eumeterIsHome -> listOfNotNull(Way(Route.EUMETER, ADD_TO_EUMETER), Way(Route.HOME, ADD_TO_HOME).takeIf { homeTakesPins })
        homeTakesPins -> listOf(Way(Route.HOME, PUT_ON_HOME))
        else -> emptyList()
    }

    /** The ways this phone offers right now ([waysFor]). Every family app's "Put on home" lists these. */
    fun ways(ctx: Context): List<Way> = waysFor(supported(ctx), eumeterTakesLinks(ctx), eumeterIsHome(ctx))

    /** Asks by [way]; false when it wasn't taken. */
    fun ask(ctx: Context, way: Way, link: EuLink, label: String, iconRes: Int): Boolean = when (way.route) {
        Route.HOME -> request(ctx, link, label, iconRes)
        Route.EUMETER -> toEumeter(ctx, link, label)
    }

    private fun pinLinkIntent(): Intent? = com.eumeter.common.EuApps.EUMETER.androidPackage?.let { Intent(ACTION_PIN_LINK).setPackage(it) }

    /** eumeter is on the phone, is not this app, and answers the link ask (an older eumeter doesn't: then it isn't offered). */
    fun eumeterTakesLinks(ctx: Context): Boolean = runCatching {
        val i = pinLinkIntent() ?: return false
        i.`package` != ctx.packageName && ctx.packageManager.resolveActivity(i, 0) != null
    }.getOrDefault(false)

    /** eumeter is the phone's home app (the launcher Android goes to on Home). */
    fun eumeterIsHome(ctx: Context): Boolean = runCatching {
        val home = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        home?.activityInfo?.packageName == com.eumeter.common.EuApps.EUMETER.androidPackage
    }.getOrDefault(false)

    /**
     * STRAIGHT TO EUMETER'S GRID: eumeter's own ask opens ("Add to eumeter?"),
     * and on a yes the tile goes onto its home as a pin's does. Nothing is
     * placed without that yes. False when eumeter didn't open.
     */
    fun toEumeter(ctx: Context, link: EuLink, label: String): Boolean = runCatching {
        val i = pinLinkIntent() ?: return false
        ctx.startActivity(i.putExtra(EXTRA_LINK, link.copy(label = label).format()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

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
