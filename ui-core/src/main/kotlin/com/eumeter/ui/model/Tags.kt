package com.eumeter.ui.model

/**
 * How a row's `tags` field is written and read. ONE definition, because the
 * separator IS the data format: a device that writes tags one way and reads
 * them another silently turns a person's tags into gibberish on the far side.
 *
 * The format is SPACE-SEPARATED, which is what the phone has always written
 * (TagPickerSection) and what its displays parse. It also means a tag can
 * never contain a space — [tagToken] enforces that by hyphenating, the same
 * way the phone's picker does as you type.
 *
 * The desktop used to split and join on COMMAS. Everything looked right on
 * whichever device wrote it and arrived as one long nonsense tag on the
 * other: "walk, outdoors" read back as a single tag on the phone, and the
 * phone's "walk outdoors" read back as one tag on the desktop.
 *
 * Commas are still ACCEPTED when reading, and only when reading, so rows
 * written by older desktop builds still come apart correctly. Nothing writes
 * them any more.
 */

/** The tags carried by a raw `tags` field, in the order they were written. */
fun parseTags(raw: String?): List<String> =
    raw?.split(' ', ',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()

/** The `tags` field for [tags]; null when there are none, as the rows store. */
fun formatTags(tags: Iterable<String>): String? =
    tags.map { tagToken(it) }.filter { it.isNotEmpty() }
        .joinToString(" ")
        .ifEmpty { null }

/**
 * One tag, normalised. Inner spaces become hyphens because the separator is
 * a space — the phone's picker does exactly this as you type, so "deep work"
 * becomes "deep-work" rather than silently becoming two tags.
 */
fun tagToken(raw: String): String = raw.trim().replace(' ', '-').replace(",", "")

/** Case-insensitive membership, the comparison every tag surface uses. */
fun Iterable<String>.containsTag(tag: String): Boolean =
    any { it.equals(tag, ignoreCase = true) }

/**
 * The tags line as it is SHOWN on a row: "#walk #outdoors".
 *
 * The phone's TagsLine, so a row reads identically on both. Null when there
 * is nothing to show, so callers can skip the line entirely.
 */
fun tagsDisplay(raw: String?): String? =
    parseTags(raw).takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" }
