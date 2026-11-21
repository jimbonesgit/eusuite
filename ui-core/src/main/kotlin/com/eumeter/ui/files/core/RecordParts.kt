package com.eumeter.ui.files.core

/**
 * WHAT A FILE IN EUMETER'S FOLDER IS — so eufiles, as the file manager, can
 * be the executive over eumeter's folder without breaking it (Jim,
 * 2026-11-18: "eufiles helps achieve this, not conflicting, but built with
 * knowledge of eumeter and the record"). docs/EUFILES_RECORD_OPS.md.
 *
 * Pure: a path relative to the eumeter folder ("" = the folder itself,
 * '/'-separated) and whether it is a folder, in; what it is and what
 * deleting it may do, out. Nothing is read.
 *
 * Three answers to "can eufiles delete this?":
 *  - [Delete.RAW]: the person's own content that only sits in eumeter's
 *    folder (a file dropped there, a file filed in a cabinet folder) —
 *    deleted like any file, after a confirmation that says what refers to it;
 *  - [Delete.ASK_EUMETER]: a thing eumeter keeps — a note, a cabinet, a room.
 *    eufiles asks eumeter, eumeter confirms in its own window and does it
 *    properly (tombstones that travel, the room's record closed). Deleting
 *    the folder behind eumeter's back would break its record;
 *  - [Delete.NEVER]: eumeter's machinery (data.json, journals, copies it
 *    rewrites, eufiles' own backups) — never deleted from here; the words
 *    say why and where it is done instead.
 */
object RecordParts {

    enum class Part {
        /** The eumeter folder itself. */
        FOLDER_ITSELF,
        /** The record: data.json (and its siblings), journals, bookkeeping. */
        RECORD,
        /** rooms/ — every room's folder. */
        ROOMS,
        /** rooms/<room> — one room's folder: its whole record. */
        ROOM,
        /** Anything else inside a room's folder that isn't a cabinet. */
        ROOM_PART,
        /** cabinets/ (or a room's) — the OLD root (before 2026-11-20): what is left there, files the person filed then. */
        CABINETS,
        /** home/ (or a room's) — the record's home on disk: notes filed at home, and every cabinet as a folder. */
        HOME,
        /** A cabinet or drawer's folder under home/ (or the old cabinets/). */
        CABINET,
        /** A note's readable copy (.md) under cabinets/ or home/. */
        NOTE_COPY,
        /** The person's own file filed in a cabinet folder (an attachment an import copied in, a file put there). */
        CABINET_FILE,
        /** A readable copy eumeter writes from its record (quick notes, exports, standing notes). */
        COPIES,
        /** A recording eumeter keeps and lists in its record. */
        RECORDINGS,
        /** eufiles' own lists of folders and backups. */
        EUFILES,
        /** Another family app's part of the folder (eusync carries it). */
        FAMILY,
        /** The person's own, eumeter only stores it. */
        USER,
    }

    enum class Delete { RAW, ASK_EUMETER, NEVER }

    /**
     * Where [rel] is: its [part], the room folder it is in ([room], null
     * outside rooms) and the path inside that room's (or the main) record.
     */
    data class Where(val part: Part, val room: String?, val inScope: String) {
        val delete: Delete get() = when (part) {
            Part.USER, Part.CABINET_FILE -> Delete.RAW
            Part.ROOM, Part.CABINET, Part.NOTE_COPY -> Delete.ASK_EUMETER
            else -> Delete.NEVER
        }
        /** Renaming or moving it away is as harmful as deleting it unless it is the person's own. */
        val canRenameOrMove: Boolean get() = delete == Delete.RAW
    }

    /** Top-level names the family's apps keep in eumeter's folder (besides eumeter's own and eufiles'). */
    private val FAMILY_DIRS = setOf("eusuite", "phone-use", "messages", "eusync", "eulock", "eumessages", "euweather", "eumaps", "eubrowser", "euhome", "euview")
    private val COPY_DIRS = setOf("quick-notes", "standing-notes", "exports", "sessions")

