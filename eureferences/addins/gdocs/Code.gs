/**
 * eureferences for Google Docs (docs/EUREFERENCES.md "The add-ons"): the Extensions menu entry, the sidebar, and what
 * the sidebar asks of the open document. Every rule runs in the sidebar (eureferences' own rules, compiled to
 * JavaScript and inlined in Sidebar.html); this file only reads the text, finds a place, writes what the person
 * accepted, and puts a citation in at the cursor.
 *
 * Its one access is to the document it is opened in (documents.currentonly), and the sidebar
 * (script.container.ui): appsscript.json names exactly those. It asks no other service and keeps nothing.
 *
 * Google Docs keeps no fields: a citation goes in as text. Zotero's own Docs plugin keeps its citations as links to
 * https://www.zotero.org/google-docs/… with its data in the document's named ranges; those links' text is handed to
 * the rules as live citations ("shown"), so the check never proposes to rewrite them by hand, and they are never
 * written here.
 *
 * @OnlyCurrentDoc
 */

var ZOTERO_LINK = 'https://www.zotero.org/google-docs/';

function onOpen(e) {
  DocumentApp.getUi().createAddonMenu().addItem('Open eureferences', 'showSidebar').addToUi();
}

function onInstall(e) {
  onOpen(e);
}

function showSidebar() {
  DocumentApp.getUi().showSidebar(HtmlService.createHtmlOutputFromFile('Sidebar').setTitle('eureferences'));
}

/** Every paragraph of the body (list items and table cells' paragraphs too), in the document's order. */
function euParagraphs_() {
  return DocumentApp.getActiveDocument().getBody().getParagraphs();
}

/** The text, one paragraph a line with empty ones left out, and the text of Zotero's citations (its links). */
function euRead() {
  var lines = [], shown = [];
  euParagraphs_().forEach(function (p) {
    var t = p.getText();
    if (t.trim() === '') return;
    lines.push(t);
    var text = p.editAsText(), starts = text.getTextAttributeIndices();
    for (var k = 0; k < starts.length; k++) {
      var url = text.getLinkUrl(starts[k]);
      if (url && url.indexOf(ZOTERO_LINK) === 0) {
        var end = k + 1 < starts.length ? starts[k + 1] : t.length;
        var s = t.substring(starts[k], end);
        if (s.trim() && shown.indexOf(s) < 0) shown.push(s);
      }
    }
  });
  return { text: lines.join('\n'), codes: [], shown: shown };
}

/** A pattern (RE2, as findText reads it) for [s] as it is. */
function euPattern_(s) {
  return s.replace(/[\\^$.|?*+()[\]{}]/g, '\\$&');
}

/** The [index]-th occurrence of [text] in the body, counted one after another as a search finds them. */
function euFind_(text, index) {
  var body = DocumentApp.getActiveDocument().getBody();
  var pattern = euPattern_(text), r = body.findText(pattern), n = 0;
  while (r) {
    var el = r.getElement().asText();
    var same = el.getText().substring(r.getStartOffset(), r.getEndOffsetInclusive() + 1) === text;
    if (same) { if (n === index) return r; n++; }
    r = body.findText(pattern, r);
  }
  return null;
}

/** Where an element stands in the document, as the child indices from the body down: one element, one path. */
function euPath_(el) {
  var path = [];
  for (var e = el, up = e.getParent(); up; e = up, up = e.getParent()) path.unshift(up.getChildIndex(e));
  return path.join('/');
}

/** The place the sidebar names (spot.parts: its text, or its head and its tail) as one text element and offsets. */
function euLocate_(spot) {
  var found = spot.parts.map(function (p) { return euFind_(p.text, p.index); });
  if (found.some(function (r) { return !r; })) return null;
  var first = found[0], last = found[found.length - 1];
  var el = first.getElement().asText();
  if (found.length > 1 && (euPath_(last.getElement()) !== euPath_(first.getElement()) || last.getEndOffsetInclusive() < first.getStartOffset())) return null;
  return { el: el, start: first.getStartOffset(), end: last.getEndOffsetInclusive() };
}

function euSelect(spot) {
  var at = euLocate_(spot);
  if (!at) return false;
  var doc = DocumentApp.getActiveDocument();
  doc.setSelection(doc.newRange().addElement(at.el, at.start, at.end).build());
  return true;
}

/** The place replaced by [runs] ({t, i}: text, italic); a line break in them begins a new paragraph of the same kind. */
function euReplace(spot, runs) {
  var at = euLocate_(spot);
  if (!at) return false;
  var text = at.el, pos = at.start;
  text.deleteText(at.start, at.end);
  var para = text.getParent();
  runs.forEach(function (run) {
    String(run.t).split('\n').forEach(function (part, k) {
      if (k > 0) {
        // what followed the place moves to the new paragraph
        var whole = text.getText(), rest = whole.substring(pos);
        if (rest.length) text.deleteText(pos, whole.length - 1);
        var box = para.getParent(), idx = box.getChildIndex(para);
        var fresh = para.copy();
        fresh.editAsText().setText(rest.length ? rest : ' ');
        para = fresh.getType() === DocumentApp.ElementType.LIST_ITEM ? box.insertListItem(idx + 1, fresh) : box.insertParagraph(idx + 1, fresh);
        text = para.editAsText();
        if (!rest.length) text.setText('');
        pos = 0;
      }
      if (!part) return;
      text.insertText(pos, part);
      text.setItalic(pos, pos + part.length - 1, !!run.i);
      pos += part.length;
    });
  });
  var doc = DocumentApp.getActiveDocument();
  if (pos > 0) doc.setCursor(doc.newPosition(text, pos));
  return true;
}

/** A citation as text at the cursor (Docs keeps no fields). */
function euCite(shown) {
  var doc = DocumentApp.getActiveDocument();
  var cursor = doc.getCursor();
  if (!cursor) throw new Error('Click where the citation goes, without selecting, and cite again.');
  var t = cursor.insertText(shown);
  if (!t) throw new Error('A citation cannot go in at this place.');
  doc.setCursor(doc.newPosition(t, shown.length));
  return { live: false };
}
