package com.eumeter.euhome

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process

/**
 * PHONE USE, read here (Jim, 2026-10-29: "euhome should house the phone
 * usage permissions … feeds it to eumeter to record"): Android's usage
 * access is a special access a person grants in the system settings, and
 * it lives in this small transparent app, never in eumeter. The provider
 * hands eumeter closed STRETCHES — screen on, each app in front — and
 * unlock moments, between two instants; eumeter turns them into rows of
 * the record. Nothing is kept here. HOME_SEAM (signature) protected.
 *
 * query(content://…/stretches?from=<ms>&to=<ms>) → kind, pkg, start, end
 * ("screen"/"app" stretches; "unlock" rows with start == end).
 * call("state") → "usage": whether usage access is granted.
 */
class UsageProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        val c = MatrixCursor(arrayOf("kind", "pkg", "start", "end"))
        val ctx = context ?: return c
        if (!hasAccess(ctx)) return c
        val from = uri.getQueryParameter("from")?.toLongOrNull() ?: return c
        val to = uri.getQueryParameter("to")?.toLongOrNull() ?: System.currentTimeMillis()
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return c
        val (stretches, unlocks) = runCatching { read(usm, from, to) }.getOrDefault(emptyList<Stretch>() to emptyList())
        stretches.forEach { c.addRow(arrayOf(it.kind, it.pkg, it.start, it.end)) }
        unlocks.forEach { c.addRow(arrayOf("unlock", "", it, it)) }
        return c
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD_STATE) return null
        val ctx = context ?: return null
        return Bundle().apply { putBoolean(KEY_USAGE, hasAccess(ctx)) }
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/vnd.eumeter.euhome.usage"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    /** One closed stretch of something. */
    data class Stretch(val kind: String, val pkg: String, val start: Long, val end: Long)

    companion object {
        const val AUTHORITY = "com.eumeter.euhome.usage"
        val URI: Uri = Uri.parse("content://$AUTHORITY/stretches")
        const val METHOD_STATE = "state"
        const val KEY_USAGE = "usage"
        /** An app back in front within this is the same stretch. */
        private const val JOIN_MS = 2_000L

        /** Has the person granted euhome usage access? */
        fun hasAccess(context: Context): Boolean = runCatching {
            val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            else @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)

        /**
         * Android's event log → closed stretches (screen on, each app in
         * front) and unlock moments. An app that swaps one of its screens for
         * another pauses and resumes within a moment; that is one stretch, not
         * two. A stretch still open at [to] is left for the next run.
         * (Moved here from eumeter's PhoneUseImportUseCase, unchanged.)
         */
        fun read(usm: UsageStatsManager, from: Long, to: Long): Pair<List<Stretch>, List<Long>> {
            val events = usm.queryEvents(from, to)
            val e = UsageEvents.Event()
            val out = mutableListOf<Stretch>()
            val unlocks = mutableListOf<Long>()
            var screenSince: Long? = null
            val appSince = HashMap<String, Long>()
            val appLeft = HashMap<String, Long>()   // paused at, maybe coming straight back
            fun closeApp(pkg: String) {
                val start = appSince.remove(pkg) ?: return
                val end = appLeft.remove(pkg) ?: return
                out += Stretch("app", pkg, start, end)
            }
            fun settle(now: Long) {
                appLeft.entries.filter { now - it.value > JOIN_MS }.map { it.key }.forEach(::closeApp)
            }
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val t = e.timeStamp
                settle(t)
                when (e.eventType) {
                    UsageEvents.Event.SCREEN_INTERACTIVE -> if (screenSince == null) screenSince = t
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                        screenSince?.let { out += Stretch("screen", "", it, t) }
                        screenSince = null
                        // Nothing is in front with the screen off.
                        appSince.keys.toList().forEach { pkg -> if (pkg !in appLeft) appLeft[pkg] = t; closeApp(pkg) }
                    }
                    UsageEvents.Event.KEYGUARD_HIDDEN -> unlocks += t
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        val pkg = e.packageName ?: continue
                        if (appLeft.remove(pkg) == null) appSince.putIfAbsent(pkg, t)
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val pkg = e.packageName ?: continue
                        if (pkg in appSince && pkg !in appLeft) appLeft[pkg] = t
                    }
                }
            }
            settle(to)
            return out to unlocks
        }
    }
}
