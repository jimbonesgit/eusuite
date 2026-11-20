package com.eumeter.app.ui.util

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.eumeter.look.EuListMemory

/**
 * Where this phone remembers each list's order and view (eu-look
 * [EuListMemory], FAMILY_UI.md §12): a small SharedPreferences file of its
 * own — device-local, never the record. Synchronous, so a list opens in the
 * order it was left in, with no first frame in the default.
 */
fun appListMemory(context: Context): EuListMemory {
    val prefs = context.applicationContext.getSharedPreferences("eu_lists", Context.MODE_PRIVATE)
    return EuListMemory.of(
        read = { prefs.getString(it, null) },
        write = { slot, value -> prefs.edit().putString(slot, value).apply() },
    )
}

@Composable
fun rememberAppListMemory(): EuListMemory {
    val context = LocalContext.current
    return remember(context.applicationContext) { appListMemory(context) }
}
