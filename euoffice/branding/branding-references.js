/* euoffice — eureferences in the document (desktop; docs/EUREFERENCES.md "In euoffice", 2026-12-19).
 *
 * Loaded by branding.js when its "References" button is first pressed (only shown when eureferences is installed).
 * A panel at the right of the document:
 *   Check   the document's citations against its reference list and the library, both ways; each finding goes to
 *           its place in the text; corrections proposed, each accepted (or copied) one by one, never all at once.
 *   Cite    the library searched as you type; a work cited at the cursor as Zotero's own live citation (a field in
 *           a Word document, a reference mark in an OpenDocument one), the numbers and the live list put right after.
 *   Style   every live citation and the live list written in another style; typed citations by the check's
 *           corrections in that style.
 * The library is eureferences' own (its window's file) and, only when the person ticks it, their Zotero on this
 * computer. Every rule is eureferences' (asked through euoffice's door, localhost:23129/eureferences/ask); this page
 * only shows and carries out. What the page asks of the editor is upstream's: the body as Markdown
 * (.uno:ExtractDocumentStructure?filter=text, the live document), the live citations (.uno:TextFormFields,
 * .uno:Fields, .uno:Sections, as upstream's Zotero plugin asks), a search (.uno:ExecuteSearch, as regular
 * expression), .uno:InsertText and .uno:Italic as typing does, and the field commands upstream's Zotero plugin uses.
 * Upstream's code is not edited; the one private name read is the document layer's _onCommandValuesMsg, watched
 * (never swallowed) for those answers.
 */
