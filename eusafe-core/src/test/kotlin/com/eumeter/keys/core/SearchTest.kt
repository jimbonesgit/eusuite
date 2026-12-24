package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * LOOKING FOR AN ENTRY ([Search]; 2026-12-23): every word typed must be somewhere in the entry, whatever its case
 * or accents; the best first; and nothing secret is ever looked into. Made-up entries only.
 */
class SearchTest {
    private fun v(title: String, user: String = "", urls: List<String> = emptyList(), notes: String = "", tags: List<String> = emptyList(),
                  password: String = "", totp: String = "", kind: String = EntryVersion.KIND_LOGIN, fields: List<EntryVersion.Field> = emptyList()) =
        EntryVersion(JSONObject().put("uid", "u-$title").put("kind", kind).put("title", title).put("user", user).put("password", password).put("totp", totp)
            .put("urls", JSONArray(urls)).put("notes", notes).put("tags", JSONArray(tags))
            .put("fields", JSONArray(fields.map { JSONObject().put("name", it.name).put("value", it.value).put("hidden", it.hidden) })), "")

    private val github = v("GitHub", "jim-made-up", listOf("https://github.com/login"), "work account", listOf("Code"), "made-up-Sekret-9", "JBSWY3DPEHPK3PXP",
        fields = listOf(EntryVersion.Field("Recovery codes", "aaaa-bbbb-HIDDENVALUE", true), EntryVersion.Field("Plan", "Team", false)))
    private val relay = v("Parcel desk", "github-relay@example.org", listOf("https://parcels.example.org"))
    private val gitea = v("Home Gitea", "jim", listOf("https://git.example.org"))
    private val cafe = v("Café Lumière", "ana@example.org", listOf("https://cafe.example.org"))
    private val all = listOf(relay, gitea, cafe, github)
    private fun find(q: String) = Search.ranked(all, q) { it }.map { it.title }

    @Test fun everyWordTypedMustBeSomewhereInTheEntryInAnyOrder() {
        assertEquals(listOf("GitHub", "Parcel desk"), find("github"))
        assertEquals(listOf("GitHub"), find("git jim-made"))
        assertEquals(listOf("GitHub"), find("jim-made git"))          // the order typed makes no difference
        assertEquals(listOf("GitHub"), find("github.com"))             // the site
        assertEquals(listOf("GitHub"), find("code github"))            // a tag and the name
        assertEquals(listOf("GitHub"), find("work"))                   // a word of the notes
        assertEquals(listOf("GitHub"), find("plan team"))              // a field's name and its shown value
        assertEquals(emptyList<String>(), find("github nowhere"))
        assertEquals(all.map { it.title }, find("   "))                // nothing typed: everything, as it came
    }

    @Test fun caseAndAccentsMakeNoDifference() {
        assertEquals(listOf("GitHub", "Parcel desk"), find("GITHUB"))
        assertEquals(listOf("Café Lumière"), find("cafe lumiere"))
        assertEquals(listOf("Café Lumière"), find("CAFÉ"))
        assertEquals("cafe lumiere", Search.fold("Café Lumière"))
        assertEquals("a capital that is a letter and a mark only once lowered", "istanbul", Search.fold("İstanbul"))
    }

    @Test fun theBestComeFirst() {
        // the name starts with it, then the name holds it, then it is only elsewhere (a username)
        assertEquals(listOf("GitHub", "Home Gitea", "Parcel desk"), find("git"))
        assertEquals(Search.NAME_STARTS, Search.rank(github, Search.words("git")))
        assertEquals(Search.NAME_HOLDS, Search.rank(gitea, Search.words("git")))
        assertEquals(Search.ELSEWHERE, Search.rank(relay, Search.words("git")))
        assertEquals("the words together, as typed, before the same words apart", Search.ELSEWHERE, Search.rank(github, Search.words("work account")))
        assertEquals(Search.SCATTERED, Search.rank(github, Search.words("account work")))
        // among equals the order they came in stays (the caller's: by use)
        val a = v("Made-up one", "x"); val b = v("Made-up two", "x")
        assertEquals(listOf("Made-up two", "Made-up one"), Search.ranked(listOf(b, a), "made") { it }.map { it.title })
    }

    @Test fun nothingSecretIsLookedInto() {
        for (secret in listOf("made-up-Sekret-9", "sekret", "JBSWY3DPEHPK3PXP", "jbswy", "HIDDENVALUE", "aaaa-bbbb"))
            assertNull("\"$secret\" finds nothing: a row appearing as a secret is typed would say what it is", Search.rank(github, Search.words(secret)))
        // a hidden field's NAME is found, its value never
        assertTrue(Kinds.matches(github, "recovery codes"))
        // a secret note's text is its secret
        val note = v("Safe at the cabin", notes = "left 12 right 30", kind = EntryVersion.KIND_NOTE)
        assertTrue(Kinds.matches(note, "cabin"))
        assertEquals(Kinds.of(EntryVersion.KIND_NOTE)?.fields?.any { it.slot == Kinds.Slot.NOTES && it.hidden } == true, !Kinds.matches(note, "right 30"))
    }
}
