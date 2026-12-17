package com.eumeter.desktop.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext

/**
 * ONE ASK, ONE ANSWER (docs/EUFILES_RECORD_OPS.md): what eumeter tells another family app that asked it to change one of
 * its things. Called on the socket's thread; the thing is looked up, and eumeter's own prompt put up, on the window's.
 */
internal object FamilyAsking {
    /**
     * null = eumeter is asking the person now ([show] was given what [find] found); "not-found" = it has no such thing;
     * "busy" = it can't ask now ([busy], or the window didn't get to it in time, and then nothing is put up).
     */
    fun <T : Any> answer(
        busy: () -> Boolean, find: () -> T?, show: (T) -> Unit,
        on: CoroutineContext = Dispatchers.Main, capMs: Long = 2_500,
    ): String? {
        // WHAT HAPPENED IS KEPT, never read off a null (2026-12-17). This was `find()?.let { show(it); null } ?: "not-found"`:
        // the null that meant "asking" fell through the elvis, so eumeter put its prompt up and in the same breath told
        // eufiles it had no such thing, at every ask there has ever been on a computer. And a prompt put up just as the time
        // ran out is up: the block on the window's thread is always waited for, so this is settled once it returns.
        var said: String? = "busy"
        runBlocking {
            withTimeoutOrNull(capMs) {
                withContext(on) {
                    if (busy()) return@withContext
                    val found = runCatching { find() }.getOrNull()
                    if (found == null) said = "not-found" else { show(found); said = null }
                }
            }
        }
        return said
    }
}
