package com.eumeter.eubooks.core

import org.jsoup.Jsoup

/**
 * ALL BOOKS AT ONCE, FROM KINDLE IN A BROWSER (docs/EUBOOKS.md, "All books at once"; Jim,
 * 2026-12-19: "build b3 behind a switch, off by default").
 *
 * Kindle lets a person export one book's notes at a time. The helper here is the one way
 * past that: a small script the PERSON runs in their own browser, on their own signed-in
 * notebook page (read.amazon.com/notebook), that reads every book's highlights the way
 * the page itself does and downloads ONE file. eubooks never runs it, never contacts
 * Amazon and has no internet: it only shows the helper (to copy, or as a page with a
 * link to drag to the bookmarks bar) and reads the file it saves, through the same door
 * as everything else ([KindleIntake]).
 *
 * The script is `kindle-helper.js` beside this class, readable as it is; the bookmarklet
 * is the same code made into one address.
 */
object KindleHelper {

    /** The helper as a person reads it (and pastes it into a browser's console). */
    val script: String by lazy {
        KindleHelper::class.java.getResourceAsStream("kindle-helper.js")!!.use { String(it.readBytes(), Charsets.UTF_8) }
    }

    /**
     * The same code as a bookmark's address: joined into one line (the script has only block
     * comments and explicit semicolons for this), the comments left out, and every character
     * outside encodeURIComponent's unreserved set written as %XX, so that no browser reads a
     * character of it differently.
     */
    val bookmarklet: String by lazy { "javascript:" + encode(oneLine(script)) }

    internal fun oneLine(js: String): String =
        js.replace(Regex("""/\*[\s\S]*?\*/"""), " ").lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.!~*'()"

    internal fun encode(s: String): String {
        val out = StringBuilder(s.length * 2)
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF)
            if (c < 128 && UNRESERVED.indexOf(c.toChar()) >= 0) out.append(c.toChar())
            else out.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
        return out.toString()
    }

    /**
     * A page of our own, opened from the computer in the person's browser: the link to drag to
     * the bookmarks bar, and the same code to paste into the console. Nothing on it runs by
     * itself and it loads nothing from anywhere.
     */
    fun page(): String {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        return """<!DOCTYPE html>
<html><head><meta charset="utf-8"><title>eubooks: all your Kindle notes at once</title>
<style>
body{background:#0D0A08;color:#EFE7DC;font:16px/1.5 system-ui,sans-serif;max-width:44em;margin:2em auto;padding:0 1em}
a.helper{display:inline-block;padding:10px 18px;border-radius:20px;background:#3A2E22;color:#F2A33A;text-decoration:none;font-weight:600}
textarea{width:100%;height:14em;background:#1A1511;color:#EFE7DC;border:1px solid #3A2E22;border-radius:8px;font:12px/1.4 monospace}
li{margin:.4em 0} .quiet{color:#B5A898;font-size:.9em}
</style></head><body>
<h1>All your Kindle notes at once</h1>
<ol>
<li>Drag this link to your browser's bookmarks bar (Ctrl+Shift+B shows the bar): <a class="helper" href="${esc(bookmarklet)}">eubooks: Kindle notes</a></li>
<li>Open <b>read.amazon.com/notebook</b> and sign in as you usually do.</li>
<li>Click <b>eubooks: Kindle notes</b> in the bookmarks bar. A small box counts the books; it waits a second between books, so many books take a few minutes.</li>
<li>Your browser saves one file, <b>kindle-notebook-(date).html</b>, in Downloads. Put it in eubooks' From Kindle folder, or drop it on eubooks' window. If "Also look in Downloads" is on in eubooks, it is found by itself.</li>
</ol>
<p class="quiet">It only reads your notebook page. It changes nothing, sends nothing anywhere, and eubooks itself never contacts Amazon.</p>
<h2>No bookmarks bar?</h2>
<p>On the notebook page, open the console (F12, then Console), paste this, and press Enter. (Chrome asks you to type "allow pasting" the first time.)</p>
<textarea readonly onclick="this.select()">${esc(script)}</textarea>
</body></html>
"""
    }
}

/**
 * THE ONE FILE THE HELPER SAVES ([KindleHelper]): every book from the person's notebook page.
 *
 * ```
 * <meta name="generator" content="eubooks-kindle-notebook 1">
 * <section class="eubooks-book" data-asin="B00…">
 *   <h2 class="eubooks-title">Pride and Prejudice</h2><p class="eubooks-author">Jane Austen</p>
 *   <div class="eubooks-entry" data-kind="highlight" data-colour="yellow" data-location="1234" data-page="12">
 *     <p class="eubooks-where">yellow highlight · page 12 · location 1234</p>
 *     <p class="eubooks-words">…</p><p class="eubooks-note">the person's note</p>
 *   </div>
 * ```
 * Ours, so read by its own names; Amazon's are only in the helper. A book with no notes, or one
 * the helper could not read, brings nothing. The entries are the web notebook's ([KindleWebNotebook.SOURCE]):
 * the same page, so the same highlight saved one book at a time and all at once is one.
 */
object KindleAllBooks {
    const val MARK = "eubooks-kindle-notebook"

    fun looksLike(head: String): Boolean = head.contains(MARK)

    fun parse(html: String): List<KindleBook> {
        val doc = Jsoup.parse(html)
        return doc.select("section.eubooks-book").mapNotNull { s ->
            val title = s.selectFirst(".eubooks-title")?.text()?.trim().orEmpty()
            val author = s.selectFirst(".eubooks-author")?.text()?.trim().orEmpty()
            val clips = ArrayList<KindleClip>()
            for (e in s.select("div.eubooks-entry")) {
                val words = e.selectFirst(".eubooks-words")?.wholeText()?.trim().orEmpty()
                if (words.isEmpty()) continue
                val note = e.selectFirst(".eubooks-note")?.wholeText()?.trim().orEmpty()
                val loc = e.attr("data-location").filter { it.isDigit() }.toIntOrNull()
                val page = e.attr("data-page").trim()
                if (e.attr("data-kind") == "note") {
                    clips += KindleClip(Kind.NOTE, words, page = page, locStart = loc, source = KindleWebNotebook.SOURCE, seq = clips.size)
                } else {
                    clips += KindleClip(Kind.HIGHLIGHT, words, colour = e.attr("data-colour").trim().lowercase(), page = page, locStart = loc,
                        source = KindleWebNotebook.SOURCE, seq = clips.size, maybeCut = true, note = note)
                }
            }
            if (clips.isEmpty()) null else KindleBook(title, author, clips)
        }
    }
}
