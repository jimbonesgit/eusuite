/* Your other addresses, found in your own sent mail (Jim, 2026-11-23: "should be able to import from Gmail send from
 * addresses … My Gmail I got several set up, want name and other Addie's"). docs/EUMAIL.md §10.11.
 *
 * Gmail keeps its "Send mail as" list to itself, and asking Google for it would need a permission of its own. But every
 * mail sent from one of those addresses lies in Sent with its name and address on it. They are read from there: for any
 * mail service, on this computer, nothing asked of anybody. Nothing is added until the person clicks one.
 *
 * Each address's signature comes the same way (Jim, 2026-12-18: "go ahead with the gmail signatures. of course nothing
 * on by default that wouldnt be already"): from the newest mails sent from it, as kept on this computer. An address
 * added here takes its signature with it (Gmail put that signature on its mails already); an address already set up is
 * only offered the one found, never changed unasked.
 */
const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, { MailServices: "resource:///modules/MailServices.sys.mjs" });

const MOST = 60000;        // mails looked at per account, the newest first by folder order
const AT_ONCE = 1500;      // before letting the window breathe
const NEWEST = 8;          // mails per address kept to look for its signature in, the newest
const AGREE = 2;           // a plain "-- " signature must be the same in this many of the newest mails read
const LOOKED = 3;          // …of the newest this many mails that could be read

const breathe = () => new Promise(r => Services.tm.dispatchToMainThread(r));
const mine = () => new Set(lazy.MailServices.accounts.allIdentities.map(i => (i.email || "").trim().toLowerCase()).filter(Boolean));

/** A mail Thunderbird wrote (this program, or another Thunderbird, the phone's among them): its Message-ID is a random
 *  number in the form 8-4-4-4-12 before the @. The name on such a mail is the one typed into that program, so it says
 *  nothing about the name the address went by before (EumailNames.sys.mjs). Gmail's own pages write …@mail.gmail.com. */
export const byThunderbird = id => /^<?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}@/i.test(String(id || ""));

/** Every address mails in [account]'s Sent were sent from: Map(lowercase address → { email, name, count, last, newest,
 *  own, ownAt }), newest = [{ folder, key, date }] of its newest mails, own = the name on the newest mail from it that
 *  Thunderbird did not write. The map's `total` is how many mails were looked at. Kept a little while: a menu asks
 *  twice as it opens ([fresh]: looked at again now). */
const scans = new Map();
export async function scan(account, fresh = false) {
  const server = account && account.incomingServer;
  if (!server || server.type == "none" || server.type == "im" || server.type == "rss") return new Map();
  const kept = scans.get(account.key);
  if (!fresh && kept && Date.now() - kept.at < 30000) return kept.by;
  let folders = [];
  try { folders = server.rootFolder.getFoldersWithFlags(Ci.nsMsgFolderFlags.SentMail); } catch (e) {}
  const by = new Map();
  let n = 0;
  for (const folder of folders) {
    const wasOpen = folder.databaseOpen;
    try {
      for (const h of folder.msgDatabase.enumerateMessages()) {
        if (++n > MOST) break;
        if (!(n % AT_ONCE)) await breathe();
        const p = lazy.MailServices.headerParser.parseEncodedHeader(h.author, h.effectiveCharset, false)[0];
        const email = ((p && p.email) || "").trim(), key = email.toLowerCase();
        if (!/^[^\s@]+@[^\s@]+$/.test(key)) continue;
        let e = by.get(key);
        if (!e) by.set(key, (e = { email, name: "", count: 0, last: 0, named: 0, newest: [], own: "", ownAt: 0 }));
        e.count++;
        if (h.date > e.last) { e.last = h.date; e.email = email; }
        // the name last used with it; a mail without one does not take it away
        if (p.name && p.name.toLowerCase() != key && h.date >= e.named) { e.name = p.name; e.named = h.date; }
        // the name its mails went out under before this program wrote any: the newest such mail's
        if (p.name && p.name.toLowerCase() != key && h.date >= e.ownAt && !byThunderbird(h.messageId)) { e.own = p.name.trim(); e.ownAt = h.date; }
        if (e.newest.length < NEWEST || h.date > e.newest[e.newest.length - 1].date) {
          e.newest.push({ folder, key: h.messageKey, date: h.date });
          e.newest.sort((a, b) => b.date - a.date);
          e.newest.length = Math.min(e.newest.length, NEWEST);
        }
      }
    } catch (e) {}   // a summary not built yet: what the other folders hold is still said
    if (!wasOpen) try { folder.msgDatabase = null; } catch (e) {}
  }
  by.total = Math.min(n, MOST);
  scans.set(account.key, { at: Date.now(), by });
  return by;
}

