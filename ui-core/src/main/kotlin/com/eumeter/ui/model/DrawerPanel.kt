package com.eumeter.ui.model

import org.json.JSONObject

/**
 * A DRAWER is the compound panel (FILING_CABINET_SPEC.md §17.2): it slides
 * open, holds panels, and is not a place — it never houses anything. One
 * is normally born by dropping a panel on another's centre; "New drawer"
 * in the add chooser makes an EMPTY one to fill by dropping, and this
 * flag is what keeps it a drawer while it holds nothing, or one thing:
 * without it a panel with no metrics draws nothing and a panel with one
 * draws as that metric, and the drawer would seem to vanish.
 */
object DrawerPanel {
    const val KEY = "drawer"

    fun isDrawer(displayConfig: String?): Boolean =
        ConfigCache.parse(displayConfig).optBoolean(KEY, false)

    /** The display config of a new, empty drawer called [name]. */
    fun config(name: String): String =
        JSONObject().put(KEY, true).put("panelName", name.trim()).put("showFrontPage", true).toString()
}
