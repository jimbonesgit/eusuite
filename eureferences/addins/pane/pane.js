/* eureferences in Word and Google Docs: the pane (docs/EUREFERENCES.md "The add-ons", 2026-12-19).
 *
 * The same panel as euoffice's References panel, as far as each host allows:
 *   Check   the document's citations against its reference list and the library, both ways; each finding goes to
 *           its place in the text; corrections proposed, each accepted (or copied) one by one, never all at once.
 *   Cite    the library searched as you type; a work cited at the cursor (in Word as Zotero's own live field where
 *           Word lets an add-in make one; otherwise as text, and the pane says so).
 *   Style   Word: every live citation and the live list written in another style. Both: typed citations by the
 *           check's corrections in the chosen style.
 * Every rule is eureferences' own, compiled to JavaScript (eureferences.js, from eureferences-core): this page asks
 * it in JSON exactly as euoffice asks its helper, and only shows and carries out. What it asks of the document goes
 * through the host's adapter (word-host.js, docs-host.js), window.euHost:
 *   read()                    -> { text, codes, shown, at, now }  paragraphs joined by "\n"; Zotero's field codes; the text
 *                                                        of live citations the host keeps otherwise
 *   select(spot)              -> true when found         spot: { parts: [{ text, index }] } (below)
 *   replace(spot, runs)       -> true when done          runs: [{ t, i }] (i: italic)
 *   cite(answer)              -> { live }                answer: the rules' cite answer (code, shown, html)
 *                                                        (note true: it went into a footnote, as note styles do)
 *   restyle(answer)           -> { written }             answer: the rules' restyle answer
 *   insertList(answer)        -> { live }
 *   live                      true when the host keeps citations as Zotero's fields (Word)
 * The library is a file the person picks (CSL JSON, BibTeX or RIS: Zotero's export, or eureferences' own library
 * file), kept in this pane's own browser storage when it fits, never sent anywhere.
 */
