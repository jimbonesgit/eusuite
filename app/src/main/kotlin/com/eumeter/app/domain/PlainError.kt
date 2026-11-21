package com.eumeter.app.domain

/**
 * What went wrong, in plain words, for a line a person reads (walkthrough
 * 2026-11-21). Screens used to show `e.message ?: e.toString()` — text like
 * "java.io.FileNotFoundException: …" or a bare "Unknown error". The common
 * platform failures become what happened and what to do; anything else keeps
 * its own message after a plain lead-in, so a report can still name it.
 */
fun plainError(e: Throwable): String = when (e) {
    is SecurityException ->
        "eumeter wasn't allowed to open that — choose it again."
    is java.io.FileNotFoundException ->
        "That file or folder can't be found any more — it may have been moved or deleted."
    is OutOfMemoryError ->
        "That was too large for the phone's memory."
    is java.io.IOException ->
        "It couldn't be read or written" + (e.message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + "."
    else ->
        "Something unexpected went wrong" + (e.message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + "."
}
