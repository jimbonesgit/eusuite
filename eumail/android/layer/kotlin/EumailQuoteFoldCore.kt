package com.fsck.k9.message.html

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/**
 * eumail: the earlier mail quoted at a mail's end starts closed (Jim, 2026-12-22: "the quoated part below always is
 * expanded so scrolling between messages becomes long. it would be nice if quoted parts were collapsed and
 * expandable"; docs/EUMAIL.md §22). The phone's half of the computer's layer/ui/EumailQuotes.sys.mjs: the same
 * rules, the same made-up mails prove both (eumail/desktop/tests/quotes, android/tests/quotes_test.sh).
 *
 * What is a quote at the end: what mail programs mark as one (a cited blockquote, Gmail's gmail_quote, which is
 * also how this app draws the "> " lines of plain text, Yahoo's, Proton's, Outlook's reply blocks), with the line
 * that introduces it; what follows "-----Original Message-----" in plain text. Only when nothing of the writer's
 * own follows (a signature may): words written between quoted parts stay, with every quote above them. Never the
 * whole mail: one that is nothing but a quote or a forward is left open. A forwarded mail under a note of the
 * sender's own gets the control but starts open (Jim, 2026-12-22); "Hide forwarded mail" closes it by hand.
 * (This app has no search inside a mail, so nothing here has to open a quote for one.)
 *
 * The mail's page runs no script, so the control is a checkbox with its label and one style rule: the quoted
 * pieces carry an attribute and are hidden while the box is unticked. A web view too old for that rule (`:has`)
 * shows the mail whole, without the control. Nothing of the mail is removed or moved; bare text is wrapped in a
 * span so it can carry the attribute. Plain Kotlin and jsoup, no Android: checked on a computer.
 */
object EumailQuoteFoldCore {
    class Words(val showQuote: String, val hideQuote: String, val showForward: String, val hideForward: String)

    // (every blockquote: upstream's sanitiser takes the "cite" mark off the ones Thunderbird and Apple Mail write)
    private const val QUOTE = "blockquote, .gmail_quote_container, .gmail_quote, .yahoo_quoted, .protonmail_quote, " +
        ".tutanota_quote, .zmail_extra, .moz-forward-container"

    // Outlook's marks: from here to the end of the mail is the quoted one
    private const val TAIL = "#divRplyFwdMsg, [id$=_divRplyFwdMsg], #mail-editor-reference-message-container, " +
        "#OLK_SRC_BODY_SECTION, div[style*=border-top:solid][style*=padding:3.0pt 0], hr#stopSpelling"
    private const val PREFIX = ".moz-cite-prefix, .gmail_attr, #reply-intro"
    private const val SIGNATURE = ".moz-signature, .moz-txt-sig, .gmail_signature, [data-smartmail=gmail_signature], .k9mail-signature"
    private val SKIP = setOf("style", "script", "title", "head", "template", "noscript")

    private const val ORIGINAL = "Original Message|Original-Nachricht|Ursprüngliche Nachricht|Ursprüngliche Mail|Message d'origine|" +
        "Message original|Mensaje original|Messaggio originale|Oorspronkelijk bericht|Mensagem original|元のメッセージ"
    private const val FORWARDED = "Forwarded message|Weitergeleitete Nachricht|Message transféré|Message réexpédié|Mensaje reenviado|" +
        "Messaggio inoltrato|Doorgestuurd bericht|Mensagem encaminhada|転送されたメッセージ|転送メッセージ"
    private const val BEGIN = "Begin forwarded message|Anfang der weitergeleiteten Nachricht|Début du message réexpédié|Début du message transféré"
    private const val FROM = "From|Von|De|Da|Van|差出人"
    private val I = setOf(RegexOption.IGNORE_CASE)
    private val MARK = Regex(
        "(^|\\n)[ \\t]*(?:-{2,}[ \\t]*(?:$ORIGINAL|$FORWARDED)[ \\t]*-{2,}|(?:$BEGIN)[ \\t]*:|_{10,}(?=[ \\t]*\\n[ \\t]*(?:$FROM)[ \\t]*:))[ \\t]*(?=\\n|$)",
        I,
    )
    private val RULE = Regex("^[\\s\\u00a0]*_{10,}[\\s\\u00a0]*$")
    private val FROM_LINE = Regex("^[\\s\\u00a0]*(?:$FROM)[ \\t]*:", I)
    private val FORWARD = Regex("^[\\s\\u00a0-]*(?:$FORWARDED|$BEGIN)", I)
    private val SAYS = Regex("\\d|@|\\b(?:wrote|writes|schrieb|geschrieben|écrit|escribió|scritto|schreef|escreveu)\\b|書き|メッセージ", I)
    private val SAYS_HEAD = Regex("^[\\s\\u00a0]*(?:On|Am|Le|El|Il|Op|Em)\\s.{5,}")
    private val LAST_LINE = Regex("(?:^|\\n)([^\\n]*\\S[^\\n]*)\\s*$")
    private val ENDS_COLON = Regex("[:：][\\s\\u00a0]*$")
    private val TRAILING = Regex("\\n[\\s\\u00a0]*$")

