package com.eumeter.common

/**
 * WHAT A NAME FROM OUTSIDE MAY BE (2026-12-25, docs/EUSYNC_SPEC.md §17). Whoever can write the storage a record is
 * carried through chooses the names in it. A name becomes a path on this device, so it is judged before it is used:
 *
 *  - [stays]: the least that is asked of any path, a record's too: it cannot step out of the folder it is put under.
 *  - [carried]: a path in an app's carry folder. A name that begins with a dot is the app's or eusync's OWN word on
 *    this device (`.lent`: where a large file's bytes are; `.want`, `.on`) and `.part` is a write under way. None of
 *    them is ever carried, so none is taken from outside, given to an app, or handed out by its door.
 *
 * One rule for eusync's mirror, the computer's carry folders and every app's door.
 */
object CarryNames {
    /** [path] names something inside the folder it is put under, whatever the folder: no empty, `.` or `..` part, and no NUL (no file can have one). */
    fun stays(path: String): Boolean = '\u0000' !in path && path.split('/').none { it.isEmpty() || it == "." || it == ".." }

    /** [path] may be a carried file: [stays], and no part of it is a dot-name, a write under way, or holds a backslash or a control character (the lists between eusync and an app are lines with tabs). */
    fun carried(path: String): Boolean = stays(path) && path.none { it == '\\' || it < ' ' || it == '\u007f' } &&
        path.split('/').none { it.startsWith(".") || it.endsWith(".part") || it.toByteArray(Charsets.UTF_8).size > LONGEST }

    /** The longest a file's name may be on the systems the family runs on is 255 bytes; a write adds a few of its own. */
    private const val LONGEST = 240

    /** A word out of a file, before it becomes part of a file's name: what is not a plain letter, digit, `-` or `_` makes it null. */
    fun word(s: String?): String? = s?.takeIf { WORD.matches(it) }
    private val WORD = Regex("[A-Za-z0-9_-]{1,64}")
}
