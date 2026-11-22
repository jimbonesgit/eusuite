/* Tests of the new tab's arrangement rules (layer/newtab/grid.mjs) and of the
 * check the browser side makes before keeping an arrangement
 * (EubrowserNewtab.sys.mjs, cleanLayout). No browser: any Node runs it —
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
const { cleanLayout } = await import("../layer/newtab/EubrowserNewtab.sys.mjs");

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
check(s.tiles.map(t => t.id).join() === "mark,search,shortcuts", "it shows the mark, search and shortcuts, as Firefox's new tab does");
check(G.shortcutRows(s) === 1, "with one row of shortcuts");
check(G.removed(s).join() === "bookmarks,visited", "recent bookmarks and visits wait to be added");

check(G.isSuggested(G.normalise(null)) && G.isSuggested(G.normalise("x")) && G.isSuggested(G.normalise({ tiles: 3 })), "nothing stored, or rubbish → the suggested arrangement");
check(G.normalise({ tiles: [] }).tiles.length === 0, "an empty page the person made stays empty");
const messy = G.normalise({ tiles: [{ id: "search", x: 99, y: -4, w: 40, h: 9 }, { id: "nope", x: 0, y: 0, w: 1, h: 1 }, { id: "search", x: 0, y: 0, w: 3, h: 1 }, { id: "shortcuts", x: 0, y: 0, w: 12, h: 3 }] });
check(sound(messy) && messy.tiles.length === 2, "unknown and repeated tiles go, sizes come into range, overlaps are parted");
check(G.tile(messy, "shortcuts").h === 2, "a shortcuts tile is whole rows tall (3 → 2)");

let l = G.move(s, "search", 0, 0);
check(at(l, "search") === "0,0,8,1" && sound(l), "a moved tile lands where it was put");
check(G.tile(l, "mark").y === 1, "and what was there moves down out of its way");
check(at(s, "search") === "2,2,8,1", "the arrangement it came from is untouched");
l = G.move(s, "mark", 50, 0);
check(at(l, "mark") === "8,0,4,2", "a tile cannot leave the right edge");
l = G.move(s, "shortcuts", 1, 0);
check(sound(l) && at(l, "shortcuts") === "1,0,10,2" && G.tile(l, "mark").y >= 2 && G.tile(l, "search").y >= 2, "moving the widest tile to the top pushes the rest below it");

l = G.resize(s, "shortcuts", 10, 4);
check(G.shortcutRows(l) === 2 && sound(l), "taller shortcuts: two rows");
check(G.shortcutRows(G.resize(s, "shortcuts", 10, 5)) === 2, "heights between rows snap down");
check(at(G.resize(s, "search", 1, 5), "search") === "2,2,3,1", "search has a least width and one height");
check(at(G.resize(s, "search", 40, 1), "search") === "2,2,10,1", "resizing stops at the right edge without moving the tile");
l = G.resize(s, "mark", 4, 3);
check(sound(l) && G.tile(l, "search").y === 3, "a tile grown over another pushes it down");

l = G.remove(s, "mark");
check(!G.tile(l, "mark") && G.removed(l)[0] === "mark" && sound(l), "a removed tile is off the page and offered first");
check(at(l, "search") === "2,2,8,1", "removing one leaves the others where they are");
l = G.add(l, "mark");
check(at(l, "mark") === "0,0,4,2" && sound(l), "added back, it takes the first free place");
l = G.add(G.add(s, "bookmarks"), "visited");
check(sound(l) && l.tiles.length === 5 && !G.removed(l).length, "everything can be on the page at once");
check(G.same(G.add(l, "visited"), l) && G.same(G.add(l, "nope"), l), "adding what is there, or what does not exist, changes nothing");
let all = l;
for (const id of Object.keys(G.TILES)) all = G.remove(all, id);
check(all.tiles.length === 0 && G.removed(all).length === 5 && !G.isSuggested(all), "and everything can be taken off");

const box = { left: 100, top: 50, width: 12 * 80 + 11 * 12 };
check(JSON.stringify(G.cellAt(100, 50, box, 52, 12)) === '{"x":0,"y":0}', "the first cell is under the grid's corner");
check(JSON.stringify(G.cellAt(100 + 92 * 3 + 40, 50 + 64 * 2 + 10, box, 52, 12)) === '{"x":3,"y":2}', "a point inside a cell names that cell");
check(G.cellAt(-500, -500, box, 52, 12).x === 0 && G.cellAt(9999, 0, box, 52, 12).x === 11, "points outside the grid name its edge cells");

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
