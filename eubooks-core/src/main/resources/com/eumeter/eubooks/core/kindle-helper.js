/*
 * eubooks: every book's Kindle highlights and notes, saved in ONE file.
 *
 * Run it on your own Kindle notebook page (read.amazon.com/notebook, or your
 * country's read.amazon.… page), signed in as you usually are: as a bookmark
 * whose address is this code, or pasted into the browser's console.
 *
 * What it does, and all it does:
 *   - reads the list of your books on the left of the page (title, author, ASIN);
 *   - for each book, asks the page's own address for that book's notes, the way
 *     the page does when you click the book, following its "next page" mark to
 *     the end; it waits a second between requests so it never hurries Amazon;
 *   - shows how far it is ("12 of 87 books") in a small box on the page;
 *   - at the end, your browser downloads one file, kindle-notebook-<date>.html,
 *     holding every book: title, author, ASIN, and per highlight its colour,
 *     location or page, its words and your note. Open it in a browser to read
 *     it; give it to eubooks to put each highlight into your own copy.
 *
 * It only reads. It changes nothing on the page or in your account, sends
 * nothing anywhere (its only requests are the page's own, to the page's own
 * address), and uses no code from anyone else. Written for eubooks
 * (docs/EUBOOKS.md, "All books at once"). Only block comments and explicit
 * semicolons: it must still run when a browser joins it into one line.
 */