/** The addresses mails in [account]'s Sent were sent from and that are not set up here: [{ email, name, count, last }], most used first. */
export async function found(account) {
  const have = mine();
  return [...(await scan(account)).values()].filter(e => !have.has(e.email.toLowerCase())).sort((a, b) => b.count - a.count || b.last - a.last);
}

// ── signatures ─────────────────────────────────────────────────────────────────────────────────

/** A mail's text and HTML, from the copy on this computer only: a mail not kept here (an IMAP folder not kept offline)
 *  is skipped, nothing is fetched for this. null when it cannot be read. */
function bodyOf(folder, key) {
  return new Promise(resolve => {
    let hdr = null;
    try {
      hdr = folder.msgDatabase.getMsgHdrForKey(key);
      if (!hdr) return resolve(null);
      const local = folder.server && folder.server.type != "imap" && folder.server.type != "nntp" && folder.server.type != "ews";
      if (!local && !folder.hasMsgOffline(key)) return resolve(null);
    } catch (e) { return resolve(null); }
    const { MsgHdrToMimeMessage } = ChromeUtils.importESModule("resource:///modules/gloda/MimeMessage.sys.mjs");
    const timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
    let over = false;
    const end = v => { if (over) return; over = true; timer.cancel(); resolve(v); };
    timer.initWithCallback(() => end(null), 10000, Ci.nsITimer.TYPE_ONE_SHOT);
    try {
      MsgHdrToMimeMessage(hdr, null, (h, m) => {
        if (!m) return end(null);
        const out = { html: null, text: null };
        const walk = part => {
          const type = (part.contentType || "").toLowerCase();
          if (type == "message/rfc822" && part !== m) return;   // a mail forwarded inside: not the person's
          const isFile = typeof part.name == "string" && part.url;
          if (!isFile && type == "text/html" && out.html == null && typeof part.body == "string") out.html = part.body;
          if (!isFile && type == "text/plain" && out.text == null && typeof part.body == "string") out.text = part.body;
          for (const p of part.parts || []) walk(p);
        };
        try { walk(m); } catch (e) {}
        end(out);
      }, false, {});
    } catch (e) { end(null); }
  });
}

/**
 * A signature as it may be kept: scripts, handlers, forms, sheets and frames go (Gecko's own sanitizer, then ours);
 * pictures stay only when they are in the signature itself (data:); a picture on a web server is never fetched, so
 * it goes, its alt text kept in its place; a style that would fetch (url(…)) goes. null when nothing is left.
 */
