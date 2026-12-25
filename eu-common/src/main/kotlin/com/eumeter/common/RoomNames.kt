package com.eumeter.common

/**
 * A ROOM'S NAME, WHERE IT IS ALSO THE NAME OF ITS FOLDER (2026-12-25, docs/SYNC_ENGINE_SPEC.md §10.7). On the phone eumeter
 * finds a room's folder by the room's name. Two rooms of one name are then both written somewhere else, and one that is
 * shared stops reaching its members without a word. So a second room of a name is not made by hand, in any app; what
 * counts as one name is said here, for eumeter and eusync alike.
 */
object RoomNames {
    /** A room's name as the name of its folder, as eumeter spells it. A name of dots alone is a place and no name. */
    fun dirName(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim()
        .ifBlank { "room" }.let { if (it.all { c -> c == '.' }) "room" else it }

    /** One name to a person, or to a phone's storage: letters' case, how an accent is written, wide letters, what a folder cannot hold, a dot or a space at the end. */
    fun same(a: String, b: String): Boolean = plain(a) == plain(b)
    private fun plain(s: String) = java.text.Normalizer.normalize(dirName(s), java.text.Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT).trimEnd('.', ' ')

    /** A live room: archived ones too, deleted ones not. [parent]: the uid of the room it is inside; null at the top. */
    class Room(val uid: String, val name: String, val parent: String? = null)

    /**
     * The room that already has [name] beside the room [uid] (null: one being made) inside [parent], or null when it is free.
     * Rooms inside different rooms may share a name: their folders are apart. [was]: the name [uid] has now; keeping it is always free, so
     * two rooms that have one name already can still be saved.
     */
    fun taken(name: String, uid: String?, parent: String?, rooms: Collection<Room>, was: String? = null): Room? {
        if (name.isBlank() || was != null && name.trim() == was.trim()) return null
        val live = rooms.map { it.uid }.toSet()
        // (a room whose outer room is not here stands at the top, as its folder does)
        fun at(p: String?) = p?.takeIf { it.isNotBlank() && it in live }
        return rooms.firstOrNull { it.uid != uid && at(it.parent) == at(parent) && same(it.name, name) }
    }

    /** Said in the name field. */
    fun words(other: Room): String = "You already have a room called “${other.name.trim()}”. Give this one another name: two rooms of one name would get in each other's way."

    /** [name], or the first of "name (2)", "name (3)" … that is free: for a room that arrives as a whole (a file, one brought back), where nobody is typing. */
    fun free(name: String, uid: String?, parent: String?, rooms: Collection<Room>): String =
        generateSequence(1) { it + 1 }.map { if (it == 1) name else "${name.trim()} ($it)" }.first { taken(it, uid, parent, rooms) == null }
}
