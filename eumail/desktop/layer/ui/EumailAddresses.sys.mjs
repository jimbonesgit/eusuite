/* Your other addresses, found in your own sent mail (Jim, 2026-11-23: "should be able to import from Gmail send from
 * addresses … My Gmail I got several set up, want name and other Addie's"). docs/EUMAIL.md §10.11.
 *
 * Gmail keeps its "Send mail as" list to itself, and asking Google for it would need a permission of its own. But every
 * mail sent from one of those addresses lies in Sent with its name and address on it. They are read from there: for any
 * mail service, on this computer, nothing asked of anybody. Nothing is added until the person clicks one.
 */
const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, { MailServices: "resource:///modules/MailServices.sys.mjs" });

const MOST = 60000;        // mails looked at per account, the newest first by folder order
const AT_ONCE = 1500;      // before letting the window breathe

const breathe = () => new Promise(r => Services.tm.dispatchToMainThread(r));
const mine = () => new Set(lazy.MailServices.accounts.allIdentities.map(i => (i.email || "").trim().toLowerCase()).filter(Boolean));

/** The addresses mails in [account]'s Sent were sent from and that are not set up here: [{ email, name, count, last }], most used first. */
export async function found(account) {
  const server = account && account.incomingServer;
  if (!server || server.type == "none" || server.type == "im" || server.type == "rss") return [];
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
        if (!e) by.set(key, (e = { email, name: "", count: 0, last: 0, named: 0 }));
        e.count++;
        if (h.date > e.last) { e.last = h.date; e.email = email; }
        // the name last used with it; a mail without one does not take it away
        if (p.name && p.name.toLowerCase() != key && h.date >= e.named) { e.name = p.name; e.named = h.date; }
      }
    } catch (e) {}   // a summary not built yet: what the other folders hold is still said
    if (!wasOpen) try { folder.msgDatabase = null; } catch (e) {}
  }
  const have = mine();
  return [...by.values()].filter(e => !have.has(e.email.toLowerCase())).sort((a, b) => b.count - a.count || b.last - a.last);
}

/** Sets one up in [account]: sent through the same server and kept in the same Sent, as the account's own address. */
export function add(account, who) {
  const { accounts } = lazy.MailServices;
  if (mine().has(who.email.toLowerCase())) return null;
  const own = account.defaultIdentity;
  const id = accounts.createIdentity();
  if (own) id.copy(own);
  id.email = who.email;
  id.fullName = who.name || (own && own.fullName) || "";
  // what belonged to the other address and was never written under this one
  id.label = ""; id.replyTo = ""; id.organization = ""; id.catchAll = false;
  id.htmlSigText = ""; id.attachSignature = false; id.attachVCard = false;
  id.signMail = false; id.encryptionPolicy = 0;
  try { id.setUnicharAttribute("openpgp_key_id", ""); id.setUnicharAttribute("signing_cert_name", ""); id.setUnicharAttribute("encryption_cert_name", ""); } catch (e) {}
  id.valid = true;
  account.addIdentity(id);
  Services.prefs.savePrefFile(null);
  return id;
}

export const words = e => `${e.name ? `${e.name} <${e.email}>` : e.email} (${e.count} sent)`;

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
  const put = some => { const ids = some.map(e => add(account, e)).filter(Boolean); if (done) done(ids, some); };
  line("Add, from your sent mail:", null, { disabled: "true" });
  for (const e of list) line(words(e), () => put([e]));
  if (list.length > 1) line(`All ${list.length} of them`, () => put(list));
  popup.insertBefore(doc.createXULElement("menuseparator"), before);
}