    const val BOX = "eumail-q1"

    /** The style the control and the closed quote need, for the page's head. */
    const val STYLE = "<style>" +
        ".eumail-quote-box{position:absolute;opacity:0;width:1px;height:1px;margin:0;pointer-events:none}" +
        ".eumail-quote-toggle{display:none}" +
        "@supports selector(:has(*)){" +
        "@media screen{body:has(#$BOX:not(:checked)) [eumail-quoted]{display:none !important}}" +
        ".eumail-quote-toggle{display:inline-block;box-sizing:border-box;margin:8px 0;padding:0 14px;border-radius:8px;" +
        "font:500 13px/30px sans-serif;white-space:nowrap;color:inherit;background:rgba(128,128,128,0.22) !important;" +
        // (!important: upstream's dark page paints every element's ground with a rule of its own that is)
        "background:color-mix(in srgb,currentColor 13%,transparent) !important;-webkit-user-select:none;user-select:none;" +
        "-webkit-tap-highlight-color:transparent;" +
        // (a hairline too: the web view's own darkening of a dark page takes a faint ground away, and keeps a line)
        "border:1px solid rgba(128,128,128,0.5);border-color:color-mix(in srgb,currentColor 32%,transparent)}" +
        ".eumail-quote-box:focus-visible + .eumail-quote-toggle{outline:2px solid currentColor;outline-offset:1px}" +
        ".eumail-quote-toggle .eumail-hide,.eumail-quote-box:checked + .eumail-quote-toggle .eumail-show{display:none}" +
        ".eumail-quote-box:checked + .eumail-quote-toggle .eumail-hide{display:inline}" +
        "@media print{.eumail-quote-toggle{display:none}}" +
        "}</style>"

    private enum class Kind { TEXT, PICTURE, QUOTE, TAIL, PREFIX, SIGNATURE, RULE }
    private class Item(val kind: Kind, val node: Node, val at: Int = -1, val forward: Boolean = false, val part: Boolean = false)
    private class Intro(val node: TextNode, val at: Int, val first: TextNode?, val firstAt: Int, val own: Boolean)

    private fun says(t: String) = t.any { !it.isWhitespace() && it != '\u200b' && it != '\ufeff' }
    private fun own(items: List<Item>) = items.any { it.kind == Kind.TEXT || it.kind == Kind.PICTURE }

