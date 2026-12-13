// The phone's editor, checked in the page itself (mock.mjs): what a person must be able to reach.
//   node phone.mjs DIST            DIST: <tree>/android/lib/src/release/assets/dist
// One line per check; exit 1 when one fails. Not a phone: the system's bars and the keyboard are the
// app's Java (LOActivity's margins; insets.py reads that), and no page is drawn (no engine here).
import { open, COMMENTS, sleep } from './mock.mjs';
const dist = process.argv[2];
let bad = 0;
const say = (ok, name, detail) => { if (!ok) bad++; console.log((ok ? 'ok   ' : 'FAIL ') + name + (detail ? '  ' + detail : '')); };
const onScreen = b => b && b.shown && b.left >= 0 && b.top >= 0 && b.right <= b.vw + 0.5 && b.bottom <= b.vh + 0.5;
const fmt = b => b ? `${Math.round(b.left)},${Math.round(b.top)} ${Math.round(b.w)}x${Math.round(b.h)} of ${b.vw}x${b.vh}` : 'not there';

for (const width of [412, 360]) {
  const c = await open(dist, { comments: COMMENTS, width });
  const tag = width + ' wide: ';
  // ── only looking (how every document opens on a phone) ──
  for (const [sel, what] of [['#toolbar-mobile-back', 'Back'], ['#comment_wizard', 'the comments button'], ['#toolbar-hamburger', 'More'], ['#mobile-edit-button', 'the Edit button']]) {
    const b = await c.box(sel);
    say(onScreen(b) && b.reachable, tag + 'looking: ' + what + ' is on the screen and can be touched', fmt(b));
  }
  say(await c.ev(`app.map._permission`) === 'readonly', tag + 'opens to look, not to edit');
  await c.tap('#comment_wizard');
  let list = await c.ev(`document.getElementById('mobile-wizard').innerText.replace(/\\s+/g, ' ')`);
  say(/First made-up comment/.test(list) && /Second thread/.test(list) && /1 reply/.test(list), tag + 'looking: the comments button lists the comments', list.slice(0, 90));
  await c.ev(`app.map.fire('closemobilewizard')`); await sleep(500);
  await c.tap('#toolbar-hamburger');
  const menu = await c.ev(`(document.querySelector('#main-menu') || {}).innerText || ''`);
  say(/File/.test(menu) && /View/.test(menu) && /Export as/.test(menu), tag + 'looking: More opens the menu', menu.replace(/\s+/g, ' ').slice(0, 60));
  await c.tap('#toolbar-hamburger');
  // ── editing ──
  await c.tap('#mobile-edit-button');
  say(await c.ev(`app.map._permission`) === 'edit' && (await c.ev(`window.__native.includes('EDITMODE on')`)), tag + 'a touch on Edit starts editing');
  for (const [sel, what] of [['#toolbar-mobile-back', 'Done'], ['#toolbar-up [modelid="undo"]', 'Undo'], ['#toolbar-up [modelid="redo"]', 'Redo'], ['#mobile_wizard', 'the formatting sheet'], ['#insertion_mobile_wizard', 'Insert'],
    ['#comment_wizard', 'the comments button'], ['#toolbar-hamburger', 'More'], ['#toolbar-down', 'the bottom toolbar']]) {
    const b = await c.box(sel);
    say(onScreen(b) && (sel === '#toolbar-down' || b.reachable), tag + 'editing: ' + what + ' is on the screen', fmt(b));
  }
  // the keyboard up: the app gives the page less height (LOActivity's bottom margin); the bars stay on it
  await c.size(width, 560); await sleep(600);
  for (const [sel, what] of [['#toolbar-hamburger', 'More'], ['#toolbar-down', 'the bottom toolbar']]) {
    const b = await c.box(sel);
    say(onScreen(b), tag + 'editing, the page shortened as by a keyboard: ' + what + ' is on the screen', fmt(b));
  }
  await c.size(width, 915); await sleep(600);
  // ── comments while editing: add, reply, resolve (upstream's phone sheet) ──
  await c.tap('#comment_wizard');
  say((await c.box('#insert_comment'))?.shown, tag + 'editing: the comments sheet has its add button');
  await c.tap('#comment-annotation-menu-3');
  const items = await c.ev(`document.getElementById('mobile-wizard').innerText.replace(/\\s+/g, ' ')`);
  say(/Reply/.test(items) && /Resolve/.test(items) && /Remove/.test(items), tag + "editing: a comment's menu offers Reply, Resolve, Remove", items.slice(0, 70));
  await c.ev(`window.__sent.length = 0`);
  await c.tapText('#mobile-wizard *', 'Resolve');
  const sent = await c.ev(`window.__sent.filter(m => /ResolveComment/.test(m)).join(' ; ')`);
  say(/\.uno:ResolveComment/.test(sent) && /"3"|\b3\b/.test(sent), tag + 'editing: Resolve asks the engine to resolve that comment', sent.slice(0, 110));
  const errs = c.errors();
  say(errs.length === 0, tag + 'no script error on the way', errs.slice(0, 2).join(' | '));
  c.close();
}
process.exit(bad ? 1 : 0);
