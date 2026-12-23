/* Tests of the folder list's rules (layer/ui/EumailHomeRules.sys.mjs): which folders are put aside, what a folded
 * row counts, the accounts' colours. No Thunderbird: any Node runs it —
 *
 *     node eumail/desktop/tests/home_rules_test.mjs
 */
import * as H from "../layer/ui/EumailHomeRules.sys.mjs";

let failed = 0, passed = 0;
function check(ok, what) {
  console.log((ok ? "  ok   " : "  FAIL ") + what);
  if (ok) passed++; else failed++;
}
const F = H.FLAGS;

for (const n of ["Spam", "SPAM", " Junk ", "Junk E-mail", "Junk Email", "Bulk Mail", "Courrier indésirable", "Spamverdacht", "迷惑メール", "Pourriel"]) check(H.spamName(n), "a spam folder by its name: " + n);
for (const n of ["Inbox", "Spam reports from the choir", "Not junk", "Bulky items", "", null, "Sent", "Choir"]) check(!H.spamName(n), "not spam by its name: " + JSON.stringify(n));
check(H.spamName("Courrier inde\u0301sirable"), "a name written with a separate accent is the same name");

check(H.asideKind(F.Junk, "Anything") == "junk" && H.asideKind(F.Trash, "Bin") == "trash" && H.asideKind(F.Drafts, "Drafts") == "drafts" && H.asideKind(F.SentMail, "Sent") == "sent"
  && H.asideKind(F.Queue, "Outbox") == "outbox" && H.asideKind(F.Templates, "T") == "templates" && H.asideKind(F.Archive, "A") == "archive", "a folder Thunderbird knows by its flag is put aside, whatever its name");
check(H.asideKind(0, "Spam") == "junk" && H.asideKind(0, "Bulk Mail") == "junk", "a folder the server did not flag is put aside by its name");
check(H.asideKind(0, "Choir") == "" && H.asideKind(F.Inbox, "Inbox") == "", "an inbox and a folder of the person's own are not");
check(H.asideKind(F.Inbox, "Spam") == "", "an inbox is never put aside, even one named Spam");

// one account as Jim's: 1 unread in the inbox, 475 in a folder only named Spam
const orchard = { flags: 0, name: "Orchard", unread: 0, children: [
  { flags: F.Inbox, name: "Inbox", unread: 1 }, { flags: F.SentMail, name: "Sent", unread: 0 }, { flags: 0, name: "Spam", unread: 475 } ] };
check(H.news(orchard) == 1, "a folded account: 1 unread in the inbox and 475 in a folder named Spam is 1, not 476");
const harbour = { flags: 0, name: "Harbour", unread: 0, children: [
  { flags: F.Inbox, name: "Inbox", unread: 2, children: [{ flags: 0, name: "Spam", unread: 40 }, { flags: 0, name: "Tickets", unread: 3 }] },
  { flags: F.Drafts, name: "Drafts", unread: 1 }, { flags: F.Trash, name: "Trash", unread: 1, children: [{ flags: 0, name: "Old", unread: 5 }] },
  { flags: F.Junk, name: "Junk", unread: 6 }, { flags: F.Queue, name: "Outbox", unread: 2 }, { flags: F.SentMail, name: "Sent", unread: 4 },
  { flags: 0, name: "Choir", unread: 1 } ] };
check(H.news(harbour) == 6, "a folded account counts its inbox (2), what is filed under it (3) and the person's own folders (1): no spam, bin, drafts, sent or outbox, nor a folder inside the bin");
check(H.news(harbour.children[0]) == 5, "a folded inbox with folders under it leaves out the spam folder under it (servers that keep every folder inside the inbox)");
check(H.news(harbour.children[2]) == 6 && H.news(harbour.children[3]) == 6, "a folder put aside keeps its own figure (shown as plain figures)");
check(H.news({ flags: 0, name: "x", unread: -1, children: [{ flags: 0, name: "y", unread: -1 }] }) == 0, "a count Thunderbird does not know yet (-1) is nothing");

