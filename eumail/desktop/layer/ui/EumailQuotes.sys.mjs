/* The earlier mail quoted at a mail's end starts closed (Jim, 2026-12-22: "the quoated part below always is
 * expanded so scrolling between messages becomes long. it would be nice if quoted parts were collapsed and
 * expandable"; docs/EUMAIL.md §22). One small quiet control stands where the quote begins, "Show quoted text";
 * a press opens it in place, another closes it. In a conversation and in a mail read on its own alike: this is
 * attached to every one of Thunderbird's message pages (about:message), which the conversation view is made of.
 *
 * What is a quote at the end:
 *   - what mail programs mark as one (Thunderbird's and Apple Mail's cited blockquote, Gmail's gmail_quote,
 *     Yahoo's, Proton's, Outlook's reply blocks on the web, on the phone and on the desktop), with the line that
 *     introduces it ("On … wrote:");
 *   - in a mail of plain text, the "> " lines Thunderbird draws as a quote, and what follows a line such as
 *     "-----Original Message-----";
 *   - only when nothing of the writer's own follows it (a signature may). Words written between quoted parts
 *     stay as written, with every quote above them; then only the quoted part after the last of them closes.
 *   - never the whole mail: a mail that is nothing but a quote or a forward is left open.
 *   - a forwarded mail under a note of the sender's own gets the control but starts OPEN (Jim, 2026-12-22: the
 *     forwarded mail is usually the point); "Hide forwarded mail" closes it by hand.
 *
 * Search in a mail (Ctrl+F) reaches a closed quote: text that is not drawn is not found by the engine, so when the
 * words sought stand in a closed quote it is opened and the search asked again (`watchFind`); stepping through the
 * matches then goes through it as through any text. Closed again by hand it stays closed until the next search.
 *
 * Nothing of the mail is removed, moved or rewritten: the quoted pieces get an attribute, a style sheet of ours
 * hides them on a screen only (print shows the whole mail and leaves the control out), bare text is wrapped in a
 * span so that it can carry the attribute. Reply and Forward read the mail from its folder, not from this page.
 * What a quote would fetch is Thunderbird's to block, as before: a closed quote asks for nothing more or less.
 *
 * Settings: "Quoted text starts closed" (eumail.quotes.fold). Off: every mail whole, as Thunderbird shows it.
 */
const PREF = "eumail.quotes.fold";
let H = { report() {} };
export function setup(helpers) {
  H = helpers;
  try { Services.prefs.addObserver(PREF, () => { for (const win of pages()) apply(win); }); } catch (e) { H.report("quotes", e); }
}
export const on = () => { try { return Services.prefs.getBoolPref(PREF, true); } catch (e) { return true; } };

// a mail's text as Thunderbird lays it: each text part of the mail in a box of its own
const PART = ".moz-text-html, .moz-text-plain, .moz-text-flowed";
// a quoted mail, as the programs that write mail mark it
const QUOTE = [
  'blockquote[type="cite"]', ".gmail_quote_container", ".gmail_quote", ".yahoo_quoted", ".protonmail_quote", ".tutanota_quote",
  ".zmail_extra", ".moz-forward-container", 'blockquote[style*="border-left" i]',
].join(", ");
// Outlook's marks: from here to the end of the mail is the quoted one (its header lines, then its text, unmarked)
const TAIL = [
  "#divRplyFwdMsg", '[id$="_divRplyFwdMsg"]', "#mail-editor-reference-message-container", "#OLK_SRC_BODY_SECTION",
  'div[style*="border-top:solid" i][style*="padding:3.0pt 0" i]', "hr#stopSpelling",
].join(", ");
// the line that introduces a quote, where the program marks it
const PREFIX = ".moz-cite-prefix, .gmail_attr, #reply-intro";
const SIGNATURE = '.moz-signature, .moz-txt-sig, .gmail_signature, [data-smartmail="gmail_signature"]';
const SKIP = /^(style|script|title|head|template|noscript)$/;