    /** What stands in the mail, in its order: the writer's own text and pictures, quotes, signatures. */
    private fun read(root: Element): MutableList<Item> {
        val items = mutableListOf<Item>()
        fun walk(n: Node) {
            for (c in n.childNodes()) {
                if (c is TextNode) {
                    if (says(c.wholeText)) items += Item(Kind.TEXT, c)
                } else if (c is Element) {
                    val tag = c.normalName()
                    when {
                        tag in SKIP || c.hasClass("eumail-quote-toggle") || c.hasClass("eumail-quote-box") -> {}
                        c.`is`(TAIL) -> items += Item(Kind.TAIL, c)
                        c.`is`(QUOTE) -> items += Item(Kind.QUOTE, c)
                        c.`is`(PREFIX) -> if (says(c.text())) items += Item(Kind.PREFIX, c)
                        c.`is`(SIGNATURE) -> items += Item(Kind.SIGNATURE, c)
                        else -> {
                            if (tag == "img") items += Item(Kind.PICTURE, c)
                            if (tag == "hr") items += Item(Kind.RULE, c)
                            walk(c)
                        }
                    }
                }
            }
        }
        walk(root)
        return items
    }

    /** The line introducing a quote ("On Thursday, Anna wrote:"), at the end of the text before it. */
    private fun introduced(items: List<Item>, i: Int): Intro? {
        val item = items.getOrNull(i) ?: return null
        if (item.kind != Kind.TEXT) return null
        val node = item.node as TextNode
        val data = node.wholeText
        val m = LAST_LINE.find(data) ?: return null
        val line = m.groupValues[1]
        if (line.length > 240 || !ENDS_COLON.containsMatchIn(line) || !SAYS.containsMatchIn(line)) return null
        val at = data.length - m.value.length + (if (m.value.startsWith("\n")) 1 else 0)
        var first: TextNode? = null
        var firstAt = 0
        var before = i
        // a long line a program broke in two: "On Thu, 19 Nov 2026 at 10:00, Anna <anna@…>" / "wrote:"
        if (line.trim().length <= 14 && !says(data.substring(0, at))) {
            var joined = ""
            var k = i - 1
            while (k >= 0 && k >= i - 3 && items[k].kind == Kind.TEXT && !items[k].part) {
                val d = TRAILING.replace((items[k].node as TextNode).wholeText, "")
                val nl = d.lastIndexOf('\n')
                joined = d.substring(nl + 1) + joined
                if (SAYS_HEAD.containsMatchIn(joined)) {
                    first = items[k].node as TextNode
                    firstAt = nl + 1
                    before = k
                    break
                }
                if (nl >= 0) break
                k--
            }
        }
        val kept = if (first != null) first.wholeText.substring(0, firstAt) else data.substring(0, at)
        return Intro(node, at, first, firstAt, says(kept) || own(items.subList(0, before)))
    }

    /** The text node from [at] on, in a span of its own (bare text cannot carry an attribute). */
    private fun wrap(node: TextNode, at: Int): Element {
        val rest = if (at > 0) node.splitText(at) else node
        rest.wrap("<span></span>")
        return rest.parent() as Element
    }

    private fun hide(n: Node, sink: MutableList<Element>): Node {
        val e: Element = when (n) {
            is TextNode -> if (says(n.wholeText)) wrap(n, 0) else return n
            is Element -> n
            else -> return n
        }
        if (n is Element) {
            if (e.hasClass("eumail-quote-toggle") || e.hasClass("eumail-quote-box") || e.`is`(SIGNATURE)) return e
            val loose = !e.`is`(QUOTE) && e.select(SIGNATURE).any { sig -> sig.parents().takeWhile { it !== e }.none { it.`is`(QUOTE) } }
            if (loose) {
                // a box holding the writer's signature besides quoted things: its pieces one by one, the signature stays
                var c: Node? = e.childNodes().firstOrNull()
                while (c != null) c = hide(c, sink).nextSibling()
                return e
            }
        }
        e.attr("eumail-quoted", "")
        sink.add(e)
        return e
    }

    /** True when [html]'s end holds a quote this would close. */
    fun folds(html: String): Boolean = fold(html, Words("", "", "", "")) !== html

