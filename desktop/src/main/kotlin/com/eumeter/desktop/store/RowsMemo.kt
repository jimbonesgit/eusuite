package com.eumeter.desktop.store

import org.json.JSONObject

/**
 * A value derived from some of the store's tables, rebuilt only when one of
 * those tables changes.
 *
 * [DesktopStore.rows] hands out ONE immutable list per table per change, so
 * list identity is a change detector that costs nothing: if every table this
 * value reads is still the same list, the value still stands. The adapters
 * that build the home grid and the log convert every entry row in the record
 * into a model object each time they run, and they ran on every revision —
 * a layout nudge, a tag rename, a peer's quick note all rebuilt tens of
 * thousands of entries on the UI thread. Now they rebuild when the entries
 * (or whatever else they read) actually moved.
 *
 * [build] must read only the tables named in [tables] — anything else it
 * reads is invisible to the check.
 */
class RowsMemo<T>(
    private val store: DesktopStore,
    private val tables: List<String>,
    private val build: () -> T,
) {
    private var keys: List<List<JSONObject>>? = null
    private var value: T? = null

    @Synchronized
    fun get(): T {
        val now = tables.map { store.rows(it) }
        val k = keys
        if (k != null && k.size == now.size && k.indices.all { k[it] === now[it] }) {
            @Suppress("UNCHECKED_CAST")
            return value as T
        }
        val v = build()
        keys = now
        value = v
        return v
    }
}
