package com.eumeter.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf

/**
 * "Back out of this without committing anything."
 *
 * The one genuinely Android-only API in the whole home surface was
 * `BackHandler`: an overlay must be dismissible by the system back gesture on
 * a phone, and by Escape on a desktop. The INTENT is identical and belongs to
 * the shared surface; only the key that expresses it is platform business.
 *
 * Each platform provides [LocalDismissHandler] once, near the root:
 *   - :app  wraps BackHandler
 *   - :desktop wraps an Escape key handler
 *
 * The default is a no-op so a surface rendered without a provider still
 * works — it just can't be dismissed by key, which is the honest behaviour
 * when nothing has claimed that gesture.
 */
fun interface DismissHandler {
    /** Register [onDismiss] for as long as the calling composable is present. */
    @Composable
    fun Register(enabled: Boolean, onDismiss: () -> Unit)
}

private val NoDismissHandling = DismissHandler { _, _ -> }

val LocalDismissHandler: ProvidableCompositionLocal<DismissHandler> =
    compositionLocalOf { NoDismissHandling }

/**
 * Dismiss this surface on the platform's "go back" gesture.
 *
 * Shared code calls this exactly where the mobile original called
 * `BackHandler { … }`.
 */
@Composable
fun OnDismissRequest(enabled: Boolean = true, onDismiss: () -> Unit) {
    LocalDismissHandler.current.Register(enabled, onDismiss)
}

/** Install a platform [handler] for everything composed inside [content]. */
@Composable
fun ProvideDismissHandler(handler: DismissHandler, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDismissHandler provides handler, content = content)
}
