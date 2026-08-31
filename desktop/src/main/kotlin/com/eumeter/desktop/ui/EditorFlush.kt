package com.eumeter.desktop.ui

/**
 * EVERY OPEN EDITOR'S "save if dirty", callable from the window.
 *
 * The phone saves a note on ON_PAUSE and on dispose, so backgrounding or
 * leaving never loses a word. The desktop's equivalent of backgrounding is
 * closing the window — and exitApplication() does not promise to dispose the
 * composition first, so an editor's own dispose-save may never run. This
 * registry gives Main.kt one call to make on the way out.
 *
 * Keyed by the note's uid so a re-registration replaces rather than stacks.
 */
object EditorFlush {
    private val pending = LinkedHashMap<String, () -> Unit>()

    @Synchronized
    fun register(key: String, saveIfDirty: () -> Unit) { pending[key] = saveIfDirty }

    @Synchronized
    fun unregister(key: String) { pending.remove(key) }

    /** Run every registered save. Failures in one never block the rest. */
    fun all() {
        val snapshot = synchronized(this) { pending.values.toList() }
        snapshot.forEach { runCatching { it() } }
    }
}