(function () {
  'use strict';

  /* Amazon's names for the parts of the notebook page, all in one place: as open-source
     readers of the page use them (docs/EUBOOKS.md, "All books at once"). */
  var PAGE = {
    path: '/notebook',
    book: '.kp-notebook-library-each-book',
    bookTitle: 'h2.kp-notebook-searchable',
    bookAuthor: 'p.kp-notebook-searchable',
    annotations: '#kp-notebook-annotations',
    row: '.a-row.a-spacing-base',
    highlightHeader: '#annotationHighlightHeader',
    noteHeader: '#annotationNoteHeader',
    location: '#kp-annotation-location',
    highlight: '#highlight',
    note: '#note',
    colourClass: 'kp-notebook-highlight-',
    nextToken: '.kp-notebook-annotations-next-page-start',
    limitState: '.kp-notebook-content-limit-state'
  };
  var WAIT_MS = 1000;
  var MAX_PAGES = 1000;
  var BOX = 'eubooks-kindle-helper';
  var FORMAT = 'eubooks-kindle-notebook 1';

  if (document.getElementById(BOX)) { return; }

  var books = Array.prototype.slice.call(document.querySelectorAll(PAGE.book)).map(function (el) {
    var t = el.querySelector(PAGE.bookTitle), a = el.querySelector(PAGE.bookAuthor);
    return {
      asin: (el.id || '').trim(),
      title: t ? clean(t.textContent) : '',
      author: a ? clean(a.textContent).replace(/^(by|von|de|di|par|door|por)\s*:\s*/i, '') : '',
      entries: [],
      failed: ''
    };
  }).filter(function (b) { return b.asin !== ''; });

  if (books.length === 0) {
    window.alert('eubooks: this is not your Kindle notebook page, or it shows no books. Open read.amazon.com/notebook, signed in, and run this again there.');
    return;
  }

  var stopped = false;
  var box = document.createElement('div');
  box.id = BOX;
  box.setAttribute('style', 'position:fixed;z-index:2147483647;right:16px;bottom:16px;max-width:360px;padding:14px 16px;' +
    'background:#0D0A08;color:#EFE7DC;border:1px solid #F2A33A;border-radius:12px;font:14px/1.45 system-ui,sans-serif;' +
    'box-shadow:0 4px 18px rgba(0,0,0,.45);user-select:text');
  var line = document.createElement('div');
  var button = document.createElement('button');
  button.setAttribute('style', 'margin-top:10px;padding:6px 12px;border-radius:16px;border:0;background:#3A2E22;color:#F2A33A;font:inherit;cursor:pointer');
  button.textContent = 'Stop and save what is read';
  button.onclick = function () { stopped = true; button.disabled = true; say('Stopping after this request…'); };
  box.appendChild(line);
  box.appendChild(button);
  document.body.appendChild(box);

  function say(s) { line.textContent = 'eubooks: ' + s; }
  function clean(s) { return (s || '').replace(/ /g, ' ').replace(/[ \t\r\n]+/g, ' ').trim(); }
  function wait(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }

  var asked = 0;
  function read(url) {
    var pause = asked++ === 0 ? Promise.resolve() : wait(WAIT_MS);
    return pause.then(function () {
      return fetch(url, { credentials: 'same-origin' });
    }).then(function (res) {
      if (!res.ok) { throw new Error('the page answered ' + res.status); }
      return res.text();
    }).then(function (html) {
      return new DOMParser().parseFromString(html, 'text/html');
    });
  }

  function pageUrl(asin, token, state) {
    return PAGE.path + '?asin=' + encodeURIComponent(asin) + '&token=' + encodeURIComponent(token || '') +
      '&contentLimitState=' + encodeURIComponent(state || '');
  }

  function value(doc, sel) { var el = doc.querySelector(sel); return el ? (el.value || el.getAttribute('value') || '').trim() : ''; }

  function entriesOf(doc) {
    var root = doc.querySelector(PAGE.annotations) || doc;
    var rows = Array.prototype.slice.call(root.querySelectorAll(PAGE.row)).filter(function (r) {
      return r.querySelector(PAGE.highlightHeader + ',' + PAGE.noteHeader);
    });
    rows = rows.filter(function (r) { return !rows.some(function (o) { return o !== r && o.contains(r); }); });
    var out = [];
    rows.forEach(function (r) {
      var hl = r.querySelector(PAGE.highlight), nt = r.querySelector(PAGE.note);
      var words = hl ? clean(hl.textContent) : '', note = nt ? clean(nt.textContent) : '';
      if (words === '' && note === '') { return; }
      var hh = r.querySelector(PAGE.highlightHeader), nh = r.querySelector(PAGE.noteHeader);
      var header = clean((words !== '' && hh ? hh : (nh || hh)).textContent);
      var loc = r.querySelector(PAGE.location);
      var location = loc ? (loc.value || loc.getAttribute('value') || '').replace(/[^0-9]/g, '') : '';
      var where = header.split('|')[1] || '';
      if (location === '' && /locat|posici|emplacement|position|位置/i.test(where)) { location = where.replace(/[^0-9]/g, ''); }
      var page = '';
      var pm = /(?:page|seite|página|pagina|ページ|頁|页|страница)\s*:?\s*([0-9]+|[ivxlcdm]+)/i.exec(where);
      if (pm) { page = pm[1]; }
      var colour = '';
      var painted = r.querySelector('[class*="' + PAGE.colourClass + '"]');
      if (painted) {
        painted.className.split(/\s+/).forEach(function (c) {
          if (c.indexOf(PAGE.colourClass) === 0) { colour = c.substring(PAGE.colourClass.length).toLowerCase(); }
        });
      }
      if (colour === '' && words !== '') { colour = (header.split(/\s+/)[0] || '').toLowerCase(); }
      out.push({ kind: words !== '' ? 'highlight' : 'note', colour: words !== '' ? colour : '', location: location, page: page,
        words: words !== '' ? words : note, note: words !== '' ? note : '' });
    });
    return out;
  }

  function readBook(b) {
    var token = '', state = '', pages = 0, seen = {};
    function next() {
      return read(pageUrl(b.asin, token, state)).then(function (doc) {
        if (!doc.querySelector(PAGE.annotations) && !doc.querySelector(PAGE.nextToken)) {
          throw new Error('the page did not send this book’s notes (signed out?)');
        }
        b.entries = b.entries.concat(entriesOf(doc));
        token = value(doc, PAGE.nextToken);
        state = value(doc, PAGE.limitState);
        pages++;
        if (token !== '' && stopped) { b.failed = 'stopped before its end'; }
        if (token === '' || seen[token] || pages >= MAX_PAGES || stopped) { return; }
        seen[token] = true;
        return next();
      });
    }
    return next().catch(function (e) { b.failed = String(e && e.message || e); });
  }

  function esc(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }

  function today() {
    var d = new Date();
    function two(n) { return (n < 10 ? '0' : '') + n; }
    return d.getFullYear() + '-' + two(d.getMonth() + 1) + '-' + two(d.getDate());
  }

  function file(done) {
    var hs = 0, ns = 0;
    var parts = [];
    done.forEach(function (b) {
      var es = b.entries.map(function (e) {
        if (e.kind === 'highlight') { hs++; } if (e.kind === 'note' || e.note !== '') { ns++; }
        var label = [e.kind === 'highlight' ? (e.colour ? e.colour + ' highlight' : 'highlight') : 'note',
          e.page ? 'page ' + e.page : '', e.location ? 'location ' + e.location : ''].filter(Boolean).join(' · ');
        return '<div class="eubooks-entry" data-kind="' + e.kind + '" data-colour="' + esc(e.colour) + '" data-location="' + esc(e.location) +
          '" data-page="' + esc(e.page) + '">\n<p class="eubooks-where">' + esc(label) + '</p>\n<p class="eubooks-words">' + esc(e.words) + '</p>' +
          (e.note !== '' ? '\n<p class="eubooks-note">' + esc(e.note) + '</p>' : '') + '\n</div>';
      });
      parts.push('<section class="eubooks-book" data-asin="' + esc(b.asin) + '"' + (b.failed ? ' data-failed="' + esc(b.failed) + '"' : '') + '>\n' +
        '<h2 class="eubooks-title">' + esc(b.title) + '</h2>\n<p class="eubooks-author">' + esc(b.author) + '</p>\n' +
        (b.failed ? '<p class="eubooks-failed">Not read: ' + esc(b.failed) + '</p>\n' : '') + es.join('\n') + '\n</section>');
    });
    var head = '<!DOCTYPE html>\n<html><head><meta charset="utf-8">\n<meta name="generator" content="' + FORMAT + '">\n' +
      '<title>Kindle notes and highlights, ' + today() + '</title>\n<style>body{font:16px/1.5 system-ui,sans-serif;max-width:46em;margin:2em auto;padding:0 1em}' +
      '.eubooks-where,.eubooks-author{color:#666;font-size:.85em;margin:.2em 0}.eubooks-note{font-style:italic}.eubooks-entry{margin:1em 0}</style>\n</head><body>\n' +
      '<h1>Kindle notes and highlights</h1>\n<p class="eubooks-about">' + done.length + ' books, ' + hs + ' highlights, ' + ns + ' notes, read from ' +
      esc(window.location.hostname) + ' on ' + today() + '. eubooks puts each highlight into your own copy of the book.</p>\n';
    return { html: head + parts.join('\n') + '\n</body></html>\n', highlights: hs, notes: ns };
  }

  function save(done) {
    var out = file(done);
    var name = 'kindle-notebook-' + today() + '.html';
    var url = URL.createObjectURL(new Blob([out.html], { type: 'text/html;charset=utf-8' }));
    var a = document.createElement('a');
    a.href = url; a.download = name; a.style.display = 'none';
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(function () { URL.revokeObjectURL(url); }, 60000);
    var failed = done.filter(function (b) { return b.failed; }).length;
    say('saved ' + name + ': ' + done.length + ' books, ' + out.highlights + ' highlights, ' + out.notes + ' notes' +
      (failed ? ' (' + failed + ' could not be read: run it again later for those)' : '') +
      '. Put the file in eubooks’ From Kindle folder, or share it to eubooks.');
    button.disabled = false;
    button.textContent = 'Close';
    button.onclick = function () { box.remove(); };
  }

  var i = 0;
  function each() {
    if (i >= books.length || stopped) { return Promise.resolve(); }
    var b = books[i];
    say('reading ' + (i + 1) + ' of ' + books.length + ' books: ' + (b.title || b.asin));
    return readBook(b).then(function () { i++; return each(); });
  }
  say('found ' + books.length + ' books. Reading their notes, one a second…');
  each().then(function () { save(books.slice(0, i)); });
})();
