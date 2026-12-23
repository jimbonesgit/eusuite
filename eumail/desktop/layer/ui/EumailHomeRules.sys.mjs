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

/* ACCOUNT COLOURS (Jim, 2026-12-23: "the colour for first inbox being like identical to notif new message colour …
 * i thought it was listing one inbox as entirely unread"). Amber means news in the family, and nothing else may wear
 * it. An account whose colour the person never chose took Thunderbird's fallback, which eumail's tones had made
 * amber. It now takes one of these by its place among the accounts: each [on the light ground, on the dark ground],
 * every one far from the amber (and from the red of errors) around the colour wheel, apart from each other, and
 * readable on the family's grounds. A colour the person chose (Account settings) is theirs and wins. */
export const AMBER = ["#8A5500", "#D4860A"];
export const GROUNDS = ["#EDE5D8", "#0D0A08"];
export const ACCOUNT_COLOURS = [
  ["#1F7A6E", "#4FB3A5"],   // teal
  ["#2F5FB8", "#6C9BE8"],   // blue
  ["#7446B0", "#B58AE0"],   // violet
  ["#3F7A22", "#7DBB5C"],   // green
  ["#B03A72", "#E07AA8"],   // pink
  ["#1F7896", "#5CC0DE"],   // sky
  ["#4C55B5", "#9AA4F0"],   // periwinkle
  ["#8B3F9E", "#C77DD6"],   // orchid
];
/** Which colour each account has, kept by the ACCOUNT (its key), never by its place in the list: an account taken
 *  away leaves every other account its colour. [kept]: { key: index } as last kept; [keys]: the accounts there are
 *  now, in their order. Answers the new { key: index }: an account already there keeps its own, one gone is
 *  forgotten, a new one takes the colour fewest accounts wear (the earliest of those), so past eight accounts the
 *  repeats are spread as evenly as can be. */
export function assign(kept, keys) {
  const n = ACCOUNT_COLOURS.length, out = {}, worn = new Array(n).fill(0);
  for (const k of keys) { const i = kept?.[k]; if (Number.isInteger(i) && i >= 0 && i < n && !(k in out)) { out[k] = i; worn[i]++; } }
  for (const k of keys) { if (k in out) continue; const i = worn.indexOf(Math.min(...worn)); out[k] = i; worn[i]++; }
  return out;
}
/** The colour of the account at [index] (0 = the first), as [light, dark]. Past the last it starts again. */
export const accountColour = index => ACCOUNT_COLOURS[((index % ACCOUNT_COLOURS.length) + ACCOUNT_COLOURS.length) % ACCOUNT_COLOURS.length];

const rgb = hex => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255);
/** A colour's place on the colour wheel, 0–360. */
export function hue(hex) {
  const [r, g, b] = rgb(hex), max = Math.max(r, g, b), min = Math.min(r, g, b), d = max - min;
  if (!d) return 0;
  const h = max == r ? ((g - b) / d) % 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
  return (h * 60 + 360) % 360;
}
export const hueApart = (a, b) => { const d = Math.abs(hue(a) - hue(b)) % 360; return d > 180 ? 360 - d : d; };
const lum = hex => { const [r, g, b] = rgb(hex).map(v => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4)); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
/** WCAG contrast of two colours. */
export const contrast = (a, b) => { const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p); return (x + 0.05) / (y + 0.05); };
/** [hex] as it is DRAWN on [ground]: itself when it stands out (contrast [least] or better), otherwise the same
 *  colour brought towards white on a dark ground or towards black on a light one, only as far as it takes. What
 *  the person chose is never rewritten; this is for the drawing alone. Not a colour: null. */
export function readable(hex, ground, least = 3) {
  if (!/^#[0-9a-f]{6}$/i.test(String(hex ?? ""))) return null;
  if (contrast(hex, ground) >= least) return hex.toUpperCase();
  const to = lum(ground) < 0.18 ? 1 : 0, from = rgb(hex);
  for (let t = 0.02; t < 1; t += 0.02) {
    const mixed = "#" + from.map(v => Math.round((v + (to - v) * t) * 255).toString(16).padStart(2, "0")).join("").toUpperCase();
    if (contrast(mixed, ground) >= least) return mixed;
  }
  return to ? "#FFFFFF" : "#000000";
}
/** Is [hex] (a colour someone might give an account) too near the amber of news to tell them apart at a glance? */
export const nearAmber = hex => AMBER.some(a => hueApart(hex, a) < 40) && (() => { const [r, g, b] = rgb(hex); return Math.max(r, g, b) - Math.min(r, g, b) > 0.25; })();
