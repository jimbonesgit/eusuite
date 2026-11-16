package com.eumeter.ui.widget

import com.eumeter.ui.files.core.InvEntry
import com.eumeter.ui.files.core.Inventory
import com.eumeter.ui.filesmanager.EFileKey

// eumeter-only (widgets are eumeter's panels): kept out of the filesmanager
// folder, which eufiles compiles on its own.

/** The widget settings for a panel showing [e] from [inv] (a FILE widget; its `url` is the file's reference). */
fun fileWidgetSpec(inv: Inventory, e: InvEntry) =
    WidgetSpec(kind = WidgetKind.FILE, url = EFileKey.of(inv.source.deviceId, inv.source.uid, e.path))
