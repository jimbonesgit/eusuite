package com.eumeter.eumessages.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * HOW EUMESSAGES LOOKS — the person's choices, kept on this computer (the
 * phone's Look, the parts a desktop window has). Everything has a plain
 * default; nothing here is needed to use the program.
 */
data class Look(
    /** 0 = follow the desktop, 1 = dark (the default: docs/FAMILY_UI.md §19), 2 = light. */
    val mode: Int = 1,
    /** The theme colour as #RRGGBB; null = the family's orange → amber. */
    val accent: String? = null,
    /** Text size against the standard: 0.9, 1, 1.15, 1.3. */
    val textScale: Float = 1f,
    /** Tighter rows and smaller faces. */
    val compact: Boolean = false,
    /** 0 = round bubbles, 1 = squarer, 2 = plain lines (no bubbles). */
    val bubbles: Int = 0,
    /** The home's view (shared HomeView): 0 = the list, 1 = the grid, 2 = by app. */
    val home: Int = 0,
) {
    companion object {
        private val flow = MutableStateFlow(Look())
        val state: StateFlow<Look> = flow

        fun load(store: Store) {
            flow.value = Look(
                mode = store.pref("look.mode", "1").toIntOrNull() ?: 1, accent = store.pref("look.accent").ifBlank { null },
                textScale = store.pref("look.textScale", "1").toFloatOrNull() ?: 1f, compact = store.pref("look.compact") == "1",
                bubbles = store.pref("look.bubbles", "0").toIntOrNull() ?: 0,
                home = com.eumeter.eumessages.HomeView.of(store.pref("look.home", "0").toIntOrNull() ?: 0),
            )
            // "Each app as itself" (2026-12-18..20) was a switch of its own; it is the home's third view now, and whoever had it on starts there
            if (store.pref("frame") == "1") set(store) { it.copy(home = com.eumeter.eumessages.HomeView.BY_APP) }
            if (store.pref("frame").isNotBlank()) store.setPref("frame", "")
        }

        fun set(store: Store, change: (Look) -> Look) {
            val l = change(flow.value)
            flow.value = l
            store.setPref("look.mode", l.mode.toString()); store.setPref("look.accent", l.accent.orEmpty()); store.setPref("look.textScale", l.textScale.toString())
            store.setPref("look.compact", if (l.compact) "1" else "0"); store.setPref("look.bubbles", l.bubbles.toString()); store.setPref("look.home", l.home.toString())
        }
    }
}
