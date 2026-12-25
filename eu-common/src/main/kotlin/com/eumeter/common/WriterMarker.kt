package com.eumeter.common

/**
 * THE FILE THAT SAYS A FOLDER IS EUMETER'S RECORD: `.eumeter-writer`, holding the id of an install that wrote there. eusync
 * on the phone knows the record's folder again by it.
 *
 * TWO NAMES, AND MANY FILES (2026-12-25). eumeter asked Android for a text file of that name, and the phone's own storage
 * calls such a file `.eumeter-writer.txt`. The next full backup looked for the name it had asked for, did not find it and
 * made another: `.eumeter-writer (1).txt`, `(2)`, one more at every full backup, for as long as eumeter has been about. So a marker is
 * known by either name; one is kept ([settle]) and the spares go, but only those that hold nothing but an install's id.
 *
 * NO CHECK FOR A SECOND WRITER. The id was meant to tell when two installs write one folder. On the phone's own storage it
 * can never have worked, for the reason above; and since eusync carries the folder's files between devices, another
 * device's id in it is the ordinary case and no fault. Until that is thought through, a marker that is there is left as
 * it is, whoever's id it holds: rewriting it on each device would send it back and forth for ever.
 */
object WriterMarker {
    const val NAME = ".eumeter-writer"
    private val NAMES = Regex("\\.eumeter-writer( \\(\\d+\\))?(\\.txt)?( \\(\\d+\\))?")
    private val ID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

    fun isMarker(name: String?): Boolean = name != null && NAMES.matches(name)

    /** The record's folder, as little of it as this needs. */
    interface Folder {
        /** The first bytes of the file as text; null when it cannot be read just now. */
        fun read(name: String): String?
        fun remove(name: String)
        /** A new file under [name], or whatever name the storage gives it, holding [text]. */
        fun create(name: String, text: String)
    }

    /**
     * [names]: what is in the folder. One marker stays: the one with the plain name, else the shortest. Of the others those go that hold an
     * install's id and nothing else; one that cannot be read, or holds more, is somebody's and stays. With none there,
     * one is made; [again] looks a second time first (a listing can miss a file).
     */
    fun settle(names: Collection<String>, id: String, folder: Folder, again: () -> Collection<String> = { emptyList() }) {
        val here = names.filter(::isMarker).ifEmpty { again().filter(::isMarker) }.distinct().sortedWith(compareBy({ it != NAME }, { it.length }, { it }))
        if (here.isEmpty()) { folder.create(NAME, id); return }
        for (n in here.drop(1)) if (folder.read(n)?.trim()?.let(ID::matches) == true) folder.remove(n)
    }
}
