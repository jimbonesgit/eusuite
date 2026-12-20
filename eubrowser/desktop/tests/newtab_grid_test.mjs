/* Tests of the new tab's rules (layer/newtab/grid.mjs: the arrangement, and
 * where pinned and most-visited sites go) and of the checks the browser side
 * makes on what the page hands it (EubrowserNewtab.sys.mjs: cleanLayout,
 * cleanSite, cleanPlace). No browser: any Node runs it —
 *
 *     node eubrowser/desktop/tests/newtab_grid_test.mjs
 *
 * (Mozilla's toolchain beside the repo has one:
 *  ~/Documents/GitHub/eubrowser-firefox/mozbuild/node/bin/node.)
 */
import * as G from "../layer/newtab/grid.mjs";

// The browser's own objects the module touches while loading, and no more.
globalThis.ChromeUtils = { defineESModuleGetters() {} };
globalThis.Services = { prefs: { getBoolPref: () => false } };
const { cleanLayout, cleanSite, cleanPlace } = await import("../layer/newtab/EubrowserNewtab.sys.mjs");

let failed = 0;
function check(ok, what) {
  console.log((ok ? "  ok   " : "  FAIL ") + what);
  if (!ok) failed++;
}
const overlap = (a, b) => a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
function sound(l) {
  return l.tiles.every(t => t.x >= 0 && t.y >= 0 && t.x + t.w <= G.COLS && t.w >= G.spec(t.id).minW && t.h >= G.spec(t.id).minH && t.h <= G.spec(t.id).maxH) &&
    l.tiles.every((a, i) => l.tiles.every((b, j) => i === j || !overlap(a, b)));
}
const at = (l, id) => { const t = G.tile(l, id); return t && [t.x, t.y, t.w, t.h].join(","); };

const s = G.suggested();
check(sound(s) && G.isSuggested(s), "the suggested arrangement is sound");
check(s.tiles.map(t => t.id).join() === "search,sites,bookmarks", "it shows search, the sites and the bookmarks");
check(G.siteRows(s) === 2, "with two rows of sites");
check(G.removed(s).join() === "visited,mark", "recent visits and the mark wait to be added");

check(G.isSuggested(G.normalise(null)) && G.isSuggested(G.normalise("x")) && G.isSuggested(G.normalise({ tiles: 3 })), "nothing stored, or rubbish → the suggested arrangement");
check(G.normalise({ tiles: [] }).tiles.length === 0, "an empty page the person made stays empty");
const messy = G.normalise({ tiles: [{ id: "search", x: 99, y: -4, w: 40, h: 9 }, { id: "nope", x: 0, y: 0, w: 1, h: 1 }, { id: "search", x: 0, y: 0, w: 3, h: 1 }, { id: "sites", x: 0, y: 0, w: 12, h: 3 }] });
check(sound(messy) && messy.tiles.length === 2, "unknown and repeated tiles go, sizes come into range, overlaps are parted");
check(G.tile(messy, "sites").h === 2, "a sites tile is whole rows tall (3 → 2)");
const old = G.normalise({ tiles: [{ id: "mark", x: 4, y: 0, w: 4, h: 2 }, { id: "shortcuts", x: 1, y: 3, w: 10, h: 2 }, { id: "sites", x: 0, y: 9, w: 4, h: 2 }] });
check(at(old, "sites") === "1,3,10,2" && old.tiles.length === 2, "an arrangement kept by the earlier build keeps its shortcuts tile, as the sites");

let l = G.move(s, "search", 0, 0);
check(at(l, "search") === "0,0,8,1" && sound(l), "a moved tile lands where it was put");
l = G.move(s, "bookmarks", 1, 2);
check(at(l, "bookmarks") === "1,2,10,3" && G.tile(l, "sites").y === 5 && sound(l), "and what was there moves down out of its way");
check(at(s, "bookmarks") === "1,6,10,3", "the arrangement it came from is untouched");
l = G.move(s, "search", 50, 0);
check(at(l, "search") === "4,0,8,1", "a tile cannot leave the right edge");
l = G.move(s, "bookmarks", 1, 0);
check(sound(l) && at(l, "bookmarks") === "1,0,10,3" && G.tile(l, "sites").y >= 3 && G.tile(l, "search").y >= 3, "moving a wide tile to the top pushes the rest below it");

