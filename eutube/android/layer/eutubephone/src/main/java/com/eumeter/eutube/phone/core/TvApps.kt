package com.eumeter.eutube.phone.core

import com.eumeter.eutube.films.FilmDoors
import com.eumeter.eutube.films.Service

/** An app to open on the TV: [address] is a package or an https address; [name] what its button says. */
data class TvApp(val name: String, val address: String) {
    /** What is asked of the TV. */
    val link: String get() = if (address.startsWith("https://")) address else TvWire.app(address)
}

/**
 * The buttons that open an app on the TV. They start as YouTube and the services the person ticked
 * for films; from the first change on they are the person's own list. A TV does not say which apps
 * it has, so an app it lacks opens its page in the TV's store, or nothing.
 */
object TvApps {
    private const val KEY = "whole_tv_apps"
    private val YOUTUBE = TvApp("YouTube", "com.google.android.youtube.tv")
    private val NAMES = listOf("netflix" to "Netflix", "disney" to "Disney+", "prime" to "Prime Video", "hbo" to "HBO Max", "hulu" to "Hulu", "apple" to "Apple TV", "paramount" to "Paramount+", "peacock" to "Peacock")
    /** Every app whose name on a TV is known here. */
    val known: List<TvApp> = listOf(YOUTUBE) + NAMES.mapNotNull { (id, name) -> FilmDoors.apps(id).firstOrNull()?.let { TvApp(name, it) } }

    fun shown(store: TextStore, ticked: List<Service>): List<TvApp> {
        val kept = store.read(KEY) ?: return listOf(YOUTUBE) + ticked.mapNotNull { service -> FilmDoors.apps(service.id).firstOrNull()?.let { TvApp(service.name, it) } }
        return kept.lines().mapNotNull { line -> line.split('\t').takeIf { it.size == 2 && it[1].isNotEmpty() }?.let { TvApp(it[0], it[1]) } }
    }

    fun set(store: TextStore, apps: List<TvApp>) = store.write(KEY, apps.joinToString("\n") { it.name.replace(Regex("\\s+"), " ") + "\t" + it.address })

    /** What was typed, as an app; null when it is neither a package nor an https address. */
    fun typed(text: String): TvApp? {
        val t = text.trim()
        return when {
            TvWire.isPackage(t) && !t.startsWith("www.") -> TvApp(name(t), t)
            t.startsWith("https://") && t.length in 12..2000 && t.none { it.isWhitespace() || it.isISOControl() } -> TvApp(t.substring(8).substringBefore('/').removePrefix("www."), t)
            else -> null
        }
    }

    /** A package as a person would say it: its known name, or the package itself. */
    fun name(pack: String): String = known.firstOrNull { it.address == pack }?.name ?: pack
}