// plain text: "-----Original Message-----" and its like in the languages mail is most written in here
const ORIGINAL = "Original Message|Original-Nachricht|Ursprüngliche Nachricht|Ursprüngliche Mail|Message d'origine|Message original|Mensaje original|Messaggio originale|Oorspronkelijk bericht|Mensagem original|元のメッセージ";
const FORWARDED = "Forwarded message|Weitergeleitete Nachricht|Message transféré|Message réexpédié|Mensaje reenviado|Messaggio inoltrato|Doorgestuurd bericht|Mensagem encaminhada|転送されたメッセージ|転送メッセージ";
const BEGIN = "Begin forwarded message|Anfang der weitergeleiteten Nachricht|Début du message réexpédié|Début du message transféré";
const FROM = "From|Von|De|Da|Van|差出人";
const MARK = new RegExp("(^|\\n)[ \\t]*(?:-{2,}[ \\t]*(?:" + ORIGINAL + "|" + FORWARDED + ")[ \\t]*-{2,}|(?:" + BEGIN + ")[ \\t]*:|_{10,}(?=[ \\t]*\\n[ \\t]*(?:" + FROM + ")[ \\t]*:))[ \\t]*(?=\\n|$)", "i");
const RULE = /^\s*_{10,}\s*$/, FROM_LINE = new RegExp("^\\s*(?:" + FROM + ")[ \\t]*:", "i");
const FORWARD = new RegExp("^[\\s -]*(?:" + FORWARDED + "|" + BEGIN + ")", "i");
// "On Thursday, Anna wrote:" in a mail of plain text: a last line ending in a colon that names a date, an address or the writing
const SAYS = /\d|@|\b(?:wrote|writes|schrieb|geschrieben|écrit|escribió|scritto|schreef|escreveu)\b|書き|メッセージ/i;
const SAYS_HEAD = /^\s*(?:On|Am|Le|El|Il|Op|Em)\s.{5,}/;

const STYLE = `
  @media screen { [eumail-quoted]:not([eumail-open]) { display: none !important; } }
  .eumail-quote-toggle { all: unset !important; display: inline-block !important; box-sizing: border-box !important; margin: 8px 0 !important;
    padding: 0 12px !important; border-radius: 8px !important; font: 500 12px/24px "Noto Sans", sans-serif !important; white-space: nowrap !important;
    cursor: pointer !important; user-select: none !important; color: inherit !important; background: color-mix(in srgb, currentColor 11%, transparent) !important; }
  .eumail-quote-toggle:hover { background: color-mix(in srgb, currentColor 19%, transparent) !important; }
  .eumail-quote-toggle:focus-visible { outline: 2px solid currentColor !important; outline-offset: 1px !important; }
  @media print { .eumail-quote-toggle { display: none !important; } }
`;
const WORDS = { quote: ["Show quoted text", "Hide quoted text"], forward: ["Show forwarded mail", "Hide forwarded mail"] };

const says = t => t.replace(/[\s\u00a0\u200b\ufeff]+/g, "") != "";

/** What stands in one part of a mail, in its order: the writer's own text and pictures, quotes, signatures. */
function read(part) {
  const doc = part.ownerDocument, NF = doc.defaultView.NodeFilter, items = [];
  const walker = doc.createTreeWalker(part, NF.SHOW_ELEMENT | NF.SHOW_TEXT, { acceptNode(n) {
    if (n.nodeType == 3) return NF.FILTER_ACCEPT;
    if (SKIP.test(n.localName) || n.classList.contains("eumail-quote-toggle")) return NF.FILTER_REJECT;
    if (n.matches(TAIL)) { items.push({ kind: "tail", node: n }); return NF.FILTER_REJECT; }
    if (n.matches(QUOTE)) { items.push({ kind: "quote", node: n }); return NF.FILTER_REJECT; }
    if (n.matches(PREFIX)) { if (says(n.textContent)) items.push({ kind: "prefix", node: n }); return NF.FILTER_REJECT; }
    if (n.matches(SIGNATURE)) { items.push({ kind: "signature", node: n }); return NF.FILTER_REJECT; }
    if (n.localName == "img") items.push({ kind: "picture", node: n });
    if (n.localName == "hr") items.push({ kind: "rule", node: n });
    return NF.FILTER_SKIP;
  } });
  while (walker.nextNode()) {
    const n = walker.currentNode;
    if (says(n.data)) items.push({ kind: "text", node: n });
  }
  return items;
}

