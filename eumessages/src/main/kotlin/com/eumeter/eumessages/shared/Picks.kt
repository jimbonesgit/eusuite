package com.eumeter.eumessages

/**
 * WHAT A SELECTION HOLDS (Jim, via the coordinator 2026-11-21: "a list where
 * some rows can be picked and others can't" is out): conversations and
 * eumail's threads in one EuSelection, each by a key of its own kind —
 * "c:<conversation id>", "m:<thread id>". Compiled by the phone and the
 * desktop (shared/); plain, tested.
 */
object Picks {
    fun conv(id: Long) = "c:$id"
    fun mail(id: String) = "m:$id"

    /** The picked conversations of [convs], in their order. */
    fun <C> convs(keys: Set<String>, convs: List<C>, id: (C) -> Long): List<C> = convs.filter { conv(id(it)) in keys }

    /** The picked threads of [threads], in their order. */
    fun threads(keys: Set<String>, threads: List<MailView.Thread>): List<MailView.Thread> = threads.filter { mail(it.id) in keys }

    /** Every key a list shows: what Select all picks, and what a selection keeps when the list changes. */
    fun <C> all(convs: List<C>, id: (C) -> Long, threads: List<MailView.Thread>): List<String> = convs.map { conv(id(it)) } + threads.map { mail(it.id) }
}