(function () {
	'use strict';
	var R = window.eureferences;
	var H = window.euHost;

	/* ── Words: English; French, Japanese and German written by us, not yet checked by a speaker ── */
	var WORDS = {
		en: {
			searchStyles: 'Search the styles: a journal, a field, a name', lately: 'Used lately', added: 'Added by you', addStyle: 'Add a style from a .csl file', noStyle: 'No style here has these words. Add it from its .csl file.', language: 'Language', ownLanguage: 'the style\'s own', back: 'Back',
			styleKinds: { 'Name and year': 'Name and year', 'By number': 'By number', 'In footnotes': 'In footnotes', 'Name and page': 'Name and page', 'By label': 'By label', 'Other': 'Other' },
			withOthers: 'Together with others…', together: 'One citation of these', before: 'Words before', after: 'Words after', place: 'Which', noNames: 'Leave the names out', takeOut: 'Take out', addMore: 'Find more works below and press “Together with others…”.',
			places: { page: 'page', chapter: 'chapter', section: 'section', paragraph: 'paragraph', figure: 'figure', table: 'table', note: 'note', volume: 'volume', line: 'line', verse: 'verse', timestamp: 'time', 'sub-verbo': 'under the word' },
			moveNotes: 'This style and this document differ in where citations stand: one in footnotes, the other in the text. An add-in cannot move them. The eureferences app can: open the document there and press “Write it in”.',
			noteText: 'This style writes footnotes. Word did not let the add-in make one here, so the citation stands in the text.',
			check: 'Check', cite: 'Cite', style: 'Style', asWritten: 'As the document is',
			library: 'Library', noLibrary: 'No library chosen: the document is checked against its own list alone.',
			chooseLibrary: 'Choose a library file', forget: 'Forget', works: '{n} works',
			libraryHint: 'A CSL JSON, BibTeX or RIS file. From Zotero: File, Export Library, CSL JSON. An add-in on a web page cannot reach the Zotero on your computer, so its export is the way in.',
			notKept: 'This library could not be kept here (too large, or the browser keeps nothing for this pane): choose it again next time.',
			checkNow: 'Check the document', checking: 'Reading the document…',
			nothing: 'Nothing to report.', found: 'What was found', fixes: 'Proposed corrections', noFixes: 'No corrections to propose.',
			go: 'Go to', accept: 'Accept', copy: 'Copy', copied: 'Copied', done: 'Done', notFound: 'Not found in the document any more. Check again.',
			several: 'This spans several paragraphs: copy it and put it in by hand.', inLibrary: 'In your library:', candidates: 'In your library, one of these:',
			everywhere: 'In the whole library', folders: 'Folders', tags: 'Tags', search: 'Search your library', noMatch: 'No work matches.', emptyLib: 'Choose a library file first (above).',
			page: 'Page or place (optional)', citeHere: 'Cite at the cursor', restyle: 'Write the live citations in this style', listHere: 'Put a live reference list at the cursor',
			checkStyle: 'Check in this style',
			restyled: 'Live citations written in {s}: {n}.', left: 'Left as they were:', noLive: 'This document has no live citations yet.',
			typedNote: 'Typed citations are put right by the check\'s corrections in the chosen style.',
			listByHand: 'The list has lines changed by hand since it was written ({n}; “{t}”). It is left as it is.', listOver: 'Write the list again (those changes go)',
			notLive: 'Put in as text, not as a live Zotero citation: Word did not let the add-in make a field here.',
			docsText: 'Put in as text: Google Docs keeps no fields, so the citation is not live. Check again to number it and add it to the list.',
			summary: '{c} citations, {e} entries in the list', styleSeen: 'Written in {s}', styleGuess: 'Looks like {s}', noList: 'No reference list found.',
			failed: 'The document could not be read or changed: {m}',
			publish: 'Cite the published versions', publishNote: 'Each live citation of such a preprint is pointed at the published version, with its pages and words kept. An article is never turned back into its preprint.',
			kinds: {
				CITED_NOT_LISTED: 'Cited, not in the list', LISTED_NOT_CITED: 'In the list, never cited', AMBIGUOUS: 'Could be more than one entry',
				YEAR_MISMATCH: 'Year differs', AUTHOR_SPELLING: 'Name spelled differently', AUTHORS_DIFFER: 'Authors differ', SUFFIX_UNCLEAR: 'Year letter on one side only',
				CITED_INCONSISTENTLY: 'Possibly one work cited two ways', DUPLICATE_ENTRY: 'In the list twice', NO_REFERENCE_LIST: 'No reference list',
				PREPRINT_AND_PUBLISHED: 'A preprint and its published version, both in the list', PREPRINT_CITED_LIVE: 'A preprint that has been published'
			}
		},
		fr: {
			searchStyles: 'Chercher un style : une revue, un domaine, un nom', lately: 'Utilisés récemment', added: 'Ajoutés par vous', addStyle: 'Ajouter un style depuis un fichier .csl', noStyle: 'Aucun style ici ne contient ces mots. Ajoutez-le depuis son fichier .csl.', language: 'Langue', ownLanguage: 'celle du style', back: 'Retour',
			styleKinds: { 'Name and year': 'Nom et année', 'By number': 'Par numéro', 'In footnotes': 'En notes de bas de page', 'Name and page': 'Nom et page', 'By label': 'Par étiquette', 'Other': 'Autres' },
			withOthers: 'Avec d’autres…', together: 'Une seule citation de', before: 'Mots avant', after: 'Mots après', place: 'Lequel', noNames: 'Sans les noms', takeOut: 'Retirer', addMore: 'Cherchez d’autres références ci-dessous et choisissez « Avec d’autres… ».',
			places: { page: 'page', chapter: 'chapitre', section: 'section', paragraph: 'paragraphe', figure: 'figure', table: 'tableau', note: 'note', volume: 'volume', line: 'ligne', verse: 'vers', timestamp: 'minutage', 'sub-verbo': 'à l’entrée' },
			moveNotes: 'Ce style et ce document ne placent pas les citations au même endroit : l’un en notes, l’autre dans le texte. Un complément ne peut pas les déplacer. L’application eureferences le peut : ouvrez-y le document.',
			noteText: 'Ce style écrit des notes de bas de page. Word n’a pas permis au complément d’en créer une ici : la citation est dans le texte.',
			check: 'Vérifier', cite: 'Citer', style: 'Style', asWritten: 'Comme dans le document',
			library: 'Bibliothèque', noLibrary: 'Aucune bibliothèque choisie : le document est vérifié contre sa seule liste.',
			chooseLibrary: 'Choisir un fichier de bibliothèque', forget: 'Oublier', works: '{n} références',
			libraryHint: 'Un fichier CSL JSON, BibTeX ou RIS. Depuis Zotero : Fichier, Exporter la bibliothèque, CSL JSON. Un complément sur une page web ne peut pas joindre le Zotero de votre ordinateur : son export est le moyen.',
			notKept: 'Cette bibliothèque n’a pas pu être gardée ici (trop grande, ou le navigateur ne garde rien pour ce panneau) : choisissez-la de nouveau la prochaine fois.',
			checkNow: 'Vérifier le document', checking: 'Lecture du document…',
			nothing: 'Rien à signaler.', found: 'Constats', fixes: 'Corrections proposées', noFixes: 'Aucune correction à proposer.',
			go: 'Aller à', accept: 'Accepter', copy: 'Copier', copied: 'Copié', done: 'Fait', notFound: 'Introuvable dans le document. Vérifiez de nouveau.',
			several: 'Cela couvre plusieurs paragraphes : copiez-le et placez-le à la main.', inLibrary: 'Dans votre bibliothèque :', candidates: 'Dans votre bibliothèque, l’une de ces références :',
			everywhere: 'Dans toute la bibliothèque', folders: 'Dossiers', tags: 'Marqueurs', search: 'Chercher dans votre bibliothèque', noMatch: 'Aucune référence ne correspond.', emptyLib: 'Choisissez d’abord un fichier de bibliothèque (ci-dessus).',
			page: 'Page ou passage (facultatif)', citeHere: 'Citer au curseur', restyle: 'Écrire les citations actives dans ce style', listHere: 'Insérer une bibliographie active au curseur',
			checkStyle: 'Vérifier dans ce style',
			restyled: 'Citations actives écrites en {s} : {n}.', left: 'Laissées telles quelles :', noLive: 'Ce document n’a pas encore de citations actives.',
			typedNote: 'Les citations tapées sont corrigées par les corrections de la vérification, dans le style choisi.',
			listByHand: 'La bibliographie a des lignes modifiées à la main depuis qu’elle a été écrite ({n} ; « {t} »). Elle est laissée telle quelle.', listOver: 'Réécrire la bibliographie (ces modifications disparaissent)',
			notLive: 'Inséré comme texte, pas comme citation Zotero active : Word n’a pas permis au complément de créer un champ ici.',
			docsText: 'Inséré comme texte : Google Docs ne garde pas de champs, la citation n’est donc pas active. Vérifiez de nouveau pour la numéroter et l’ajouter à la liste.',
			summary: '{c} citations, {e} entrées dans la liste', styleSeen: 'Écrit en {s}', styleGuess: 'Semble être {s}', noList: 'Aucune liste de références trouvée.',
			failed: 'Le document n’a pas pu être lu ou modifié : {m}',
			publish: 'Citer les versions publiées', publishNote: 'Chaque citation active d’une telle prépublication pointe alors vers la version publiée ; ses pages et ses mots sont gardés. Un article n’est jamais ramené à sa prépublication.'
		},
		ja: {
			searchStyles: 'スタイルを検索: 雑誌、分野、名前', lately: '最近使ったもの', added: '追加したもの', addStyle: '.csl ファイルからスタイルを追加', noStyle: 'この言葉を含むスタイルはありません。.csl ファイルから追加してください。', language: '言語', ownLanguage: 'スタイルの言語', back: '戻る',
			styleKinds: { 'Name and year': '著者名と年', 'By number': '番号', 'In footnotes': '脚注', 'Name and page': '著者名とページ', 'By label': 'ラベル', 'Other': 'その他' },
			withOthers: 'ほかの文献と一緒に…', together: 'まとめて一つの引用に', before: '前の言葉', after: '後の言葉', place: '番号', noNames: '著者名を省く', takeOut: '外す', addMore: '下でほかの文献を探し、「ほかの文献と一緒に…」を押してください。',
			places: { page: 'ページ', chapter: '章', section: '節', paragraph: '段落', figure: '図', table: '表', note: '注', volume: '巻', line: '行', verse: '詩行', timestamp: '時間', 'sub-verbo': '見出し語' },
			moveNotes: 'このスタイルと文書では引用の位置が異なります(脚注と本文)。アドインでは移動できません。eureferences アプリで文書を開くと移動できます。',
			noteText: 'このスタイルは脚注に書きます。Word がここでの脚注作成を許さなかったため、引用は本文に入りました。',
			check: '確認', cite: '引用', style: 'スタイル', asWritten: '文書のまま',
			library: 'ライブラリ', noLibrary: 'ライブラリが選ばれていません。文書は自身のリストだけで確認されます。',
			chooseLibrary: 'ライブラリのファイルを選ぶ', forget: '忘れる', works: '{n} 件',
			libraryHint: 'CSL JSON、BibTeX、RIS のファイル。Zotero からは「ファイル」「ライブラリをエクスポート」「CSL JSON」。ウェブページ上のアドインはこのコンピューターの Zotero に届かないため、エクスポートを使います。',
			notKept: 'このライブラリはここに保存できませんでした(大きすぎるか、ブラウザーがこのパネルに何も保存しません)。次回もう一度選んでください。',
			checkNow: '文書を確認', checking: '文書を読んでいます…',
			nothing: '問題はありません。', found: '見つかったこと', fixes: '修正の提案', noFixes: '提案する修正はありません。',
			go: '移動', accept: '適用', copy: 'コピー', copied: 'コピーしました', done: '完了', notFound: '文書の中に見つかりません。もう一度確認してください。',
			several: '複数の段落にまたがっています。コピーして手で入れてください。', inLibrary: 'ライブラリにあります:', candidates: 'ライブラリの候補:',
			everywhere: 'ライブラリ全体', folders: 'フォルダー', tags: 'タグ', search: 'ライブラリを検索', noMatch: '一致する文献はありません。', emptyLib: '先にライブラリのファイルを選んでください(上)。',
			page: 'ページなど(任意)', citeHere: 'カーソル位置に引用', restyle: 'ライブ引用をこのスタイルで書き直す', listHere: 'カーソル位置にライブ参考文献リストを入れる',
			checkStyle: 'このスタイルで確認',
			restyled: '{s} で書いたライブ引用: {n} 件。', left: 'そのままにしたもの:', noLive: 'この文書にはまだライブ引用がありません。',
			typedNote: '入力された引用は、選んだスタイルでの確認の修正で直されます。',
			listByHand: '参考文献リストには、書かれた後に手で変更された行があります({n} 行、「{t}」)。そのままにしました。', listOver: 'リストを書き直す(その変更は消えます)',
			notLive: 'テキストとして入れました。ライブの Zotero 引用ではありません。Word がここでのフィールド作成を許しませんでした。',
			docsText: 'テキストとして入れました。Google ドキュメントにはフィールドがないため、ライブ引用ではありません。番号付けとリストへの追加はもう一度確認してください。',
			summary: '引用 {c} 件、リスト {e} 件', styleSeen: '{s} で書かれています', styleGuess: '{s} のようです', noList: '参考文献リストが見つかりません。',
			failed: '文書を読み書きできませんでした: {m}',
			publish: '出版された版を引用する', publishNote: 'そのプレプリントのライブ引用を、ページや前後の語句はそのままに、出版された版へ向けます。論文をプレプリントに戻すことはありません。'
		},
		de: {
			searchStyles: 'Stile durchsuchen: Zeitschrift, Fach, Name', lately: 'Zuletzt benutzt', added: 'Von Ihnen hinzugefügt', addStyle: 'Stil aus einer .csl-Datei hinzufügen', noStyle: 'Kein Stil hier enthält diese Wörter. Fügen Sie ihn aus seiner .csl-Datei hinzu.', language: 'Sprache', ownLanguage: 'die des Stils', back: 'Zurück',
			styleKinds: { 'Name and year': 'Name und Jahr', 'By number': 'Nach Nummer', 'In footnotes': 'In Fußnoten', 'Name and page': 'Name und Seite', 'By label': 'Nach Kürzel', 'Other': 'Andere' },
			withOthers: 'Zusammen mit anderen…', together: 'Ein Zitat aus', before: 'Wörter davor', after: 'Wörter danach', place: 'Welche', noNames: 'Ohne die Namen', takeOut: 'Entfernen', addMore: 'Suchen Sie unten weitere Werke und wählen Sie „Zusammen mit anderen…“.',
			places: { page: 'Seite', chapter: 'Kapitel', section: 'Abschnitt', paragraph: 'Absatz', figure: 'Abbildung', table: 'Tabelle', note: 'Anmerkung', volume: 'Band', line: 'Zeile', verse: 'Vers', timestamp: 'Zeit', 'sub-verbo': 'unter dem Wort' },
			moveNotes: 'Dieser Stil und dieses Dokument setzen Zitate an verschiedene Stellen: in Fußnoten oder in den Text. Ein Add-in kann sie nicht verschieben. Die eureferences-App kann es: Öffnen Sie das Dokument dort.',
			noteText: 'Dieser Stil schreibt Fußnoten. Word hat dem Add-in hier keine erlaubt, darum steht das Zitat im Text.',
			check: 'Prüfen', cite: 'Zitieren', style: 'Stil', asWritten: 'Wie im Dokument',
			library: 'Bibliothek', noLibrary: 'Keine Bibliothek gewählt: Das Dokument wird nur gegen sein eigenes Verzeichnis geprüft.',
			chooseLibrary: 'Bibliotheksdatei wählen', forget: 'Vergessen', works: '{n} Werke',
			libraryHint: 'Eine CSL-JSON-, BibTeX- oder RIS-Datei. Aus Zotero: Datei, Bibliothek exportieren, CSL JSON. Ein Add-in auf einer Webseite erreicht das Zotero auf Ihrem Computer nicht, darum der Export.',
			notKept: 'Diese Bibliothek konnte hier nicht behalten werden (zu groß, oder der Browser behält für diesen Bereich nichts): Wählen Sie sie beim nächsten Mal erneut.',
			checkNow: 'Dokument prüfen', checking: 'Dokument wird gelesen…',
			nothing: 'Nichts zu melden.', found: 'Gefunden', fixes: 'Vorgeschlagene Korrekturen', noFixes: 'Keine Korrekturen vorzuschlagen.',
			go: 'Hingehen', accept: 'Übernehmen', copy: 'Kopieren', copied: 'Kopiert', done: 'Erledigt', notFound: 'Nicht mehr im Dokument gefunden. Erneut prüfen.',
			several: 'Dies reicht über mehrere Absätze: kopieren und von Hand einfügen.', inLibrary: 'In Ihrer Bibliothek:', candidates: 'In Ihrer Bibliothek, eines davon:',
			everywhere: 'In der ganzen Bibliothek', folders: 'Ordner', tags: 'Schlagwörter', search: 'Bibliothek durchsuchen', noMatch: 'Kein Werk passt.', emptyLib: 'Wählen Sie zuerst eine Bibliotheksdatei (oben).',
			page: 'Seite oder Stelle (optional)', citeHere: 'An der Einfügemarke zitieren', restyle: 'Die aktiven Zitate in diesem Stil schreiben', listHere: 'Ein aktives Literaturverzeichnis an der Einfügemarke einfügen',
			checkStyle: 'In diesem Stil prüfen',
			restyled: 'Aktive Zitate in {s} geschrieben: {n}.', left: 'Unverändert gelassen:', noLive: 'Dieses Dokument hat noch keine aktiven Zitate.',
			typedNote: 'Getippte Zitate werden durch die Korrekturen der Prüfung im gewählten Stil richtiggestellt.',
			listByHand: 'Das Literaturverzeichnis hat Zeilen, die seit dem Schreiben von Hand geändert wurden ({n}; „{t}“). Es bleibt, wie es ist.', listOver: 'Das Verzeichnis neu schreiben (diese Änderungen gehen verloren)',
			notLive: 'Als Text eingefügt, nicht als aktives Zotero-Zitat: Word hat dem Add-in hier kein Feld erlaubt.',
			docsText: 'Als Text eingefügt: Google Docs kennt keine Felder, das Zitat ist also nicht aktiv. Erneut prüfen, um es zu nummerieren und ins Verzeichnis aufzunehmen.',
			summary: '{c} Zitate, {e} Einträge im Verzeichnis', styleSeen: 'Geschrieben in {s}', styleGuess: 'Sieht aus wie {s}', noList: 'Kein Literaturverzeichnis gefunden.',
			failed: 'Das Dokument konnte nicht gelesen oder geändert werden: {m}',
			publish: 'Die veröffentlichten Fassungen zitieren', publishNote: 'Jedes aktive Zitat eines solchen Preprints zeigt dann auf die veröffentlichte Fassung; Seiten und Worte bleiben. Ein Artikel wird nie zu seinem Preprint zurückgeführt.'
		}
	};
	var LANG = String((H.lang && H.lang()) || navigator.language || 'en').slice(0, 2).toLowerCase();
	var T = Object.assign({}, WORDS.en, WORDS[LANG] || {});
	T.kinds = WORDS.en.kinds;
	function fill(s, v) { return s.replace(/\{(\w)\}/g, function (_, k) { return v[k]; }); }

	/* the names this pane kept a chosen style under before 2026-12-20 */
	var OLD = { APA7: 'apa', HARVARD: 'harvard-cite-them-right', CHICAGO: 'chicago-author-date', MLA: 'modern-language-association', VANCOUVER: 'nlm-citation-sequence', IEEE: 'ieee' };

	/* ── What is kept: this pane's own browser storage, nothing else ── */
	var KEEP = 'eureferences.addin.';
	var LIMIT = 4000000;   // letters; browsers keep about 5 MB per site
	function store() { try { return window.localStorage; } catch (e) { return null; } }
	function kept(k, d) { var s = store(); try { var v = s && s.getItem(KEEP + k); return v === null || v === undefined ? d : JSON.parse(v); } catch (e) { return d; } }
	function keep(k, v) { var s = store(); try { if (!s) return false; if (v === null) s.removeItem(KEEP + k); else s.setItem(KEEP + k, JSON.stringify(v)); return true; } catch (e) { return false; } }

	var state = { tab: 'check', style: kept('style', ''), lang: kept('language', ''), recent: kept('recent', []), picked: [], choosing: false, sq: '', styleNote: '', guessed: '', results: null, q: '', where: '', page: '', lib: null, libNote: '', doc: '' };

	function ask(req) { req.csl = true; req.lang = state.lang; return JSON.parse(R.ask(JSON.stringify(req))); }

	/* ── Styles: those the add-on carries (styles.js) and the .csl files the person added, kept with the library ── */
	var all = null;
	function styles() { if (!all) { var a = ask({ op: 'styles', max: 500 }); all = { list: a.styles, languages: a.languages || [] }; } return all; }
	function takeStyle(id) {
		state.style = id; keep('style', id);
		if (id) { state.recent = [id].concat(state.recent.filter(function (x) { return x !== id; })).slice(0, 8); keep('recent', state.recent); }
	}
	function addStyle(name, text, remember) {
		var a = JSON.parse(R.addStyle(name, text)); all = null;
		if (a.ok && remember) { var k = kept('added', {}); k[a.id] = { name: name, text: text }; if (!keep('added', k)) state.styleNote = T.notKept; }
		return a;
	}

	function useLibrary(name, text, remember) {
		var a = JSON.parse(R.useLibrary(name, text));
		if (!a.ok) { state.libNote = a.error; return a; }
		state.lib = { name: name, works: a.works }; state.libNote = '';
		if (remember) {
			if (text.length > LIMIT || !keep('library', { name: name, text: text })) { keep('library', null); state.libNote = T.notKept; }
		}
		return a;
	}
	function forgetLibrary() { R.forgetLibrary(); keep('library', null); state.lib = null; state.libNote = ''; }

	/* ── Places: the stretch the rules name, as the host can search for it ──
	   The rules give a stretch with as much of its paragraph around it (pre, post) as makes it unique in the text.
	   Hosts search for text and count what they find, so a place is handed over as the text and which of its
	   occurrences it is (counted from the start, one after another, as a search finds them); a stretch longer than a
	   host can search for at once (Word: 255 letters) as its head and its tail. */
	var MAXFIND = 240;
	function occurrence(doc, needle, at) {
		var n = 0, i = doc.indexOf(needle);
		while (i >= 0 && i < at) { n++; i = doc.indexOf(needle, i + needle.length); }
		return i === at ? n : -1;
	}
	function spot(doc, at) {
		if (!at) return null;
		var whole = at.pre + at.text + at.post;
		var w = doc.indexOf(whole);
		if (w < 0 || doc.indexOf(whole, w + 1) >= 0) return null;
		var start = w + at.pre.length, text = at.text;
		function part(t, p) { var k = occurrence(doc, t, p); return k < 0 ? null : { text: t, index: k }; }
		var parts = text.length <= MAXFIND ? [part(text, start)]
			: [part(text.slice(0, MAXFIND), start), part(text.slice(text.length - MAXFIND), start + text.length - MAXFIND)];
		return parts.every(Boolean) ? { parts: parts, start: start, length: text.length } : null;
	}

	/* ── The pane ── */
	var root = null;
	function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }
	function button(text, act, cls) { var b = el('button', 'eu-btn' + (cls ? ' ' + cls : ''), text); b.type = 'button'; b.addEventListener('click', act); return b; }
	function copy(text, b) {
		var done = function () { if (b) { var was = b.textContent; b.textContent = T.copied; setTimeout(function () { b.textContent = was; }, 1200); } };
		if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(text).then(done, function () { fallbackCopy(text); done(); });
		else { fallbackCopy(text); done(); }
	}
	function fallbackCopy(text) {
		var t = el('textarea'); t.value = text; document.body.appendChild(t); t.select();
		try { document.execCommand('copy'); } catch (e) { /* nothing more to try */ }
		t.remove();
	}
	function say(where, text, cls) { var p = el('p', 'eu-note' + (cls ? ' ' + cls : ''), text); where.appendChild(p); return p; }
	function htmlLine(html) { var d = el('div', 'eu-entry'); d.innerHTML = html; return d; }   // made by the rules, every text escaped there
	function label(id) { var s = styles().list.filter(function (x) { return x.id === id; })[0]; return s ? s.label : id; }
	function chosenStyle() { return state.style || state.guessed || 'apa'; }
	function failed(e) { return fill(T.failed, { m: (e && e.message) || String(e) }); }

	function build() {
		root = document.getElementById('eu-pane');
		root.innerHTML = '';
		var lib = el('section', 'eu-lib'); root.appendChild(lib);
		var tabs = el('div', 'eu-tabs'); tabs.setAttribute('role', 'tablist');
		[['check', T.check], ['cite', T.cite], ['style', T.style]].forEach(function (t) {
			var b = el('button', 'eu-tab', t[1]); b.type = 'button'; b.dataset.tab = t[0]; b.setAttribute('role', 'tab');
			b.addEventListener('click', function () { state.tab = t[0]; state.choosing = false; draw(); });
			tabs.appendChild(b);
		});
		root.appendChild(tabs);
		var opts = el('div', 'eu-opts');
		var sl = el('div', 'eu-row'); sl.appendChild(el('span', '', T.style));
		var sb = button('', function () { state.choosing = !state.choosing; state.sq = ''; draw(); }, 'eu-style'); sl.appendChild(sb); opts.appendChild(sl);
		root.appendChild(opts);
		root.appendChild(el('div', 'eu-body'));
	}

	function drawLibrary() {
		var box = root.querySelector('.eu-lib'); box.innerHTML = '';
		var row = el('div', 'eu-row');
		var file = el('input'); file.type = 'file'; file.accept = '.json,.bib,.bibtex,.ris,.txt,application/json'; file.className = 'eu-file'; file.hidden = true;
		file.addEventListener('change', function () {
			var f = file.files && file.files[0]; if (!f) return;
			var rd = new FileReader();
			rd.onload = function () { useLibrary(f.name, String(rd.result), true); state.results = null; drawLibrary(); draw(); };
			rd.onerror = function () { state.libNote = failed(rd.error); drawLibrary(); };
			rd.readAsText(f);
		});
		if (state.lib) {
			row.appendChild(el('span', 'eu-libname', T.library + ': ' + state.lib.name + ' (' + fill(T.works, { n: state.lib.works }) + ')'));
			row.appendChild(button(T.chooseLibrary, function () { file.click(); }));
			row.appendChild(button(T.forget, function () { forgetLibrary(); state.results = null; drawLibrary(); draw(); }));
		} else {
			row.appendChild(button(T.chooseLibrary, function () { file.click(); }, 'main'));
		}
		box.appendChild(row); box.appendChild(file);
		if (state.libNote) say(box, state.libNote, 'bad');
		if (!state.lib) { say(box, T.noLibrary); say(box, T.libraryHint, 'quiet'); }
	}

	function draw() {
		root.querySelectorAll('.eu-tab').forEach(function (b) { var on = b.dataset.tab === state.tab; b.classList.toggle('on', on); b.setAttribute('aria-selected', on ? 'true' : 'false'); });
		root.querySelector('.eu-style').textContent = state.style ? label(state.style) : state.guessed ? T.asWritten + ' (' + label(state.guessed) + ')' : T.asWritten;
		var body = root.querySelector('.eu-body'); body.innerHTML = '';
		if (state.choosing) drawStyles(body); else if (state.tab === 'check') drawCheck(body); else if (state.tab === 'cite') drawCite(body); else drawStyle(body);
	}

	/* ── Choosing a style: by words, or what was used lately, then by kind ── */
	function drawStyles(body) {
		var q = el('input', 'eu-sq'); q.type = 'search'; q.placeholder = T.searchStyles; q.setAttribute('aria-label', T.searchStyles); q.value = state.sq; body.appendChild(q);
		var list = el('div', 'eu-list'); body.appendChild(list);
		function pick(id) { takeStyle(id); state.choosing = false; state.results = null; draw(); }
		function row(s) { var b = button(s.label, function () { pick(s.id); }, 'eu-pick' + (state.style === s.id ? ' on' : '')); b.dataset.style = s.id; list.appendChild(b); }
		function run() {
			list.innerHTML = '';
			if (state.sq.trim()) {
				var a = ask({ op: 'styles', q: state.sq, recent: state.recent, max: 80 });
				if (!a.styles.length) say(list, T.noStyle);
				a.styles.forEach(row); return;
			}
			row({ id: '', label: T.asWritten });
			var left = styles().list.slice(), late = state.recent.map(function (id) { return left.filter(function (s) { return s.id === id; })[0]; }).filter(Boolean).slice(0, 5);
			function group(name, of) { if (!of.length) return; list.appendChild(el('h3', '', name)); of.forEach(row); left = left.filter(function (s) { return of.indexOf(s) < 0; }); }
			group(T.lately, late); group(T.added, left.filter(function (s) { return s.own; }));
			['Name and year', 'In footnotes', 'By number', 'Name and page', 'By label', 'Other'].forEach(function (k) { group(T.styleKinds[k], left.filter(function (s) { return s.kind === k; })); });
		}
		q.addEventListener('input', function () { state.sq = q.value; run(); });
		run();
		var file = el('input', 'eu-cslfile'); file.type = 'file'; file.accept = '.csl,application/vnd.citationstyles.style+xml'; file.hidden = true;
		file.addEventListener('change', function () {
			var f = file.files && file.files[0]; if (!f) return;
			var rd = new FileReader();
			rd.onload = function () { state.styleNote = ''; var a = addStyle(f.name, String(rd.result), true); if (a.ok) pick(a.id); else { state.styleNote = a.error; draw(); } };
			rd.onerror = function () { state.styleNote = failed(rd.error); draw(); };
			rd.readAsText(f);
		});
		var r = el('div', 'eu-row'); r.appendChild(button(T.addStyle, function () { file.click(); })); body.appendChild(r); body.appendChild(file);
		if (state.styleNote) say(body, state.styleNote, 'bad');
		var lr = el('label', 'eu-row'); lr.appendChild(el('span', '', T.language));
		var ls = el('select', 'eu-language'); var o = el('option', '', T.ownLanguage); o.value = ''; ls.appendChild(o);
		var first = ['en-US', 'en-GB', 'fr-FR', 'ja-JP', 'de-DE'], names = null;
		try { names = new Intl.DisplayNames([LANG], { type: 'language' }); } catch (e) { /* the codes then */ }
		var l = styles().languages; first.filter(function (x) { return l.indexOf(x) >= 0; }).concat(l.filter(function (x) { return first.indexOf(x) < 0; })).forEach(function (x) { var p = el('option', '', names ? names.of(x) : x); p.value = x; ls.appendChild(p); });
		ls.value = state.lang; ls.addEventListener('change', function () { state.lang = ls.value; keep('language', ls.value); });
		lr.appendChild(ls); body.appendChild(lr);
	}

	/* ── Check ── */
	function runCheck(body, style) {
		var note = say(body, T.checking);
		return Promise.resolve().then(function () { return H.read(); }).then(function (d) {
			state.doc = d.text;
			var a = ask({ op: 'check', text: d.text, codes: d.codes || [], shown: d.shown || [], style: style === undefined ? state.style : style });
			if (!a.ok) throw new Error(a.error);
			state.results = a; if (a.guessed) state.guessed = a.style;
			draw();
		}).catch(function (e) { note.textContent = failed(e); note.classList.add('bad'); });
	}
	function drawCheck(body) {
		var row = el('div', 'eu-row'); row.appendChild(button(T.checkNow, function () { body.innerHTML = ''; drawCheck(body); runCheck(body); }, 'main')); body.appendChild(row);
		var a = state.results;
		if (!a) return;
		(a.notes || []).forEach(function (n) { say(body, n, 'bad'); });
		say(body, fill(T.summary, { c: a.citations, e: a.entries }) + '. ' + fill(a.guessed ? T.styleGuess : T.styleSeen, { s: a.styleLabel }) + '.' + (a.listFound ? '' : ' ' + T.noList));
		body.appendChild(el('h3', '', T.found));
		if (!a.findings.length) say(body, T.nothing);
		a.findings.forEach(function (f) {
			var it = el('div', 'eu-item');
			it.appendChild(el('div', 'eu-kind', T.kinds[f.kind] || f.kind));
			it.appendChild(el('div', 'eu-why', f.message));
			if (f.work) { it.appendChild(el('div', 'eu-why', T.inLibrary + (f.note ? ' (' + f.note + ')' : ''))); it.appendChild(htmlLine(f.work.html)); }
			if (f.candidates) { it.appendChild(el('div', 'eu-why', T.candidates)); f.candidates.forEach(function (c) { it.appendChild(htmlLine(c.html)); }); }
			var r = el('div', 'eu-row');
			if (f.at) r.appendChild(button(T.go, function (e) { goTo(f.at, e.target); }));
			if (f.work) r.appendChild(button(T.copy, function (e) { copy(f.work.line, e.target); }));
			it.appendChild(r);
			body.appendChild(it);
		});
		// live citations of preprints the library knows the published version of: changed only when this is pressed
		if (H.live && a.preprintCitations > 0) {
			var pr = el('div', 'eu-row'), pout = el('div');
			pr.appendChild(button(T.publish, function (e) {
				var b = e.target; b.disabled = true; pout.innerHTML = '';
				Promise.resolve().then(function () { return H.read(); }).then(function (d) {
					var x = ask({ op: 'publish', codes: d.codes || [], at: d.at || [], now: d.now || [], listCode: d.listCode || '', listNow: d.listNow || '', style: chosenStyle(), form: 'field' });
					if (!x.ok) throw new Error(x.error);
					return Promise.resolve(H.restyle(x, {})).then(function () { say(pout, x.said); state.results = null; });
				}).catch(function (err) { b.disabled = false; say(pout, failed(err), 'bad'); });
			}));
			body.appendChild(pr); say(body, T.publishNote, 'quiet'); body.appendChild(pout);
		}
		body.appendChild(el('h3', '', T.fixes));
		if (!a.corrections.length) say(body, T.noFixes);
		a.corrections.forEach(function (c) {
			var it = el('div', 'eu-item' + (c.applied ? ' eu-done' : ''));
			it.appendChild(el('div', 'eu-why', c.reason));
			if (c.old) it.appendChild(el('div', 'eu-old', c.old));
			it.appendChild(htmlLine(c.html));
			var r = el('div', 'eu-row');
			if (c.applied) r.appendChild(el('span', 'eu-why', T.done));
			else if (c.whole) {
				r.appendChild(button(T.go, function (e) { goTo(c.at, e.target); }));
				r.appendChild(button(T.accept, function (e) { accept(c, e.target, it); }, 'main'));
			} else r.appendChild(el('span', 'eu-why', T.several));
			r.appendChild(button(T.copy, function (e) { copy(c.new, e.target); }));
			it.appendChild(r);
			body.appendChild(it);
		});
	}
	function notFound(b) { if (b) { b.textContent = T.notFound; b.disabled = true; } }
	function goTo(at, b) {
		var s = spot(state.doc, at);
		if (!s) { notFound(b); return Promise.resolve(false); }
		return Promise.resolve().then(function () { return H.select(s); }).then(function (ok) { if (!ok) notFound(b); return ok; }, function (e) { if (b) b.textContent = failed(e); return false; });
	}
	function accept(c, b, it) {
		var s = spot(state.doc, c.at);
		if (!s) { notFound(b); return Promise.resolve(false); }
		b.disabled = true;
		return Promise.resolve().then(function () { return H.replace(s, c.runs); }).then(function (ok) {
			if (!ok) { notFound(b); return false; }
			// the text as it now stands, so that the next correction is found where it now is
			state.doc = state.doc.slice(0, s.start) + c.new + state.doc.slice(s.start + s.length);
			c.applied = true; it.classList.add('eu-done'); b.textContent = T.done;
			return true;
		}, function (e) { b.disabled = false; b.textContent = failed(e); return false; });
	}

	/* ── Cite ── */
	var searchTimer = null;
	/* the library's folders and tags, to search one of them only; nothing at all when it has none */
	function places() {
		var a = ask({ op: 'places' });
		if (!a.ok || !(a.folders.length + a.tags.length)) { state.where = ''; return null; }
		var s = el('select', 'eu-where'); s.setAttribute('aria-label', T.everywhere);
		function add(to, value, text) { var o = el('option', '', text); o.value = value; to.appendChild(o); }
		add(s, '', T.everywhere);
		[[T.folders, a.folders.map(function (f) { return ['f:' + f.id, '\u2003'.repeat(f.depth) + f.name]; })], [T.tags, a.tags.map(function (t) { return ['t:' + t, t]; })]].forEach(function (g) {
			if (!g[1].length) return;
			var og = el('optgroup'); og.label = g[0]; g[1].forEach(function (x) { add(og, x[0], x[1]); }); s.appendChild(og);
		});
		s.value = state.where; if (s.value !== state.where) { state.where = ''; s.value = ''; }
		return s;
	}
	function drawCite(body) {
		var q = el('input'); q.type = 'search'; q.placeholder = T.search; q.setAttribute('aria-label', T.search); q.value = state.q; q.className = 'eu-q';
		var page = el('input'); page.type = 'text'; page.placeholder = T.page; page.setAttribute('aria-label', T.page); page.value = state.page; page.className = 'eu-page';
		var basket = el('div'); body.appendChild(basket); drawPicked(basket);
		var where = places(); body.appendChild(q); if (where) body.appendChild(where); body.appendChild(page);
		var list = el('div', 'eu-list'); body.appendChild(list);
		function run() {
			var a = ask({ op: 'search', q: state.q, folder: state.where.slice(0, 2) === 'f:' ? state.where.slice(2) : '', tag: state.where.slice(0, 2) === 't:' ? state.where.slice(2) : '', style: chosenStyle(), max: 40 });
			list.innerHTML = '';
			if (!a.ok) { say(list, a.error, 'bad'); return; }
			if (!a.total) { say(list, T.emptyLib); return; }
			if (!a.works.length) say(list, T.noMatch);
			a.works.forEach(function (w) {
				var it = el('div', 'eu-item');
				it.appendChild(htmlLine(w.html));
				var r = el('div', 'eu-row');
				r.appendChild(button(T.citeHere, function (e) { citeAtCursor([{ id: w.id, place: state.page }], e.target, it); }, 'main'));
				r.appendChild(button(T.withOthers, function () { state.picked.push({ id: w.id, name: w.cite, label: 'page', place: state.page, prefix: '', suffix: '', suppress: false }); state.page = ''; draw(); body.scrollTop = 0; }));
				r.appendChild(button(T.copy, function (e) { copy(w.line, e.target); }));
				it.appendChild(r);
				list.appendChild(it);
			});
		}
		if (where) where.addEventListener('change', function () { state.where = where.value; run(); });
		q.addEventListener('input', function () { state.q = q.value; clearTimeout(searchTimer); searchTimer = setTimeout(run, 150); });
		page.addEventListener('input', function () { state.page = page.value; });
		run();
	}
	/* several works in one citation, each with its place, words around it, its names left out */
	function drawPicked(box) {
		if (!state.picked.length) return;
		box.appendChild(el('h3', '', T.together));
		state.picked.forEach(function (p, k) {
			var it = el('div', 'eu-item eu-picked'); it.appendChild(el('div', 'eu-kind', p.name));
			var r = el('div', 'eu-row'), l = el('select'); Object.keys(T.places).forEach(function (x) { var o = el('option', '', T.places[x]); o.value = x; l.appendChild(o); });
			l.value = p.label; l.addEventListener('change', function () { p.label = l.value; }); r.appendChild(l);
			function field(key, words) { var i = el('input', 'eu-p-' + key); i.type = 'text'; i.placeholder = words; i.setAttribute('aria-label', words); i.value = p[key]; i.addEventListener('input', function () { p[key] = i.value; }); return i; }
			r.appendChild(field('place', T.place)); it.appendChild(r);
			var r2 = el('div', 'eu-row'); r2.appendChild(field('prefix', T.before)); r2.appendChild(field('suffix', T.after)); it.appendChild(r2);
			var r3 = el('div', 'eu-row'), c = el('label'), t = el('input'); t.type = 'checkbox'; t.checked = p.suppress; t.addEventListener('change', function () { p.suppress = t.checked; }); c.appendChild(t); c.appendChild(el('span', '', ' ' + T.noNames)); r3.appendChild(c);
			r3.appendChild(button(T.takeOut, function () { state.picked.splice(k, 1); draw(); })); it.appendChild(r3);
			box.appendChild(it);
		});
		var go = el('div', 'eu-row'); go.appendChild(button(T.citeHere, function (e) { citeAtCursor(state.picked, e.target, go).then(function (ok) { if (ok) { state.picked = []; } }); }, 'main eu-together')); box.appendChild(go);
		say(box, T.addMore, 'quiet');
	}
	function citeAtCursor(cites, b, it) {
		b.disabled = true;
		return Promise.resolve().then(function () { return H.read(); }).then(function (d) {
			var a = ask({ op: 'cite', cites: cites, style: chosenStyle(), codes: d.codes || [], note: (d.at || []).reduce(function (m, x) { return Math.max(m, x); }, 0) + 1, form: 'field' });
			if (!a.ok) throw new Error(a.error);
			return Promise.resolve(H.cite(a)).then(function (r) {
				b.textContent = T.done;
				if (H.live && a.note && !r.note) say(it, T.noteText);
				if (!r.live) say(it, H.live ? T.notLive : T.docsText);
				else if (H.live) return settle(chosenStyle(), false).then(function (s) { ((s && s.said) || []).forEach(function (l) { say(it, l); }); sayList(it, s); });
			}).then(function () { return true; });
		}).catch(function (e) { b.disabled = false; b.textContent = failed(e); return false; });
	}

	/* After a live citation goes in, or when asked: every live citation and the live list written in [style]. Only
	   when something reads differently are the fields written (numbers move, a year letter is needed). */
	function settle(style, always, listOver) {
		return Promise.resolve().then(function () { return H.read(); }).then(function (d) {
			if (!(d.codes || []).length) return { none: true };
			var a = ask({ op: 'restyle', codes: d.codes, at: d.at || [], now: d.now || [], listCode: d.listCode || '', listNow: d.listNow || '', listOver: !!listOver, style: style, form: 'field' });
			if (!a.ok) throw new Error(a.error);
			if (always && (d.at || []).some(function (n) { return (n > 0) !== a.note; })) throw new Error(T.moveNotes);
			if (!always && a.changed === 0) return Promise.resolve(H.restyle(a, { listOnly: true })).then(function () { return a; });
			return Promise.resolve(H.restyle(a, {})).then(function () { return a; });
		});
	}

	/* A line of the live list that a person changed is theirs: said, with the one button that writes the list again */
	function sayList(out, a) {
		if (!a || !a.list || !a.list.keep) return;
		var l = a.list.byHand || [];
		say(out, fill(T.listByHand, { n: l.length, t: String(l[0] || '').slice(0, 70) }));
		out.appendChild(button(T.listOver, function (e) {
			var b = e.target; b.disabled = true;
			settle(chosenStyle(), false, true).then(function () { b.textContent = T.done; }).catch(function (err) { b.disabled = false; say(out, failed(err), 'bad'); });
		}));
	}

	/* ── Style ── */
	function drawStyle(body) {
		var out = el('div');
		var row = el('div', 'eu-row');
		if (H.live) {
			row.appendChild(button(T.restyle, function (e) {
				var b = e.target; b.disabled = true; out.innerHTML = '';
				settle(chosenStyle(), true).then(function (a) {
					b.disabled = false;
					if (a.none) { say(out, T.noLive); return; }
					say(out, fill(T.restyled, { s: a.styleLabel, n: a.fields.length - a.left.length }));
					(a.said || []).forEach(function (l) { say(out, l); });
					if (a.left.length) { say(out, T.left); a.left.forEach(function (l) { say(out, l); }); }
					sayList(out, a);
					state.results = null;
				}).catch(function (err) { b.disabled = false; say(out, failed(err), 'bad'); });
			}, 'main'));
		}
		row.appendChild(button(T.checkStyle, function () {
			if (!state.style) takeStyle(chosenStyle());
			state.tab = 'check'; draw(); runCheck(root.querySelector('.eu-body'), state.style);
		}, H.live ? '' : 'main'));
		if (H.live) row.appendChild(button(T.listHere, function (e) {
			var b = e.target; b.disabled = true;
			Promise.resolve().then(function () { return H.read(); }).then(function (d) {
				// the live list is written from the live citations, as Zotero writes it
				if (!(d.codes || []).length) throw new Error(T.noLive);
				var a = ask({ op: 'restyle', codes: d.codes, at: d.at || [], now: d.now || [], listCode: d.listCode || '', listNow: d.listNow || '', style: chosenStyle(), form: 'field' });
				if (!a.ok) throw new Error(a.error);
				return Promise.resolve(H.insertList(a)).then(function (r) { b.textContent = T.done; if (!r.live) say(out, T.notLive); });
			}).catch(function (err) { b.disabled = false; say(out, failed(err), 'bad'); });
		}));
		body.appendChild(row);
		say(body, T.typedNote, 'quiet');
		body.appendChild(out);
	}

	function start() {
		if (OLD[state.style]) takeStyle(OLD[state.style]);
		var mine = kept('added', {}); Object.keys(mine).forEach(function (id) { addStyle(mine[id].name, mine[id].text, false); });
		if (state.style && !styles().list.some(function (s) { return s.id === state.style; })) state.style = '';
		var lib = kept('library', null);
		if (lib && lib.name && typeof lib.text === 'string') useLibrary(lib.name, lib.text, false);
		build(); drawLibrary(); draw();
	}
	/* for the checks in eureferences/addins/tests: the same functions the pane uses */
	window.euPane = { start: start, spot: spot, occurrence: occurrence, state: state, useLibrary: useLibrary, settle: settle, choose: function (id) { takeStyle(id); state.results = null; draw(); } };
	if (H.ready) H.ready(start); else start();
})();