/** The text node from [at] on, in a span of its own (bare text cannot carry an attribute). */
function wrap(node, at) {
  const doc = node.ownerDocument, rest = at > 0 ? node.splitText(at) : node, span = doc.createElement("span");
  rest.replaceWith(span); span.append(rest);
  return span;
}

/** The line introducing a quote, at the end of the text before it. Answers the piece to hide and whether text of the writer's is left before it. */
function introduced(items, i) {
  const item = items[i];
  if (!item || item.kind != "text") return null;
  const data = item.node.data, m = /(?:^|\n)([^\n]*\S[^\n]*)\s*$/.exec(data);
  if (!m || m[1].length > 240 || !/[:：]\s*$/.test(m[1]) || !SAYS.test(m[1])) return null;
  const at = data.length - m[0].length + (m[0][0] == "\n" ? 1 : 0);
  let first = null, before = i;
  // a long line a program broke in two: "On Thu, 19 Nov 2026 at 10:00, Anna <anna@…>" / "wrote:". Its beginning is
  // looked for in the text just before (an address in it is a link, so a piece of its own)
  if (m[1].trim().length <= 14 && !says(data.slice(0, at))) {
    let line = "";
    for (let k = i - 1; k >= 0 && k >= i - 3 && items[k].kind == "text" && !items[k].part; k--) {
      const d = items[k].node.data.replace(/\n\s*$/, ""), nl = d.lastIndexOf("\n");
      line = d.slice(nl + 1) + line;
      if (SAYS_HEAD.test(line)) { first = { node: items[k].node, at: nl + 1 }; before = k; break; }
      if (nl >= 0) break;
    }
  }
  const own = says(first ? first.node.data.slice(0, first.at) : data.slice(0, at)) || items.slice(0, before).some(x => x.kind == "text" || x.kind == "picture");
  return { at, node: item.node, first, own };
}

/** Where the quote at the end of this part begins, or null: nothing to close. Changes nothing. */
function plan(part) {
  const items = read(part);
  // plain text's own marks: the rest of the mail from such a line on
  for (let i = 0; i < items.length; i++) {
    const it = items[i];
    // a ruled line, then "From: …": Outlook's header of the quoted mail
    if (it.kind == "rule" && items[i + 1]?.kind == "text" && FROM_LINE.test(items[i + 1].node.data)) { items[i] = { kind: "tail", node: it.node }; break; }
    if (it.kind != "text") continue;
    const m = MARK.exec(it.node.data);
    if (m) { items[i] = { kind: "tail", node: it.node, at: m.index + m[1].length, forward: FORWARD.test(m[0].trim()) }; if (says(it.node.data.slice(0, m.index))) items.splice(i, 0, { kind: "text", node: it.node, part: true }); break; }
    if (RULE.test(it.node.data) && items[i + 1]?.kind == "text" && FROM_LINE.test(items[i + 1].node.data)) { items[i] = { kind: "tail", node: it.node, at: 0 }; break; }
  }
  let start = items.findIndex(x => x.kind == "tail");
  if (start < 0) {
    // the last quote, with nothing of the writer's own after it
    start = items.findLastIndex(x => x.kind == "quote");
    if (start < 0 || items.slice(start + 1).some(x => x.kind == "text" || x.kind == "prefix")) return null;
  }
  // quotes standing right before it belong to it (a phone's reply is two of them; a line introducing one)
  while (start > 0 && (items[start - 1].kind == "quote" || items[start - 1].kind == "prefix")) start--;
  const head = items[start];
  const intro = head.kind == "quote" ? introduced(items, start - 1) : null;
  const own = intro ? intro.own : items.slice(0, start).some(x => x.kind == "text" || x.kind == "picture");
  if (!own) return null;   // the mail is nothing but this: left open
  const text = head.at === undefined ? (head.node.textContent || "").slice(0, 200) : "";
  const forward = !!head.forward || head.node.nodeType == 1 && (head.node.matches(".moz-forward-container") || FORWARD.test(text));
  return { head, intro, forward };
}

