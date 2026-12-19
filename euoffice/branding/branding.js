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
 *    Content-Security-Policy admits the door, localhost:23129).
 *
 * Citation styles come from Zotero's own folder on this computer, so citing works with no internet; one it has not
 * from www.zotero.org. Zotero refuses a page's requests (seen 2026-12-16), so they go through
 * euoffice's door, which asks Zotero and hands the answer on: docs/EUOFFICE.md §4.2.
 */
(function () {
	var WEB = 'https://api.zotero.org/';
	var ZOTERO = 'http://localhost:23119/api/';  // Zotero itself: the addresses in its answers; this page may not read it
	var LOCAL = 'http://localhost:23129/api/';   // the same answers through euoffice's own door (euoffice-family.py)
	var DOOR = 'http://localhost:23129/';
	var STYLES = 'https://www.zotero.org/styles/', STYLE_LIST = 'https://www.zotero.org/styles-files/styles.json';
	var SENTINEL = 'euoffice-local';        // the "key" the plugin carries while local; never sent anywhere
	var local = false;
	var owner = 'local';                    // whose library it is: its number once it is synced, as its works' addresses say it
	var realFetch = window.fetch.bind(window);

	function toLocal(url) {
		var u = new URL(url.indexOf(ZOTERO) === 0 ? WEB + url.slice(ZOTERO.length) : url);
		var path = u.pathname.replace(/^\/users\/[^/]+\//, '/users/0/');
		u.searchParams.delete('key');
		var q = u.searchParams.toString();
		return LOCAL + path.replace(/^\//, '') + (q ? '?' + q : '');
	}

	/* The web API gives a work's CSL form ("csljson") as an object; Zotero on the computer gives it as TEXT
	   holding a list of one (seen in Zotero 10, 2026-12-16). The plugin reads the object and writes it into
	   the document, so a text there would leave every title empty and citations no one else could read. */
	function asTheWebSaysIt(r) {
		if (!r.ok) return r;
		return r.clone().json().then(function (answer) {
			(Array.isArray(answer) ? answer : [answer]).forEach(function (item) {
				if (!item || typeof item.csljson !== 'string') return;
				var held = JSON.parse(item.csljson);
				item.csljson = (Array.isArray(held) ? held[0] : held) || {};
			});
			return new Response(JSON.stringify(answer), { status: r.status, statusText: r.statusText, headers: r.headers });
		}).catch(function () { return r; });
	}

	window.fetch = function (input, init) {
		var url = typeof input === 'string' ? input : (input && input.url) || '';
		if (local && (url.indexOf(WEB) === 0 || url.indexOf(ZOTERO) === 0)) {
			if (url.indexOf(WEB + 'keys/') === 0) {
				// "whose key is this?" — the local library ("local" as Zotero's own unsynced URIs say it), so that
				// the plugin does not call the person's own citations unreachable
				return Promise.resolve(new Response(JSON.stringify({ userID: owner, username: 'local', access: { user: { library: true } } }),
					{ status: 200, headers: { 'Content-Type': 'application/json' } }));
			}
			return realFetch(toLocal(url)).then(url.indexOf('csljson') < 0 ? function (r) { return r; } : asTheWebSaysIt);
		}
		/* A style's layout, without which no citation can be written: the one Zotero has on this computer first, so
		   that citing needs no internet; zotero.org for one it has not. The list of styles: zotero.org's, which is
		   longer, and what Zotero has here when that does not answer. */
		if (local && url.indexOf(STYLES) === 0) {
			return realFetch(DOOR + 'styles/' + url.slice(STYLES.length))
				.then(function (r) { return r.ok ? r : realFetch(input, init); }, function () { return realFetch(input, init); });
		}
		if (local && url === STYLE_LIST) {
			var ours = function () { return realFetch(DOOR + 'styles-files/styles.json'); };
			return realFetch(input, init).then(function (r) { return r.ok ? r : ours(); }, ours);
		}
		return realFetch(input, init);
	};

	/* Read by the patched ServerConnectionService: a key to start the plugin with when the person set none. */
	window.euofficeZoteroLocalKey = function () { return local ? SENTINEL : ''; };

	/* The plugin is started by upstream when the document's saved settings arrive, and the desktop app sends those
	   only once something was saved in Options: without that, citations stayed away though Zotero had answered
	   (seen 2026-12-16, euoffice/tests/zotero/roundtrip.mjs). Started here then, once, as upstream starts it
	   (ServerConnectionService.onViewSetting), and its buttons shown as upstream shows them (onVisualsReady). */
	var BUTTONS = ['zoteroaddeditbibliography', 'zoterocontaineradd', 'zoterocontainerrefresh', 'zoteroSetDocPrefs', 'references-zoterosetdocprefs-break'];
	function startWhenReady(tries) {
		var map = window.app && window.app.map, bar = map && map.uiManager && map.uiManager.notebookbar;
		if (!map || !map._docLayer || !map._docLoaded || !bar) {
			if (tries < 240) setTimeout(function () { startWhenReady(tries + 1); }, 500);
			return;
		}
		if (map.zotero || !window.zoteroEnabled || window.mode.isSmallScreenDevice()) return;
		map.zotero = window.L.control.zotero(map);
		map.zotero.apiKey = SENTINEL;
		map.addControl(map.zotero);
		map.zotero.updateUserID();
		if (map._docLayer.isWriter()) BUTTONS.forEach(function (id) { bar.showItem(id); });
	}

	/* Asked at once, while the page is still loading: the answer is in long before the
	   document's settings arrive and the plugin is (or is not) started. The desktop app
	   marks itself in the page above this script (init-mobile-app-os-type = QT). */
	var os = document.getElementById('init-mobile-app-os-type');
	if (os && os.value === 'QT') {
		realFetch(LOCAL + 'users/0/items/top?limit=1&v=3')
			.then(function (r) {
				local = r.ok;
				if (r.ok) r.json().then(function (items) {
					var library = items && items[0] && items[0].library;
					if (library && library.type === 'user' && library.id) owner = String(library.id);
				}).catch(function () { /* no number to be had: 'local' stays */ });
			})
			.catch(function () { local = false; })
			.then(function () { if (local) startWhenReady(0); });
	}
})();

/* ── eureferences in the document (desktop; docs/EUREFERENCES.md "In euoffice", 2026-12-19) ──
 *
 * When eureferences is installed on the computer, a text document gets one more button in the bar beside the tabs,
 * "References": a panel that checks the document's citations against its list and the person's library, cites from
 * the library as Zotero's own live citations, restyles them and proposes corrections one by one. The panel is
 * branding-references.js, loaded only when the button is first pressed; the rules are eureferences' own, asked
 * through euoffice's door (localhost:23129/eureferences/, euoffice-family.py), never copied into this page.
 * Without eureferences: nothing of it shows (basics alone, richer together). The button goes in through upstream's
 * own integrator hook (UIManager.insertButton, what the WOPI "Insert_Button" message calls), its press comes back
 * as upstream's "Clicked_Button"; upstream's code is not edited.
 */
(function () {
	var os = document.getElementById('init-mobile-app-os-type');
	if (!os || os.value !== 'QT' || !window.fetch) return;
	var DOOR = 'http://localhost:23129/eureferences/';
	var WORDS = {
		en: 'References', fr: 'Références', ja: '参考文献', de: 'Literatur'
	};
	function lang() { return String((window.coolParams && window.coolParams.get && window.coolParams.get('lang')) || String.locale || 'en').slice(0, 2); }
	function open() {
		if (window.euReferencesOpen) { window.euReferencesOpen(); return; }
		var s = document.createElement('script');
		s.src = 'branding-references.js';
		s.onload = function () { if (window.euReferencesOpen) window.euReferencesOpen(); };
		document.head.appendChild(s);
	}
	function place(tries) {
		var map = window.app && window.app.map;
		var ui = map && map.uiManager;
		if (!map || !map._docLoaded || !map._docLayer || !ui || !ui.notebookbar) {
			if (tries < 240) setTimeout(function () { place(tries + 1); }, 500);
			return;
		}
		if (!map._docLayer.isWriter() || map._euReferences) return;
		map._euReferences = true;
		ui.insertButton({ id: 'eureferences', imgurl: 'images/lc_insertauthoritiesentry.svg', hint: WORDS[lang()] || WORDS.en, label: WORDS[lang()] || WORDS.en });
		map.on('postMessage', function (e) {
			if (e && (e.msgId === 'Clicked_Button' || e.msgId === 'Clicked_ContextualButton') && e.args && e.args.Id === 'eureferences') open();
		});
	}
	window.fetch(DOOR + 'hello').then(function (r) { return r.ok ? r.json() : null; })
		.then(function (a) { if (a && a.there) place(0); })
		.catch(function () { /* no door, or no eureferences: nothing shows */ });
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

	async function offer(live) {
		if (!window.ThisIsTheQtApp || !window.postMobileCall || !document.body) return;
		var list;
		try { list = JSON.parse(await window.postMobileCall('EURECOVERLIST')); } catch (e) { return; }
		if (!list || !list.length) return;
		var box = document.createElement('div');
		box.className = 'eu-recover';
		var head = document.createElement('div');
		head.className = 'eu-add-head';
		head.textContent = live ? 'Not saved when its tab was closed' : 'Not saved when euoffice last closed';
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
	window.addEventListener('load', function () { setTimeout(function () { offer(false); }, 1500); });
	/* pass 9: a tab closed because its page did not answer: its copy is offered at once in the tabs left (TabManager) */
	window.euRecoverOffer = function () {
		document.querySelectorAll('.eu-recover').forEach(function (x) { x.remove(); });
		offer(true);
	};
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
		item((window.euTones.on() ? '✓ ' : '') + 'Tones follow the day and seasons', function () { window.euTones.set(!window.euTones.on()); });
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
				if (window.euRecent) x.appendChild(window.euRecent.cross(p.uri, function () { x.remove(); })); // pass 10
				r.appendChild(x);
			});
			if (window.euRecent) r.appendChild(window.euRecent.clearButton());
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

/* ── How many screens (pass 8, Jim 2026-11-25) ──
 * With a second screen connected, the show buttons open the show on one screen and the presenter's view
 * on the other, whatever the one-screen choice (docdispatcher, layer_use.py); Qt says how many (Bridge.cpp). */
(function () {
	async function ask() {
		if (!window.ThisIsTheQtApp || !window.postMobileCall) return;
		try { window.euScreens = parseInt(await window.postMobileCall('EUSCREENS'), 10) || 1; } catch (e) { /* one */ }
	}
	setTimeout(ask, 1500);
	setInterval(ask, 5000);
	window.addEventListener('focus', ask);
})();

/* ── Pass 9 (Jim 2026-11-27): "mouse size and default zoom … a bit massive and cartoony, cursor blinking also",
 * "opens really zoomed in", "jumping between tabs … jumps between scroll levels" ──
 * The caret blinks as GNOME's own text fields do (its cursor-blink, cursor-blink-time, and still after
 * cursor-blink-timeout seconds without typing), and the I-beam takes GNOME's pointer size, read through the
 * portal, never written (Bridge EUCARET). A document opens at 100% at most in Writer (narrower where the page
 * would not fit), the slide fitted in Impress, 100% in Calc; a zoom the person chooses is remembered for that
 * kind of document. Each tab keeps its zoom and place when another is in front, also when its view was dropped
 * and built again (Bridge EUVIEWSTATE). A tab in the background frees its off-screen tiles after 30 s. */
(function () {
	/* ThisIsTheQtApp is set after this file runs: asked when it matters */
	if (!window.addEventListener || /android|iphone|ipad/i.test(navigator.userAgent)) return;
	var gnome = { 'cursor-blink': true, 'cursor-blink-time': 1200, 'cursor-blink-timeout': 10, 'cursor-size': 24 };
	var typed = Date.now();
	function look() {
		/* pass 10: the pointer over text is the system's own I-beam (cursor: text), at the system's size.
		   The page's policy (style-src 'self') ignores a <style> element (pass 9's never applied): a
		   constructed sheet is not one. */
		var text = '.blinking-cursor { animation-duration: ' + Math.max(200, +gnome['cursor-blink-time'] || 1200) + 'ms !important; }\n' +
			'html.eu-caret-still .blinking-cursor { animation: none !important; }\n';
		try {
			if (!look.sheet) {
				look.sheet = new CSSStyleSheet();
				document.adoptedStyleSheets = document.adoptedStyleSheets.concat([look.sheet]);
			}
			look.sheet.replaceSync(text);
		} catch (e) { /* the defaults */ }
	}
	function still() {
		var timeout = (+gnome['cursor-blink-timeout'] || 10) * 1000;
		var on = !gnome['cursor-blink'] || Date.now() - typed > timeout;
		document.documentElement.classList.toggle('eu-caret-still', on);
	}
	['keydown', 'pointerdown'].forEach(function (t) {
		window.addEventListener(t, function () { typed = Date.now(); still(); }, { capture: true, passive: true });
	});
	setInterval(still, 1000);
	look();
	setTimeout(async function () {
		try {
			var got = JSON.parse(await window.postMobileCall('EUCARET'));
			Object.keys(got || {}).forEach(function (k) { gnome[k] = got[k]; });
		} catch (e) { /* GNOME's defaults */ }
		look();
		still();
	}, 300);

	function map() { return window.app && window.app.map; }
	function kind() {
		var d = map() && map()._docLayer;
		if (!d) return '';
		return d.isWriter() ? 'writer' : d.isCalc() ? 'calc' : d.isImpress() ? 'impress' : d.isDraw() ? 'draw' : '';
	}
	function zoomTo(z) { if (window.app.zoomControl) window.app.zoomControl.zoomTo(z, undefined, false); }
	function layout() { return window.app.activeDocument && window.app.activeDocument.activeLayout; }
	function state() {
		var l = layout(), m = map();
		if (!l || !m || !l.viewedRectangle) return null;
		return { z: m.getZoom(), x: l.viewedRectangle.pX1, y: l.viewedRectangle.pY1, part: m.getCurrentPartNumber() };
	}
	function restore(s) {
		var m = map(), l = layout();
		if (!s || !m || !l) return;
		if (kind() !== 'writer' && s.part !== undefined && m.getCurrentPartNumber() !== s.part) m.setPart(s.part);
		if (m.getZoom() !== s.z) zoomTo(s.z);
		setTimeout(function () {
			var now = state();
			if (now && (Math.abs(now.x - s.x) > 2 || Math.abs(now.y - s.y) > 2)) layout().scrollTo(s.x, s.y);
		}, 120);
	}
	/* Pass 10 (Jim 2026-11-28: "always opening files back to cartoony levels of zoom like 150 … even on the
	   same files I previously zoomed out"). The zoom is the document's own: a document opens at the zoom it was
	   last left at, kept by its path in the app's settings (~/.config/euoffice/zoom.json, Bridge EUZOOM), so
	   across tabs and restarts. One never zoomed opens at 100% at most in Writer (the page's width when that is
	   narrower), the slide fitted in Impress (upstream's fit, which follows the window until the person zooms),
	   100% in Calc. Nothing afterwards moves a kept zoom: upstream's refits (a resize, a panel, comments, the
	   view put back after a reattach) are handed the kept zoom, and any other change the person did not make is
	   undone. (Pass 9's one zoom per kind of document is no longer read: a new document opens at the default.) */
	var userZoomUntil = 0, settled = false, kept = null, fixed = 0;
	function intent() { userZoomUntil = Date.now() + 1500; }
	function byPerson() { return Date.now() < userZoomUntil; }
	window.addEventListener('wheel', function (e) { if (e.ctrlKey) intent(); }, { capture: true, passive: true });
	['touchstart', 'touchmove'].forEach(function (t) { /* two fingers on a touch screen */
		window.addEventListener(t, function (e) { if (e.touches.length > 1) intent(); }, { capture: true, passive: true });
	});
	window.addEventListener('keydown', function (e) {
		if ((e.ctrlKey || e.metaKey) && ['+', '-', '=', '0'].indexOf(e.key) >= 0) intent();
	}, true);
	window.addEventListener('pointerdown', function (e) {
		if (e.target && e.target.closest && e.target.closest('[id*="zoom"], [class*="zoom"]')) intent();
	}, true);
	window.euZoomInfo = function () { return { fixed: fixed, zoom: map() && map().getZoom(), settled: settled }; };
	function keep(z) {
		fixed = z;
		if (window.ThisIsTheQtApp && z > 0) window.postMobileMessage('EUZOOM ' + z);
	}
	function guard(d) {
		/* the person's commands (menus, keys, the status bar's list) zoom through zoomTo(…, true) */
		var zc = window.app.zoomControl, zoomTo0 = zc.zoomTo;
		zc.zoomTo = function (z, anchor, animate) {
			if (animate === true) intent();
			return zoomTo0.apply(this, arguments);
		};
		var disp = window.app.dispatcher;
		if (disp && typeof disp.dispatch === 'function') {
			var dispatch0 = disp.dispatch;
			disp.dispatch = function (action) {
				if (typeof action === 'string' && /zoom/i.test(action)) intent();
				return dispatch0.apply(this, arguments);
			};
		}
		/* upstream's fits: a kept zoom stays; Writer's own never goes above 100% */
		var fit0 = d._fitWidthZoom, max0 = d._getMaxZoom;
		d._fitWidthZoom = function () {
			if (fixed && !byPerson() && !this.isCalc() && !this.isDraw() && !this._isMultiPageView() &&
				window.app.activeDocument && window.app.activeDocument.fileSize.x) {
				this._firstFitDone = true;
				if (map().getZoom() !== fixed) window.app.activeDocument.activeLayout.applyZoom(fixed);
				return;
			}
			return fit0.apply(this, arguments);
		};
		d._getMaxZoom = function () {
			return this.isWriter() && !byPerson() ? 10 : max0.apply(this, arguments);
		};
	}
	function hook() {
		var m = map(), d = m && m._docLayer;
		if (!m || !m.on || !d || !window.app.zoomControl || hook.done) return !!hook.done;
		hook.done = true;
		guard(d);
		m.on('zoomend', function () {
			var z = m.getZoom();
			if (byPerson()) {
				keep(z);
				return;
			}
			/* a change nobody asked for (a late fit, a position put back): the kept zoom again */
			if (fixed && z !== fixed && !(m.slideShow && m.slideShow._fullscreen))
				setTimeout(function () { if (!byPerson() && m.getZoom() !== fixed) zoomTo(fixed); }, 0);
		});
		function opened() {
			if (opened.done) return;
			opened.done = true;
			setTimeout(async function () {
				var was = '', mine = '';
				try { was = await window.postMobileCall('EUVIEWSTATE'); } catch (x) { /* none */ }
				try { mine = await window.postMobileCall('EUZOOM'); } catch (x) { /* none */ }
				var z = parseFloat(mine);
				if (byPerson()) { /* the person zoomed already: theirs */ }
				else if (was) {
					var st = JSON.parse(was);
					fixed = z > 0 ? z : 0;
					restore(st); /* a view built again: where it was */
				} else if (z > 0) {
					fixed = z;
					if (m.getZoom() !== z) zoomTo(z);
				} else if (kind() === 'writer' && m.getZoom() > 10) zoomTo(10); /* 100% at most */
				setTimeout(function () { settled = true; }, 1500);
			}, 300);
		}
		m.on('docloaded', function (e) { if (e && e.status) opened(); });
		if (m._docLoaded) opened();
		return true;
	}
	var tries = setInterval(function () { if (hook() || ++tries.n > 600) clearInterval(tries); }, 100);
	tries.n = 0;
	/* each tab keeps its zoom and place while another is in front */
	var trim = null;
	document.addEventListener('visibilitychange', function () {
		if (!settled) return;
		if (document.visibilityState === 'hidden') {
			kept = state();
			if (kept && window.ThisIsTheQtApp) window.postMobileMessage('EUVIEWSTATE ' + JSON.stringify(kept));
			clearTimeout(trim);
			trim = setTimeout(function () {
				var d = map() && map()._docLayer;
				if (document.visibilityState === 'hidden' && d && d._onDocumentBlur) d._onDocumentBlur();
				if (document.visibilityState === 'hidden' && window.ThisIsTheQtApp) window.postMobileMessage('EUTRIM');
			}, 30000);
		} else {
			clearTimeout(trim);
			var s = kept;
			if (!s) return;
			setTimeout(function () { restore(s); }, 60);
			setTimeout(function () { restore(s); }, 600);
		}
	});
})();

/* ── Pass 10 (Jim 2026-11-28) ──
 * Sizes (handles, caret, pointer) and Ctrl+Shift+V: desktop/apply.py, layer_use.py, branding.css.
 * "recent files mostly just shows dead stuff": the list leaves those out (common/RecentFiles.cpp); each entry
 * of the start screen and of the File menu can be removed from the list, and "Clear N missing" drops the
 * entries left out for good. */
window.euRecent = {
	remove: function (uri) { return Promise.resolve(window.postMobileCall('EURECENT remove ' + uri)); },
	hidden: function () { return Promise.resolve(window.postMobileCall('EURECENT hidden')).then(function (x) { return parseInt(x, 10) || 0; }); },
	clear: function () { return Promise.resolve(window.postMobileCall('EURECENT clear')).then(function (x) { return parseInt(x, 10) || 0; }); },
	/* the small × that takes an entry off the list */
	cross: function (uri, gone) {
		var x = document.createElement('span');
		x.className = 'eu-recent-remove';
		x.setAttribute('role', 'button');
		x.setAttribute('tabindex', '0');
		x.title = 'Remove from list';
		x.setAttribute('aria-label', 'Remove from list');
		x.textContent = '×';
		function act(e) {
			e.preventDefault();
			e.stopPropagation();
			window.euRecent.remove(uri).then(gone);
		}
		x.addEventListener('click', act, true);
		x.addEventListener('keydown', function (e) { if (e.key === 'Enter' || e.key === ' ') act(e); }, true);
		return x;
	},
	/* "Clear N missing", shown only when the list leaves something out */
	clearButton: function (done) {
		var b = document.createElement('button');
		b.className = 'eu-recent-clear';
		b.style.display = 'none';
		window.euRecent.hidden().then(function (k) {
			if (!k) return;
			b.textContent = 'Clear ' + k + ' missing';
			b.title = 'Take the entries whose files are gone, temporary or empty off the list';
			b.style.display = '';
		});
		b.addEventListener('click', function (e) {
			e.preventDefault();
			e.stopPropagation();
			window.euRecent.clear().then(function () { b.remove(); if (done) done(); });
		}, true);
		return b;
	},
};

/* the start screen's list: a × on each row, "Clear N missing" under the list */
(function () {
	if (!window.MutationObserver || !document.addEventListener) return;
	function dress(table) {
		if (table.dataset.eu) return;
		table.dataset.eu = '1';
		Promise.resolve(window.postMobileCall('GETRECENTDOCS')).then(function (list) {
			var docs = JSON.parse(list || '[]');
			table.querySelectorAll('.backstage-recent-document-row').forEach(function (row) {
				var cell = row.querySelector('[id^="backstage-recent-document-"]');
				var i = cell ? parseInt(cell.id.replace('backstage-recent-document-', ''), 10) : -1;
				var doc = docs[i];
				var time = row.querySelector('.backstage-recent-document-time-cell');
				if (!doc || !time) return;
				time.appendChild(window.euRecent.cross(doc.uri, function () { row.remove(); }));
			});
			table.parentNode.insertBefore(window.euRecent.clearButton(), table.nextSibling);
		}).catch(function (e) { console.error('euoffice: recent', e); });
	}
	new MutationObserver(function () {
		if (!window.ThisIsTheQtApp) return;
		document.querySelectorAll('.backstage-recent-documents-table:not([data-eu])').forEach(dress);
	}).observe(document.documentElement, { childList: true, subtree: true });
})();

/* ── Pass 11 (Jim 2026-11-28: "saving an untitled previously unsaved thing also should prompt the save as") ──
 * A new document has no file until it is saved: its first save is a Save As (qt: WebView.cpp, DBusService.cpp,
 * Bridge.cpp). When that save was asked by closing ("Save changes?" › Save), the close goes on once the
 * document is saved where the person chose (the Save As reloads it from there). */
(function () {
	if (!window.addEventListener || /android|iphone|ipad/i.test(navigator.userAgent)) return;
	var openedAs = null, n = 0;
	var t = setInterval(function () {
		var m = window.app && window.app.map;
		if (!m || !m.on) { if (++n > 600) clearInterval(t); return; }
		clearInterval(t);
		m.on('docloaded', function (e) { if (e && e.status) openedAs = m.options.doc; });
		// the Save button's wheel ends: as saved (its tick), else plainly
		var wheelOff = function () {
			var s = m.saveState, el = s && s.saveEle;
			if (!el || !el.classList.contains('saving')) return;
			s.saveRunning = true;
			s.showSavedStatus();
			if (el.classList.contains('saving')) {
				s.saveRunning = false;
				el.classList.remove('saving');
				el.removeAttribute('disabled');
			}
		};
		var saveOver = function () {
			m._euSaving = false;
			m._euCloseAfterSave = false;
			wheelOff();
		};
		// The wheel never turns over a document the engine calls unchanged: when a save's own answer is lost,
		// the engine's word that nothing is unsaved ends it (two seconds on, the answer's usual time long past).
		m.on('commandstatechanged', function (e) {
			if (!window.ThisIsTheQtApp || !e || e.commandName !== '.uno:ModifiedStatus' || e.state !== 'false') return;
			setTimeout(function () {
				if (m.stateChangeHandler.getItemValue('.uno:ModifiedStatus') === 'false') wheelOff();
			}, 2000);
		});
		m.on('postMessage', function (e) {
			if (!window.ThisIsTheQtApp || !e || e.msgId !== 'Action_Save_Resp' || !e.args || !e.args.success) return;
			if (!openedAs || m.options.doc === openedAs) return;
			// 2026-12-06 (Jim: "saving wheel spinning a really excessively long time, its really not saved?"):
			// the file is written and the document is now that file, so the save the page began is over. Nothing
			// said so: the Save button kept its wheel and stayed off, and the window, told a save was still
			// running, would not close.
			saveOver();
			if (m._pendingNativeSave !== 'close') { window.postMobileMessage('SAVECOMPLETED'); return; }
			m._pendingNativeSave = null;
			m.once('docloaded', function () {
				setTimeout(function () { window.postMobileMessage('CLOSE_WINDOW'); }, 300);
			});
		});
	}, 100);
})();

/* ── Pass 12 (Jim 2026-11-29): "the cursor indicator of current position invisible again … remember users will
 * use both dark and light slide background in both dark and light mode" ──
 * Collabora draws the caret as a DOM bar over the document canvas, coloured by --color-cursor-blink-background
 * (black in the light theme, white in the dark). That assumes the page follows the theme; a slide keeps its own
 * colours, so the theme's colour vanishes on half of them. Here the same variable is set on our own caret from the
 * canvas pixels around it (the canvas holds the slide, the page and the text selection): the colour with the
 * better contrast against the median of them (the WCAG crossover, relative luminance 0.18), and, where more
 * than a fifth of them are close to that colour (a busy picture: 27-30% measured on stripes; text beside the
 * caret 7-13%), a one-device-pixel edge of the other. The pixels: 12 CSS px each side, the caret's height.
 * Read while the caret shows: when it moves (the overlay's style changes) and every 300 ms (what is drawn
 * under it changes). branding.css: width and the variable. */
(function () {
	if (!window.addEventListener || /android|iphone|ipad/i.test(navigator.userAgent)) return;
	function lum(r, g, b) {
		function c(v) { v /= 255; return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }
		return 0.2126 * c(r) + 0.7152 * c(g) + 0.0722 * c(b);
	}
	function contrast(a, b) { return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05); }
	var last = '';
	function tint() {
		var caret = document.querySelector('.cursor-overlay .leaflet-cursor.blinking-cursor');
		var canvas = document.getElementById('document-canvas');
		if (!caret || !canvas || document.visibilityState === 'hidden') return;
		var c = caret.getBoundingClientRect(), k = canvas.getBoundingClientRect();
		if (!c.height || !k.width || !k.height) return;
		var sx = canvas.width / k.width, sy = canvas.height / k.height;
		var x0 = Math.max(0, Math.floor((c.left - 12 - k.left) * sx)), x1 = Math.min(canvas.width, Math.ceil((c.right + 12 - k.left) * sx));
		var y0 = Math.max(0, Math.floor((c.top - k.top) * sy)), y1 = Math.min(canvas.height, Math.ceil((c.bottom - k.top) * sy));
		if (x1 - x0 < 1 || y1 - y0 < 1) return;
		var d;
		try { d = canvas.getContext('2d').getImageData(x0, y0, x1 - x0, y1 - y0).data; } catch (e) { return; }
		var ls = [];
		for (var i = 0; i < d.length; i += 4) if (d[i + 3] > 0) ls.push(lum(d[i], d[i + 1], d[i + 2]));
		if (!ls.length) return;
		ls.sort(function (a, b) { return a - b; });
		var dark = ls[ls.length >> 1] > 0.18; /* a light ground: a black caret */
		var mine = dark ? 0 : 1, poor = 0;
		for (var j = 0; j < ls.length; ++j) if (contrast(ls[j], mine) < 2) ++poor;
		var edge = poor > ls.length * 0.2;
		var key = (dark ? 'b' : 'w') + (edge ? 'e' : '');
		if (key === last && caret.style.getPropertyValue('--color-cursor-blink-background')) return;
		last = key;
		caret.style.setProperty('--color-cursor-blink-background', dark ? '#000' : '#fff');
		if (edge)
			caret.style.setProperty('--eu-caret-edge', '0 0 0 ' + (1 / (window.devicePixelRatio || 1)) + 'px ' + (dark ? 'rgba(255,255,255,0.85)' : 'rgba(0,0,0,0.85)'));
		else
			caret.style.removeProperty('--eu-caret-edge');
	}
	var queued = false;
	function soon() {
		if (queued) return;
		queued = true;
		requestAnimationFrame(function () { queued = false; tint(); });
	}
	var watched = null;
	var watch = new MutationObserver(soon);
	setInterval(function () {
		var overlay = document.querySelector('.cursor-overlay');
		if (overlay && overlay !== watched) {
			watch.disconnect();
			watch.observe(overlay, { subtree: true, childList: true, attributes: true, attributeFilter: ['style', 'class'] });
			watched = overlay;
		}
		var caret = overlay && overlay.querySelector('.leaflet-cursor.blinking-cursor:not(.blinking-cursor-hidden)');
		if (caret) tint();
	}, 300);
})();

/* ── Pass 13 (Jim 2026-11-30): a click into a number field on the ribbon takes all of it ──
 * "clicking in font size area should select all, quickly clicking there and typing 12 making it 12 not
 * 1812". PowerPoint (and every Office field) selects the whole value when the field is entered with the
 * mouse, so typing replaces it. Upstream's comboboxes and spin fields put the caret where the click
 * landed. Here: the first press into a field of the tabbed toolbar, the sidebar or a dialog that holds a
 * value (a combobox's entry, a spin field, a number field) selects it all; a second press, once inside,
 * places the caret as usual. Text-only fields (search, names) are left as they are. */
(function () {
	function valueField(el) {
		if (!el || el.tagName !== 'INPUT') return false;
		if (el.type === 'number') return true;
		if (el.type !== 'text' && el.type !== '') return false;
		if (!el.closest('#toolbar-wrapper, .notebookbar, #sidebar-dock-wrapper, .jsdialog-container, .ui-dialog, .jsdialog-window')) return false;
		return !!el.closest('.ui-combobox, .spinfieldcontainer, .ui-spinfield, [id*="fontsize"], [id*="FontHeight"]') || el.classList.contains('spinfield');
	}
	var entering = null;
	document.addEventListener('mousedown', function (e) {
		var el = e.target;
		entering = valueField(el) && document.activeElement !== el ? el : null;
	}, true);
	document.addEventListener('mouseup', function (e) {
		var el = entering;
		entering = null;
		if (!el || e.target !== el) return;
		e.preventDefault();
		try { el.select(); } catch (err) { /* not selectable */ }
		// some fields set their caret after the click: select again once they have
		setTimeout(function () { if (document.activeElement === el) try { el.select(); } catch (err) { /* */ } }, 0);
	}, true);
})();

/* ── Pass 13: a click that did not move after a right click runs nothing in its menu ──
 * Jim: "right click left click without moving mouse gives a paste. shouldnt do anything if mouse didnt
 * move". The menu opens a few pixels off the pointer (layer_mouse.py), but near the window's edges it is
 * moved back under it. Here a press on an entry of the right-click menu is ignored while the pointer is
 * still where the right click was (2 px); the menu stays open. */
(function () {
	var at = null;
	document.addEventListener('contextmenu', function (e) { at = [e.clientX, e.clientY]; }, true);
	document.addEventListener('mousemove', function (e) {
		if (at && (Math.abs(e.clientX - at[0]) > 2 || Math.abs(e.clientY - at[1]) > 2)) at = null;
	}, true);
	['mousedown', 'mouseup', 'click'].forEach(function (kind) {
		document.addEventListener(kind, function (e) {
			if (!at || e.button !== 0) return;
			if (!e.target.closest || !e.target.closest('#jsd-context-menu-dropdown')) { at = null; return; }
			e.preventDefault();
			e.stopPropagation();
		}, true);
	});
})();

/* ── Set Transparent Color (pass 13b; PowerPoint: Picture Format › Color › Set Transparent Color) ──
 * The Picture tab's button arms a pick: the next click on the slide reads the colour drawn there (the document
 * canvas's own pixel) and the engine makes that colour of the chosen picture transparent
 * (.uno:EuTransparentColor, layer_show.py). Esc, or a click outside the slide, gives up. */
(function () {
	var armed = null;
	function stop() {
		if (!armed) return;
		var canvas = document.getElementById('document-canvas');
		if (canvas) canvas.style.cursor = armed.cursor;
		document.removeEventListener('pointerdown', armed.down, true);
		document.removeEventListener('keydown', armed.key, true);
		armed = null;
	}
	window.euPickTransparent = function () {
		var canvas = document.getElementById('document-canvas');
		if (!canvas || !window.app || !app.map) return;
		stop();
		armed = { cursor: canvas.style.cursor };
		armed.down = function (e) {
			if (e.button !== 0) return;
			var c = document.getElementById('document-canvas');
			if (!c || e.target !== c) { stop(); return; }
			e.preventDefault();
			e.stopPropagation();
			e.stopImmediatePropagation();
			var k = c.getBoundingClientRect();
			var x = Math.floor((e.clientX - k.left) * c.width / k.width), y = Math.floor((e.clientY - k.top) * c.height / k.height);
			var d = null;
			try { d = c.getContext('2d').getImageData(x, y, 1, 1).data; } catch (err) { d = null; }
			stop();
			if (!d || d[3] === 0) return;
			app.map.sendUnoCommand('.uno:EuTransparentColor', {
				Red: { type: 'unsigned long', value: d[0] },
				Green: { type: 'unsigned long', value: d[1] },
				Blue: { type: 'unsigned long', value: d[2] }
			});
		};
		armed.key = function (e) { if (e.key === 'Escape') { e.preventDefault(); stop(); } };
		document.addEventListener('pointerdown', armed.down, true);
		document.addEventListener('keydown', armed.key, true);
		canvas.style.cursor = 'crosshair';
	};
})();

/* ── Tones follow the day and seasons (Jim 2026-11-18: "each app deserves them") ──
 * branding.css names the family's grounds (var(--eu-d1, #14110E)); this moves them with the hour and the season, the
 * editor's own bars and panels only, never the document. File › "Tones follow the day and seasons" turns it off.
 * Between the two lines below: eu-look/web/eu-tide.js as it is, without its "export" words (eu-look/web/test.mjs
 * checks it; change it there and run `node eu-look/web/test.mjs --lay`). */
(function () {
	if (!window.document || !document.documentElement) return;
// ── eu-tide.js ──
/* THE TIDE for the family's web-drawn apps (eumaps, eumail, eubrowser's own pages, euoffice): the
 * family's grounds follow the day and the year. The same recipe as eu-look's EuTide.kt, number for
 * number (eu-look/web/test.mjs checks the two against the same figures); change both or neither.
 *
 * A style sheet writes a ground as var(--eu-d1, #14110E): the plain palette where nothing sets the
 * name, the moved one where euTideVars() is laid on the root. Only grounds move; never the accent,
 * the text, a person's colour, a picture, a document or a mail.
 */
const EU_GROUNDS = {
  dark: ["#0D0A08", "#14110E", "#1C1815", "#211C17", "#262119", "#2E2820"],
  light: ["#FBF7F0", "#F5EFE6", "#F1EADF", "#EDE5D8", "#EBE3D5", "#E6DCCB", "#DCD0BB"],
};
/** What is read on those grounds: the text, and the quiet text. */
const TEXTS = { dark: ["#E4DACD", "#9A8878"], light: ["#1A130A", "#5E544A"] };
const MIN_CONTRAST = 4.5, STEPS = 32, SOLSTICE = 171.5 / 365;

/** How often to look again: a step is far below what an eye sees. */
const EU_TIDE_MS = 5 * 60 * 1000;

/** Where the day and the year stand, each -1 … +1: `hour` local with fractions, `dayOfYear` from 1. */
function euTideAt(hour, dayOfYear, daysInYear = 365) {
  const f = (dayOfYear - 1 + hour / 24) / daysInYear;
  return { day: Math.cos(2 * Math.PI * (hour - 13) / 24), season: Math.cos(2 * Math.PI * (f - SOLSTICE)) };
}

function euTideNow(date = new Date()) {
  const y = date.getFullYear();
  const day = Math.round((Date.UTC(y, date.getMonth(), date.getDate()) - Date.UTC(y, 0, 1)) / 86400000) + 1;
  const days = (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0 ? 366 : 365;
  const t = euTideAt(date.getHours() + date.getMinutes() / 60, day, days);
  return { day: Math.round(t.day * STEPS) / STEPS, season: Math.round(t.season * STEPS) / STEPS };
}

const read = hex => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255);
const write = c => "#" + c.map(v => Math.round(Math.min(1, Math.max(0, v)) * 255).toString(16).padStart(2, "0")).join("").toUpperCase();

function euTideShade(hex, t, dark, amount = 1) {
  const c = read(hex);
  const lift = ((dark ? 0.032 * (1 + t.day) / 2 : -0.055 * (1 - t.day) / 2) + 0.008 * t.season * (dark ? (1 + t.day) / 2 : 1)) * amount;
  const warmth = (0.7 * -t.day + 0.3 * t.season) * 0.024 * amount;
  const r = c[0] + lift + warmth;
  let g = c[1] + lift + warmth * 0.25, b = c[2] + lift - warmth;
  if (c[0] > c[2]) b = Math.min(b, r - (c[0] - c[2]) * 0.5);      // a warm ground stays warm
  if (c[0] > c[1]) g = Math.min(g, r - (c[0] - c[1]) * 0.5);
  return write([r, g, b]);
}

function luminance(hex) {
  const [r, g, b] = read(hex).map(v => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
function euContrast(a, b) {
  const x = luminance(a), y = luminance(b);
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

/** Moved as far as the tide asks while the family's text stays readable on it. */
function euTideGround(hex, t, dark) {
  const texts = TEXTS[dark ? "dark" : "light"], floors = texts.map(x => Math.min(euContrast(x, hex), MIN_CONTRAST));
  for (const k of [1, 0.75, 0.5, 0.25]) {
    const g = euTideShade(hex, t, dark, k);
    if (texts.every((x, i) => euContrast(x, g) >= floors[i] - 1e-9)) return g;
  }
  return hex;
}

/** Every ground by its name in a style sheet (--eu-d0 … --eu-l6), as it stands at `date`. */
function euTideVars(date = new Date()) {
  const t = euTideNow(date), out = {};
  for (const [kind, letter] of [["dark", "d"], ["light", "l"]]) {
    EU_GROUNDS[kind].forEach((hex, i) => { out[`--eu-${letter}${i}`] = euTideGround(hex, t, kind === "dark"); });
  }
  return out;
}

/** A page of ours follows the tide: `on()` is asked each time, and off puts the plain palette back. Returns a function that looks again at once. */
function euTideFollow(doc, on) {
  const names = Object.keys(euTideVars());
  const lay = () => {
    const vars = on() ? euTideVars() : null;
    for (const n of names) vars ? doc.documentElement.style.setProperty(n, vars[n]) : doc.documentElement.style.removeProperty(n);
  };
  lay();
  doc.defaultView.setInterval(lay, EU_TIDE_MS);
  doc.addEventListener("visibilitychange", () => { if (!doc.hidden) lay(); });
  return lay;
}
// ── end of eu-tide.js ──
	var KEY = 'euoffice.tones';
	function on() { try { return window.localStorage.getItem(KEY) !== 'off'; } catch (e) { return true; } }
	var lay = euTideFollow(document, on);
	window.euTones = { on: on, set: function (v) { try { window.localStorage.setItem(KEY, v ? 'on' : 'off'); } catch (e) { /* kept for this window only */ } lay(); } };
})();
