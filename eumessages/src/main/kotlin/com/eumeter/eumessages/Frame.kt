package com.eumeter.eumessages

import android.content.Context
import android.content.Intent

/**
 * AN APP ITSELF, in its own place under the strip (shared/Places.kt, shared/Strip.kt). Where eumessages is an app's client here, its own conversations are
 * the app in full; everywhere else the bar's "Open WhatsApp" opens the app. Android lets no app draw another app inside
 * itself. (Until 2026-12-20 this was a strip over the inbox, "Each app as itself".)
 */
object Frame {
    /** Whether eumessages is [pkg]'s client here: texts while it is the SMS app, a linked Signal, WhatsApp's linked page. */
    fun inside(context: Context, pkg: String): Boolean = when {
        pkg == Sms.PKG -> Sms.isDefault(context)
        pkg == SIGNAL -> com.eumeter.eumessages.signal.SignalLink.linked(context)
        else -> page(context, pkg)
    }

    /** How eumessages is [pkg]'s own client here, for what its place says is not here ([ByApp.lacks]). */
    fun own(context: Context, pkg: String): ByApp.Own = when {
        !inside(context, pkg) -> ByApp.Own.NO
        pkg == Sms.PKG -> ByApp.Own.TEXTS
        pkg == SIGNAL -> ByApp.Own.SIGNAL
        else -> ByApp.Own.PAGE
    }

    /** [pkg]'s own page is linked here and can be shown (WhatsApp Web). */
    fun page(context: Context, pkg: String): Boolean = pkg.isNotEmpty() && com.eumeter.eumessages.web.WaWeb.linkedTo(context) == pkg

    /** Whether [pkg] can be opened as itself on this phone. */
    fun there(context: Context, pkg: String): Boolean = pkg != Sms.PKG && context.packageManager.getLaunchIntentForPackage(pkg) != null

    /** Apps that could be linked here and are not: WhatsApp (one account's page), Signal. */
    fun linkable(context: Context, pkgs: List<String>): List<String> {
        val page = com.eumeter.eumessages.web.WaWeb.linkedTo(context).isNotEmpty()
        return pkgs.filter { (it in Calls.WHATSAPP && !page) || (it == SIGNAL && !inside(context, it)) }
    }

    /** BY APP's rows: each app's newest line, its unread, and what can be done with it here. */
    fun rows(context: Context, store: Store, kind: Int?): List<ByApp.Row> {
        val last = store.lastByApp(kind)
        val unread = store.unreadBySource(); val answers = store.answers(); val no = store.noLink
        val links = linkable(context, last.map { it.pkg }).toSet() - no
        return last.map {
            ByApp.Row(it.pkg, appLabel(context, it.pkg), ByApp.reach(inside(context, it.pkg), it.pkg in answers), it.who, it.text, it.time, unread[it.pkg] ?: 0, it.pkg in links, there(context, it.pkg))
        }
    }

    /** The app opened as itself; false = it isn't on this phone. Beside eumessages where two apps show at once. */
    fun open(context: Context, pkg: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)) }.isSuccess
    }
}
