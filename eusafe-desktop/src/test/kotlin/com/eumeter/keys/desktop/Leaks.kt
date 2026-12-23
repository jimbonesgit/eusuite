package com.eumeter.keys.desktop

/**
 * AN ANSWER, WITHOUT THE ENTRIES' OWN NAMES, for a test that looks through it for something secret (2026-12-23). An
 * entry is named by 32 random letters and digits (0-9, a-f), new in every run, and an answer rightly carries them.
 * A short made-up secret made of digits (a card's "737", a PIN's "9731") turns up inside such a name by chance about
 * one run in thirty, and the test then said the answer carried the secret: it failed so on 2026-12-23 over the name
 * "9737c290…". A name is not a value: it is taken out before the looking, and nothing else is.
 */
internal fun String.withoutIds(): String = replace(Regex("(?<![0-9a-f])[0-9a-f]{32,}(?![0-9a-f])"), "(a name)")
