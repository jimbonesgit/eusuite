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
