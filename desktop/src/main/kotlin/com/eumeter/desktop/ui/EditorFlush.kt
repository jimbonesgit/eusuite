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

    init {
        // A SHUTDOWN HOOK TOO, not just the window's close button. Main.kt's
        // onCloseRequest covers the ordinary way out, but a logout, a
        // session end, a SIGTERM or a kill never reaches it — and whatever
        // was typed since the last save went with the process. The store
        // already registers a hook for its own snapshot; editors need the
        // same promise. Best-effort by nature (a hook has no guarantees
        // under SIGKILL), which is why the editor also autosaves on a pause
        // in typing — this is the backstop, not the plan.
        runCatching {
            Runtime.getRuntime().addShutdownHook(
                Thread({ runCatching { all() } }, "eumeter-editor-flush"),
            )
        }
    }

    private val shownBy = LinkedHashMap<String, () -> String>()

    @Synchronized
    fun register(key: String, saveIfDirty: () -> Unit) { pending[key] = saveIfDirty; shownBy.remove(key) }

    @Synchronized
    fun register(key: String, saveIfDirty: () -> Unit, shown: () -> String) { pending[key] = saveIfDirty; shownBy[key] = shown }

    @Synchronized
    fun unregister(key: String) { pending.remove(key); shownBy.remove(key) }

    /** The whole document the open editor of [key] is SHOWING right now (null: none open). What the
     *  edit-and-switch harness compares with what was typed — never written anywhere. */
    fun shown(key: String): String? = synchronized(this) { shownBy[key] }?.invoke()

    /** Run every registered save. Failures in one never block the rest. */
    fun all() {
        val snapshot = synchronized(this) { pending.values.toList() }
        snapshot.forEach { runCatching { it() } }
    }
}