l = G.resize(s, "sites", 10, 6);
check(G.siteRows(l) === 3 && sound(l) && G.tile(l, "bookmarks").y === 8, "taller sites: three rows, and the bookmarks move down");
check(G.siteRows(G.resize(s, "sites", 10, 7)) === 3, "heights between rows snap down");
check(G.siteRows(G.resize(s, "sites", 10, 99)) === 6, "the sites stop at six rows");
check(at(G.resize(s, "search", 1, 5), "search") === "2,0,3,1", "search has a least width and one height");
check(at(G.resize(s, "search", 40, 1), "search") === "2,0,10,1", "resizing stops at the right edge without moving the tile");

l = G.remove(s, "search");
check(!G.tile(l, "search") && G.removed(l)[0] === "search" && sound(l), "a removed tile is off the page and offered first");
check(at(l, "sites") === "1,2,10,4", "removing one leaves the others where they are");
l = G.add(l, "search");
check(at(l, "search") === "0,0,8,1" && sound(l), "added back, it takes the first free place");
l = G.add(G.add(s, "mark"), "visited");
check(sound(l) && l.tiles.length === 5 && !G.removed(l).length, "everything can be on the page at once");
check(G.same(G.add(l, "visited"), l) && G.same(G.add(l, "nope"), l), "adding what is there, or what does not exist, changes nothing");
let all = l;
for (const id of Object.keys(G.TILES)) all = G.remove(all, id);
check(all.tiles.length === 0 && G.removed(all).length === 5 && !G.isSuggested(all), "and everything can be taken off");

const box = { left: 100, top: 50, width: 12 * 80 + 11 * 12 };
check(JSON.stringify(G.cellAt(100, 50, box, 52, 12)) === '{"x":0,"y":0}', "the first cell is under the grid's corner");
check(JSON.stringify(G.cellAt(100 + 92 * 3 + 40, 50 + 64 * 2 + 10, box, 52, 12)) === '{"x":3,"y":2}', "a point inside a cell names that cell");
check(G.cellAt(-500, -500, box, 52, 12).x === 0 && G.cellAt(9999, 0, box, 52, 12).x === 11, "points outside the grid name its edge cells");

