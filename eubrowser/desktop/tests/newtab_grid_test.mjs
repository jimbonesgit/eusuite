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
  return l.tiles.every(t => t.x >= 0 && t.y >= 0 && t.x + t.w <= G.COLS && t.w >= G.TILES[t.id].minW && t.h >= G.TILES[t.id].minH && t.h <= G.TILES[t.id].maxH) &&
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
check(cleanLayout({ tiles: Array(17).fill({ id: "mark", x: 0, y: 0, w: 1, h: 1 }) }) === null, "no long lists");
const extra = cleanLayout({ v: 9, junk: "x".repeat(999), tiles: [{ id: "mark", x: 1, y: 2, w: 3, h: 1, more: {} }] });
check(JSON.stringify(extra) === '{"v":1,"tiles":[{"id":"mark","x":1,"y":2,"w":3,"h":1}]}', "anything extra in it is dropped");

console.log(failed ? `FAILED: ${failed}` : "PASS");
process.exit(failed ? 1 : 0);