    fun classify(rel: String, isDir: Boolean): Where {
        val segs = rel.trim('/').split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty()) return Where(Part.FOLDER_ITSELF, null, "")
        if (segs[0] == "rooms") {
            if (segs.size == 1) return Where(Part.ROOMS, null, "")
            val room = segs[1]
            if (segs.size == 2) return Where(if (isDir) Part.ROOM else Part.ROOM_PART, room, "")
            val inner = segs.drop(2)
            return Where(inRoom(inner, isDir), room, inner.joinToString("/"))
        }
        return Where(inMain(segs, isDir), null, segs.joinToString("/"))
    }

    private fun isMachinery(name: String) =
        name.startsWith(".") || name == "data.json" || name.startsWith("data.") || name == "journal" || name == "revoked.json" ||
            name.startsWith("data-") || name.endsWith(".jsonl") || name.contains(".conflict") || name.endsWith(".tmp")

    private fun inMain(segs: List<String>, isDir: Boolean): Part {
        val top = segs[0]
        if (segs.any { it.startsWith(".") }) return Part.RECORD
        return when {
            top == "cabinets" -> inCabinets(segs.drop(1), isDir)
            top == com.eumeter.common.RecordPaths.HOME -> inHome(segs.drop(1), isDir)
            segs.size == 1 && isMachinery(top) -> Part.RECORD
            top == "journal" -> Part.RECORD
            top == "audio" -> Part.RECORDINGS
            top == "eufiles" -> Part.EUFILES
            top in COPY_DIRS -> Part.COPIES
            top in FAMILY_DIRS -> Part.FAMILY
            else -> Part.USER
        }
    }

    private fun inRoom(inner: List<String>, isDir: Boolean): Part {
        if (inner.any { it.startsWith(".") }) return Part.RECORD
        val top = inner[0]
        return when {
            top == "cabinets" -> inCabinets(inner.drop(1), isDir)
            top == com.eumeter.common.RecordPaths.HOME -> inHome(inner.drop(1), isDir)
            top == "journal" || (inner.size == 1 && isMachinery(top)) -> Part.RECORD
            top == "audio" -> Part.RECORDINGS
            else -> Part.ROOM_PART
        }
    }

    /** home/: the disk mirrors home (2026-11-20) — the notes filed at home at its top, each cabinet a folder under it. */
    private fun inHome(below: List<String>, isDir: Boolean): Part =
        if (below.isEmpty()) Part.HOME else inCabinets(below, isDir)

    private fun inCabinets(below: List<String>, isDir: Boolean): Part = when {
        below.isEmpty() -> Part.CABINETS
        isDir -> Part.CABINET
        below.last().endsWith(".md", ignoreCase = true) -> Part.NOTE_COPY
        else -> Part.CABINET_FILE
    }

    /** Why a [Delete.NEVER] part stays, and where it is done instead — the words of the refusal. */
    fun whyNot(w: Where, eusync: Boolean = true): String = when (w.part) {
        Part.FOLDER_ITSELF -> "This is eumeter's folder — everything eumeter keeps is in it. Choose another folder for eumeter in eumeter's Settings instead."
        Part.RECORD -> if (eusync) "This is eumeter's record itself (its data and the journals eusync carries). Only eumeter changes it — deleting it here would break your record on every device."
            else "This is eumeter's record itself (its data and its journals). Only eumeter changes it — deleting it here would break your record."
        Part.ROOMS -> "Every room's folder is in here. Delete a room on its own — eufiles asks eumeter to do it."
        Part.ROOM_PART -> "Part of the room “${w.room}” that eumeter keeps. Change it in eumeter, or delete the whole room."
        Part.CABINETS -> "Where eumeter kept its cabinets until it laid its folder out like home (home/). What's still here are files filed before that — eumeter never moves your own files — and copies it hasn't moved yet. Delete a cabinet on its own — eufiles asks eumeter to do it."
        Part.HOME -> "eumeter's home, as folders: the notes filed at home, and each cabinet (Unsorted too) as a folder. eumeter writes the notes again from its record. Delete a note or a cabinet on its own — eufiles asks eumeter to do it."
        Part.COPIES -> "A readable copy eumeter writes from its record. Deleting it changes nothing lasting — eumeter writes it again. Change it in eumeter."
        Part.RECORDINGS -> "A recording eumeter lists in its record. Delete it in eumeter, so the record and the file go together."
        Part.EUFILES -> "eufiles' own lists and backups. Manage them from the folder's backup in eufiles (Recover), not here."
        Part.FAMILY -> if (eusync) "Kept here by another eu app, and carried by eusync. Only the app that wrote it changes it."
            else "Kept here by another eu app. Only the app that wrote it changes it."
        Part.NOTE_COPY -> "A note's readable copy — eumeter writes it again from the record. Delete the note in eumeter."
        Part.CABINET -> "The folder eumeter shows a cabinet in. Remove the cabinet in eumeter."
        Part.ROOM -> "A room's folder — the room's whole record is in it. Delete the room in eumeter."
        Part.CABINET_FILE, Part.USER -> ""
    }

    /**
     * What to add to the delete confirmation for the person's own file in
     * eumeter's folder: what refers to it and where the deletion travels.
     * [cabinet]: the name of the cabinet it is filed in, when known.
     */
    fun rawDeleteWords(w: Where, cabinet: String?, eusync: Boolean = true): String = when (w.part) {
        Part.CABINET_FILE -> "It's filed in eumeter's cabinet" + (cabinet?.let { " “$it”" } ?: "") +
            " — eumeter will show it as missing there." + (if (eusync) " eusync carries the deletion to your other devices." else "")
        Part.USER -> if (eusync) "It's inside eumeter's folder, so eusync carries the deletion to your other devices too." else ""
        else -> ""
    }
}
