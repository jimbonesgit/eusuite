/* eureferences for Word: what the pane (pane.js) asks of the document, through Word's JavaScript API
 * (docs/EUREFERENCES.md "The add-ons"). Word on the web, Windows and Mac alike; nothing here is Word-on-the-web only.
 *
 *   read      the body's paragraphs (one line each, empty ones left out) and Zotero's citation fields' codes
 *             (body.fields, WordApi 1.4; an older Word gives no codes and the citations read as typed text)
 *   select    a search for the place's text, the occurrence the pane names (Word searches 255 letters at most: a
 *             longer stretch is its head and its tail, the range between them)
 *   replace   the place's text replaced run by run, italics as the rules mark them (one undo step in Word per run)
 *   cite      Zotero's own field (ADDIN ZOTERO_ITEM CSL_CITATION {…}) where Word lets an add-in insert a field
 *             (insertField, WordApi 1.5); else the citation's text, and the pane says it is not live
 *   restyle   the citation fields' codes and shown text rewritten, the live list (ADDIN ZOTERO_BIBL) written anew
 * Nothing leaves the pane: no address is asked anything but the add-in's own pages and Microsoft's Office.js.
 */
(function () {
	'use strict';
	function supports(v) { try { return Office.context.requirements.isSetSupported('WordApi', v); } catch (e) { return false; } }
	var ITEM = /^\s*ADDIN\s+ZOTERO_ITEM\b/, BIBL = /^\s*ADDIN\s+ZOTERO_BIBL\b/;
	// Word's search reads ^ as the start of a special character (^p, ^t): a ^ meant as itself is written ^^
	function searchable(t) { return t.replace(/\^/g, '^^'); }
	function bare(code) { return String(code).trim().replace(/^ADDIN\s+/, ''); }

	function fieldsOf(ctx) {
		if (!supports('1.4')) return null;
		var f = ctx.document.body.fields; f.load('items/code,items/result/text'); return f;
	}

	/* Zotero's citation fields in the footnotes (WordApi 1.5), each note with its number; [] where Word gives none */
	function noteFields(ctx) {
		if (!supports('1.5') || !ctx.document.body.footnotes) return Promise.resolve([]);
		var notes = ctx.document.body.footnotes; notes.load('items');
		return ctx.sync().then(function () {
			var l = notes.items.map(function (n) { var f = n.body.fields; f.load('items/code,items/result/text'); return f; });
			return ctx.sync().then(function () { return l.map(function (f, k) { return { number: k + 1, fields: f.items.filter(function (x) { return ITEM.test(String(x.code || '')); }) }; }); });
		}).catch(function () { return []; });
	}
	/* [runs] of a citation at a range, each with its look; what this Word has no look for is left plain */
	function write(range, runs) {
		var cur = null;
		runs.filter(function (x) { return x.t; }).forEach(function (x, k) {
			cur = k === 0 ? range.insertText(x.t, 'Replace') : cur.insertText(x.t, 'End');   // inside what stands there already, so inside the field
			cur.font.italic = !!x.i; cur.font.bold = !!x.b; cur.font.superscript = x.v === 1; cur.font.subscript = x.v === -1; if (x.u) cur.font.underline = 'Single';
		});
		return cur;
	}

	function read() {
		return Word.run(function (ctx) {
			var paras = ctx.document.body.paragraphs; paras.load('items/text');
			var fields = fieldsOf(ctx);
			return ctx.sync().then(function () { return noteFields(ctx); }).then(function (notes) {
				var text = paras.items.map(function (p) { return p.text; }).filter(function (t) { return t.trim() !== ''; }).join('\n');
				var items = fields ? fields.items.filter(function (f) { return ITEM.test(String(f.code || '').trim()); }) : [];
				var at = items.map(function () { return 0; });
				notes.forEach(function (n) { n.fields.forEach(function (f) { items.push(f); at.push(n.number); }); });
				/* now: what each citation reads as at this moment. What a person typed in one is theirs, and no restyle writes over it */
				/* listCode, listNow: the live list's own code and what it reads as now. A line a person changed in it is asked about before the list is written again */
				var bibl = fields ? fields.items.filter(function (f) { return BIBL.test(String(f.code || '')); })[0] : null, listNow = '';
				if (bibl) { try { listNow = String(bibl.result.text || ''); } catch (e) { listNow = ''; } }
				return { text: text, codes: items.map(function (f) { return String(f.code).trim(); }), at: at, now: items.map(function (f) { try { return String(f.result.text || ''); } catch (e) { return ''; } }), shown: [], listCode: bibl ? String(bibl.code).trim() : '', listNow: listNow };
			});
		});
	}

	function rangeOf(ctx, spot) {
		var found = spot.parts.map(function (p) { var r = ctx.document.body.search(searchable(p.text), { matchCase: true }); r.load('items'); return r; });
		return ctx.sync().then(function () {
			var rs = found.map(function (r, k) { return r.items[spot.parts[k].index]; });
			if (rs.some(function (r) { return !r; })) return null;
			return rs.length === 1 ? rs[0] : rs[0].expandTo(rs[1]);
		});
	}

	function select(spot) {
		return Word.run(function (ctx) {
			return rangeOf(ctx, spot).then(function (r) {
				if (!r) return false;
				r.select();
				return ctx.sync().then(function () { return true; });
			});
		});
	}

	function replace(spot, runs) {
		return Word.run(function (ctx) {
			return rangeOf(ctx, spot).then(function (r) {
				if (!r) return false;
				var parts = runs.filter(function (x) { return x.t; });
				if (!parts.length) r.insertText('', 'Replace');
				var cur = null;
				parts.forEach(function (x, k) {
					cur = k === 0 ? r.insertText(x.t, 'Replace') : cur.insertText(x.t, 'After');
					cur.font.italic = !!x.i;
				});
				if (cur) cur.select('End');
				return ctx.sync().then(function () { return true; });
			});
		});
	}

	/* A field of Zotero's at the selection, its shown text [shown] ([html]: the rules' HTML, for a list). True when
	   Word made it; false (and nothing left behind) when it would not. */
	function insertLive(code, runs, html) {
		if (!supports('1.5') || typeof Word.FieldType === 'undefined') return Promise.resolve(false);
		return Word.run(function (ctx) { return liveAt(ctx, ctx.document.getSelection(), code, runs, html); }).catch(function () { return false; });
	}
	function liveAt(ctx, sel, code, runs, html) {
		var f = sel.insertField('Replace', Word.FieldType.addin || 'Addin', bare(code), false);
		f.load('code');
		return ctx.sync().then(function () {
			if (html) f.result.insertHtml(html, 'Replace'); else write(f.result, runs);
			return ctx.sync().then(function () { return true; }, function () { f.delete(); return ctx.sync().then(function () { return false; }); });
		});
	}

	/* A note style's citation: a footnote at the cursor with the field in it, or its text where no field can be made
	   there; null when Word makes no footnote here (the citation then goes into the text). */
	function citeInNote(a) {
		if (!supports('1.5')) return Promise.resolve(null);
		return Word.run(function (ctx) {
			var sel = ctx.document.getSelection(); if (!sel.insertFootnote) return null;
			var n = sel.insertFootnote(''); n.load();
			return ctx.sync().then(function () {
				return Promise.resolve().then(function () { return liveAt(ctx, n.body.getRange('End'), a.code, a.runs, null); }).catch(function () { return false; }).then(function (live) {
					if (live) return { live: true, note: true };
					write(n.body.getRange('End'), a.runs);
					return ctx.sync().then(function () { return { live: false, note: true }; });
				});
			});
		}).catch(function () { return null; });
	}

	function cite(a) {
		return (a.note ? citeInNote(a) : Promise.resolve(null)).then(function (made) { return made || citeInText(a); });
	}
	function citeInText(a) {
		return insertLive(a.code, a.runs, null).then(function (live) {
			if (live) return { live: true };
			return Word.run(function (ctx) {
				var r = write(ctx.document.getSelection(), a.runs);
				r.select('End');
				return ctx.sync().then(function () { return { live: false }; });
			});
		});
	}

	function restyle(a, opts) {
		if (!supports('1.4')) return Promise.resolve({ written: 0 });
		return Word.run(function (ctx) {
			var fields = fieldsOf(ctx);
			return ctx.sync().then(function () { return noteFields(ctx); }).then(function (notes) {
				var items = fields.items.filter(function (f) { return ITEM.test(String(f.code || '')); });
				notes.forEach(function (n) { items = items.concat(n.fields); });
				var written = 0;
				if (!opts.listOnly) items.forEach(function (f, k) {
					var n = a.fields[k];
					if (!n || n.same) return;
					f.code = n.code;
					write(f.result, n.runs);
					written++;
				});
				/* (a.list.keep: a line of the list was changed by hand, and the person has not said to write over it) */
				if (!a.list.keep) fields.items.filter(function (f) { return BIBL.test(String(f.code || '')); }).forEach(function (f) { if (a.list.code) f.code = a.list.code; f.result.insertHtml(a.list.html, 'Replace'); });
				return ctx.sync().then(function () { return { written: written }; });
			});
		});
	}

	function insertList(a) {
		return insertLive(a.list.code, null, a.list.html).then(function (live) {
			if (live) return { live: true };
			return Word.run(function (ctx) {
				ctx.document.getSelection().insertHtml(a.list.html, 'Replace');
				return ctx.sync().then(function () { return { live: false }; });
			});
		});
	}

	window.euHost = {
		live: true,
		lang: function () { try { return Office.context.displayLanguage; } catch (e) { return ''; } },
		ready: function (go) { Office.onReady(function () { go(); }); },
		read: read, select: select, replace: replace, cite: cite, restyle: restyle, insertList: insertList
	};
})();