function hide(node, group, sink) {
  if (node.nodeType == 3) { if (!says(node.data)) return node; node = wrap(node, 0); }
  else if (node.nodeType != 1 || node.classList.contains("eumail-quote-toggle") || node.matches(SIGNATURE)) return node;
  else if (!node.matches(QUOTE) && node.querySelector(SIGNATURE) && ![...node.querySelectorAll(SIGNATURE)].every(s => s.parentElement.closest(QUOTE))) {
    // a box holding the writer's signature besides quoted things: its pieces one by one, the signature stays
    for (let c = node.firstChild; c; c = c.nextSibling) c = hide(c, group, sink);
    return node;
  }
  node.setAttribute("eumail-quoted", group);
  sink.push(node);
  return node;
}

let groups = 0;
function foldPart(part) {
  const p = plan(part);
  if (!p) return false;
  const doc = part.ownerDocument, group = String(++groups), hidden = [];
  let first;
  if (p.intro) {
    first = p.intro.first ? wrap(p.intro.first.node, p.intro.first.at) : wrap(p.intro.node, p.intro.at);
  } else first = p.head.at === undefined ? p.head.node : wrap(p.head.node, p.head.at);
  // Outlook rules a line above the quoted mail's header: it goes with it
  if (p.head.kind == "tail" && first.nodeType == 1) {
    let rule = first.previousSibling;
    while (rule && rule.nodeType != 1 && !says(rule.data || "")) rule = rule.previousSibling;
    if (rule?.localName == "hr") first = rule;
  }
  const b = doc.createElement("button");
  b.className = "eumail-quote-toggle"; b.type = "button";
  b.dataset.eumailGroup = group; b.dataset.eumailKind = p.forward ? "forward" : "quote";
  first.before(b);
  // from there to the end of this part of the mail
  for (let n = first; n && n != part; n = n.parentNode) {
    for (let s = n == first ? n : n.nextSibling; s; s = s.nextSibling) s = hide(s, group, hidden);
  }
  // (an empty mark with nothing after it: no quote there)
  if (!hidden.some(n => says(n.textContent) || n.localName == "img" || n.querySelector("img"))) {
    b.remove();
    for (const n of hidden) n.removeAttribute("eumail-quoted");
    return false;
  }
  label(b, false);
  if (p.forward) open(b, true);   // a forward is usually the point of the mail: there to be closed, not to be opened
  return true;
}
function label(b, open) {
  b.textContent = WORDS[b.dataset.eumailKind == "forward" ? "forward" : "quote"][open ? 1 : 0];
  b.setAttribute("aria-expanded", String(open));
}