check(H.ACCOUNT_COLOURS.length >= 8, "eight colours to give");
for (const [i, pair] of H.ACCOUNT_COLOURS.entries()) {
  check(pair.every(c => /^#[0-9A-F]{6}$/.test(c)), `colour ${i + 1}: two plain colours`);
  check(pair.every(c => H.AMBER.every(a => H.hueApart(c, a) >= 60)), `colour ${i + 1} is far from the amber of news (60° or more round the wheel): ${pair.map(c => Math.round(Math.min(...H.AMBER.map(a => H.hueApart(c, a))))).join("° ")}°`);
  check(pair.every(c => H.hueApart(c, "#CF4A35") >= 35), `colour ${i + 1} is not the red of errors`);
  check(pair.every(c => !H.nearAmber(c)), `colour ${i + 1} is not taken for amber`);
  check(H.contrast(pair[0], H.GROUNDS[0]) >= 3 && H.contrast(pair[1], H.GROUNDS[1]) >= 4.5, `colour ${i + 1} can be seen on its ground: ${H.contrast(pair[0], H.GROUNDS[0]).toFixed(1)} light, ${H.contrast(pair[1], H.GROUNDS[1]).toFixed(1)} dark`);
}
let apart = 360;
for (const [i, a] of H.ACCOUNT_COLOURS.entries()) for (const [j, b] of H.ACCOUNT_COLOURS.entries()) if (i < j) apart = Math.min(apart, H.hueApart(a[1], b[1]));
check(apart >= 15, "no two of them are the same hue: the nearest pair is " + Math.round(apart) + "° apart");
check([0, 1, 2, 3].every(i => [0, 1, 2, 3].every(j => i == j || H.hueApart(H.accountColour(i)[1], H.accountColour(j)[1]) >= 40)), "the first four accounts are clearly different colours");
check(H.accountColour(8)[1] == H.accountColour(0)[1] && H.accountColour(-1)[1] == H.accountColour(7)[1], "past the last colour it starts again");
// a colour belongs to the account, not to its place in the list
const first = H.assign({}, ["server1", "server2", "server3"]);
check(JSON.stringify(first) == '{"server1":0,"server2":1,"server3":2}', "three accounts take the first three colours");
check(JSON.stringify(H.assign(first, ["server2", "server3"])) == '{"server2":1,"server3":2}', "an account taken away leaves the others their colours");
check(JSON.stringify(H.assign(first, ["server3", "server1", "server2"])) == JSON.stringify(H.assign(first, ["server3", "server1", "server2"])) && H.assign(first, ["server3", "server1", "server2"]).server3 == 2, "accounts put in another order keep their colours");
check(H.assign({ server2: 1, server3: 2 }, ["server2", "server3", "server9"]).server9 == 0, "a new account takes a colour nobody wears, not its place's");
const many = H.assign({}, Array.from({ length: 19 }, (_, i) => "s" + i)), worn = new Array(8).fill(0);
for (const i of Object.values(many)) worn[i]++;
check(Math.max(...worn) - Math.min(...worn) <= 1 && Object.keys(many).length == 19, "nineteen accounts: no colour worn more than once oftener than another (" + worn.join(" ") + ")");
const after = H.assign(Object.fromEntries(Object.entries(many).filter(([k]) => !["s0", "s8", "s16"].includes(k))), [...Object.keys(many).filter(k => !["s0", "s8", "s16"].includes(k)), "new"]);
check(after.new == 0 && Object.keys(many).every(k => !(k in after) || after[k] == many[k]), "three wearers of one colour gone: the next account takes that colour, the rest keep theirs");
check(JSON.stringify(H.assign({ a: 99, b: -1, c: "2", d: 1.5 }, ["a", "b", "c", "d"])) == '{"a":0,"b":1,"c":2,"d":3}' && JSON.stringify(H.assign(null, [])) == "{}", "a kept note that makes no sense is made anew; no accounts, no fault");
check(H.nearAmber("#D4860A") && H.nearAmber("#FFB300") && H.nearAmber("#FB8C00") && !H.nearAmber("#1373D9") && !H.nearAmber("#9A8878"), "amber and orange are near the amber; blue and the family's grey are not");

// a chosen colour is drawn where it can be seen, and is left alone where it already can
const [LIGHT, DARK] = H.GROUNDS;
check(H.readable("#2E8F82", DARK) == "#2E8F82" && H.readable("#123456", LIGHT) == "#123456" && H.readable("#ffffff", DARK) == "#FFFFFF", "a colour that stands out on its ground is drawn exactly as chosen");
for (const c of ["#123456", "#000000", "#0D0A08", "#200000", "#001a00"]) {
  const d = H.readable(c, DARK);
  check(H.contrast(d, DARK) >= 3 && H.contrast(d, DARK) < 3.6, `${c}, too dark on the dark ground, is drawn ${d}: seen (${H.contrast(d, DARK).toFixed(2)}), and no lighter than it takes`);
}
for (const c of ["#FFF7C0", "#FFFFFF", "#EDE5D8", "#C8F0E0"]) {
  const d = H.readable(c, LIGHT);
  check(H.contrast(d, LIGHT) >= 3 && H.contrast(d, LIGHT) < 3.6, `${c}, too light on the light ground, is drawn ${d}: seen (${H.contrast(d, LIGHT).toFixed(2)}), and no darker than it takes`);
}
check(H.hueApart(H.readable("#123456", DARK), "#123456") < 12 && H.hueApart(H.readable("#C8F0E0", LIGHT), "#C8F0E0") < 12, "it stays the colour it was: the same place on the colour wheel");
check(H.readable("blue", DARK) === null && H.readable(null, DARK) === null && H.readable("#12345", DARK) === null, "what is not a colour is not drawn as one");

console.log(failed ? `\nFAILED: ${failed} of ${passed + failed}` : `\nPASSED: ${passed}`);
process.exit(failed ? 1 : 0);