export function cleanSignature(html) {
  const U = Ci.nsIParserUtils;
  const safe = Cc["@mozilla.org/parserutils;1"].getService(U).sanitize(String(html || ""), U.SanitizerDropForms | U.SanitizerAllowStyle);
  const d = new DOMParser().parseFromString(safe, "text/html");
  for (const x of d.querySelectorAll("style, link, meta, title, base, script, iframe, frame, object, embed, video, audio, source, picture, svg, math")) x.remove();
  for (const img of d.querySelectorAll("img")) {
    const src = (img.getAttribute("src") || "").trim();
    if (/^data:image\/(png|gif|jpe?g|webp|bmp);/i.test(src)) { img.removeAttribute("srcset"); continue; }
    const alt = (img.getAttribute("alt") || "").trim();
    if (alt) img.replaceWith(d.createTextNode(alt)); else img.remove();
  }
  for (const x of d.body.querySelectorAll("*")) {
    for (const a of [...x.attributes]) {
      const n = a.name.toLowerCase();
      if (n.startsWith("on") || n == "background" || n == "srcset" || n == "poster" || n == "lowsrc" || n == "dynsrc") x.removeAttribute(a.name);
      else if (n == "style" && /url\s*\(|expression\s*\(|@import/i.test(a.value)) x.removeAttribute(a.name);
      else if ((n == "href" || n == "src") && x.localName != "img" && !/^(https?:|mailto:|tel:|#)/i.test(a.value.trim())) x.removeAttribute(a.name);
    }
  }
  const out = d.body.innerHTML.trim();
  const words = (d.body.textContent || "").trim();
  return words || d.body.querySelector("img") ? out : null;
}

const plainOf = html => {
  const d = new DOMParser().parseFromString(String(html || ""), "text/html");
  for (const b of d.querySelectorAll("br")) b.replaceWith("\n");
  for (const b of d.querySelectorAll("div, p, li, tr")) b.append("\n");
  return (d.body.textContent || "").replace(/\u00a0/g, " ").replace(/[ \t]+\n/g, "\n").replace(/\n{3,}/g, "\n\n").trim();
};
const same = (a, b) => a.replace(/\s+/g, " ").trim().toLowerCase() == b.replace(/\s+/g, " ").trim().toLowerCase();

/** The signature written by Gmail's page (or by Thunderbird) in a mail's HTML: the person's own, never one in a quote. */
function markedIn(html) {
  if (!html) return null;
  const d = new DOMParser().parseFromString(html, "text/html");
  for (const el of d.querySelectorAll('[data-smartmail="gmail_signature"], .gmail_signature, .moz-signature')) {
    if (el.closest("blockquote, .gmail_quote, .gmail_extra, .moz-cite-prefix, .moz-forward-container")) continue;
    if (el.parentElement && el.parentElement.closest('[data-smartmail="gmail_signature"], .gmail_signature, .moz-signature')) continue;
    // Thunderbird's own signature carries its "-- " line inside; Gmail's stands before it (gmail_signature_prefix)
    let inner = el.innerHTML.replace(/^\s*--\s?(<br\s*\/?>|\n)/i, "");
    const clean = cleanSignature(inner);
    if (clean) return clean;
  }
  return null;
}

/** The block after a "-- " line in a plain text, up to a quoted mail; null when there is none or it is too long to be one. */
function dashedIn(text) {
  if (!text) return null;
  const lines = text.replace(/\r\n?/g, "\n").split("\n");
  const at = lines.findIndex(l => l == "-- " || l == "--");
  if (at < 0) return null;
  const block = [];
  for (const l of lines.slice(at + 1)) {
    if (/^\s*>/.test(l) || /^On .{4,200} wrote:\s*$/.test(l) || /^-{2,}\s*(Forwarded|Original) message/i.test(l)) break;
    block.push(l.replace(/\s+$/, ""));
  }
  while (block.length && !block[block.length - 1]) block.pop();
  while (block.length && !block[0]) block.shift();
  const s = block.join("\n");
  return s && block.length <= 12 && s.length <= 800 ? s : null;
}

/**
 * The signature mails from [email] in [account]'s Sent carry: { html: true, text } (the newest mail with Gmail's or
 * Thunderbird's marked signature) or { html: false, text } (a "-- " block the same in at least two of the newest three
 * mails that could be read), or null. A wrong signature is worse than none: nothing else is guessed.
 */
export async function signatureFor(account, email) {
  const e = (await scan(account)).get(String(email || "").toLowerCase());
  if (!e) return null;
  const read = [];
  for (const m of e.newest) {
    const b = await bodyOf(m.folder, m.key);
    if (!b) continue;
    const marked = markedIn(b.html);
    if (marked) return { html: true, text: marked, preview: plainOf(marked) };
    read.push(b);
  }
  const dashed = read.slice(0, LOOKED).map(b => dashedIn(b.text != null ? b.text : plainOf(b.html)));
  if (dashed[0] && dashed.filter(x => x && same(x, dashed[0])).length >= AGREE) return { html: false, text: dashed[0], preview: dashed[0] };
  return null;
}

/** What an identity's signature says now, as text; "" when it has none (a signature file counts as one: "file"). */
function hasSignature(id) {
  try { if (id.attachSignature && id.signature && id.signature.exists()) return "file"; } catch (e) {}
  const t = id.htmlSigText || "";
  return t.trim() ? (id.htmlSigFormat ? plainOf(t) : t) : "";
}

/** Puts [sig] on identity [id], as Thunderbird keeps one written in its own settings. */
export function takeSignature(id, sig) {
  id.attachSignature = false;
  id.htmlSigFormat = !!sig.html;
  id.htmlSigText = sig.text;
  Services.prefs.savePrefFile(null);
}

/** Sets one up in [account]: sent through the same server and kept in the same Sent, as the account's own address. */
export function add(account, who) {
  const { accounts } = lazy.MailServices;
  if (mine().has(who.email.toLowerCase())) return null;
  const own = account.defaultIdentity;
  const id = accounts.createIdentity();
  if (own) id.copy(own);
  id.email = who.email;
  // the name its own mails went out under (EumailNames.sys.mjs), else the one last used with it
  id.fullName = who.own || who.name || (own && own.fullName) || "";
  if (who.own) { try { id.setUnicharAttribute("eumail_name_sent", who.own); id.setCharAttribute("eumail_name_choice", "sent"); } catch (e) {} }
  // what belonged to the other address and was never written under this one
  id.label = ""; id.replyTo = ""; id.organization = ""; id.catchAll = false;
  // its own signature, found in the mails sent from it (Gmail put it on them); none found, none
  id.htmlSigText = ""; id.htmlSigFormat = false; id.attachSignature = false; id.attachVCard = false;
  if (who.signature) { id.htmlSigText = who.signature.text; id.htmlSigFormat = !!who.signature.html; }
  id.signMail = false; id.encryptionPolicy = 0;
  try { id.setUnicharAttribute("openpgp_key_id", ""); id.setUnicharAttribute("signing_cert_name", ""); id.setUnicharAttribute("encryption_cert_name", ""); } catch (e) {}
  id.valid = true;
  account.addIdentity(id);
  Services.prefs.savePrefFile(null);
  return id;
}

export const words = e => `${e.name ? `${e.name} <${e.email}>` : e.email} (${e.count} sent)`;

/** Sets up [some] of those found, each with the signature its sent mails carry; the identities made. */
export async function take(account, some) {
  for (const e of some) { try { e.signature = await signatureFor(account, e.email); } catch (x) { e.signature = null; } }
  return some.map(e => add(account, e)).filter(Boolean);
}

/**
 * Puts them at the head of a menu that is open or opening, before [before]: one line each, and all at once where there
 * are several. [done] is told what was added. Nothing found: nothing is shown.
 */
export async function offer(doc, popup, before, account, done) {
  const list = (await found(account)).slice(0, 12);
  if (!list.length || !popup.isConnected) return;
  const line = (label, fn, extra) => {
    const m = doc.createXULElement("menuitem");
    m.setAttribute("label", label); m.className = "eumail-found-address";
    for (const [k, v] of Object.entries(extra || {})) m.setAttribute(k, v);
    if (fn) m.addEventListener("command", fn);
    popup.insertBefore(m, before);
  };
  const put = async some => {
    const ids = await take(account, some);
    if (done) done(ids, some);
  };
  line("Add, from your sent mail:", null, { disabled: "true" });
  for (const e of list) line(words(e), () => put([e]));
  if (list.length > 1) line(`All ${list.length} of them`, () => put(list));
  popup.insertBefore(doc.createXULElement("menuseparator"), before);
}

/**
 * For each address already set up in [account]: a signature found in its sent mail that it lacks here, or, where it has
 * one, only if the one found differs: [{ id, sig, label, act }], for the settings page to offer. Nothing is changed until
 * the person takes one (takeSignature); a signature kept in a file is left alone.
 */
export async function signatureOffers(account) {
  const out = [];
  for (const id of account.identities) {
    if (!id.email) continue;
    const now = hasSignature(id);
    if (now == "file") continue;
    let sig = null;
    try { sig = await signatureFor(account, id.email); } catch (e) {}
    if (!sig || (now && same(now, sig.preview))) continue;
    out.push({ id, sig, label: `${now ? "Another signature" : "Signature"} found for ${id.email}`, act: now ? "Use it instead of yours" : "Take it" });
  }
  return out;
}