// A site placed on the page as a tile of its own.
const W = { url: "https://w.example/", title: "W" }, V = { url: "https://v.example/", title: "" };
let p = G.place(s, W);
const one = G.placed(p)[0];
check(sound(p) && G.placed(p).length === 1 && one.id === "site1" && one.url === W.url && one.title === "W" && one.w === 1 && one.h === 2 && one.x === 0 && one.y === 0, "a placed site is a tile of its own in the first free place, one column by two rows (" + JSON.stringify(one) + ")");
check(at(p, "sites") === at(s, "sites") && !G.isSuggested(p) && G.placed(s).length === 0, "nothing else moved; the page is no longer the suggested one; the arrangement it came from is untouched");
check(G.place(p, W) === p && G.place(p, { url: "javascript:alert(1)" }) === p && G.place(p, null) === p, "a site is placed once; what is not a web address is not placed");
p = G.place(p, V, 5, 3);
check(sound(p) && at(p, "site2") === "5,3,1,2" && G.tile(p, "sites").y === 5, "placed at a cell, it is there and what stood there makes room (" + at(p, "sites") + ")");
check(!G.removed(p).some(G.isSite) && G.removed(G.remove(p, "site1")).join() === "visited,mark", "a placed site is never in the list to add back");
p = G.resize(p, "site1", 3, 4);
check(at(p, "site1") === "0,0,3,4" && sound(p) && at(G.resize(p, "site1", 0, 0), "site1") === "0,0,1,2", "it takes a size of its own, never less than one by two");
check(G.tile(G.move(p, "site2", 9, 0), "site2").url === V.url, "moved, it is still that site");
const again = G.normalise(JSON.parse(JSON.stringify(p)));
check(G.same(again, p) && G.placed(again).map(t => t.url).join() === W.url + "," + V.url, "it survives being kept and read back");
check(G.placed(G.normalise({ tiles: [{ id: "site1", url: "javascript:alert(1)", x: 0, y: 0, w: 1, h: 2 }, { id: "site2", x: 0, y: 0, w: 1, h: 2 }, { id: "site3", url: W.url, x: 0, y: 0, w: 1, h: 2 }, { id: "site4", url: W.url, x: 3, y: 0, w: 1, h: 2 }, { id: "site999", url: V.url, x: 0, y: 0, w: 1, h: 2 }] })).map(t => t.id).join() === "site3", "read back: no tile without a web address, no site twice, no made-up names");
check(G.tile(G.renamed(p, "site1", { url: "https://w.example/x", title: "New" }), "site1").title === "New" && G.renamed(p, "site1", { url: V.url, title: "x" }) === p && G.renamed(p, "sites", W) === p, "renamed in place; not to the address of another placed site");
check(G.isSuggested(G.suggested()) && G.placed(G.suggested()).length === 0, "the suggested arrangement has none");
let many = s;
for (let i = 0; i < 30; i++) many = G.place(many, { url: "https://n" + i + ".example/", title: "" });
check(G.placed(many).length === G.PLACED_MAX && sound(many), "no more than " + G.PLACED_MAX + " of them");
check(JSON.stringify(cleanLayout(p)) === JSON.stringify(p), "the browser keeps a placed site with its address and name");
check(cleanLayout({ tiles: [{ id: "site1", url: "javascript:alert(1)", title: "x", x: 0, y: 0, w: 1, h: 2 }] }) === null && cleanLayout({ tiles: [{ id: "site1", x: 0, y: 0, w: 1, h: 2 }] }) === null, "and no arrangement with a placed tile that is not a web address");
check(JSON.stringify(cleanLayout({ tiles: [{ id: "sites", url: "https://x.example/", title: "t", x: 0, y: 0, w: 1, h: 2 }] })) === '{"v":1,"tiles":[{"id":"sites","x":0,"y":0,"w":1,"h":2}]}', "an address on a tile that is not a placed site is dropped");

// The sites: pinned ones keep their place, the most visited fill the rest.
const A = { url: "https://a.example/" }, B = { url: "https://b.example/" }, C = { url: "https://c.example/" }, D = { url: "https://d.example/" };
const urls = list => list.map(p => (p ? p.url[8] : "-")).join("");
check(urls(G.pinAt([], A, 2)) === "--a", "a site pinned at the third place is at the third place");
check(urls(G.pinAt([null, null, A], B, 0)) === "b-a", "a second pin takes its own place; the first has not moved");
check(urls(G.pinAt([A, B, null, C], D, 0)) === "dabc", "pinned where one stands: it and its neighbours move one along, into the first hole");
check(urls(G.pinAt([A, B, C], D, 1)) === "adbc", "with no hole they move along to the end");
check(urls(G.pinAt([A, null, B], B, 0)) === "ba", "moving a pinned site: it leaves its old place and what stood in the new one moves along");
check(urls(G.pinAt([A, B, C], A, 2)) === "bca" && urls(G.pinAt([A, B, C], C, 0)) === "cab", "moved along a full row, the others close up behind it (reordering)");
check(urls(G.pinAt([A, null, B, C], A, 3)) === "-bca", "and a hole between them stays a hole");
check(urls(G.unpinned([A, B, C], B.url)) === "a-c" && urls(G.unpinned([A, B], "https://b.example/")) === "a", "unpinning leaves the others exactly where they are");
check(G.pinAt([A], B, -5).length === 2 && G.pinAt([A], B, 1e9).length <= 401, "a place out of range is brought into range");
const pinsBefore = [A, null, B];
G.pinAt(pinsBefore, C, 0); G.unpinned(pinsBefore, A.url);
check(urls(pinsBefore) === "a-b", "the list it came from is untouched");
const frequent = [{ url: "https://x.example/" }, { url: "https://y.example/" }, { url: "https://z.example/" }];
check(urls(G.merged([null, A, null, null, B], frequent, 60)) === "xayzb", "the most visited fill the places between the pins, in order");
check(urls(G.merged([null, null, A], [], 60)) === "--a", "with nothing to fill them, the places before a pin stay empty");
check(urls(G.merged([A], frequent, 2)) === "ax" && G.merged([], [], 60).length === 0, "never more than asked for; nothing gives nothing");
const shown = [{ pinned: true }, { pinned: false }, null, { pinned: true }];
check(G.freePlace(shown, 4) === 1 && G.freePlace([{ pinned: true }, { pinned: true }], 2) === -1 && G.freePlace([{ pinned: true }], 3) === 1, "the first place no pin holds, among those shown");

