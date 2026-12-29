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

// T36 (Jim, 2026-12-28: "just leave the colours where they are"): no rule hands out, moves or redraws a colour any more
// the same table as eumail/android/tests/AsideTest.kt: the phone and the computer give the same colour to the same address
const SAME = [
  ["mira@harbour.invalid", "#A855BC"],
  ["Tomas@Orchard.invalid", "#2E8F82"],
  ["ana@lantern.invalid", "#4F8F2B"],
  ["quay@tide.invalid", "#4F8F2B"],
  ["gull@pier.invalid", "#4A7DD6"],
  ["kelp@reef.invalid", "#A855BC"],
];
check(SAME.every(([a, c]) => H.colourOf(a) == c) && H.colourOf("  MIRA@harbour.invalid ") == H.colourOf("mira@harbour.invalid") && H.colourOf("") == null,
  "an account nobody gave a colour takes the one its address gives, the same as on the phone", SAME.map(([a]) => H.colourOf(a)));
check(!("assign" in H) && !("GIVEN" in H) && !("readable" in H) && !("accountColour" in H), "there is no rule left that gives, moves or redraws an account's colour");

console.log(failed ? `\nFAILED: ${failed} of ${passed + failed}` : `\nPASSED: ${passed}`);
process.exit(failed ? 1 : 0);
