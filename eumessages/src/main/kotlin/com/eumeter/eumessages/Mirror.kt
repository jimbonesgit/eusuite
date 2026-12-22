package com.eumeter.eumessages

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * THE MIRROR on the phone: the family's one mirror screen (shared/MirrorView.kt, drawn by the computer too),
 * fed this phone's arrivals, its apps' names and icons, and Back.
 */
@Composable
fun Mirror(store: Store, open: ((conv: Long) -> Unit)? = null, back: () -> Unit) {
    val step = remember { arrayOf<() -> Boolean>({ false }) }
    BackHandler(onBack = { if (!step[0]()) back() })
    val context = LocalContext.current
    val r = loaded(store, initial = null as Reflection?) { Reflection.of(store.arrivalRows(System.currentTimeMillis() - MIRROR_WEEKS * 7 * 86_400_000L)) }
    val host = remember(context) { MirrorHost("phone", "Tap", { appLabel(context, it) }, { pkg, size -> AppIcon(pkg, size) }, { accentBrush() }) }
    MirrorView(r, host, open, { step[0] = it }, back)
}
