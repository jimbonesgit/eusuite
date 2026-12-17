package com.eumeter.eutube.films

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.eumeter.eutube.tv.TvInCastList

/** Opens a film in its service's own app. */
object FilmOpen {
    enum class Done {
        /** The service's app was asked for the title. */
        TITLE,
        /** The app is here but takes no address: it was only opened. */
        APP,
        /** No app of the service is here; its page went to whatever the person uses for addresses. */
        PAGE,
        /** A TV without the service's app: nothing was opened. */
        NO_APP,
    }

    @JvmStatic
    fun open(context: Context, place: Place): Done {
        val pm = context.packageManager
        val known = FilmDoors.apps(place.service.id).filter { installed(pm, it) }
        for (app in known + claiming(pm, place.link).filter { it !in known }) {
            val ask = FilmDoors.ask(place, app)
            val intent = view(ask.address).setPackage(app)
            ask.extras.forEach { (name, value) -> intent.putExtra(name, value) }
            if (ask.fresh) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (start(context, intent)) return Done.TITLE
        }
        for (app in known) {
            val front = pm.getLeanbackLaunchIntentForPackage(app) ?: pm.getLaunchIntentForPackage(app) ?: continue
            if (start(context, front)) return Done.APP
        }
        // A TV seldom has a browser worth the name, and these pages do not play in one there.
        if (TvInCastList.isTv(context)) return Done.NO_APP
        return if (start(context, view(place.link))) Done.PAGE else Done.NO_APP
    }

    private fun view(address: String) = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)

    private fun start(context: Context, intent: Intent) = try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }

    private fun installed(pm: PackageManager, app: String) = try { pm.getApplicationInfo(app, 0).enabled } catch (e: PackageManager.NameNotFoundException) { false }

    /** Apps that take this address and are not browsers: a browser takes any address, these only their own. */
    private fun claiming(pm: PackageManager, link: String): List<String> {
        fun takers(address: String) = pm.queryIntentActivities(view(address), PackageManager.MATCH_ALL).map { it.activityInfo.packageName }
        return (takers(link) - takers("https://an-address-no-app-claims.invalid/").toSet()).distinct()
    }
}