/** Closes the quote at the end of the mail this document shows. True when there is one. Does nothing a second time. */
export function fold(doc) {
  const body = doc?.body;
  if (!body) return false;
  if (body.querySelector(".eumail-quote-toggle")) return true;
  if (!doc.getElementById("eumailQuoteStyle")) {
    const style = doc.createElement("style");
    style.id = "eumailQuoteStyle"; style.textContent = STYLE;
    (doc.head || doc.documentElement).appendChild(style);
    doc.addEventListener("click", pressed, true);
  }
  const parts = [...body.querySelectorAll(PART)].filter(p => !p.parentElement.closest(PART + ", " + QUOTE));
  let any = false;
  for (const part of parts.length ? parts : [body]) { try { any = foldPart(part) || any; } catch (e) { H.report("quotes", e); } }
  return any;
}
/** The mail whole again, the control gone (the setting turned off). */
export function unfold(doc) {
  if (!doc?.body) return;
  for (const b of doc.querySelectorAll(".eumail-quote-toggle")) b.remove();
  for (const n of doc.querySelectorAll("[eumail-quoted]")) { n.removeAttribute("eumail-quoted"); n.removeAttribute("eumail-open"); }
}
function pressed(e) {
  const b = e.button == 0 && e.target?.closest?.(".eumail-quote-toggle");
  if (!b) return;
  e.preventDefault(); e.stopPropagation();
  open(b, b.getAttribute("aria-expanded") != "true");
}
function open(b, yes) {
  label(b, yes);
  for (const n of b.ownerDocument.querySelectorAll(`[eumail-quoted="${b.dataset.eumailGroup}"]`)) n.toggleAttribute("eumail-open", yes);
}

// ── search in the mail ───────────────────────────────────────────────────────────────────
const flat = (t, exact) => { t = t.replace(/[\s\u00a0]+/g, " "); return exact ? t : t.toLowerCase(); };
/** Opens every closed quote of this mail that holds the words sought. True when one was opened. */
export function openFor(doc, words, exact) {
  const want = flat(words || "", exact);
  if (!want.trim() || !doc?.body) return false;
  let any = false;
  for (const b of doc.querySelectorAll('.eumail-quote-toggle[aria-expanded="false"]')) {
    const text = [...doc.querySelectorAll(`[eumail-quoted="${b.dataset.eumailGroup}"]`)].map(n => n.textContent).join(" ");
    if (flat(text, exact).includes(want)) { open(b, true); any = true; }
  }
  return any;
}
/** The engine's search of this page tells us each result: a closed quote holding the words is opened, the search asked again. */
function watchFind(win) {
  const browser = win.getMessagePaneBrowser?.(), finder = browser?.finder;
  if (!finder?.addResultListener) return;
  win.eumailQuoteFind ||= { onFindResult(data) {
    try {
      const f = browser.finder, NOT_FOUND = Ci.nsITypeAheadFind.FIND_NOTFOUND;
      if (!data?.searchString && !browser._lastSearchString) return;
      // (a search that found nothing leaves the finder's own string as it was: the find bar keeps what was typed)
      const words = data.result == NOT_FOUND && browser._lastSearchString || data.searchString;
      if (!openFor(browser.contentDocument, words, !!f.caseSensitive)) return;
      win.setTimeout(() => {
        try {
          // nothing was found in what was drawn: the same search again, now through the opened quote. Something
          // was: the place found stays, the count and the marks take the opened quote in
          if (data.result == NOT_FOUND) f.fastFind(words, !!data.linksOnly, !!data.drawOutline);
          else f.updateHighlightAndMatchCount(data);
        } catch (e) { H.report("quotes", e); }
      }, 0);
    } catch (e) { H.report("quotes", e); }
  }, onMatchesCountResult() {}, onHighlightFinished() {}, onCurrentSelection() {} };
  finder.addResultListener(win.eumailQuoteFind);   // (the same listener is taken once)
}

// ── every message page ───────────────────────────────────────────────────────────────────
const known = new Set();   // weak references to the message pages open
function pages() {
  const out = [];
  for (const ref of [...known]) { const w = ref.deref(); if (!w || w.closed) known.delete(ref); else out.push(w); }
  return out;
}
function apply(win) {
  try {
    const doc = win.getMessagePaneBrowser?.()?.contentDocument;
    if (!doc || !win.gMessage) return;
    if (on()) { fold(doc); watchFind(win); } else unfold(doc);
  } catch (e) { H.report("quotes", e); }
}
export function attach(win) {
  if (win.eumailQuotes || typeof win.getMessagePaneBrowser != "function") return;
  win.eumailQuotes = true;
  known.add(new WeakRef(win));
  win.addEventListener("MsgLoaded", () => apply(win));
}
