/* euoffice — the name the editor shows (window titles, About, messages).
 * Collabora's apps load this file before global.js when a branding folder is
 * given to configure (--with-app-branding, browser/Makefile.am copies
 * branding* into the bundle). Upstream's own code is not edited for this.
 *
 * Trademarks (euoffice/CLAUDE.md): euoffice is a modified build, so it may
 * not call itself Collabora Office or LibreOffice; it may say truly what it
 * is built on (About: "built on Collabora Office, LibreOffice technology").
 */
window.brandProductName = 'euoffice';
/* The About dialog's link: the source it is built from, said truly. */
window.brandProductURL = 'https://www.collaboraoffice.com/';
/* Help › FAQ stays Collabora's own help pages (true: the editor is theirs). */

/* ── No sidebar by default (Jim 2026-11-21: "I don't like their sidebar, keep the tools at the top") ──
 *
 * The tools stay at the top: the desktop app and tablets open with the tabbed
 * toolbar (upstream already asks for it: userinterfacemode=notebookbar), and
 * the sidebar on the right starts CLOSED for documents, spreadsheets and
 * presentations. It is upstream's own setting, "<kind>.ShowSidebar", given a
 * default here the way an integrator gives one (window.uiDefaults): in the
 * apps a choice the person made wins over a default (savedUIState), so
 * opening the sidebar (View › Sidebar, or a button that needs a deck) keeps
 * it open next time, and closing it keeps it closed. Phones have no sidebar
 * (upstream's phone layout puts properties in a sheet from the bottom).
 *
 * global.js (loaded after this file) sets window.uiDefaults = {} as it
 * starts, so the defaults are merged into whatever it sets, never replacing
 * a value it gives. Upstream's code is not edited.
 */
(function () {
	var OURS = {
		text: { ShowSidebar: 'false' },
		spreadsheet: { ShowSidebar: 'false' },
		presentation: { ShowSidebar: 'false' },
		drawing: { ShowSidebar: 'false' }
	};
	function merged(given) {
		var out = {};
		var k, j;
		for (k in OURS) { out[k] = {}; for (j in OURS[k]) out[k][j] = OURS[k][j]; }
		if (given && typeof given === 'object') {
			for (k in given) {
				if (given[k] && typeof given[k] === 'object' && out[k] && typeof out[k] === 'object') {
					for (j in given[k]) out[k][j] = given[k][j];
				} else {
					out[k] = given[k];
				}
			}
		}
		return out;
	}
	var current = merged(window.uiDefaults);
	try {
		Object.defineProperty(window, 'uiDefaults', {
			configurable: true,
			enumerable: true,
			get: function () { return current; },
			set: function (v) { current = merged(v); }
		});
	} catch (e) { /* the sidebar keeps upstream's default */ }
})();

/* ── Zotero from the person's own Zotero, on the desktop (Jim 2026-11-20: "local zotero would be awesome") ──
 *
 * Collabora's Zotero plugin speaks only to Zotero's web API (api.zotero.org,
 * with the person's API key). Zotero 7 on the same computer answers the same
 * API locally — http://localhost:23119/api/, user id 0, no key — once
 * Zotero › Settings › Advanced › "Allow other applications on this computer
 * to communicate with Zotero" is on. This file (ours, laid by upstream's
 * branding hook) routes the plugin there:
 *
 *  - On the desktop app only, it asks Zotero once whether it answers.
 *  - If it does, LOCAL WINS: every request the plugin sends to
 *    api.zotero.org goes to Zotero instead (users/<anyone> → users/0, the key
 *    dropped), and the plugin's "who is this key?" question is answered here
 *    with the local library — nothing leaves the computer.
 *  - If it does not, nothing changes: with a key set, the web API as
 *    upstream does; without one, no Zotero at all (upstream's rule).
 *  - The plugin is started without a key only when local Zotero answered:
 *    that is the one PATCH (euoffice/desktop/apply.py, "local Zotero":
 *    ServerConnectionService asks euofficeZoteroLocalKey(), and the page's
 *    Content-Security-Policy admits localhost:23119).
 *
 * Citation styles still come from www.zotero.org (the plugin's list); with
 * no network, the style already chosen for a document keeps working from
 * the document. Unverified until built: whether Zotero's local server
 * accepts the page's requests (docs/EUOFFICE.md §4 says how to check, and
 * the fallback through the family door).
 */
