// The slide panel's drag scroll (docs/EUOFFICE.md §18), run on the laid editor file itself: the two
// functions between "autoscroll math begin" and "end" in Control.PartsPreview.js. Runs with the
// tree's own mocha (run.sh), no browser.
//   EUOFFICE_TREE=../euoffice-collabora/src  (default: the desktop tree beside the repo)
'use strict';
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const tree = process.env.EUOFFICE_TREE ||
	path.resolve(__dirname, '../../../../euoffice-collabora/src');
const file = path.join(tree, 'browser/src/control/Control.PartsPreview.js');
const text = fs.readFileSync(file, 'utf8');
const begin = text.indexOf('// euoffice (docs/EUOFFICE.md §18) autoscroll math begin');
const end = text.indexOf('// euoffice autoscroll math end');
if (begin < 0 || end < 0)
	throw new Error('the slide panel layer is not laid in ' + file + ' (run euoffice/desktop/apply.py)');
const math = new Function(text.slice(begin, end) +
	'\nreturn { speed: slideDragAutoScrollSpeed, step: slideDragAutoScrollStep };')();

// The panel as the editor calls it: 0..600 px, a 64 px zone at each end, 1200 px/s at most.
const START = 0, END = 600, ZONE = 64, MAX = 1200;
const speedAt = (pointer) => math.speed(pointer, START, END, ZONE, MAX);

// Hold the pointer still for `ms`, ticking every `frameMs` (a frame or the fallback timer).
function holdStill(pointer, ms, frameMs) {
	let carry = 0, moved = 0;
	for (let n = Math.round(ms / frameMs); n > 0; n--) {
		const s = math.step(speedAt(pointer), frameMs, carry);
		carry = s.carry;
		moved += s.pixels;
		assert.ok(Number.isInteger(s.pixels));
	}
	return moved;
}

describe('slide panel drag scroll: speed', function () {
	it('is zero away from the ends', function () {
		for (const p of [ZONE + 1, 300, END - ZONE - 1])
			assert.strictEqual(speedAt(p), 0);
	});
	it('scrolls back near the start and on near the end', function () {
		assert.ok(speedAt(10) < 0);
		assert.ok(speedAt(590) > 0);
	});
	it('rises with closeness to the end, the same at both ends', function () {
		let last = 0;
		for (let p = END - ZONE + 1; p <= END; p += 3) {
			const s = speedAt(p);
			assert.ok(s > last, 'at ' + p);
			assert.ok(Math.abs(speedAt(END - p) + s) < 1e-9, 'mirror of ' + p);
			last = s;
		}
		assert.ok(Math.abs(speedAt(END) - MAX) < 1e-9);
	});
	it('starts gently at the zone edge', function () {
		assert.ok(speedAt(END - ZONE + 1) < MAX / 10);
	});
	it('keeps rising past the end, up to twice the top speed, with no jump at the end', function () {
		assert.ok(Math.abs(speedAt(END + 0.001) - speedAt(END)) < 1);
		assert.ok(speedAt(END + ZONE / 2) > MAX);
		assert.strictEqual(speedAt(END + ZONE), 2 * MAX);
		assert.strictEqual(speedAt(END + 10 * ZONE), 2 * MAX);
		assert.strictEqual(speedAt(-10 * ZONE), -2 * MAX);
	});
	it('a short panel: the zones shrink to a third each, so the middle stays still', function () {
		assert.strictEqual(math.speed(50, 0, 100, 64, MAX), 0);
		assert.ok(math.speed(10, 0, 100, 64, MAX) < 0);
		assert.ok(math.speed(90, 0, 100, 64, MAX) > 0);
	});
});

describe('slide panel drag scroll: holding still', function () {
	it('keeps scrolling while the pointer rests near the end', function () {
		const moved = holdStill(590, 2000, 16);
		assert.ok(moved > 0);
		// the speed is per second: 2 s at that speed, within a pixel or two
		assert.ok(Math.abs(moved - 2 * speedAt(590)) <= 2, String(moved));
	});
	it('goes the same distance whatever the frame rate (60 Hz, 144 Hz, a 40 ms timer)', function () {
		const a = holdStill(580, 3000, 1000 / 60);
		const b = holdStill(580, 3000, 1000 / 144);
		const c = holdStill(580, 3000, 40);
		assert.ok(Math.abs(a - b) <= 2 && Math.abs(a - c) <= 2, [a, b, c].join(' '));
	});
	it('creeps at the zone edge rather than standing still (fractions are carried)', function () {
		const p = END - ZONE + 1;
		assert.ok(math.step(speedAt(p), 16, 0).pixels === 0); // less than a pixel a frame
		assert.ok(holdStill(p, 2000, 16) >= Math.floor(2 * speedAt(p)) - 1);
	});
	it('a stall counts as 50 ms: no jump when ticks resume', function () {
		assert.strictEqual(math.step(MAX, 5000, 0).pixels, MAX / 20);
		assert.strictEqual(math.step(MAX, -5, 0).pixels, 0);
	});
	it('scrolls back as smoothly as on', function () {
		assert.ok(Math.abs(holdStill(10, 2000, 16) + holdStill(590, 2000, 16)) <= 2);
	});
});
