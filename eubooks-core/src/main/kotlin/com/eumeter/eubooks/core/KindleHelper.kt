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
     * A page of our own, opened from the computer in the person's browser: the button to drag to
     * the bookmarks bar, the same thing to copy into a new bookmark, a line per kind of browser, and
     * the code to paste into the console. It loads nothing from anywhere; its only script copies the
     * helper when its Copy button is pressed. [notebook]: the address of the person's Kindle notebook
     * page when they chose their Amazon in eubooks, shown as a link THEY click; null leaves the words.
     */
    fun page(notebook: String? = null): String {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val open = if (notebook != null) """Open <a href="${esc(notebook)}" target="_blank" rel="noopener">${esc(notebook.removePrefix("https://"))}</a>, Kindle's page of your notes and highlights, and sign in as you usually do."""
            else "Open Kindle's page of your notes and highlights (<b>read.amazon.com/notebook</b>, or your country's Amazon) and sign in as you usually do."
        return """<!DOCTYPE html>
<html><head><meta charset="utf-8"><title>eubooks: all your Kindle notes at once</title>
<style>
body{background:#0D0A08;color:#EFE7DC;font:16px/1.5 system-ui,sans-serif;max-width:44em;margin:2em auto;padding:0 1em}
a{color:#F2A33A}
a.helper,button{display:inline-block;padding:10px 18px;border-radius:20px;border:0;background:#3A2E22;color:#F2A33A;text-decoration:none;font:600 16px system-ui,sans-serif;cursor:pointer}
textarea{width:100%;height:10em;background:#1A1511;color:#EFE7DC;border:1px solid #3A2E22;border-radius:8px;font:12px/1.4 monospace}
li{margin:.6em 0} .quiet{color:#B5A898;font-size:.9em} h2{font-size:1.1em;margin-top:2em} dt{font-weight:600;margin-top:.8em} dd{margin:0}
</style></head><body>
<h1>All your Kindle notes at once</h1>
<p class="quiet">eubooks has no internet and cannot sign in to Amazon. So you run this small helper yourself, in this browser, on Kindle's own page of your notes. It reads that page and saves one file; eubooks reads the file.</p>
<ol>
<li>Drag this button to your browser's bookmarks bar: <a class="helper" href="${esc(bookmarklet)}" onclick="alert('Drag me to the bookmarks bar. On Kindle\'s page of your notes, click me there.');return false">eubooks: Kindle notes</a><br>
<span class="quiet">No bar showing? Ctrl+Shift+B shows it (Cmd+Shift+B on a Mac). Other ways are below.</span></li>
<li>$open</li>
<li>On that page, click <b>eubooks: Kindle notes</b> in the bookmarks bar. A small box in the corner counts your books, about one a second. Leave the page open until it says <b>saved</b>.</li>
<li>Your browser saves one file, <b>kindle-notebook-(date).html</b>. With eubooks' Bring your Kindle page open and looking in Downloads, it is taken in by itself. Otherwise drop the file on eubooks' window.</li>
</ol>
<p class="quiet">The helper only reads your notebook page. It changes nothing there, sends nothing anywhere but into the file it saves, and eubooks itself never contacts Amazon. Kindle gives out at most what each book's publisher allows; the box says for how many books some highlights stayed hidden.</p>

<h2>Other ways to get the helper in</h2>
<p><button id="copy" onclick="var t=document.getElementById('mark');t.select();try{navigator.clipboard.writeText(t.value)}catch(e){document.execCommand('copy')}this.textContent='Copied'">Copy the helper</button> <span class="quiet">then, for your browser:</span></p>
<textarea id="mark" readonly onclick="this.select()" style="height:3em">${esc(bookmarklet)}</textarea>
<dl>
<dt>Firefox (and eubrowser)</dt><dd>Menu, Bookmarks, Manage bookmarks. Right-click Bookmarks Toolbar, Add Bookmark. Name it eubooks, paste the helper as its URL, Save. To show the bar: Ctrl+Shift+B.</dd>
<dt>Chrome, Edge, Brave, Vivaldi, Opera</dt><dd>Show the bar with Ctrl+Shift+B. Right-click the bar, Add page. Name it eubooks, paste the helper as its URL, Save. Or without a bookmark: on Kindle's page, click the address bar, type <b>javascript:</b> and then paste (these browsers take the word javascript: off a pasted address, so it must be typed), and press Enter.</dd>
<dt>Safari</dt><dd>View, Show Favourites Bar. Bookmark any page into the bar, then right-click it, Edit Address, and paste the helper.</dd>
<dt>Any browser, without a bookmark</dt><dd>On Kindle's page press F12 and choose Console. Paste the code below and press Enter. (The browser may first ask you to type "allow pasting".)</dd>
</dl>
<textarea readonly onclick="this.select()">${esc(script)}</textarea>

<h2>If something does not work</h2>
<dl>
<dt>Amazon asks you to sign in again half way</dt><dd>The helper saves what it has read. Sign in, go back to the notes page and click the bookmark again: it reads only the books still missing, and eubooks puts the files together.</dd>
<dt>The box says the page is not what it expects</dt><dd>Amazon has changed its page. Press <b>Copy what I saw</b> in the box and send that to whoever looks after eubooks. It holds counts and the page's own element names, never a title or a word of a book.</dd>
<dt>No file appears</dt><dd>Press <b>Save the file again</b> in the box, and allow this page to download if the browser asks.</dd>
</dl>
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
 *
 * Since format 2 the file also says, per book, how many highlights Kindle's page says it has (`data-said-highlights`),
 * whether some stayed hidden by the publisher's limit (`data-limit`), and why a book was not read (`data-failed`); and
 * in `.eubooks-about` how many books the page listed (`data-listed`). [report] reads those: counts to check against
 * Kindle's own.
 */
object KindleAllBooks {
    const val MARK = "eubooks-kindle-notebook"

    fun looksLike(head: String): Boolean = head.contains(MARK)

    /** One book as the helper's file tells of it, whether or not it brought any notes. */
    data class Told(val title: String, val author: String, val highlights: Int, val notes: Int,
        /** How many highlights Kindle's own page says the book has; -1 when the page did not say. */ val saidHighlights: Int,
        /** Some highlights stayed hidden by the publisher's limit. */ val limited: Boolean,
        /** Why the helper could not read it; empty when it did. */ val failed: String)

    /** What one helper file tells: [listed] books stood on Kindle's page (-1: an older file that did not say), and each book it holds. */
    data class Report(val listed: Int, val books: List<Told>) {
        val notRead: List<Told> get() = books.filter { it.failed.isNotEmpty() }
        val limited: List<Told> get() = books.filter { it.limited }
        val withoutNotes: Int get() = books.count { it.failed.isEmpty() && it.highlights == 0 && it.notes == 0 }
    }

    fun report(html: String): Report {
        val doc = Jsoup.parse(html)
        val listed = doc.selectFirst(".eubooks-about")?.attr("data-listed")?.toIntOrNull() ?: -1
        return Report(listed, doc.select("section.eubooks-book").map { s ->
            val entries = s.select("div.eubooks-entry")
            Told(s.selectFirst(".eubooks-title")?.text()?.trim().orEmpty(), s.selectFirst(".eubooks-author")?.text()?.trim().orEmpty(),
                entries.count { it.attr("data-kind") != "note" }, entries.count { it.attr("data-kind") == "note" || it.selectFirst(".eubooks-note") != null },
                s.attr("data-said-highlights").toIntOrNull() ?: -1, s.attr("data-limit") == "1", s.attr("data-failed").trim())
        })
    }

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