(function () {
	var WEB = 'https://api.zotero.org/';
	var LOCAL = 'http://localhost:23119/api/';
	var SENTINEL = 'euoffice-local';        // the "key" the plugin carries while local; never sent anywhere
	var local = false;
	var realFetch = window.fetch.bind(window);

	function toLocal(url) {
		var u = new URL(url);
		var path = u.pathname.replace(/^\/users\/[^/]+\//, '/users/0/');
		u.searchParams.delete('key');
		var q = u.searchParams.toString();
		return LOCAL + path.replace(/^\//, '') + (q ? '?' + q : '');
	}

	window.fetch = function (input, init) {
		var url = typeof input === 'string' ? input : (input && input.url) || '';
		if (local && url.indexOf(WEB) === 0) {
			if (url.indexOf(WEB + 'keys/') === 0) {
				// "whose key is this?" — the local library ("local" as Zotero's own unsynced URIs say it)
				return Promise.resolve(new Response(JSON.stringify({ userID: 'local', username: 'local', access: { user: { library: true } } }),
					{ status: 200, headers: { 'Content-Type': 'application/json' } }));
			}
			// no custom headers: a plain GET needs no CORS preflight (the API version rides in v=3)
			return realFetch(toLocal(url));
		}
		return realFetch(input, init);
	};

	/* Read by the patched ServerConnectionService: a key to start the plugin with when the person set none. */
	window.euofficeZoteroLocalKey = function () { return local ? SENTINEL : ''; };

	/* Asked at once, while the page is still loading: the answer is in long before the
	   document's settings arrive and the plugin is (or is not) started. The desktop app
	   marks itself in the page above this script (init-mobile-app-os-type = QT). */
	var os = document.getElementById('init-mobile-app-os-type');
	if (os && os.value === 'QT') {
		realFetch(LOCAL + 'users/0/items/top?limit=1&v=3')
			.then(function (r) { local = r.ok; })
			.catch(function () { local = false; });
	}
})();

/* ── The template gallery in Office formats (desktop; docs/EUOFFICE.md §6.3) ──
 *
 * Upstream's gallery (templates/templates.js, loaded after this file) lists
 * OpenDocument templates: Business Letter.odt, CV.odt, Beehive.odp … The
 * desktop's build.sh converts each, once, with the freshly built engine, into
 * an Office twin beside it (CV.odt → CV.docx, Beehive.odp → Beehive.pptx) and
 * appends to the INSTALLED copy of this file the list of ODF paths that got a
 * twin (window.euofficeOfficeTemplates). Here, the gallery's entries listed
 * there point at their twin, so a new document made from one is a .docx/.pptx
 * (the desktop names the copy by the template's own extension).
 *
 * No list (the phone, or a build whose conversion failed): upstream's gallery,
 * unchanged. A twin that went missing would give the blank document instead
 * (the app's own fallback), never a broken one. Upstream's code is not edited.
 */
(function () {
	var TWIN = { odt: 'docx', odp: 'pptx', ods: 'xlsx' };
	var list;
	try {
		Object.defineProperty(window, 'CODA_TEMPLATES', {
			configurable: true,
			enumerable: true,
			get: function () { return list; },
			set: function (entries) {
				var office = window.euofficeOfficeTemplates || [];
				list = !Array.isArray(entries) ? entries : entries.map(function (e) {
					var m = e && typeof e.path === 'string' && /^(.*)\.(odt|odp|ods)$/.exec(e.path);
					if (!m || office.indexOf(e.path) < 0) return e;
					var c = {};
					for (var k in e) c[k] = e[k];
					c.path = m[1] + '.' + TWIN[m[2]];
					return c;
				});
			}
		});
	} catch (e) { /* the gallery stays upstream's */ }
})();

/* ── Icons (Jim 2026-11-24: "a lack of baked in icons") ──
 * Insert › Icons: about 4,800 free icons (Tabler Icons, MIT, carried in branding-icons.js, read
 * only when first opened; nothing is fetched from the network), searched by word, in any colour,
 * inserted as vector pictures (SVG). The button and its command are laid by layer_use.py. */
(function () {
	var PAGE = 240, box = null, state = { q: '', filled: false, colour: '#000000', shown: PAGE };
	function svg(item, size, colour) {
		var filled = state.filled && item[3] || !item[2];
		var attrs = filled ? 'fill="' + colour + '"' : 'fill="none" stroke="' + colour +
			'" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"';
		return '<svg xmlns="http://www.w3.org/2000/svg" width="' + size + '" height="' + size +
			'" viewBox="0 0 24 24" ' + attrs + '>' + (filled ? item[3] : item[2]) + '</svg>';
	}
	function found() {
		var words = state.q.toLowerCase().split(/\s+/).filter(Boolean);
		var named = [], tagged = [];
		window.euIconData.forEach(function (i) {
			if (state.filled && !i[3])
				return;
			if (words.every(function (w) { return i[0].indexOf(w) >= 0; }))
				named.push(i);
			else if (words.every(function (w) { return i[0].indexOf(w) >= 0 || i[1].indexOf(w) >= 0; }))
				tagged.push(i);
		});
		return named.concat(tagged);
	}
	function close() {
		if (box) { box.remove(); box = null; if (window.app && window.app.map) window.app.map.focus(); }
	}
	function draw() {
		var grid = box.querySelector('.eu-icons-grid'), list = found();
		grid.innerHTML = '';
		list.slice(0, state.shown).forEach(function (item) {
			var b = document.createElement('button');
			b.className = 'eu-icon';
			b.title = item[0].replace(/-/g, ' ');
			b.innerHTML = svg(item, 28, 'currentColor');
			b.addEventListener('click', function () {
				var name = item[0] + '.svg';
				window.app.map.insertGraphic(new File([svg(item, 96, state.colour)], name, { type: 'image/svg+xml' }));
				close();
			});
			grid.appendChild(b);
		});
		box.querySelector('.eu-icons-count').textContent = list.length ? list.length + ' icons' : 'No icon matches';
	}
	function build() {
		box = document.createElement('div');
		box.className = 'eu-icons';
		box.innerHTML = '<div class="eu-icons-box" role="dialog" aria-label="Icons">' +
			'<div class="eu-icons-top"><input type="search" placeholder="Search icons"/>' +
			'<label><input type="checkbox" class="eu-icons-filled"/> Filled</label>' +
			'<label>Colour <input type="color" class="eu-icons-colour"/></label>' +
			'<span class="eu-icons-count"></span><button class="eu-icons-close" aria-label="Close">✕</button></div>' +
			'<div class="eu-icons-grid"></div></div>';
		var q = box.querySelector('input[type=search]'), grid = box.querySelector('.eu-icons-grid');
		q.value = state.q;
		box.querySelector('.eu-icons-filled').checked = state.filled;
		box.querySelector('.eu-icons-colour').value = state.colour;
		q.addEventListener('input', function () { state.q = q.value; state.shown = PAGE; grid.scrollTop = 0; draw(); });
		box.querySelector('.eu-icons-filled').addEventListener('change', function (e) {
			state.filled = e.target.checked; state.shown = PAGE; draw();
		});
		box.querySelector('.eu-icons-colour').addEventListener('input', function (e) { state.colour = e.target.value; });
		grid.addEventListener('scroll', function () {
			if (grid.scrollTop + grid.clientHeight > grid.scrollHeight - 200 && state.shown < found().length) {
				state.shown += PAGE; draw();
			}
		});
		box.addEventListener('mousedown', function (e) { if (e.target === box) close(); });
		box.querySelector('.eu-icons-close').addEventListener('click', close);
		/* the editor's own key handling must not see what is typed here */
		['keydown', 'keyup', 'keypress', 'input', 'paste'].forEach(function (t) {
			box.addEventListener(t, function (e) {
				if (t === 'keydown' && e.key === 'Escape') close();
				e.stopPropagation();
			});
		});
		document.body.appendChild(box);
		draw();
		q.focus();
	}
	window.euOpenIcons = function () {
		if (box) return;
		if (window.euIconData) { build(); return; }
		var s = document.createElement('script');
		s.src = 'branding-icons.js';
		s.onload = build;
		document.head.appendChild(s);
	};
})();

/* ── The animation pane keeps its place (Jim 2026-11-24: "unresponsive") ──
 * Upstream rebuilds the whole pane on every click, which threw its lists back to the top: the row
 * just chosen was out of sight. Where the lists stood when the person last touched the pane is put
 * back after each rebuild, and the chosen row is kept in view. */
(function () {
	var LISTS = ['custom_animation_list', 'effect_list'], saved = {}, at = 0, slide = null, pending = false;
	function part() {
		var m = window.app && window.app.map;
		return m && m.getCurrentPartNumber ? m.getCurrentPartNumber() : null;
	}
	function save() {
		at = Date.now();
		slide = part();
		LISTS.forEach(function (id) { var e = document.getElementById(id); if (e) saved[id] = e.scrollTop; });
	}
	function restore() {
		pending = false;
		if (Date.now() - at > 2500 || part() !== slide) return;
		LISTS.forEach(function (id) {
			var e = document.getElementById(id);
			if (!e || saved[id] === undefined) return;
			e.scrollTop = saved[id];
			var row = e.querySelector('.ui-treeview-entry.selected');
			if (!row) return;
			var a = e.getBoundingClientRect(), b = row.getBoundingClientRect();
			if (b.top < a.top) e.scrollTop -= a.top - b.top;
			else if (b.bottom > a.bottom) e.scrollTop += b.bottom - a.bottom;
		});
	}
	function inPane(t) { return t && t.closest && t.closest('#sidebar-dock-wrapper, #CustomAnimationsPanel'); }
	['pointerdown', 'keydown'].forEach(function (k) {
		document.addEventListener(k, function (e) { if (inPane(e.target)) save(); }, true);
	});
	document.addEventListener('wheel', function (e) {
		if (inPane(e.target)) requestAnimationFrame(function () { setTimeout(save, 120); });
	}, { capture: true, passive: true });
	function watch() {
		var dock = document.getElementById('sidebar-dock-wrapper');
		if (!dock) { setTimeout(watch, 1000); return; }
		new MutationObserver(function () {
			if (pending || !document.getElementById('custom_animation_list')) return;
			pending = true;
			queueMicrotask(restore);
			requestAnimationFrame(restore);
		}).observe(dock, { childList: true, subtree: true, attributes: true, attributeFilter: ['class'] });
	}
	if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', watch); else watch();
})();

/* ── The animation list: drag rows to reorder (Jim 2026-11-24) ──
 * Upstream's list starts a drag and never says where it ended. Here the row's new place is told to
 * the engine ("eumove", layer_use.py); several chosen rows move together. */
(function () {
	var from = null;
	function el(t) { return t && t.nodeType === 3 ? t.parentElement : t; }
	function list(t) { t = el(t); return t && t.closest && t.closest('#custom_animation_list'); }
	function row(t) { t = el(t); return t && t.closest && t.closest('#custom_animation_list .ui-treeview-entry'); }
	/* the row the pointer is at, and whether it is past its middle: by place, whatever is under it */
	function place(l, y) {
		var rows = Array.prototype.slice.call(l.querySelectorAll('.ui-treeview-entry'));
		for (var i = 0; i < rows.length; i++) {
			var b = rows[i].getBoundingClientRect();
			if (y < b.bottom) {
				var after = y > b.top + b.height / 2, next = rows[i + (after ? 1 : 0)];
				return { row: rows[i], after: after, before: next ? index(next) : -1 };
			}
		}
		return rows.length ? { row: rows[rows.length - 1], after: true, before: -1 } : null;
	}
	function index(r) { return parseInt(r.id.replace('custom_animation_list_', ''), 10); }
	function clear() {
		document.querySelectorAll('.eu-drop-before, .eu-drop-after').forEach(function (e) {
			e.classList.remove('eu-drop-before', 'eu-drop-after');
		});
	}
	document.addEventListener('dragstart', function (e) {
		var r = row(e.target);
		from = null;
		if (!r) return;
		from = index(r);
		e.dataTransfer.effectAllowed = 'move';
		e.dataTransfer.setData('text/plain', 'eu-animation');
		e.stopPropagation();
	}, true);
	document.addEventListener('dragover', function (e) {
		var l = list(e.target);
		if (from === null || !l) return;
		e.preventDefault();
		e.stopPropagation();
		e.dataTransfer.dropEffect = 'move';
		clear();
		var box = l.getBoundingClientRect();
		if (e.clientY < box.top + 24) l.scrollTop -= 8;
		else if (e.clientY > box.bottom - 24) l.scrollTop += 8;
		var p = place(l, e.clientY);
		if (p) p.row.classList.add(p.after ? 'eu-drop-after' : 'eu-drop-before');
	}, true);
	document.addEventListener('drop', function (e) {
		if (from === null || !list(e.target)) return;
		e.preventDefault();
		e.stopPropagation();
		clear();
		var p = place(list(e.target), e.clientY);
		if (p && p.before !== from && p.before !== from + 1)
			window.app.socket.sendMessage('dialogevent -1 {"id":"custom_animation_list", "cmd": "eumove", "data": "' +
				from + ';' + p.before + '", "type": "treeview"}');
		from = null;
	}, true);
	document.addEventListener('dragend', clear, true);
})();

/* ── Add effect asks which (Jim 2026-11-24) ── */
(function () {
	var GROUPS = [
		['Entrance', [['Appear', 'ooo-entrance-appear'], ['Fade in', 'ooo-entrance-fade-in'], ['Fly in', 'ooo-entrance-fly-in'],
			['Wipe', 'ooo-entrance-wipe'], ['Zoom', 'ooo-entrance-zoom'], ['Split', 'ooo-entrance-split']]],
		['Exit', [['Disappear', 'ooo-exit-disappear'], ['Fade out', 'ooo-exit-fade-out'], ['Fly out', 'ooo-exit-fly-out'],
			['Wipe', 'ooo-exit-wipe'], ['Zoom', 'ooo-exit-zoom'], ['Split', 'ooo-exit-split']]],
		['Emphasis', [['Grow and shrink', 'ooo-emphasis-grow-and-shrink'], ['Transparency', 'ooo-emphasis-transparency']]]
	];
	var menu = null;
	function close() { if (menu) { menu.remove(); menu = null; } }
	document.addEventListener('click', function (e) {
		var b = e.target && e.target.closest && e.target.closest('#add_effect-button');
		if (!b) { if (menu && !menu.contains(e.target)) close(); return; }
		e.preventDefault();
		e.stopPropagation();
		if (menu) { close(); return; }
		if (b.disabled || b.getAttribute('aria-disabled') === 'true') return;
		document.querySelectorAll('.cooltip').forEach(function (t) { t.style.display = 'none'; });
		menu = document.createElement('div');
		menu.className = 'eu-add-menu';
		menu.setAttribute('role', 'menu');
		GROUPS.forEach(function (g) {
			var col = document.createElement('div');
			var h = document.createElement('div');
			h.className = 'eu-add-head';
			h.textContent = g[0];
			col.appendChild(h);
			g[1].forEach(function (it) {
				var x = document.createElement('button');
				x.setAttribute('role', 'menuitem');
				x.textContent = it[0];
				x.onclick = function (ev) {
					ev.stopPropagation();
					close();
					window.app.socket.sendMessage('dialogevent -1 {"id":"add_effect", "cmd": "eupreset", "data": "' +
						it[1] + '", "type": "pushbutton"}');
				};
				col.appendChild(x);
			});
			menu.appendChild(col);
		});
		document.body.appendChild(menu);
		var r = b.getBoundingClientRect(), m = menu.getBoundingClientRect();
		menu.style.left = Math.max(8, Math.min(r.left, window.innerWidth - m.width - 8)) + 'px';
		menu.style.top = Math.max(8, Math.min(r.bottom + 4, window.innerHeight - m.height - 8)) + 'px';
		menu.querySelector('button').focus();
	}, true);
	document.addEventListener('keydown', function (e) {
		if (!menu) return;
		if (e.key === 'Escape') { close(); e.stopPropagation(); e.preventDefault(); }
		else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
			var all = Array.prototype.slice.call(menu.querySelectorAll('button'));
			var i = all.indexOf(document.activeElement) + (e.key === 'ArrowDown' ? 1 : -1);
			all[(i + all.length) % all.length].focus();
			e.stopPropagation(); e.preventDefault();
		}
	}, true);
})();

/* ── Crash-recovery copies (Jim 2026-11-24) ──
 * The app saves only when asked. So a crash loses nothing much, a copy of a changed document is
 * written aside while nobody is typing (never during a show): after 8 s of rest, at most every 45 s;
 * for a file over 60 MB, whose copy holds the editor a few seconds, after 30 s and every 3 minutes.
 * The copy goes when the document is saved or closed; after a crash it is offered at the next start. */
(function () {
	var touched = 0, copied = 0, size = 0, wasModified = false, hold = 0;
	['keydown', 'pointerdown', 'wheel'].forEach(function (t) {
		window.addEventListener(t, function () { touched = Date.now(); }, { capture: true, passive: true });
	});
	function ready() {
		return window.ThisIsTheQtApp && window.app && window.app.map && window.app.map._docLoaded &&
			window.app.map.stateChangeHandler && window.postMobileCall;
	}
	async function tick() {
		if (!ready()) return;
		var map = window.app.map, modified = map.stateChangeHandler.getItemValue('.uno:ModifiedStatus') === 'true';
		if (!modified) {
			if (wasModified) { wasModified = false; copied = 0; window.postMobileMessage('EURECOVERCLEAR'); }
			return;
		}
		wasModified = true;
		var now = Date.now(), big = size > 60e6, show = map.slideShowPresenter;
		if (map._permission !== 'edit' || touched <= copied || now - touched < (big ? 30000 : 8000) ||
			now - copied < (big ? 180000 : 45000) || now < hold || (show && show._checkAlreadyPresenting()))
			return;
		hold = now + 15000;
		try {
			var where = JSON.parse(await window.postMobileCall('EURECOVERPATH'));
			if (!size) {
				size = where.size;
				if (size > 60e6 && now - touched < 30000) return; /* known to be big only now */
			}
			window.app.socket.sendMessage('saveas url=' + where.url + ' format=' + where.format + ' options=EuRecovery');
			copied = now;
		} catch (e) {
			console.error('euoffice: no recovery copy', e);
		}
	}
	setInterval(tick, 4000);

	async function offer() {
		if (!window.ThisIsTheQtApp || !window.postMobileCall || !document.body) return;
		var list;
		try { list = JSON.parse(await window.postMobileCall('EURECOVERLIST')); } catch (e) { return; }
		if (!list || !list.length) return;
		var box = document.createElement('div');
		box.className = 'eu-recover';
		var head = document.createElement('div');
		head.className = 'eu-add-head';
		head.textContent = 'Not saved when euoffice last closed';
		box.appendChild(head);
		list.forEach(function (it) {
			var row = document.createElement('div');
			row.className = 'eu-recover-row';
			var name = document.createElement('span');
			name.textContent = it.name + '  ·  ' + it.time;
			row.appendChild(name);
			[['Open', 'EURECOVEROPEN'], ['Delete', 'EURECOVERDROP']].forEach(function (b) {
				var x = document.createElement('button');
				x.textContent = b[0];
				x.onclick = function () {
					window.postMobileMessage(b[1] + ' ' + it.id);
					row.remove();
					if (!box.querySelector('.eu-recover-row')) box.remove();
				};
				row.appendChild(x);
			});
			box.appendChild(row);
		});
		var later = document.createElement('button');
		later.className = 'eu-recover-later';
		later.textContent = 'Later';
		later.onclick = function () { box.remove(); };
		box.appendChild(later);
		document.body.appendChild(box);
	}
	window.addEventListener('load', function () { setTimeout(offer, 1500); });
})();

/* ── The notes under the slide, as in PowerPoint (Jim 2026-11-24) ──
 * Upstream's own notes panel, open from the start for a presentation on a desktop; closing it (the
 * notes button in the status bar) is remembered. */
(function () {
	if (!window.setInterval) return;
	var tries = 0;
	var t = setInterval(function () {
		var m = window.app && window.app.map, p = m && m.notesPanel;
		if (++tries > 120) { clearInterval(t); return; }
		if (!window.ThisIsTheQtApp || !m || !m._docLoaded || !m._docLayer) return;
		if (m._docLayer._docType !== 'presentation') { clearInterval(t); return; }
		if (!p || !m.isEditMode()) return;
		clearInterval(t);
		var plain = p.toggle.bind(p);
		p.toggle = function () {
			plain();
			try { window.prefs.set('presentation.euNotes', p.isVisible()); } catch (e) { console.error(e); }
		};
		if (window.prefs.getBoolean('presentation.euNotes', true) && !p.isVisible()) plain();
	}, 500);
})();

/* ── The animation list: choose several, Delete, Ctrl+A, a right-click menu (Jim 2026-11-24) ── */
(function () {
	var anchor = -1, menu = null;
	function rows() { return Array.prototype.slice.call(document.querySelectorAll('#custom_animation_list .ui-treeview-entry')); }
	function at(r) { return parseInt(r.id.replace('custom_animation_list_', ''), 10); }
	function rowOf(t) { t = t && t.nodeType === 3 ? t.parentElement : t; return t && t.closest && t.closest('#custom_animation_list .ui-treeview-entry'); }
	function chosen() { return rows().filter(function (r) { return r.classList.contains('selected'); }).map(at); }
	function send(id, cmd, data, type) {
		window.app.socket.sendMessage('dialogevent -1 {"id":"' + id + '", "cmd": "' + cmd + '", "data": "' + data + '", "type": "' + type + '"}');
	}
	function choose(list) {
		rows().forEach(function (r) {
			var on = list.indexOf(at(r)) >= 0;
			r.classList.toggle('selected', on);
			r.setAttribute('aria-selected', on ? 'true' : 'false');
		});
		send('custom_animation_list', 'euselect', list.join(','), 'treeview');
	}
	function remove() { if (chosen().length) send('remove_effect', 'click', 'undefined', 'pushbutton'); }
	function close() { if (menu) { menu.remove(); menu = null; } }
	['mousedown', 'mouseup', 'click'].forEach(function (kind) {
		document.addEventListener(kind, function (e) {
			if (kind === 'mousedown' && menu && !menu.contains(e.target)) close();
			var r = rowOf(e.target);
			if (!r) return;
			var many = e.ctrlKey || e.metaKey || e.shiftKey;
			/* a press on one of several chosen rows may begin a drag of them all: only a full click chooses it alone */
			if (!many) { if (kind === 'click' && e.button === 0) anchor = at(r); return; }
			e.stopPropagation();
			if (kind !== 'click') { if (kind === 'mousedown') e.preventDefault(); return; }
			e.preventDefault();
			var list = chosen(), i = at(r);
			if (e.shiftKey && anchor >= 0) {
				var lo = Math.min(anchor, i), hi = Math.max(anchor, i);
				var span = rows().map(at).filter(function (n) { return n >= lo && n <= hi; });
				list = e.ctrlKey || e.metaKey ? list.concat(span.filter(function (n) { return list.indexOf(n) < 0; })) : span;
			} else {
				list = list.indexOf(i) >= 0 ? list.filter(function (n) { return n !== i; }) : list.concat([i]);
				anchor = i;
			}
			choose(list);
			r.setAttribute('tabindex', '0');
			r.focus({ preventScroll: true });
		}, true);
	});
	document.addEventListener('keydown', function (e) {
		if (menu && e.key === 'Escape') { close(); e.stopPropagation(); e.preventDefault(); return; }
		var pane = document.getElementById('CustomAnimationsPanel'), t = document.activeElement;
		if (!pane || !t) return;
		var list = t.closest && t.closest('#custom_animation_list');
		/* a rebuilt list loses the focus to the page: the keys are still its own until something else has them */
		var lost = t === document.body && Date.now() - touched < 60000;
		if (!list && !lost) return;
		if (e.key === 'Delete' || e.key === 'Backspace') { remove(); }
		else if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey && e.key.toLowerCase() === 'a') { choose(rows().map(at)); }
		else return;
		e.preventDefault();
		e.stopImmediatePropagation();
	}, true);
	var touched = 0;
	document.addEventListener('pointerdown', function (e) {
		touched = e.target.closest && e.target.closest('#custom_animation_list') ? Date.now() : 0;
	}, true);
	document.addEventListener('contextmenu', function (e) {
		var r = rowOf(e.target);
		if (!r) return;
		e.preventDefault();
		e.stopPropagation();
		close();
		if (chosen().indexOf(at(r)) < 0) { anchor = at(r); choose([anchor]); }
		var n = chosen().length;
		menu = document.createElement('div');
		menu.className = 'eu-add-menu';
		menu.setAttribute('role', 'menu');
		var col = document.createElement('div');
		menu.appendChild(col);
		[['Start on click', function () { send('start_effect_list', 'selected', '0;On click', 'combobox'); }],
			['Start with previous', function () { send('start_effect_list', 'selected', '1;With previous', 'combobox'); }],
			['Start after previous', function () { send('start_effect_list', 'selected', '2;After previous', 'combobox'); }],
			['More options', function () { send('more_properties', 'click', 'undefined', 'pushbutton'); }],
			['Select all', function () { choose(rows().map(at)); }],
			[n > 1 ? 'Remove ' + n + ' animations' : 'Remove', remove]
		].forEach(function (it) {
			var b = document.createElement('button');
			b.setAttribute('role', 'menuitem');
			b.textContent = it[0];
			b.onclick = function (ev) { ev.stopPropagation(); close(); it[1](); };
			col.appendChild(b);
		});
		document.body.appendChild(menu);
		var m = menu.getBoundingClientRect();
		menu.style.left = Math.max(8, Math.min(e.clientX, window.innerWidth - m.width - 8)) + 'px';
		menu.style.top = Math.max(8, Math.min(e.clientY, window.innerHeight - m.height - 8)) + 'px';
	}, true);
})();

