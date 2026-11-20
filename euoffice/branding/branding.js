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