    /** The mail's page with the quote at its end closed behind the control; [html] itself when there is none. */
    fun fold(html: String, words: Words): String {
        if (!html.contains('<')) return html
        val doc = Jsoup.parse(html)
        val body = doc.body() ?: return html
        if (body.selectFirst(".eumail-quote-box") != null) return html   // done already
        val items = read(body)
        // plain text's own marks: the rest of the mail from such a line on
        for (i in items.indices) {
            val it = items[i]
            val next = items.getOrNull(i + 1)
            // a ruled line, then "From: …": Outlook's header of the quoted mail (plain text's line of underscores is drawn as a rule)
            if (it.kind == Kind.RULE && next?.kind == Kind.TEXT && FROM_LINE.containsMatchIn((next.node as TextNode).wholeText)) {
                items[i] = Item(Kind.TAIL, it.node)
                break
            }
            if (it.kind != Kind.TEXT) continue
            val data = (it.node as TextNode).wholeText
            val m = MARK.find(data)
            if (m != null) {
                items[i] = Item(Kind.TAIL, it.node, m.range.first + m.groupValues[1].length, FORWARD.containsMatchIn(m.value.trim()))
                if (says(data.substring(0, m.range.first))) items.add(i, Item(Kind.TEXT, it.node, part = true))
                break
            }
            if (RULE.matches(data) && next?.kind == Kind.TEXT && FROM_LINE.containsMatchIn((next.node as TextNode).wholeText)) {
                items[i] = Item(Kind.TAIL, it.node, 0)
                break
            }
        }
        var start = items.indexOfFirst { it.kind == Kind.TAIL }
        if (start < 0) {
            // the last quote, with nothing of the writer's own after it
            start = items.indexOfLast { it.kind == Kind.QUOTE }
            if (start < 0 || items.drop(start + 1).any { it.kind == Kind.TEXT || it.kind == Kind.PREFIX }) return html
        }
        // quotes standing right before it belong to it (a phone's reply is two of them; a line introducing one)
        while (start > 0 && (items[start - 1].kind == Kind.QUOTE || items[start - 1].kind == Kind.PREFIX)) start--
        val head = items[start]
        val intro = if (head.kind == Kind.QUOTE) introduced(items, start - 1) else null
        if (!(intro?.own ?: own(items.subList(0, start)))) return html   // the mail is nothing but this: left open
        val headElement = head.node as? Element
        val forward = head.forward || headElement != null &&
            (headElement.`is`(".moz-forward-container") || FORWARD.containsMatchIn(headElement.text().take(200)))

        var first: Node = when {
            intro != null -> if (intro.first != null) wrap(intro.first, intro.firstAt) else wrap(intro.node, intro.at)
            head.at >= 0 -> wrap(head.node as TextNode, head.at)
            else -> head.node
        }
        // Outlook rules a line above the quoted mail's header: it goes with it
        if (head.kind == Kind.TAIL && first is Element) {
            var rule = first.previousSibling()
            while (rule != null && rule !is Element && !(rule is TextNode && says(rule.wholeText))) rule = rule.previousSibling()
            if (rule is Element && rule.normalName() == "hr") first = rule
        }
        val hidden = mutableListOf<Element>()
        // from there to the end of the mail
        var n: Node? = first
        while (n != null && n !== body) {
            var s: Node? = if (n === first) n else n.nextSibling()
            while (s != null) s = hide(s, hidden).nextSibling()
            n = n.parent()
        }
        // (an empty mark with nothing after it: no quote there)
        if (hidden.none { it.hasText() || it.normalName() == "img" || it.selectFirst("img") != null }) return html

        val box = doc.createElement("input").attr("type", "checkbox").attr("id", BOX).addClass("eumail-quote-box")
        // a forwarded mail under a note is usually the point: the control is there to close it, it starts open
        if (forward) box.attr("checked", "checked")
        val label = doc.createElement("label").attr("for", BOX).addClass("eumail-quote-toggle")
        label.appendElement("span").addClass("eumail-show").text(if (forward) words.showForward else words.showQuote)
        label.appendElement("span").addClass("eumail-hide").text(if (forward) words.hideForward else words.hideQuote)
        val firstShown = hidden.first()
        firstShown.before(box)
        firstShown.before(label)
        doc.head().append(STYLE)
        doc.outputSettings().prettyPrint(false).indentAmount(0)
        return doc.html()
    }
}