/* A chosen video or sound, from its tab: play or pause it, its sound on or off (kept with the deck). */
window.euMedia = function (what) {
	var v = document.querySelector('#document-container video, #document-container audio, #canvas-container video');
	if (!v) return;
	if (what === 'play') { if (v.paused) v.play(); else v.pause(); }
	else {
		v.muted = !v.muted;
		var map = window.app && window.app.map;
		if (map && map.uiManager && map.uiManager.showSnackbar)
			map.uiManager.showSnackbar(v.muted ? 'Sound off: kept with the document' : 'Sound on', null, null, 2500);
	}
};

/* File is a menu under its name, the document and the tabs stay in sight (Jim 2026-11-24). Its last entry is
   the full view (templates, export kinds, properties), which Collabora's File button opened directly. */
(function () {
	if (!window.document || !document.addEventListener) return;
	var menu = null;
	function close() { if (menu) { menu.remove(); menu = null; } }
	function post(m) { window.postMobileMessage(m); }
	function view(id) {
		var b = window.app.map.backstageView;
		if (!b) return;
		b.show();
		if (id) { b.setActiveTab(id); b.handleViewTab({ viewType: id === 'new' ? 'templates' : id }); }
	}
	function run(name) { var b = window.app.map.backstageView; if (b && b.actionHandlers[name]) b.actionHandlers[name](); }
	function open(at) {
		var b = window.app.map.backstageView, m = window.app.map;
		menu = document.createElement('div');
		menu.className = 'eu-file-menu';
		menu.setAttribute('role', 'menu');
		var col = document.createElement('div');
		col.className = 'eu-file-col';
		function item(label, act, key) {
			var x = document.createElement('button');
			x.setAttribute('role', 'menuitem');
			x.textContent = label;
			if (key) { var k = document.createElement('small'); k.textContent = key; x.appendChild(k); }
			x.onclick = function (e) { e.stopPropagation(); close(); act(); };
			col.appendChild(x);
		}
		function line() { col.appendChild(document.createElement('hr')); }
		var cmd = function (c) { return function () { post('uno .uno:' + c); }; };
		item('New presentation', cmd('NewDocPresentation'));
		item('New document', cmd('NewDocText'));
		item('New spreadsheet', cmd('NewDocSpreadsheet'));
		item('From a template…', function () { view('new'); });
		line();
		item('Open…', function () { post('uno .uno:Open'); }, 'Ctrl+O');
		line();
		if (b.isFeatureEnabled('save')) item('Save', function () { run('save'); }, 'Ctrl+S');
		if (b.isFeatureEnabled('saveAs')) item('Save as…', function () { run('saveas'); }, 'F12');
		item('Export…', function () { view('export'); });
		if (b.isFeatureEnabled('print')) item('Print…', function () { run('print'); }, 'Ctrl+P');
		line();
		item('Properties', function () { run('properties'); });
		item('Options', function () { run('options'); });
		item('About', function () { run('about'); });
		item('Full view', function () { view(); });
		line();
		item('Close', function () {
			if (typeof m._saveAndClose === 'function') m._saveAndClose();
			else post('CLOSE_WINDOW');
		}, '');
		menu.appendChild(col);
		var r = document.createElement('div');
		r.className = 'eu-file-col eu-file-recent';
		var h = document.createElement('div');
		h.className = 'eu-file-head';
		h.textContent = 'Recent';
		r.appendChild(h);
		menu.appendChild(r);
		document.body.appendChild(menu);
		var box = at.getBoundingClientRect();
		menu.style.left = Math.max(4, box.left) + 'px';
		menu.style.top = box.bottom + 2 + 'px';
		Promise.resolve(window.postMobileCall('GETRECENTDOCS')).then(function (list) {
			if (!menu) return;
			JSON.parse(list || '[]').slice(0, 14).forEach(function (doc) {
				var p = b.parseDocumentData(doc);
				var x = document.createElement('button');
				x.setAttribute('role', 'menuitem');
				x.title = p.filePath + p.fileName;
				x.textContent = p.fileName;
				var k = document.createElement('small');
				k.textContent = p.filePath.replace(/\/$/, '');
				x.appendChild(k);
				x.onclick = function (e) { e.stopPropagation(); close(); b.openRecentDocument(p.uri); };
				r.appendChild(x);
			});
		}).catch(function (e) { console.error('euoffice: recent', e); });
		var first = menu.querySelector('button');
		if (first) first.focus();
	}
	document.addEventListener('click', function (e) {
		if (!window.ThisIsTheQtApp) return;
		var tab = e.target.closest && e.target.closest('#File-tab-label');
		if (tab && window.app && window.app.map && window.app.map.backstageView) {
			e.preventDefault();
			e.stopImmediatePropagation();
			if (menu) close(); else open(tab);
			return;
		}
		if (menu && !menu.contains(e.target)) close();
	}, true);
	document.addEventListener('keydown', function (e) {
		if (!menu) return;
		var all = Array.prototype.slice.call(menu.querySelectorAll('button')), at = all.indexOf(document.activeElement);
		if (e.key === 'Escape') { close(); window.app.map.focus(); }
		else if (e.key === 'ArrowDown') all[(at + 1) % all.length].focus();
		else if (e.key === 'ArrowUp') all[(at - 1 + all.length) % all.length].focus();
		else if (e.key !== 'Enter' && e.key !== ' ' && e.key !== 'Tab') return;
		if (e.key !== 'Enter' && e.key !== ' ') e.preventDefault();
		e.stopPropagation();
	}, true);
	window.addEventListener('blur', close);
})();
