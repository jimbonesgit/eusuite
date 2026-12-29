/* The folder list at a start (docs/EUMAIL.md §24): which folders are put aside, and the colours an account takes when
 * the person chose none. Plain data and pure functions. No DOM, no Thunderbird: tests/home_rules_test.mjs runs it in
 * any Node. The phone says the same in Kotlin (android/layer/kotlin/EumailAsideCore.kt, EumailAccountColours.kt):
 * a word or a colour changed here is changed there, and both tests name the same lists.
 *
 * PUT ASIDE (Jim, 2026-12-23: "treating 475 spam messages like 475 unread again"): what is in Spam, the Bin, Drafts,
 * Sent, the Outbox, Templates and Archives is the person's own doing or was put away for them. It is never news, so
 * no unread figure that sums folders counts it. Thunderbird knows such a folder by its flag (the server said so, or
 * the account's settings name it). A server that says nothing leaves a folder that is only NAMED "Spam" or "Junk"
 * unflagged: that one is known here by its name, in the languages mail services write it in.
 */

/* A folder's own name (not its path), lowered and trimmed, that means spam. Whole names only: "Spam reports from
 * the choir" is the person's own folder. */
const SPAM_NAMES = new Set([
  "spam", "junk", "junk mail", "junk email", "junk e-mail", "junk-e-mail", "junkmail", "bulk", "bulk mail", "bulk email",
  "spamverdacht", "courrier indésirable", "courriers indésirables", "indésirables", "pourriel", "pourriels",
  "correo no deseado", "posta indesiderata", "ongewenste e-mail", "ongewenste post", "lixo eletrônico", "lixo eletrónico",
  "迷惑メール", "迷惑メールフォルダ", "スパム", "垃圾邮件", "垃圾郵件", "спам", "스팸", "스팸메일",
]);
export const spamName = name => SPAM_NAMES.has(String(name ?? "").normalize("NFC").trim().toLowerCase());

/* Thunderbird's folder flags (nsMsgFolderFlags), as numbers, so that this file needs no Thunderbird. */
export const FLAGS = { Virtual: 0x0020, Trash: 0x0100, SentMail: 0x0200, Drafts: 0x0400, Queue: 0x0800, Inbox: 0x1000, Archive: 0x4000, Templates: 0x400000, Junk: 0x40000000 };
const KINDS = [["Junk", "junk"], ["Trash", "trash"], ["Drafts", "drafts"], ["SentMail", "sent"], ["Queue", "outbox"], ["Templates", "templates"], ["Archive", "archive"], ["Virtual", "search"]];

/** Why a folder is put aside ("junk", "trash", "drafts", "sent", "outbox", "templates", "archive", "search"), or ""
 *  when it is not. An inbox never is, whatever it is named. [flags]: the folder's own; [name]: its own name. */
export function asideKind(flags, name) {
  if (flags & FLAGS.Inbox) return "";
  for (const [flag, kind] of KINDS) if (flags & FLAGS[flag]) return kind;
  return spamName(name) ? "junk" : "";
}

/** The unread figure of a FOLDED row: the folder's own unread mail and that of every folder under it that is not put
 *  aside (nor under one that is). [node]: { flags, name, unread, children: [node…] }; a folder put aside itself keeps
 *  its own whole figure (its row is plain figures, and says what is in it). */
export function news(node) {
  const under = n => (n.children || []).reduce((sum, c) => (asideKind(c.flags, c.name) ? sum : sum + Math.max(0, c.unread | 0) + under(c)), 0);
  const whole = n => Math.max(0, n.unread | 0) + (n.children || []).reduce((sum, c) => sum + whole(c), 0);
  return asideKind(node.flags, node.name) ? whole(node) : Math.max(0, node.unread | 0) + under(node);
}

/* ACCOUNT COLOURS. Amber means news in the family, so an account's icon and bar are never amber (Jim, 2026-12-23:
 * "the colour for first inbox being like identical to notif new message colour"). Since 2026-12-28 (Jim: "just leave
 * the colours where they are") that is all: an account has the colour the person gave it in Thunderbird's account
 * settings, drawn as that colour. One without is drawn in the colour its ADDRESS gives by one plain rule, the same
 * on the phone (Jim, the same day: "if its deterministic theres 0 reason phone and desktop shouldnt use same"):
 * PALETTE and colourOf here are EumailAccountColours.PALETTE and .of there, and both tests hold the same table.
 * Nothing is stored for it, so nothing can move. Once, at the first start of this eumail, every account was brought
 * to that colour (EumailHome `intoLine`); a colour chosen after that stands.
 */
export const AMBER = ["#8A5500", "#D4860A"];
export const PALETTE = ["#2E8F82", "#4A7DD6", "#9060CC", "#4F8F2B", "#CC5088", "#2A8AAB", "#6A72D8", "#A855BC"];
/** The colour of an account nobody gave one: by its address (trimmed, lower case), each letter folded in turn. */
export function colourOf(address) {
  const a = String(address ?? "").trim().toLowerCase();
  if (!a) return null;
  let h = 0;
  for (let i = 0; i < a.length; i++) h = (h * 31 + a.charCodeAt(i)) % 65536;
  return PALETTE[h % 8];
}
