/*
 * eubooks: every book's Kindle highlights and notes, saved in ONE file.
 *
 * Run it on your own Kindle notebook page (read.amazon.com/notebook, or your
 * country's page), signed in as you usually are: as a bookmark whose address
 * is this code, or pasted into the browser's console.
 *
 * What it does, and all it does:
 *   - reads the list of your books on the left of the page (title, author, ASIN),
 *     to its end when the page gives the list in parts;
 *   - for each book, asks the page's own address for that book's notes, the way
 *     the page does when you click the book, following its "next page" mark to
 *     the end; it waits a second between requests so it never hurries Amazon,
 *     and longer when Amazon says it is busy;
 *   - shows how far it is ("12 of 87 books") in a small box on the page;
 *   - at the end, your browser downloads one file, kindle-notebook-<date>.html,
 *     holding every book: title, author, ASIN, and per highlight its colour,
 *     location or page, its words and your note; and for each book how many
 *     highlights Kindle says it has, so what the publisher's limit hides is said.
 *     Open it in a browser to read it; eubooks puts each highlight into your
 *     own copy of the book.
 *
 * When Amazon asks you to sign in again half way, it saves what it has read and
 * remembers, in this tab only and until the tab is closed, WHICH books are done
 * (their ASINs, nothing else), so the next run reads only the rest.
 *
 * When the page is not built the way this helper expects, it says so and shows
 * what it saw: counts and the page's own element names, never a title or a word
 * of a book. That can be copied and sent to whoever looks after eubooks.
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
     readers of the page use them (docs/EUBOOKS.md, "What the helper relies on"). Each part
     has its first name and, after it, other ways the same part may be found if a name changed. */
  var PAGE = {
    path: '/notebook',
    libraryList: '?library=list&token=',
    library: ['#kp-notebook-library', '#library'],
    book: ['.kp-notebook-library-each-book', '[data-get-annotations-for-asin]', '#kp-notebook-library [id^="B0"]'],
    bookTitle: ['h2.kp-notebook-searchable', 'h2', '.kp-notebook-searchable'],
    bookAuthor: ['p.kp-notebook-searchable', 'p'],
    libraryNext: ['.kp-notebook-library-next-page-start'],
    annotations: ['#kp-notebook-annotations'],
    row: ['.a-row.a-spacing-base', '#kp-notebook-annotations > div[id]'],
    highlightHeader: ['#annotationHighlightHeader', '[id^="annotationHighlightHeader"]'],
    noteHeader: ['#annotationNoteHeader', '[id^="annotationNoteHeader"]'],
    location: ['#kp-annotation-location', 'input[id^="kp-annotation-location"]'],
    highlight: ['#highlight', '.kp-notebook-highlight span', '[id^="highlight-"] span'],
    note: ['#note', '.kp-notebook-note span:last-child'],
    colourClass: 'kp-notebook-highlight-',
    nextToken: ['.kp-notebook-annotations-next-page-start'],
    limitState: ['.kp-notebook-content-limit-state'],
    saidHighlights: ['#kp-notebook-highlights-count'],
    saidNotes: ['#kp-notebook-notes-count'],
    hidden: ['#kp-notebook-hidden-annotations-summary'],
    signIn: ['form[name="signIn"]', '#ap_email', '#ap_password', 'input[type="password"]']
  };
  var WAIT_MS = 1000;
  var BUSY_MS = [5000, 15000, 45000];
  var MAX_PAGES = 1000;
  var MAX_LIBRARY_PAGES = 400;
  var GIVE_UP_AFTER = 3;
  var BOX = 'eubooks-kindle-helper';
  var FORMAT = 'eubooks-kindle-notebook 2';
  var KEPT = 'eubooks-kindle-done';

  if (document.getElementById(BOX)) { return; }

  /* ── small tools ───────────────────────────────────────────────────────── */

  var fallbacks = {};
  function all(root, names, part) {
    for (var n = 0; n < names.length; n++) {
      var found;
      try { found = root.querySelectorAll(names[n]); } catch (e) { found = []; }
      if (found.length > 0) {
        if (n > 0 && part) { fallbacks[part] = names[n]; }
        return Array.prototype.slice.call(found);
      }
    }
    return [];
  }
  function one(root, names, part) { var l = all(root, names, part); return l.length ? l[0] : null; }
  function clean(s) { return (s || '').replace(/\u00a0/g, ' ').replace(/[ \t\r\n]+/g, ' ').trim(); }
  function wait(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function value(doc, names) { var el = one(doc, names); return el ? (el.value || el.getAttribute('value') || '').trim() : ''; }
  function number(doc, names) {
    var el = one(doc, names);
    if (!el) { return -1; }
    var m = /[0-9][0-9.,\u00a0 ]*/.exec(clean(el.textContent));
    return m ? parseInt(m[0].replace(/[^0-9]/g, ''), 10) : -1;
  }
  function shown(el) {
    for (var e = el; e && e.getAttribute; e = e.parentNode) {
      if (/(^|\s)aok-hidden(\s|$)/.test(e.getAttribute('class') || '')) { return false; }
    }
    return true;
  }
  function esc(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }
  function today() {
    var d = new Date();
    function two(n) { return (n < 10 ? '0' : '') + n; }
    return d.getFullYear() + '-' + two(d.getMonth() + 1) + '-' + two(d.getDate());
  }
  function kept() {
    try {
      var k = JSON.parse(window.sessionStorage.getItem(KEPT) || 'null');
      return k && k.day === today() && k.asins ? k.asins : [];
    } catch (e) { return []; }
  }
  function keep(asins) {
    try {
      if (asins.length) { window.sessionStorage.setItem(KEPT, JSON.stringify({ day: today(), asins: asins })); }
      else { window.sessionStorage.removeItem(KEPT); }
    } catch (e) { }
  }

  /* ── the box on the page ───────────────────────────────────────────────── */

  var box = document.createElement('div');
  box.id = BOX;
  box.setAttribute('style', 'position:fixed;z-index:2147483647;right:16px;bottom:16px;max-width:420px;max-height:80vh;overflow:auto;padding:14px 16px;' +
    'background:#0D0A08;color:#EFE7DC;border:1px solid #F2A33A;border-radius:12px;font:14px/1.45 system-ui,sans-serif;' +
    'box-shadow:0 4px 18px rgba(0,0,0,.45);user-select:text;text-align:left');
  var line = document.createElement('div');
  var more = document.createElement('div');
  more.setAttribute('style', 'margin-top:6px;color:#B5A898;font-size:13px');
  var buttons = document.createElement('div');
  box.appendChild(line);
  box.appendChild(more);
  box.appendChild(buttons);
  document.body.appendChild(box);

  function say(s, under) { line.textContent = 'eubooks: ' + s; more.textContent = under || ''; }
  function button(label, act) {
    var b = document.createElement('button');
    b.setAttribute('style', 'margin:10px 8px 0 0;padding:6px 12px;border-radius:16px;border:0;background:#3A2E22;color:#F2A33A;font:inherit;cursor:pointer');
    b.textContent = label;
    b.onclick = act;
    buttons.appendChild(b);
    return b;
  }
  function noButtons() { while (buttons.firstChild) { buttons.removeChild(buttons.firstChild); } }
  function closeButton() { button('Close', function () { box.remove(); }); }

  /* ── what the helper saw, with no title and no word of any book ────────── */

  var lastAnswer = 'none yet';
  function names(root, what, most) {
    var seen = {}, out = [];
    Array.prototype.slice.call(root.querySelectorAll('*')).forEach(function (el) {
      var list = what === 'id' ? [el.id || ''] : String(el.getAttribute('class') || '').split(/\s+/);
      list.forEach(function (n) {
        if (!/^(kp-|annotation|highlight|note|library)/i.test(n)) { return; }
        n = n.replace(/[A-Z0-9]{10}/g, '(asin)').replace(/[0-9]+/g, 'N').replace(/[^A-Za-z()_:.-]/g, '').substring(0, 60);
        if (!seen[n]) { seen[n] = 0; out.push(n); }
        seen[n]++;
      });
    });
    return out.slice(0, most).map(function (n) { return n + ' x' + seen[n]; }).join(', ') || 'none';
  }
  function shape(doc) {
    var counts = [];
    ['book', 'library', 'libraryNext', 'annotations', 'row', 'highlightHeader', 'noteHeader', 'highlight', 'note', 'nextToken', 'limitState',
      'saidHighlights', 'hidden', 'signIn'].forEach(function (part) {
      counts.push(part + '=' + PAGE[part].map(function (n) { try { return doc.querySelectorAll(n).length; } catch (e) { return '?'; } }).join('/'));
    });
    return counts.join(' ');
  }
  function diagnostic(what, doc) {
    var used = Object.keys(fallbacks).map(function (k) { return k + ' by ' + fallbacks[k]; }).join('; ') || 'none';
    return ['eubooks Kindle helper, format ' + FORMAT + ': what it saw. No title and no word of any book is in this.',
      'what happened: ' + what,
      'page: ' + window.location.hostname + window.location.pathname,
      'on the page, found by each name: ' + shape(document),
      'ids on the page: ' + names(document, 'id', 40),
      'classes on the page: ' + names(document, 'class', 60),
      doc ? 'in the last answer, found by each name: ' + shape(doc) : '',
      doc ? 'ids in the last answer: ' + names(doc, 'id', 40) : '',
      doc ? 'classes in the last answer: ' + names(doc, 'class', 60) : '',
      'last answer: ' + lastAnswer,
      'other names used: ' + used,
      'browser: ' + window.navigator.userAgent].filter(Boolean).join('\n');
  }
  function showDiagnostic(text) {
    var pre = document.createElement('pre');
    pre.className = 'eubooks-saw';
    pre.setAttribute('style', 'white-space:pre-wrap;word-break:break-word;font:11px/1.4 monospace;background:#1A1511;border-radius:8px;padding:8px;margin:10px 0 0;max-height:220px;overflow:auto;user-select:text');
    pre.textContent = text;
    box.insertBefore(pre, buttons);
    var b = button('Copy what I saw', function () {
      var done = function () { b.textContent = 'Copied'; };
      try {
        if (window.navigator.clipboard && window.navigator.clipboard.writeText) { window.navigator.clipboard.writeText(text).then(done, select); }
        else { select(); }
      } catch (e) { select(); }
      function select() {
        var r = document.createRange(); r.selectNodeContents(pre);
        var s = window.getSelection(); s.removeAllRanges(); s.addRange(r);
        try { if (document.execCommand('copy')) { done(); } } catch (e2) { }
      }
    });
  }

  /* ── the list of books ─────────────────────────────────────────────────── */

  function booksIn(doc, into, seen) {
    all(doc, PAGE.book, 'book').forEach(function (el) {
      var asin = (el.id || '').trim();
      if (!/^[A-Z0-9]{10}$/.test(asin)) {
        var m = /[A-Z0-9]{10}/.exec((el.getAttribute('data-get-annotations-for-asin') || '') + ' ' + (el.getAttribute('data-asin') || '') + ' ' + asin);
        asin = m ? m[0] : asin;
      }
      if (asin === '' || seen[asin]) { return; }
      seen[asin] = true;
      var t = one(el, PAGE.bookTitle), a = one(el, PAGE.bookAuthor);
      into.push({
        asin: asin,
        title: t ? clean(t.textContent) : '',
        author: a && a !== t ? clean(a.textContent).replace(/^(by|von|de|di|par|door|por|著者)\s*:\s*/i, '') : '',
        entries: [], failed: '', saidHighlights: -1, saidNotes: -1, hidden: false, read: false
      });
    });
  }

  var stopped = false, signedOut = false, busy = false, strange = 0, strangeDoc = null;
  var asked = 0;

  function ask(url) {
    var pause = asked++ === 0 ? Promise.resolve() : wait(WAIT_MS);
    function go(tries) {
      return fetch(url, { credentials: 'same-origin' }).then(function (res) {
        lastAnswer = 'status ' + res.status + (res.redirected ? ', sent on to ' + String(res.url).replace(/[?#].*$/, '') : '');
        if (res.status === 401 || res.status === 403 || (res.redirected && /signin|\/ap\//i.test(res.url))) { signedOut = true; throw new Error('Amazon asked to sign in again'); }
        if (res.status === 429 || res.status === 503) {
          if (tries < BUSY_MS.length && !stopped) {
            more.textContent = 'Amazon says it is busy. Waiting ' + Math.round(BUSY_MS[tries] / 1000) + ' seconds, then going on.';
            return wait(BUSY_MS[tries]).then(function () { more.textContent = ''; return go(tries + 1); });
          }
          busy = true; throw new Error('Amazon was too busy to answer (' + res.status + ')');
        }
        if (!res.ok) { throw new Error('the page answered ' + res.status); }
        return res.text();
      }, function (e) {
        lastAnswer = 'no answer (' + String(e && e.message || e).substring(0, 80) + ')';
        if (tries < 1 && !stopped) { return wait(BUSY_MS[0]).then(function () { return go(tries + 1); }); }
        throw new Error('no answer came (the connection?)');
      });
    }
    return pause.then(function () { return go(0); }).then(function (html) {
      var doc = new DOMParser().parseFromString(html, 'text/html');
      lastAnswer += ', ' + html.length + ' characters';
      if (!one(doc, PAGE.annotations) && !one(doc, PAGE.book) && one(doc, PAGE.signIn)) { signedOut = true; throw new Error('Amazon asked to sign in again'); }
      return doc;
    });
  }

  /* The list on the left may come in parts: the page then carries a mark for its next part, asked the way the page asks. */
  function wholeList(books, seen) {
    var token = value(document, PAGE.libraryNext), pages = 0, tokens = {};
    function next() {
      if (token === '' || tokens[token] || pages >= MAX_LIBRARY_PAGES || stopped) { return Promise.resolve(); }
      tokens[token] = true; pages++;
      say('reading the list of your books: ' + books.length + ' so far…');
      return ask(PAGE.path + PAGE.libraryList + encodeURIComponent(token)).then(function (doc) {
        var before = books.length;
        booksIn(doc, books, seen);
        token = books.length > before ? value(doc, PAGE.libraryNext) : '';
        return next();
      });
    }
    /* and a list that grows as it is scrolled is scrolled to its end */
    function scroll(round, still) {
      var lib = one(document, PAGE.library);
      if (!lib || round >= 60 || still >= 2 || stopped) { return Promise.resolve(); }
      var before = all(document, PAGE.book).length;
      var el = lib;
      while (el && el !== document.body && el.scrollHeight <= el.clientHeight + 4) { el = el.parentNode; }
      if (!el || el === document.body || !el.scrollTo) { window.scrollTo(0, document.body.scrollHeight); } else { el.scrollTop = el.scrollHeight; }
      return wait(500).then(function () {
        booksIn(document, books, seen);
        return scroll(round + 1, all(document, PAGE.book).length > before ? 0 : still + 1);
      });
    }
    return next().catch(function (e) { listTrouble = String(e && e.message || e); }).then(function () { return signedOut ? null : scroll(0, 0); });
  }
  var listTrouble = '';

  /* ── one book ──────────────────────────────────────────────────────────── */

  function pageUrl(asin, token, state) {
    return PAGE.path + '?asin=' + encodeURIComponent(asin) + '&token=' + encodeURIComponent(token || '') +
      '&contentLimitState=' + encodeURIComponent(state || '');
  }

  function entriesOf(doc) {
    var root = one(doc, PAGE.annotations) || doc;
    var heads = PAGE.highlightHeader.concat(PAGE.noteHeader).join(',');
    var rows = all(root, PAGE.row, 'row').filter(function (r) { return r.querySelector(heads); });
    rows = rows.filter(function (r) { return !rows.some(function (o) { return o !== r && o.contains(r); }); });
    var out = [];
    rows.forEach(function (r) {
      var hl = one(r, PAGE.highlight, 'highlight'), nt = one(r, PAGE.note, 'note');
      var words = hl ? clean(hl.textContent) : '', note = nt ? clean(nt.textContent) : '';
      if (words === '' && note === '') { return; }
      var hh = one(r, PAGE.highlightHeader), nh = one(r, PAGE.noteHeader);
      var head = words !== '' && hh ? hh : (nh || hh);
      var header = head ? clean(head.textContent) : '';
      var loc = one(r, PAGE.location);
      var location = loc ? (loc.value || loc.getAttribute('value') || '').replace(/[^0-9]/g, '') : '';
      var where = header.split('|')[1] || '';
      if (location === '' && /locat|posici|emplacement|position|位置/i.test(where)) { location = where.replace(/[^0-9]/g, ''); }
      var page = '';
      var pm = /(?:page|seite|página|pagina|ページ|頁|页|страница)\s*:?\s*([0-9]+|[ivxlcdm]+)/i.exec(where);
      if (pm) { page = pm[1]; }
      var colour = '';
      var painted = r.querySelector('[class*="' + PAGE.colourClass + '"]');
      if (painted) {
        String(painted.getAttribute('class') || '').split(/\s+/).forEach(function (c) {
          if (c.indexOf(PAGE.colourClass) === 0) { colour = c.substring(PAGE.colourClass.length).toLowerCase(); }
        });
      }
      if (colour === '' && words !== '') { colour = (header.split(/\s+/)[0] || '').toLowerCase(); }
      if (!/^[a-z]{0,12}$/.test(colour)) { colour = ''; }
      out.push({ kind: words !== '' ? 'highlight' : 'note', colour: words !== '' ? colour : '', location: location, page: page,
        words: words !== '' ? words : note, note: words !== '' ? note : '' });
    });
    return { entries: out, rows: rows.length };
  }

  function readBook(b) {
    var token = '', state = '', pages = 0, seen = {};
    function next() {
      return ask(pageUrl(b.asin, token, state)).then(function (doc) {
        var got = entriesOf(doc);
        var known = one(doc, PAGE.annotations) || one(doc, PAGE.nextToken);
        if (!known || (got.rows > 0 && got.entries.length === 0)) {
          strange++; strangeDoc = doc;
          throw new Error(known ? 'its notes are on the page in a way the helper does not know' : 'the page’s answer was not a book’s notes');
        }
        b.entries = b.entries.concat(got.entries);
        var sh = number(doc, PAGE.saidHighlights), sn = number(doc, PAGE.saidNotes);
        if (sh >= 0) { b.saidHighlights = sh; }
        if (sn >= 0) { b.saidNotes = sn; }
        var hid = one(doc, PAGE.hidden);
        if (hid && shown(hid) && clean(hid.textContent) !== '') { b.hidden = true; }
        token = value(doc, PAGE.nextToken);
        state = value(doc, PAGE.limitState);
        pages++;
        if (token !== '' && stopped) { b.failed = 'stopped before its end'; }
        if (token === '' || seen[token] || pages >= MAX_PAGES || stopped) { b.read = b.failed === ''; return; }
        seen[token] = true;
        return next();
      });
    }
    return next().catch(function (e) { b.failed = String(e && e.message || e); });
  }

  /* ── the one file ──────────────────────────────────────────────────────── */

  function limited(b) {
    var got = b.entries.filter(function (e) { return e.kind === 'highlight'; }).length;
    return b.hidden || (b.saidHighlights >= 0 && got < b.saidHighlights);
  }

  function file(done, listed) {
    var hs = 0, ns = 0, parts = [];
    done.forEach(function (b) {
      var got = 0;
      var es = b.entries.map(function (e) {
        if (e.kind === 'highlight') { hs++; got++; } if (e.kind === 'note' || e.note !== '') { ns++; }
        var label = [e.kind === 'highlight' ? (e.colour ? e.colour + ' highlight' : 'highlight') : 'note',
          e.page ? 'page ' + e.page : '', e.location ? 'location ' + e.location : ''].filter(Boolean).join(' · ');
        return '<div class="eubooks-entry" data-kind="' + e.kind + '" data-colour="' + esc(e.colour) + '" data-location="' + esc(e.location) +
          '" data-page="' + esc(e.page) + '">\n<p class="eubooks-where">' + esc(label) + '</p>\n<p class="eubooks-words">' + esc(e.words) + '</p>' +
          (e.note !== '' ? '\n<p class="eubooks-note">' + esc(e.note) + '</p>' : '') + '\n</div>';
      });
      var lim = limited(b);
      parts.push('<section class="eubooks-book" data-asin="' + esc(b.asin) + '"' + (b.failed ? ' data-failed="' + esc(b.failed) + '"' : '') +
        (b.saidHighlights >= 0 ? ' data-said-highlights="' + b.saidHighlights + '"' : '') + (b.saidNotes >= 0 ? ' data-said-notes="' + b.saidNotes + '"' : '') +
        (lim ? ' data-limit="1"' : '') + '>\n' +
        '<h2 class="eubooks-title">' + esc(b.title) + '</h2>\n<p class="eubooks-author">' + esc(b.author) + '</p>\n' +
        (b.failed ? '<p class="eubooks-failed">Not read: ' + esc(b.failed) + '</p>\n' : '') +
        (lim ? '<p class="eubooks-limit">' + (b.saidHighlights >= 0 ? 'Kindle says ' + b.saidHighlights + ' highlights; ' + got + ' came. ' : '') +
          'Some highlights are hidden by the publisher’s limit.</p>\n' : '') + es.join('\n') + '\n</section>');
    });
    var head = '<!DOCTYPE html>\n<html><head><meta charset="utf-8">\n<meta name="generator" content="' + FORMAT + '">\n' +
      '<title>Kindle notes and highlights, ' + today() + '</title>\n<style>body{font:16px/1.5 system-ui,sans-serif;max-width:46em;margin:2em auto;padding:0 1em}' +
      '.eubooks-where,.eubooks-author,.eubooks-limit,.eubooks-failed{color:#666;font-size:.85em;margin:.2em 0}.eubooks-note{font-style:italic}.eubooks-entry{margin:1em 0}</style>\n</head><body>\n' +
      '<h1>Kindle notes and highlights</h1>\n<p class="eubooks-about" data-listed="' + listed + '" data-books="' + done.length + '">' + done.length + ' of ' + listed +
      ' books, ' + hs + ' highlights, ' + ns + ' notes, read from ' +
      esc(window.location.hostname) + ' on ' + today() + '. eubooks puts each highlight into your own copy of the book.</p>\n';
    return { html: head + parts.join('\n') + '\n</body></html>\n', highlights: hs, notes: ns };
  }

  function download(html, name) {
    var url = URL.createObjectURL(new Blob([html], { type: 'text/html;charset=utf-8' }));
    var a = document.createElement('a');
    a.href = url; a.download = name; a.style.display = 'none';
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(function () { URL.revokeObjectURL(url); }, 60000);
  }

  function save(books, skipped) {
    var done = books.filter(function (b) { return b.touched; });
    var out = file(done, books.length);
    var name = 'kindle-notebook-' + today() + '.html';
    var failed = done.filter(function (b) { return b.failed; }).length;
    var lim = done.filter(limited).length;
    var left = books.length - done.length - skipped.length;
    var upTo = done.length + skipped.length;
    noButtons();
    if (done.length === 0 || (out.highlights === 0 && out.notes === 0 && failed === done.length)) {
      say('nothing could be read, so no file was saved.', signedOut ? 'Amazon asked you to sign in again. Sign in, come back to this page, and run the helper again.' :
        busy ? 'Amazon is too busy to answer now. Run the helper again later.' : 'This page is not built the way the helper expects. What it saw is below: copy it and send it to whoever looks after eubooks. No title and no word of a book is in it.');
      if (!signedOut && !busy) { showDiagnostic(diagnostic('no book could be read', strangeDoc)); }
      closeButton();
      return;
    }
    download(out.html, name);
    /* which books are done is remembered in this tab until every book is: the next run reads only the rest */
    var doneAsins = skipped.concat(done.filter(function (b) { return b.read; }).map(function (b) { return b.asin; }));
    keep(left > 0 || failed > 0 ? doneAsins : []);
    say('saved ' + name + ': ' + done.length + ' books, ' + out.highlights + ' highlights, ' + out.notes + ' notes' +
      (failed ? ' (' + failed + ' could not be read: run it again later for those)' : '') + '.',
      (signedOut ? 'Amazon asked you to sign in again after ' + upTo + ' of ' + books.length + ' books. Sign in, come back to this page and run the helper again: it reads only the books still missing, and eubooks puts the files together. ' :
        busy ? 'Amazon was too busy to go on after ' + upTo + ' of ' + books.length + ' books. Run the helper again later: it reads only the books still missing. ' :
        left > 0 ? 'Stopped with ' + left + ' books not read. Run the helper again for those. ' : '') +
      (lim ? lim + (lim === 1 ? ' book has' : ' books have') + ' highlights hidden by the publisher’s limit: Kindle does not give those out. ' : '') +
      (listTrouble ? 'The list of your books may be longer than what was read (' + listTrouble + '). ' : '') +
      'eubooks finds the file by itself while its Bring your Kindle page is open and may look in Downloads; or drop the file on eubooks’ window, or share it to eubooks.');
    button('Save the file again', function () { download(out.html, name); });
    closeButton();
    if (strange > 0 || Object.keys(fallbacks).length > 0) { showDiagnostic(diagnostic(strange > 0 ? strange + ' answers were not as expected' : 'read, by other names than the first', strangeDoc)); }
  }

  /* ── the run ───────────────────────────────────────────────────────────── */

  function run() {
    var books = [], seen = {};
    booksIn(document, books, seen);
    if (books.length === 0) {
      if (one(document, PAGE.signIn)) {
        say('this is Amazon’s sign-in page.', 'Sign in as you usually do. When the page with your notes and highlights shows, run the helper again.');
      } else if (window.location.pathname.indexOf(PAGE.path) !== 0) {
        say('this is not Kindle’s notebook page.', 'Open the page of your notes and highlights (read.amazon.com/notebook, or your country’s), signed in, and run the helper again there.');
      } else {
        say('this page is not what the helper expects: it found no list of books.', 'If you have highlights and see them here, the page has changed. What the helper saw is below: copy it and send it to whoever looks after eubooks. No title and no word of a book is in it.');
        showDiagnostic(diagnostic('no list of books found', null));
      }
      closeButton();
      return;
    }
    var stop = button('Stop and save what is read', function () { stopped = true; stop.disabled = true; more.textContent = 'Stopping after this request…'; });
    say('found ' + books.length + ' books. Reading the list to its end…');
    var before = kept(), skipped = [];
    wholeList(books, seen).then(function () {
      books.forEach(function (b) { if (before.indexOf(b.asin) >= 0) { skipped.push(b.asin); } });
      /* every book was read earlier in this tab: then all are read again, that is what was asked */
      if (skipped.length === books.length) { skipped = []; keep([]); }
      var todo = books.length - skipped.length;
      if (skipped.length) {
        var again = button('Read all again', function () { skipped = []; todo = books.length; keep([]); again.remove(); });
      }
      var n = 0, failedInARow = 0, began = Date.now();
      function nextBook() {
        for (var k = 0; k < books.length; k++) { if (!books[k].touched && skipped.indexOf(books[k].asin) < 0) { return books[k]; } }
        return null;
      }
      function each() {
        var b = nextBook();
        if (!b || stopped || signedOut || busy) { return Promise.resolve(); }
        n++;
        var left = n > 3 ? Math.round((Date.now() - began) / (n - 1) * (todo - n + 1) / 60000) : -1;
        say('reading ' + n + ' of ' + todo + ' books: ' + (b.title || b.asin),
          (skipped.length ? skipped.length + ' were read and saved earlier in this tab. ' : '') + (left > 0 ? 'About ' + left + (left === 1 ? ' minute' : ' minutes') + ' left. ' : left === 0 ? 'Less than a minute left. ' : '') + 'Keep this page open.');
        return readBook(b).then(function () {
          /* a book cut off by a sign-in or by Amazon being busy is not read and not failed: it is for the next run */
          if (signedOut || busy) { b.entries = []; b.failed = ''; return; }
          b.touched = true;
          failedInARow = b.failed ? failedInARow + 1 : 0;
          /* the first books all strange: the page has changed, and asking for hundreds more would only bother Amazon */
          if (failedInARow >= GIVE_UP_AFTER && strange >= GIVE_UP_AFTER && books.every(function (x) { return !x.touched || x.failed; })) { stopped = true; }
          return each();
        });
      }
      return each().then(function () { save(books, skipped); });
    });
  }
  run();
})();
