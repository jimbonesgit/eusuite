package com.eumeter.eumessages

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * HOW EUMESSAGES LOOKS AND BEHAVES TO THE HAND — the person's choices, kept
 * on this phone. Everything has a plain default; nothing here is needed to
 * use the app (sleek until asked).
 */
data class Look(
    /** 0 = follow the phone, 1 = dark (the default: docs/FAMILY_UI.md §19), 2 = light. */
    val mode: Int = 1,
    /** The theme colour as #RRGGBB; null = the family's orange → amber. */
    val accent: String? = null,
    /** Text size against the standard: 0.9, 1, 1.15, 1.3. */
    val textScale: Float = 1f,
    /** Tighter rows and smaller faces. */
    val compact: Boolean = false,
    /** 0 = round bubbles, 1 = squarer, 2 = plain lines (no bubbles). */
    val bubbles: Int = 0,
    /** When the wallpaper was set (0 = none); its file is [wallpaper]. */
    val wallpaperAt: Long = 0,
    /** How far the wallpaper is dimmed towards the background, 0..1. */
    val wallpaperDim: Float = 0.72f,
    /** The shared inbox's view ([HomeView]): 0 = the list (newest first), 1 = the grid the person arranged. */
    val home: Int = 0,
    /** The shared inbox is one of the home's places, first in the strip (shared/Places.kt). Off: each app for itself only. */
    val inbox: Boolean = true,
    /** A tap in the shared inbox always opens the copy here ([Places.tap]). */
    val tapHere: Boolean = false,
    /** Seconds every message is held before it goes, with Undo; 0 = goes at once. */
    val holdSeconds: Int = 0,
    /** Screens slide and fade between each other; off = they just change. */
    val motion: Boolean = true,
) {
    companion object {
        private val flow = MutableStateFlow(Look())
        val state: StateFlow<Look> = flow
        private var loaded = false

        fun wallpaper(context: Context) = File(context.filesDir, "wallpaper.jpg")

        fun load(context: Context) {
            if (loaded) return
            val p = context.getSharedPreferences("look", Context.MODE_PRIVATE)
            flow.value = Look(
                mode = p.getInt("mode", 1), accent = p.getString("accent", null), textScale = p.getFloat("textScale", 1f),
                compact = p.getBoolean("compact", false), bubbles = p.getInt("bubbles", 0), wallpaperAt = p.getLong("wallpaperAt", 0),
                wallpaperDim = p.getFloat("wallpaperDim", 0.72f), home = HomeView.of(p.getInt("home", 0)), holdSeconds = p.getInt("holdSeconds", 0),
                motion = p.getBoolean("motion", true), inbox = p.getBoolean("inbox", true), tapHere = p.getBoolean("tapHere", false),
            )
            loaded = true
            // "Each app as itself" (2026-12-18..20) was a switch, then "By app" a third view (to 2026-12-21): each app
            // for itself is the home now for everyone (shared/Places.kt), so neither is kept
            val old = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
            if (old.contains("appsFrame")) old.edit().remove("appsFrame").remove("frameOrder").remove("frameShown").apply()
        }

        fun set(context: Context, change: (Look) -> Look) {
            val l = change(flow.value)
            flow.value = l
            context.getSharedPreferences("look", Context.MODE_PRIVATE).edit()
                .putInt("mode", l.mode).putString("accent", l.accent).putFloat("textScale", l.textScale).putBoolean("compact", l.compact)
                .putInt("bubbles", l.bubbles).putLong("wallpaperAt", l.wallpaperAt).putFloat("wallpaperDim", l.wallpaperDim)
                .putInt("home", l.home).putInt("holdSeconds", l.holdSeconds).putBoolean("motion", l.motion)
                .putBoolean("inbox", l.inbox).putBoolean("tapHere", l.tapHere).apply()
        }
    }
}