// What the browser takes from the page about a site.
check(JSON.stringify(cleanSite({ url: "https://example.org/a?b=1", title: "  An  example\n" })) === '{"url":"https://example.org/a?b=1","title":"An  example"}', "a web address and a one-line name are kept");
check(cleanSite({ url: "http://example.org/" }).title === "", "the name may be missing");
for (const bad of ["javascript:alert(1)", "file:///etc/passwd", "about:config", "resource://eubrowser-newtab/newtab.html", "chrome://browser/content/browser.xhtml", "data:text/html,x", "https://", "https://exa mple.org/", " https://example.org/", "example.org", "", null, 7])
  check(cleanSite({ url: bad }) === null, "not kept as a site: " + JSON.stringify(bad));
check(cleanSite({ url: "https://example.org/" + "a".repeat(3000) }) === null && cleanSite(null) === null && cleanSite("https://example.org/") === null, "nor an endless address, nor anything that is not a site at all");
check(cleanSite({ url: "https://example.org/", title: "x".repeat(999) }).title.length === 200 && cleanSite({ url: "https://example.org/", title: { toString: () => "x" } }).title === "", "a name is cut to length; a name that is not text is dropped");
check(JSON.stringify(Object.keys(cleanSite({ url: "https://example.org/", title: "t", label: "x", searchTopSite: true, customScreenshotURL: "file:///x" }))) === '["url","title"]', "nothing else the page says about a site is kept");
check(cleanPlace(0) === 0 && cleanPlace(59) === 59 && cleanPlace(60) === null && cleanPlace(-1) === null && cleanPlace(1.5) === null && cleanPlace("3") === null && cleanPlace(undefined) === null, "a place is a small whole number");

// What the browser keeps.
check(JSON.stringify(cleanLayout(s)) === JSON.stringify(s), "the browser keeps a plain arrangement as it is");
check(cleanLayout(null) === null && cleanLayout({ tiles: "x" }) === null && cleanLayout([]) === null, "it keeps nothing that is not one");
check(cleanLayout({ tiles: [{ id: "mark", x: 0, y: 0, w: 1.5, h: 1 }] }) === null, "no fractions");
check(cleanLayout({ tiles: [{ id: "mark", x: 0, y: 0, w: 1e9, h: 1 }] }) === null, "no huge numbers");
check(cleanLayout({ tiles: [{ id: "<img src=x>", x: 0, y: 0, w: 1, h: 1 }] }) === null, "no names that are not plain words");
check(cleanLayout({ tiles: Array(41).fill({ id: "mark", x: 0, y: 0, w: 1, h: 1 }) }) === null, "no long lists");
const extra = cleanLayout({ v: 9, junk: "x".repeat(999), tiles: [{ id: "mark", x: 1, y: 2, w: 3, h: 1, more: {} }] });
check(JSON.stringify(extra) === '{"v":1,"tiles":[{"id":"mark","x":1,"y":2,"w":3,"h":1}]}', "anything extra in it is dropped");

// Firefox refuses a query whose LIKE pattern is written into it: "Recently visited" stood empty for it until 2026-12-20.
const { readFileSync } = await import("node:fs");
check(!/LIKE\s+['"]/i.test(readFileSync(new URL("../layer/newtab/EubrowserNewtab.sys.mjs", import.meta.url), "utf8")), "every LIKE pattern is bound");

console.log(failed ? `FAILED: ${failed}` : "PASS");
process.exit(failed ? 1 : 0);
