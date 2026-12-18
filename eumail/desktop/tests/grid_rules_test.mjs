/* Tests of the empty mail area's rules (layer/ui/EumailGridRules.sys.mjs). No Thunderbird: any Node runs it —
 *
 *     node eumail/desktop/tests/grid_rules_test.mjs
 */
import * as G from "../layer/ui/EumailGridRules.sys.mjs";

let failed = 0, passed = 0;
function check(ok, what) {
  console.log((ok ? "  ok   " : "  FAIL ") + what);
  if (ok) passed++; else failed++;
}
const overlap = (a, b) => a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
const sound = l => l.tiles.every(t => { const k = G.spec(t.id); return t.x >= 0 && t.y >= 0 && t.x + t.w <= G.COLS && t.w >= k.minW && t.h >= k.minH && t.h <= k.maxH; }) &&
  l.tiles.every((a, i) => l.tiles.every((b, j) => i === j || !overlap(a, b)));
const at = (l, id) => { const t = G.tile(l, id); return t && [t.x, t.y, t.w, t.h].join(","); };

const s = G.suggested();
check(s.tiles.length === 0 && G.isSuggested(s), "the suggested arrangement is plain: no tile");
check(G.stored(s) === "", "plain is stored as nothing");
check(G.removed(s).join() === "unread,people,search", "Unread, Recent from people and Search are offered, in that order");
for (const raw of [null, "", "x", "{", { tiles: 3 }, 7, []]) check(G.isSuggested(G.normalise(raw)), "rubbish stored → plain: " + JSON.stringify(raw));

let l = G.add(s, "unread");
check(at(l, "unread") === "0,0,6,4", "Unread goes to the top left at its size");
l = G.add(l, "people");
check(at(l, "people") === "0,4,12,6", "Recent from people goes under it (full width)");
l = G.add(l, "search");
check(at(l, "search") === "0,10,12,1", "Search goes under that");
check(G.removed(l).length === 0 && G.add(l, "unread") === l, "a tile is on the area once");
l = G.addFolder(l, "mailbox://me@x/Inbox");
check(at(l, "folder1") === "0,11,6,5", "a folder takes the first free place it fits whole (beside Unread it would cover people): under Search");
const beside = G.addFolder(G.add(G.suggested(), "unread"), "mailbox://me@x/Inbox");
check(at(beside, "folder1") === "6,0,6,5", "with room beside Unread, it goes there");
check(G.tile(l, "folder1").uri === "mailbox://me@x/Inbox", "it keeps its folder's address");
check(G.addFolder(l, "mailbox://me@x/Inbox") === l, "a folder is placed once");
const l2 = G.addFolder(l, "mailbox://me@x/Work");
check(G.tile(l2, "folder2")?.uri === "mailbox://me@x/Work", "a second folder is folder2");
check(sound(l2), "the arrangement is sound");

const moved = G.move(l2, "search", 0, 0);
check(at(moved, "search") === "0,0,12,1" && sound(moved), "a tile moved keeps its place; what it covers goes down");
check(G.tile(moved, "unread").y === 1, "Unread went down one row");
const big = G.resize(l2, "unread", 12, 8);
check(at(big, "unread") === "0,0,12,8" && sound(big), "a resize keeps the corner where it is let go, the rest goes down");
check(at(G.resize(l2, "search", 12, 5), "search").endsWith(",1"), "Search is one row tall, always");
check(at(G.resize(l2, "unread", 1, 1), "unread") === "0,0,3,2", "no tile smaller than it can be read");
const off = G.remove(l2, "people");
check(!G.tile(off, "people") && G.removed(off).join() === "people", "taken off, it is offered again");

const kept = G.stored(l2);
check(typeof kept === "string" && G.same(G.normalise(kept), l2), "stored and read back: the same arrangement");
const messy = G.normalise({ tiles: [{ id: "search", x: 99, y: -4, w: 40, h: 9 }, { id: "nope", x: 0, y: 0, w: 1, h: 1 }, { id: "search", x: 0, y: 0, w: 4, h: 1 },
  { id: "unread", x: 0, y: 0, w: 12, h: 3 }, { id: "folder1", x: 0, y: 0 }, { id: "folder2", uri: "a" }, { id: "folder3", uri: "a" }] });
check(sound(messy) && messy.tiles.map(t => t.id).sort().join() === "folder2,search,unread", "unknown, repeated, address-less tiles go; sizes come into range; overlaps part");
let many = G.suggested();
for (let i = 0; i < 40; i++) many = G.addFolder(many, "imap://x/f" + i);
check(G.folders(many).length === G.FOLDERS_MAX && sound(many), "at most " + G.FOLDERS_MAX + " folders");
check(G.isSuggested(G.remove(G.remove(G.add(G.add(s, "search"), "unread"), "search"), "unread")), "everything taken off is plain again");
const c = G.cellAt(10 + 3 * (50 + 10) + 5, 20 + 2 * 50 + 5, { left: 10, top: 20, width: 12 * 50 + 11 * 10 }, 40, 10);
check(c.x === 3 && c.y === 2, "the cell under a point");

console.log(failed ? `FAILED: ${failed} of ${passed + failed}` : `PASSED: ${passed}`);
process.exit(failed ? 1 : 0);
