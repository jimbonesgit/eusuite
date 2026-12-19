/* A stand-in for Google Docs' DocumentApp and google.script.run, for the add-ons' tests only (panes.mjs): Code.gs
 * itself runs in the page against it, its arguments and answers passed through JSON as Apps Script passes them.
 * window.fakeDocs is the document: paragraphs of letters, each with its italics and link. */
(function () {
	'use strict';
	var D = window.fakeDocs = { body: null, selection: null, cursor: null, calls: [] };
	function cells(t, extra) { return Array.from(t).map(function (c) { return Object.assign({ c: c, i: false, link: null }, extra || {}); }); }

	function Text(para) { this.para = para; }
	Text.prototype.getText = function () { return this.para.cells.map(function (x) { return x.c; }).join(''); };
	Text.prototype.getParent = function () { return this.para; };
	Text.prototype.asText = function () { return this; };
	Text.prototype.deleteText = function (s, e) { this.para.cells.splice(s, e - s + 1); return this; };
	Text.prototype.insertText = function (o, t) { this.para.cells.splice.apply(this.para.cells, [o, 0].concat(cells(t))); return this; };
	Text.prototype.setText = function (t) { this.para.cells = cells(t); return this; };
	Text.prototype.setItalic = function (s, e, b) { for (var i = s; i <= e; i++) this.para.cells[i].i = b; return this; };
	Text.prototype.getTextAttributeIndices = function () { var out = [], prev; this.para.cells.forEach(function (x, i) { var k = JSON.stringify([x.i, x.link]); if (k !== prev) out.push(i); prev = k; }); return out; };
	Text.prototype.getLinkUrl = function (o) { return this.para.cells[o] ? this.para.cells[o].link : null; };
	Text.prototype.getChildIndex = function () { throw new Error('a text has no children'); };

	function Para(t, type) { this.cells = typeof t === 'string' ? cells(t) : t; this.type = type || 'PARAGRAPH'; this.text = new Text(this); }
	Para.prototype.getText = function () { return this.text.getText(); };
	Para.prototype.editAsText = function () { return this.text; };
	Para.prototype.getParent = function () { return D.body; };
	Para.prototype.getType = function () { return this.type; };
	Para.prototype.getChildIndex = function (e) { if (e === this.text) return 0; throw new Error('not a child'); };
	Para.prototype.copy = function () { return new Para(this.cells.map(function (x) { return Object.assign({}, x); }), this.type); };

	function Body(paras) { this.paras = paras; }
	Body.prototype.getParagraphs = function () { return this.paras.slice(); };
	Body.prototype.getParent = function () { return null; };
	Body.prototype.getChildIndex = function (p) { var i = this.paras.indexOf(p); if (i < 0) throw new Error('not a child'); return i; };
	Body.prototype.insertParagraph = function (i, p) { if (typeof p === 'string') p = new Para(p); this.paras.splice(i, 0, p); return p; };
	Body.prototype.insertListItem = function (i, p) { p.type = 'LIST_ITEM'; this.paras.splice(i, 0, p); return p; };
	/* findText: the next match of [pattern] after [from], within one paragraph's text */
	Body.prototype.findText = function (pattern, from) {
		var re = new RegExp(pattern, 'g');
		var startPara = from ? this.paras.indexOf(from.el.para) : 0, startAt = from ? from.e + 1 : 0;
		for (var p = startPara; p < this.paras.length; p++) {
			re.lastIndex = p === startPara ? startAt : 0;
			var m = re.exec(this.paras[p].getText());
			if (m && m[0].length) return new Found(this.paras[p].text, m.index, m.index + m[0].length - 1);
		}
		return null;
	};
	function Found(el, s, e) { this.el = el; this.s = s; this.e = e; }
	Found.prototype.getElement = function () { return this.el; };
	Found.prototype.getStartOffset = function () { return this.s; };
	Found.prototype.getEndOffsetInclusive = function () { return this.e; };

	function Position(el, o) { this.el = el; this.o = o; }
	Position.prototype.insertText = function (t) { this.el.insertText(this.o, t); return this.el; };

	var doc = {
		getBody: function () { return D.body; },
		getCursor: function () { return D.cursor; },
		setCursor: function (p) { D.cursor = p; D.selection = null; return doc; },
		newPosition: function (el, o) { return new Position(el, o); },
		setSelection: function (r) { D.selection = r; D.cursor = null; return doc; },
		newRange: function () { var r = { parts: [] }; return { addElement: function (el, s, e) { r.parts.push({ el: el, s: s, e: e }); return this; }, build: function () { return r; } }; }
	};
	window.DocumentApp = { getActiveDocument: function () { return doc; }, ElementType: { LIST_ITEM: 'LIST_ITEM', PARAGRAPH: 'PARAGRAPH' } };

	D.load = function (paras) { D.body = new Body(paras.map(function (p) { return p instanceof Para ? p : new Para(p); })); D.selection = null; D.cursor = null; };
	D.para = function (t, links) { var p = new Para(t); (links || []).forEach(function (l) { for (var i = l.s; i < l.e; i++) p.cells[i].link = l.url; }); return p; };
	D.all = function () { return D.body.paras.map(function (p) { return p.getText(); }).join('\n'); };
	D.cursorAt = function (p, o) { D.cursor = new Position(D.body.paras[p].text, o); };
	D.selected = function () { var r = D.selection && D.selection.parts[0]; return r ? r.el.getText().substring(r.s, r.e + 1) : null; };
	D.italics = function (p) { return D.body.paras[p].cells.map(function (x) { return x.i ? x.c : ''; }).join(''); };

	/* google.script.run: Code.gs's function by name, a turn later, through JSON both ways */
	function runner(ok, bad) {
		return new Proxy({}, {
			get: function (_, name) {
				if (name === 'withSuccessHandler') return function (f) { return runner(f, bad); };
				if (name === 'withFailureHandler') return function (f) { return runner(ok, f); };
				return function () {
					var args = JSON.parse(JSON.stringify(Array.prototype.slice.call(arguments)));
					D.calls.push(name);
					setTimeout(function () {
						try { var out = window[name].apply(null, args); if (ok) ok(out === undefined ? null : JSON.parse(JSON.stringify(out))); }
						catch (e) { if (bad) bad(e); }
					}, 0);
				};
			}
		});
	}
	window.google = { script: { run: runner(null, null) } };
})();