(function () {
	if (window.euReferencesOpen) return;
	var DOOR = 'http://localhost:23129/eureferences/ask';

	/* ── Words: English; French, Japanese and German not yet checked by a speaker ── */
	var WORDS = {
		en: {
			title: 'References', close: 'Close', check: 'Check', cite: 'Cite', style: 'Style', asWritten: 'As the document is',
			zotero: 'Also my Zotero on this computer', checkNow: 'Check the document', checking: 'Reading the document…',
			nothing: 'Nothing to report.', found: 'What was found', fixes: 'Proposed corrections', noFixes: 'No corrections to propose.',
			go: 'Go to', accept: 'Accept', copy: 'Copy', copied: 'Copied', done: 'Done', notFound: 'Not found in the document any more. Check again.',
			several: 'This spans several paragraphs: copy it and put it in by hand.', inLibrary: 'In your library:', candidates: 'In your library, one of these:',
			search: 'Search your library', noMatch: 'No work matches.', emptyLib: 'Your eureferences library is empty. Bring works in from its window.',
			page: 'Page or place (optional)', citeHere: 'Cite at the cursor', restyle: 'Write the live citations in this style', listHere: 'Put a live reference list at the cursor',
			restyled: 'Live citations written in {s}: {n}.', left: 'Left as they were:', heldBack: 'Nothing was written: a citation here is left as it is, and in this document the others cannot be written without writing over it.', noLive: 'This document has no live citations yet.',
			summary: '{c} citations, {e} entries in the list', styleSeen: 'Written in {s}', styleGuess: 'Looks like {s}', noList: 'No reference list found.',
			longDoc: 'The document is longer than the editor hands over at once: checked as last saved. Save first to include the latest changes.',
			longNoDocx: 'The document is longer than the editor hands over at once. Save it as a Word document (.docx) to check it.',
			unavailable: 'eureferences did not answer.', readOnly: 'The document is open only for reading.',
			kinds: {
				CITED_NOT_LISTED: 'Cited, not in the list', LISTED_NOT_CITED: 'In the list, never cited', AMBIGUOUS: 'Could be more than one entry',
				YEAR_MISMATCH: 'Year differs', AUTHOR_SPELLING: 'Name spelled differently', AUTHORS_DIFFER: 'Authors differ', SUFFIX_UNCLEAR: 'Year letter on one side only',
				CITED_INCONSISTENTLY: 'Possibly one work cited two ways', DUPLICATE_ENTRY: 'In the list twice', NO_REFERENCE_LIST: 'No reference list'
			}
		},
		fr: {
			title: 'Références', close: 'Fermer', check: 'Vérifier', cite: 'Citer', style: 'Style', asWritten: 'Comme dans le document',
			zotero: 'Aussi mon Zotero sur cet ordinateur', checkNow: 'Vérifier le document', checking: 'Lecture du document…',
			nothing: 'Rien à signaler.', found: 'Constats', fixes: 'Corrections proposées', noFixes: 'Aucune correction à proposer.',
			go: 'Aller à', accept: 'Accepter', copy: 'Copier', copied: 'Copié', done: 'Fait', notFound: 'Introuvable dans le document. Vérifiez de nouveau.',
			several: 'Cela couvre plusieurs paragraphes : copiez-le et placez-le à la main.', inLibrary: 'Dans votre bibliothèque :', candidates: 'Dans votre bibliothèque, l’une de ces références :',
			search: 'Chercher dans votre bibliothèque', noMatch: 'Aucune référence ne correspond.', emptyLib: 'Votre bibliothèque eureferences est vide. Ajoutez des références depuis sa fenêtre.',
			page: 'Page ou passage (facultatif)', citeHere: 'Citer au curseur', restyle: 'Écrire les citations actives dans ce style', listHere: 'Insérer une bibliographie active au curseur',
			restyled: 'Citations actives écrites en {s} : {n}.', left: 'Laissées telles quelles :', heldBack: 'Rien n’a été écrit : une citation est laissée telle quelle et, dans ce document, les autres ne peuvent pas être écrites sans l’écraser.', noLive: 'Ce document n’a pas encore de citations actives.',
			summary: '{c} citations, {e} entrées dans la liste', styleSeen: 'Écrit en {s}', styleGuess: 'Semble être {s}', noList: 'Aucune liste de références trouvée.',
			longDoc: 'Le document est plus long que ce que l’éditeur transmet d’un coup : vérifié tel qu’enregistré. Enregistrez d’abord pour inclure les dernières modifications.',
			longNoDocx: 'Le document est plus long que ce que l’éditeur transmet d’un coup. Enregistrez-le en document Word (.docx) pour le vérifier.',
			unavailable: 'eureferences n’a pas répondu.', readOnly: 'Le document est ouvert en lecture seule.',
			kinds: {
				CITED_NOT_LISTED: 'Cité, absent de la liste', LISTED_NOT_CITED: 'Dans la liste, jamais cité', AMBIGUOUS: 'Plusieurs entrées possibles',
				YEAR_MISMATCH: 'Année différente', AUTHOR_SPELLING: 'Nom orthographié autrement', AUTHORS_DIFFER: 'Auteurs différents', SUFFIX_UNCLEAR: 'Lettre de l’année d’un seul côté',
				CITED_INCONSISTENTLY: 'Peut-être une même œuvre citée de deux façons', DUPLICATE_ENTRY: 'Deux fois dans la liste', NO_REFERENCE_LIST: 'Pas de liste de références'
			}
		},
		ja: {
			title: '参考文献', close: '閉じる', check: '確認', cite: '引用', style: 'スタイル', asWritten: '文書のまま',
			zotero: 'このコンピューターの Zotero も使う', checkNow: '文書を確認', checking: '文書を読んでいます…',
			nothing: '問題はありません。', found: '見つかったこと', fixes: '修正の提案', noFixes: '提案する修正はありません。',
			go: '移動', accept: '適用', copy: 'コピー', copied: 'コピーしました', done: '完了', notFound: '文書の中に見つかりません。もう一度確認してください。',
			several: '複数の段落にまたがっています。コピーして手で入れてください。', inLibrary: 'ライブラリにあります:', candidates: 'ライブラリの候補:',
			search: 'ライブラリを検索', noMatch: '一致する文献はありません。', emptyLib: 'eureferences のライブラリは空です。そのウィンドウから文献を取り込んでください。',
			page: 'ページなど(任意)', citeHere: 'カーソル位置に引用', restyle: 'ライブ引用をこのスタイルで書き直す', listHere: 'カーソル位置にライブ参考文献リストを入れる',
			restyled: '{s} で書いたライブ引用: {n} 件。', left: 'そのままにしたもの:', heldBack: '何も書きませんでした。そのままにする引用があり、この文書ではそれを上書きせずに他の引用を書くことができません。', noLive: 'この文書にはまだライブ引用がありません。',
			summary: '引用 {c} 件、リスト {e} 件', styleSeen: '{s} で書かれています', styleGuess: '{s} のようです', noList: '参考文献リストが見つかりません。',
			longDoc: '文書がエディターが一度に渡せる長さを超えています。最後に保存した状態で確認しました。最新の変更を含めるには先に保存してください。',
			longNoDocx: '文書がエディターが一度に渡せる長さを超えています。確認するには Word 文書(.docx)として保存してください。',
			unavailable: 'eureferences が応答しませんでした。', readOnly: '文書は読み取り専用で開かれています。',
			kinds: {
				CITED_NOT_LISTED: '引用あり、リストになし', LISTED_NOT_CITED: 'リストにあり、引用なし', AMBIGUOUS: '複数の項目に当てはまる',
				YEAR_MISMATCH: '年が違う', AUTHOR_SPELLING: '名前の綴りが違う', AUTHORS_DIFFER: '著者が違う', SUFFIX_UNCLEAR: '年の英字が片方だけ',
				CITED_INCONSISTENTLY: '同じ文献を二通りに引用している可能性', DUPLICATE_ENTRY: 'リストに二重', NO_REFERENCE_LIST: '参考文献リストなし'
			}
		},
		de: {
			title: 'Literatur', close: 'Schließen', check: 'Prüfen', cite: 'Zitieren', style: 'Stil', asWritten: 'Wie im Dokument',
			zotero: 'Auch mein Zotero auf diesem Computer', checkNow: 'Dokument prüfen', checking: 'Dokument wird gelesen…',
			nothing: 'Nichts zu melden.', found: 'Gefunden', fixes: 'Vorgeschlagene Korrekturen', noFixes: 'Keine Korrekturen vorzuschlagen.',
			go: 'Hingehen', accept: 'Übernehmen', copy: 'Kopieren', copied: 'Kopiert', done: 'Erledigt', notFound: 'Nicht mehr im Dokument gefunden. Bitte erneut prüfen.',
			several: 'Das reicht über mehrere Absätze: kopieren und von Hand einsetzen.', inLibrary: 'In Ihrer Bibliothek:', candidates: 'In Ihrer Bibliothek, eines davon:',
			search: 'Bibliothek durchsuchen', noMatch: 'Kein Werk passt.', emptyLib: 'Ihre eureferences-Bibliothek ist leer. Holen Sie Werke über ihr Fenster herein.',
			page: 'Seite oder Stelle (optional)', citeHere: 'An der Schreibmarke zitieren', restyle: 'Die lebenden Zitate in diesem Stil schreiben', listHere: 'Ein lebendes Literaturverzeichnis an der Schreibmarke einfügen',
			restyled: 'Lebende Zitate in {s} geschrieben: {n}.', left: 'Unverändert gelassen:', heldBack: 'Nichts wurde geschrieben: Ein Zitat bleibt, wie es ist, und in diesem Dokument lassen sich die anderen nicht schreiben, ohne es zu überschreiben.', noLive: 'Dieses Dokument hat noch keine lebenden Zitate.',
			summary: '{c} Zitate, {e} Einträge im Verzeichnis', styleSeen: 'Geschrieben in {s}', styleGuess: 'Sieht aus wie {s}', noList: 'Kein Literaturverzeichnis gefunden.',
			longDoc: 'Das Dokument ist länger, als der Editor auf einmal übergibt: in der zuletzt gespeicherten Fassung geprüft. Zuerst speichern, um die letzten Änderungen einzubeziehen.',
			longNoDocx: 'Das Dokument ist länger, als der Editor auf einmal übergibt. Als Word-Dokument (.docx) speichern, um es zu prüfen.',
			unavailable: 'eureferences hat nicht geantwortet.', readOnly: 'Das Dokument ist nur zum Lesen geöffnet.',
			kinds: {
				CITED_NOT_LISTED: 'Zitiert, nicht im Verzeichnis', LISTED_NOT_CITED: 'Im Verzeichnis, nie zitiert', AMBIGUOUS: 'Mehr als ein Eintrag möglich',
				YEAR_MISMATCH: 'Jahr weicht ab', AUTHOR_SPELLING: 'Name anders geschrieben', AUTHORS_DIFFER: 'Autoren weichen ab', SUFFIX_UNCLEAR: 'Jahresbuchstabe nur auf einer Seite',
				CITED_INCONSISTENTLY: 'Vielleicht ein Werk auf zwei Arten zitiert', DUPLICATE_ENTRY: 'Zweimal im Verzeichnis', NO_REFERENCE_LIST: 'Kein Literaturverzeichnis'
			}
		}
	};
	function lang() { return String((window.coolParams && window.coolParams.get && window.coolParams.get('lang')) || String.locale || 'en').slice(0, 2); }
	var T = WORDS[lang()] || WORDS.en;
	function fill(s, v) { return s.replace(/\{(\w)\}/g, function (_, k) { return v[k]; }); }

	var STYLES = [['APA7', 'APA 7'], ['HARVARD', 'Harvard'], ['CHICAGO', 'Chicago author-date'], ['MLA', 'MLA 9'], ['VANCOUVER', 'Vancouver'], ['IEEE', 'IEEE']];
	var KEEP = 'euoffice.references.';
	function kept(k, d) { try { var v = window.localStorage.getItem(KEEP + k); return v === null ? d : JSON.parse(v); } catch (e) { return d; } }
	function keep(k, v) { try { window.localStorage.setItem(KEEP + k, JSON.stringify(v)); } catch (e) { /* not kept */ } }
	var state = { tab: 'check', style: kept('style', ''), zotero: kept('zotero', false), guessed: '', results: null, q: '', page: '' };

	function map() { return window.app.map; }
	function ask(req) {
		req.zotero = !!state.zotero;
		return window.fetch(DOOR, { method: 'POST', headers: { 'Content-Type': 'text/plain' }, body: JSON.stringify(req) })
			.then(function (r) { return r.json(); })
			.then(function (a) { if (!a || (!a.ok && a.error === 'absent')) throw new Error(T.unavailable); return a; });
	}

	/* ── What the editor answers: watched as it passes to upstream's own handling, never taken from it ── */
	var waiting = [];
	function watch() {
		var layer = map()._docLayer;
		if (!layer || layer._euRefWatched) return !!layer;
		var own = layer._onCommandValuesMsg;
		layer._onCommandValuesMsg = function (textMsg) {
			try {
				var i = textMsg.indexOf('{');
				var obj = i < 0 ? null : JSON.parse(textMsg.substring(i));
				for (var k = 0; obj && k < waiting.length; k++) {
					if (Object.prototype.hasOwnProperty.call(obj, waiting[k].key)) { var w = waiting.splice(k, 1)[0]; clearTimeout(w.timer); w.done(obj[w.key]); break; }
				}
			} catch (e) { /* not ours to read */ }
			return own.apply(this, arguments);
		};
		layer._euRefWatched = true;
		return true;
	}
	/* One question to the editor at a time: two of them answer under the same name ("fields"). */
	var line = Promise.resolve();
	function values(command, key) {
		watch();
		var p = line.then(function () {
			return new Promise(function (resolve, reject) {
				var w = { key: key, done: resolve };
				w.timer = setTimeout(function () { waiting.splice(waiting.indexOf(w), 1); reject(new Error(T.unavailable)); }, 20000);
				waiting.push(w);
				window.app.socket.sendMessage('commandvalues command=' + command);
			});
		});
		line = p.catch(function () {});
		return p;
	}
	function uno(command, args) { map().sendUnoCommand(command, args || {}, true); }

	/* Citations as Zotero keeps them in this kind of file (upstream's own rule, Control.Zotero.getFieldType). */
	function fileName() { var w = map().wopi; return (w && w.BaseFileName) || ''; }
	function form() { return /\.doc[a-z]*$/i.test(fileName()) ? 'field' : 'mark'; }
	var UNHANDLED = 'vnd.oasis.opendocument.field.UNHANDLED';
	function liveCodes() {
		return form() === 'field'
			? values('.uno:TextFormFields?type=' + UNHANDLED + '&commandPrefix=ADDIN%20ZOTERO_ITEM', 'fields').then(function (f) { return (f || []).map(function (x) { return x.command; }); })
			: values('.uno:Fields?typeName=SetRef&namePrefix=ZOTERO_ITEM%20CSL_CITATION', 'setRefs').then(function (f) { return (f || []).map(function (x) { return x.name; }); });
	}
	function liveList() {
		return form() === 'field'
			? values('.uno:TextFormFields?type=' + UNHANDLED + '&commandPrefix=ADDIN%20ZOTERO_BIBL', 'fields').then(function (f) { return (f || []).length > 0; })
			: values('.uno:Sections?namePrefix=ZOTERO_BIBL', 'sections').then(function (f) { return (f || []).length > 0; });
	}

	/* ── Finding a place: the stretch, with enough of its paragraph to be found once, as a regular expression ── */
	function rx(s) { return s.replace(/[\\^$.|?*+()[\]{}]/g, '\\$&'); }
	/* The editor searches a paragraph with the marks of its live fields in it (they are not in the text it hands over): one stands
	   between "goes in: " and a live "[1]", and "Go to" found nothing. So they may stand anywhere in what comes before and after. Never
	   inside the stretch itself; and where the stretch is to be written over ([exact]), not at its edges either: what a field shows
	   is not written over by a correction meant for typed words. */
	var MARKS = '[\\x03-\\x08]{0,2}';
	function round(s) { return Array.from(s).map(rx).join(MARKS); }
	function find(at, exact) {
		return new Promise(function (resolve) {
			var timer;
			function heard(e) { clearTimeout(timer); map().off('search', heard); resolve(e && e.count > 0); }
			map().on('search', heard);
			timer = setTimeout(function () { map().off('search', heard); resolve(false); }, 8000);
			window.app.socket.sendMessage('uno .uno:GoToStartOfDoc');
			var edge = exact ? '' : MARKS;
			var pattern = (at.pre ? '(?<=' + round(at.pre) + edge + ')' : '') + rx(at.text) + (at.post ? '(?=' + edge + round(at.post) + ')' : '');
			window.app.socket.sendMessage('uno .uno:ExecuteSearch ' + JSON.stringify({
				'SearchItem.SearchString': { type: 'string', value: pattern },
				'SearchItem.ReplaceString': { type: 'string', value: '' },
				'SearchItem.Backward': { type: 'boolean', value: false },
				'SearchItem.Command': { type: 'long', value: 0 },
				'SearchItem.AlgorithmType2': { type: 'short', value: 2 },
				'SearchItem.AlgorithmType': { type: 'short', value: 1 }
			}));
		});
	}
	/* Text typed over the selection, as the keyboard would (.uno:InsertText replaces what is chosen and stays in its
	   paragraph; a Markdown paste was tried and makes a paragraph of its own): italics switched on and off around their
	   runs, a new paragraph where the text has a line break. */
	function put(runs) {
		runs.forEach(function (r) {
			r.t.split('\n').forEach(function (part, k) {
				if (k > 0) uno('.uno:InsertPara');
				if (!part) return;
				if (r.i) uno('.uno:Italic');
				uno('.uno:InsertText', { Text: { type: 'string', value: part } });
				if (r.i) uno('.uno:Italic');
			});
		});
	}

	/* ── The panel ── */
	var box = null;
	function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }
	function button(text, act, cls) { var b = el('button', 'eu-ref-btn' + (cls ? ' ' + cls : ''), text); b.type = 'button'; b.addEventListener('click', act); return b; }
	function copy(text, b) {
		var done = function () { if (b) { var was = b.textContent; b.textContent = T.copied; setTimeout(function () { b.textContent = was; }, 1200); } };
		if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(text).then(done, done); else done();
	}
	function say(where, text, cls) { var p = el('p', 'eu-ref-note' + (cls ? ' ' + cls : ''), text); where.appendChild(p); return p; }
	function htmlLine(html) { var d = el('div', 'eu-ref-entry'); d.innerHTML = html; return d; }   // made by eureferences, every text escaped there

	function place() {
		if (!box) return;
		var c = document.getElementById('document-container');
		var r = c ? c.getBoundingClientRect() : { top: 80, bottom: window.innerHeight };
		box.style.top = Math.max(0, r.top) + 'px';
		box.style.height = Math.max(200, r.bottom - Math.max(0, r.top)) + 'px';
	}

	function close() { if (box) { box.remove(); box = null; window.removeEventListener('resize', place); map().focus(); } }

	function build() {
		box = el('div', 'eu-ref'); box.setAttribute('role', 'complementary'); box.setAttribute('aria-label', T.title);
		var top = el('div', 'eu-ref-top'); top.appendChild(el('h2', '', T.title));
		var x = button('✕', close, ''); x.className = 'eu-ref-x'; x.title = T.close; x.setAttribute('aria-label', T.close); top.appendChild(x);
		box.appendChild(top);
		var tabs = el('div', 'eu-ref-tabs');
		[['check', T.check], ['cite', T.cite], ['style', T.style]].forEach(function (t) {
			var b = el('button', 'eu-ref-tab' + (state.tab === t[0] ? ' on' : ''), t[1]); b.type = 'button';
			b.addEventListener('click', function () { state.tab = t[0]; draw(); });
			tabs.appendChild(b);
		});
		box.appendChild(tabs);
		var opts = el('div', 'eu-ref-opts');
		var sl = el('label'); sl.appendChild(el('span', '', T.style));
		var sel = el('select'); sel.className = 'eu-ref-style';
		var o0 = el('option', '', state.guessed ? T.asWritten + ' (' + label(state.guessed) + ')' : T.asWritten); o0.value = ''; sel.appendChild(o0);
		STYLES.forEach(function (s) { var o = el('option', '', s[1]); o.value = s[0]; sel.appendChild(o); });
		sel.value = state.style;
		sel.addEventListener('change', function () { state.style = sel.value; keep('style', sel.value); });
		sl.appendChild(sel); opts.appendChild(sl);
		var zl = el('label'); var z = el('input'); z.type = 'checkbox'; z.checked = !!state.zotero; z.className = 'eu-ref-zotero';
		z.addEventListener('change', function () { state.zotero = z.checked; keep('zotero', z.checked); });
		zl.appendChild(z); zl.appendChild(el('span', '', T.zotero)); opts.appendChild(zl);
		box.appendChild(opts);
		box.appendChild(el('div', 'eu-ref-body'));
		/* the editor's own keys must not see what is typed here */
		['keydown', 'keyup', 'keypress', 'input', 'paste', 'copy', 'cut'].forEach(function (t) {
			box.addEventListener(t, function (e) { if (t === 'keydown' && e.key === 'Escape') close(); e.stopPropagation(); });
		});
		document.body.appendChild(box);
		window.addEventListener('resize', place);
		place();
	}
	function label(id) { var s = STYLES.filter(function (x) { return x[0] === id; })[0]; return s ? s[1] : id; }
	function chosenStyle() { return state.style || state.guessed || 'APA7'; }

	function draw() {
		if (!box) return;
		box.querySelectorAll('.eu-ref-tab').forEach(function (b, i) { b.classList.toggle('on', ['check', 'cite', 'style'][i] === state.tab); });
		var body = box.querySelector('.eu-ref-body'); body.innerHTML = '';
		if (state.tab === 'check') drawCheck(body); else if (state.tab === 'cite') drawCite(body); else drawStyle(body);
	}

	/* ── Check ── */
	function readDocument() {
		return values('.uno:ExtractDocumentStructure?filter=text', 'DocStructure').then(function (d) {
			var t = d && d.BodyText;
			if (!t) throw new Error(T.unavailable);
			return t;
		});
	}
	/* What stands in the document now, for the rules to tell a citation whose words a person changed (it is left as written). A .docx:
	   its file, where every citation's own text stands apart (nobody can type inside a live one here, the engine refuses it, so
	   such words come from Word and are in the file since it was opened); and the open text beside it, for when the file cannot
	   be read. Anything else: the text. */
	function inFile(req) { if (/\.docx$/i.test(fileName()) && docPath() && !window.euReferencesTest.textOnly) req.path = docPath(); return req; }
	/* The door hands on a path only of a document it knows to be open; where it does not know this one, the text alone is asked with. */
	function askPresent(req) { return present(req).then(function (q) { return ask(q).then(function (a) { if (a.ok || !q.path || a.error !== 'not an open document') return a; delete q.path; if (!q.md) q.blind = true; return ask(q); }); }); }
	function present(req) {
		return readDocument().then(function (t) {
			if (!t.truncated && t.text) req.md = t.text;
			inFile(req);
			/* neither the text nor a file to read: the rules cannot tell whose words a citation's are, and are told so (they write nothing) */
			if (!req.md && !req.path) req.blind = true;
			return req;
		}, function () { inFile(req); if (!req.path) req.blind = true; return req; });
	}
	function docPath() {
		var u = map().options && map().options.doc || '';
		if (u.indexOf('file://') !== 0) return '';
		try { return decodeURIComponent(new URL(u).pathname); } catch (e) { return ''; }
	}
	function runCheck(body) {
		var note = say(body, T.checking);
		var codes;
		watch();
		liveCodes().then(function (c) { codes = c; return readDocument(); }).then(function (t) {
			var req = { op: 'check', codes: codes, style: state.style };
			var extra = '';
			if (t.truncated || (!t.text && t.link_targets)) {
				if (!/\.docx$/i.test(fileName()) || !docPath()) throw new Error(T.longNoDocx);
				req.path = docPath(); extra = T.longDoc;
			} else req.md = t.text || '';
			return ask(req).then(function (a) { a.extra = extra; return a; });
		}).then(function (a) {
			if (!a.ok) throw new Error(a.error || T.unavailable);
			state.results = a; if (a.guessed) state.guessed = a.style;
			var o = box && box.querySelector('.eu-ref-style option[value=""]'); if (o && a.guessed) o.textContent = T.asWritten + ' (' + a.styleLabel + ')';
			draw();
		}).catch(function (e) { note.textContent = e.message; note.classList.add('bad'); });
	}
	function drawCheck(body) {
		var row = el('div', 'eu-ref-row'); row.appendChild(button(T.checkNow, function () { body.innerHTML = ''; drawCheck(body); runCheck(body); }, 'main')); body.appendChild(row);
		var a = state.results;
		if (!a) return;
		if (a.extra) say(body, a.extra);
		(a.notes || []).forEach(function (n) { say(body, n, 'bad'); });
		say(body, fill(T.summary, { c: a.citations, e: a.entries }) + '. ' + fill(a.guessed ? T.styleGuess : T.styleSeen, { s: a.styleLabel }) + '.' + (a.listFound ? '' : ' ' + T.noList));
		body.appendChild(el('h3', '', T.found));
		if (!a.findings.length) say(body, T.nothing);
		a.findings.forEach(function (f) {
			var it = el('div', 'eu-ref-item');
			it.appendChild(el('div', 'eu-ref-kind', T.kinds[f.kind] || f.kind));
			it.appendChild(el('div', 'eu-ref-why', f.message));
			if (f.work) { it.appendChild(el('div', 'eu-ref-why', T.inLibrary + (f.note ? ' (' + f.note + ')' : ''))); it.appendChild(htmlLine(f.work.html)); }
			if (f.candidates) { it.appendChild(el('div', 'eu-ref-why', T.candidates)); f.candidates.forEach(function (c) { it.appendChild(htmlLine(c.html)); }); }
			var r = el('div', 'eu-ref-row');
			if (f.at) r.appendChild(button(T.go, function (e) { goTo(f.at, e.target); }));
			if (f.work) r.appendChild(button(T.copy, function (e) { copy(f.work.line, e.target); }));
			it.appendChild(r);
			body.appendChild(it);
		});
		body.appendChild(el('h3', '', T.fixes));
		if (!a.corrections.length) say(body, T.noFixes);
		a.corrections.forEach(function (c) {
			var it = el('div', 'eu-ref-item' + (c.applied ? ' eu-ref-done' : ''));
			it.appendChild(el('div', 'eu-ref-why', c.reason));
			if (c.old) it.appendChild(el('div', 'eu-ref-old', c.old));
			it.appendChild(htmlLine(c.html));
			var r = el('div', 'eu-ref-row');
			if (c.applied) r.appendChild(el('span', 'eu-ref-why', T.done));
			else if (c.whole) {
				r.appendChild(button(T.go, function (e) { goTo(c.at, e.target); }));
				r.appendChild(button(T.accept, function (e) { accept(c, e.target, it); }, 'main'));
			} else r.appendChild(el('span', 'eu-ref-why', T.several));
			r.appendChild(button(T.copy, function (e) { copy(c.new, e.target); }));
			it.appendChild(r);
			body.appendChild(it);
		});
	}
	function goTo(at, b) {
		find(at).then(function (ok) { if (!ok && b) { b.textContent = T.notFound; b.disabled = true; } });
	}
	function accept(c, b, it) {
		if (map().isReadOnlyMode && map().isReadOnlyMode()) { b.textContent = T.readOnly; return; }
		b.disabled = true;
		find(c.at, true).then(function (ok) {
			if (!ok) { b.textContent = T.notFound; return; }
			put(c.runs);
			c.applied = true; it.classList.add('eu-ref-done'); b.textContent = T.done;
		});
	}

	/* ── Cite ── */
	var searchTimer = null;
	function drawCite(body) {
		var q = el('input'); q.type = 'search'; q.placeholder = T.search; q.value = state.q; q.className = 'eu-ref-q';
		var page = el('input'); page.type = 'text'; page.placeholder = T.page; page.value = state.page; page.className = 'eu-ref-page';
		body.appendChild(q); var gap = el('div'); gap.style.height = '6px'; body.appendChild(gap); body.appendChild(page);
		var list = el('div'); body.appendChild(list);
		function run() {
			ask({ op: 'search', q: state.q, style: chosenStyle(), max: 40 }).then(function (a) {
				list.innerHTML = '';
				(a.notes || []).forEach(function (n) { say(list, n, 'bad'); });
				if (!a.total) { say(list, T.emptyLib); return; }
				if (!a.works.length) say(list, T.noMatch);
				a.works.forEach(function (w) {
					var it = el('div', 'eu-ref-item');
					it.appendChild(htmlLine(w.html));
					var r = el('div', 'eu-ref-row');
					r.appendChild(button(T.citeHere, function (e) { citeAtCursor(w.id, e.target); }, 'main'));
					r.appendChild(button(T.copy, function (e) { copy(w.line, e.target); }));
					it.appendChild(r);
					list.appendChild(it);
				});
			}).catch(function (e) { list.innerHTML = ''; say(list, e.message, 'bad'); });
		}
		q.addEventListener('input', function () { state.q = q.value; clearTimeout(searchTimer); searchTimer = setTimeout(run, 180); });
		page.addEventListener('input', function () { state.page = page.value; });
		run();
		setTimeout(function () { q.focus(); }, 0);
	}
	function fieldArgs(code, html) {
		return form() === 'field'
			? { FieldType: { type: 'string', value: UNHANDLED }, FieldCommand: { type: 'string', value: code }, FieldResult: { type: 'string', value: html } }
			: { TypeName: { type: 'string', value: 'SetRef' }, Name: { type: 'string', value: code }, Content: { type: 'string', value: html }, NeverExpand: { type: 'boolean', value: true } };
	}
	function citeAtCursor(id, b) {
		if (map().isReadOnlyMode && map().isReadOnlyMode()) { b.textContent = T.readOnly; return; }
		watch(); b.disabled = true;
		liveCodes().then(function (codes) {
			return ask({ op: 'cite', ids: [id], style: chosenStyle(), place: state.page, codes: codes, form: form() });
		}).then(function (a) {
			if (!a.ok) throw new Error(a.error);
			uno(form() === 'field' ? '.uno:TextFormField' : '.uno:InsertField', fieldArgs(a.code, a.html));
			b.textContent = T.done;
			return settle(chosenStyle(), false);
		}).then(function (s) { if (s && s.held) say(b.parentNode, T.heldBack); ((s && s.said) || []).forEach(function (l) { say(b.parentNode, l); }); }).catch(function (e) { b.disabled = false; b.textContent = e.message; });
	}

	/* After a citation goes in, or when asked: every live citation and the live list written in [style]. Only when
	   something reads differently are the fields written (numbers move, a year letter is needed). */
	function settle(style, always) {
		return liveCodes().then(function (codes) {
			if (!codes.length) return { none: true };
			return askPresent({ op: 'restyle', codes: codes, style: style, form: form() }).then(function (a) {
				if (!a.ok) throw new Error(a.error);
				/* The editor writes every citation at once, in their order: it cannot pass over one. A citation that is left is therefore
				   written with what stands there now, which the rules give (f.html). Where they cannot tell what stands there (f.known
				   false: only the whole text was read, and the citation is not in it as written), nothing is written at all, and said. */
				if (a.fields.some(function (f) { return f.left && !f.known; })) { a.held = true; return a; }
				if (always || a.changed > 0) {
					if (form() === 'field') {
						uno('.uno:TextFormFields', {
							FieldType: { type: 'string', value: UNHANDLED }, FieldCommandPrefix: { type: 'string', value: 'ADDIN ZOTERO_ITEM' },
							Fields: { type: '[][]com.sun.star.beans.PropertyValue', value: a.fields.map(function (f) {
								return { FieldType: { type: 'string', value: UNHANDLED }, FieldCommand: { type: 'string', value: f.code }, FieldResult: { type: 'string', value: f.html } };
							}) }
						});
					} else {
						uno('.uno:UpdateFields', {
							TypeName: { type: 'string', value: 'SetRef' }, NamePrefix: { type: 'string', value: 'ZOTERO_ITEM CSL_CITATION' },
							Fields: { type: '[][]com.sun.star.beans.PropertyValue', value: a.fields.map(function (f) { return { Name: { type: 'string', value: f.code }, Content: { type: 'string', value: f.html } }; }) },
							NeverExpand: { type: 'boolean', value: true }
						});
					}
				}
				return liveList().then(function (has) {
					if (has) writeList(a.list, false);
					return a;
				});
			});
		});
	}
	function writeList(list, fresh) {
		if (form() === 'field') {
			var one = { FieldType: { type: 'string', value: UNHANDLED }, FieldCommand: { type: 'string', value: list.code }, FieldResult: { type: 'string', value: list.html } };
			if (fresh) uno('.uno:TextFormField', one);
			else uno('.uno:TextFormFields', { FieldType: { type: 'string', value: UNHANDLED }, FieldCommandPrefix: { type: 'string', value: 'ADDIN ZOTERO_BIBL' }, Fields: { type: '[][]com.sun.star.beans.PropertyValue', value: [one] } });
		} else {
			var name = list.code.replace(/^ADDIN /, '') + ' RND' + Math.random().toString(36).slice(2, 12);
			var sec = { RegionName: { type: 'string', value: name }, Content: { type: 'string', value: list.html } };
			if (fresh) uno('.uno:InsertSection', sec);
			else uno('.uno:UpdateSections', { SectionNamePrefix: { type: 'string', value: 'ZOTERO_BIBL' }, Sections: { type: '[][]com.sun.star.beans.PropertyValue', value: [sec] } });
		}
	}

	/* ── Style ── */
	function drawStyle(body) {
		var row = el('div', 'eu-ref-row');
		var out = el('div');
		row.appendChild(button(T.restyle, function (e) {
			var b = e.target; b.disabled = true; out.innerHTML = '';
			watch();
			var style = chosenStyle();
			settle(style, true).then(function (a) {
				b.disabled = false;
				if (a.none) { say(out, T.noLive); return; }
				if (a.held) { say(out, T.heldBack, 'bad'); say(out, T.left); a.left.forEach(function (l) { say(out, l); }); return; }
				say(out, fill(T.restyled, { s: a.styleLabel, n: a.fields.length - a.left.length }));
				(a.said || []).forEach(function (l) { say(out, l); });
				if (a.left.length) { say(out, T.left); a.left.forEach(function (l) { say(out, l); }); }
				state.results = null;
			}).catch(function (err) { b.disabled = false; say(out, err.message, 'bad'); });
		}, 'main'));
		row.appendChild(button(T.listHere, function (e) {
			var b = e.target; b.disabled = true; watch();
			liveCodes().then(function (codes) {
				if (!codes.length) throw new Error(T.noLive);
				return askPresent({ op: 'restyle', codes: codes, style: chosenStyle(), form: form() });
			}).then(function (a) { if (!a.ok) throw new Error(a.error); writeList(a.list, true); b.textContent = T.done; })
				.catch(function (err) { b.disabled = false; say(out, err.message, 'bad'); });
		}));
		body.appendChild(row);
		body.appendChild(out);
	}

	window.euReferencesOpen = function () {
		if (box) { close(); return; }
		build(); draw();
	};
	/* for the checks in euoffice/tests/references: the same functions the panel uses */
	window.euReferencesTest = { find: find, liveCodes: liveCodes, readDocument: readDocument, watch: watch, settle: settle, form: form };
})();
