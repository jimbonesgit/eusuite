// compose_test.py: appended to the throwaway install's eumail.cfg. Opens eumail's composer pane and tries what
// Jim found broken (2026-12-03): the arrow keys in every field, To/Cc/Bcc suggestions, the choice of From.
// Writes <profile>/eumail-test-compose.json.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var out = { errors: [] };
  function save() {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-compose.json");
    var t = new (Services.wm.getMostRecentWindow(null) || globalThis).TextEncoder().encode(JSON.stringify(out));
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream);
    s.init(f, 0x02 | 0x08 | 0x20, 0o644, 0);
    var b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream);
    b.setOutputStream(s); b.writeByteArray(t); s.close();
  }
  function wait(win, ms) { return new Promise(function (r) { win.setTimeout(r, ms); }); }
  async function until(win, fn, tries) {
    for (var i = 0; i < (tries || 60); i++) { try { var v = fn(); if (v) return v; } catch (e) {} await wait(win, 250); }
    return null;
  }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    (async function () {
      try {
        var doc = win.document;
        // the index: every folder, then wait until it has them all
        var { GlodaMsgIndexer } = ChromeUtils.importESModule("resource:///modules/gloda/IndexMsg.sys.mjs");
        var { GlodaIndexer } = ChromeUtils.importESModule("resource:///modules/gloda/GlodaIndexer.sys.mjs");
        var { GlodaDatastore } = ChromeUtils.importESModule("resource:///modules/gloda/GlodaDatastore.sys.mjs");
        for (var f0 of MailServices.accounts.allFolders) { try { f0.updateFolder(null); } catch (e) {} }
        await wait(win, 4000);
        for (var f of MailServices.accounts.allFolders) { try { GlodaMsgIndexer.indexFolder(f, { force: true }); } catch (e) {} }
        var count = function () { var st = GlodaDatastore.syncConnection.createStatement("SELECT count(*) AS n FROM messages WHERE folderID IS NOT NULL AND deleted = 0"); st.executeStep(); var n = st.row.n; st.finalize(); return n; };
        var expected = Services.prefs.getIntPref("eumail.test.count", 0);
        for (var i = 0; i < 240 && (GlodaIndexer.indexing || count() < expected); i++) await wait(win, 500);
        out.indexed = count();

        // one address-book card the person never wrote with
        var dir = MailServices.ab.getDirectory("jsaddrbook://abook.sqlite");
        var card = Cc["@mozilla.org/addressbook/cardproperty;1"].createInstance(Ci.nsIAbCard);
        card.displayName = "Bob Builder"; card.primaryEmail = "bob@book.invalid";
        dir.addCard(card);
        await until(win, function () { return win.eumailCompose; });
        win.focus();
        var p = win.eumailCompose.open({ kind: "new" });
        await wait(win, 800);
        var tip = Cc["@mozilla.org/text-input-processor;1"].createInstance(Ci.nsITextInputProcessor);
        tip.beginInputTransactionForTests(win);
        var KC = { ArrowLeft: 37, ArrowUp: 38, ArrowRight: 39, ArrowDown: 40, Home: 36, End: 35, Enter: 13, Tab: 9, Escape: 27 };
        // what happened to each key at the very end of its trip (after every listener, ours and Thunderbird's)
        var last = {};
        var seen = function (e) { last = { key: e.key, prevented: e.defaultPrevented, target: (e.target && (e.target.className || e.target.localName)) || "" }; };
        win.addEventListener("keydown", seen, { mozSystemGroup: true });
        var press = function (k) {
          var ev = new win.KeyboardEvent("", k.length == 1 ? { key: k } : { key: k, code: k, keyCode: KC[k] });
          tip.keydown(ev); tip.keyup(ev);
          return Object.assign({}, last);
        };
        var type = async function (text) { for (var c of text) press(c); await wait(win, 50); };
        var arrows = async function (input) {
          input.focus(); await wait(win, 100);
          input.value = "abcdef"; input.setSelectionRange(6, 6);
          var r = { focused: doc.activeElement == input };
          r.left = press("ArrowLeft"); r.afterLeft = input.selectionStart;
          press("ArrowLeft"); r.afterLeft2 = input.selectionStart;
          r.right = press("ArrowRight"); r.afterRight = input.selectionStart;
          press("Home"); r.afterHome = input.selectionStart;
          press("End"); r.afterEnd = input.selectionStart;
          input.value = "";
          return r;
        };
        out.keys = {};
        out.keys.to = await arrows(p.toIn);
        p.ccBtn.click(); await wait(win, 100);
        out.keys.cc = await arrows(p.ccIn);
        out.keys.bcc = await arrows(p.bccIn);
        out.keys.subject = await arrows(p.subjectIn);
        // the text: three lines; the caret moved by the arrows (the selection's offset in its line)
        p.editor.focus(); await wait(win, 100);
        p.setText("first line\nsecond line\nthird line");
        var sel = win.getSelection();
        var lines = p.editor.querySelectorAll("div");
        sel.collapse(lines[2].firstChild, 5);
        var where = function () { var n = sel.focusNode; var d = n.nodeType == 3 ? n.parentNode : n; return [[...p.editor.children].indexOf(d), sel.focusOffset]; };
        var ed = { focused: doc.activeElement == p.editor, start: where() };
        var still = function () { return doc.activeElement == p.editor; };
        ed.left = press("ArrowLeft"); ed.afterLeft = where(); ed.focusLeft = still();
        ed.up = press("ArrowUp"); ed.afterUp = where(); ed.focusUp = still();
        ed.right = press("ArrowRight"); ed.afterRight = where();
        ed.down = press("ArrowDown"); ed.afterDown = where();
        press("Home"); ed.afterHome = where();
        press("End"); ed.afterEnd = where(); ed.focusEnd = still();
        tip.keydown(new win.KeyboardEvent("", { key: "Control", code: "ControlLeft", keyCode: 17 }));
        press("Home"); ed.afterCtrlHome = where();
        tip.keyup(new win.KeyboardEvent("", { key: "Control", code: "ControlLeft", keyCode: 17 }));
        // Shift still selects (Gecko's own)
        tip.keydown(new win.KeyboardEvent("", { key: "Shift", code: "ShiftLeft", keyCode: 16 }));
        press("End"); ed.shiftEnd = sel.toString();
        tip.keyup(new win.KeyboardEvent("", { key: "Shift", code: "ShiftLeft", keyCode: 16 }));
        // the keys the format buttons name (Jim 2026-12-13: "ctrl i ctrl b … dont even work"), over that selection
        var ctrl = function (k, shift) {
          tip.keydown(new win.KeyboardEvent("", { key: "Control", code: "ControlLeft", keyCode: 17 }));
          if (shift) tip.keydown(new win.KeyboardEvent("", { key: "Shift", code: "ShiftLeft", keyCode: 16 }));
          var r = press(k);
          if (shift) tip.keyup(new win.KeyboardEvent("", { key: "Shift", code: "ShiftLeft", keyCode: 16 }));
          tip.keyup(new win.KeyboardEvent("", { key: "Control", code: "ControlLeft", keyCode: 17 }));
          return r;
        };
        var state = function (c) { try { return doc.queryCommandState(c); } catch (e) { return String(e); } };
        ed.fmt = {};
        ctrl("b"); ed.fmt.bold = state("bold"); ed.fmt.boldHtml = p.editor.innerHTML.slice(0, 80);
        ctrl("i"); ed.fmt.italic = state("italic");
        ctrl("u"); ed.fmt.underline = state("underline");
        ed.fmt.stillSelected = sel.toString(); ed.fmt.focus = still();
        ctrl("b"); ed.fmt.boldOff = !state("bold");
        ctrl("B"); ed.fmt.capsLock = state("bold"); ctrl("b");
        ctrl("z"); ed.fmt.undo = state("bold");
        ctrl("Z", true); ed.fmt.redo = !state("bold");
        ctrl("i"); ctrl("u");
        ed.fmt.plainAgain = !state("bold") && !state("italic") && !state("underline") && !/<(b|i|u|strong|em)\b/i.test(p.editor.innerHTML);
        ed.fmt.html = p.editor.innerHTML.slice(0, 120);
        // the other keys any text box has: all of it, a word at a time, cut and paste
        ed.keys = {};
        var whole = p.editor.textContent;
        ctrl("a"); ed.keys.all = sel.toString().replace(/\s+/g, "") == whole.replace(/\s+/g, "");
        sel.collapse(p.editor.firstChild.firstChild, 0);
        ctrl("ArrowRight", true); ed.keys.wordSel = sel.toString().trim();
        ctrl("x"); ed.keys.cut = p.editor.firstChild.textContent;
        ctrl("v"); ed.keys.paste = p.editor.firstChild.textContent;
        ctrl("Backspace"); ed.keys.wordBack = p.editor.firstChild.textContent;
        ctrl("z"); ed.keys.undoType = p.editor.firstChild.textContent;
        ctrl("Delete"); ed.keys.wordDel = p.editor.firstChild.textContent;
        ctrl("z"); ed.keys.focus = still();
        ed.keys.end = p.editor.firstChild.textContent;
        // text copied from a web page: Ctrl+V keeps its form, Ctrl+Shift+V pastes the words alone
        try {
          var tr = Cc["@mozilla.org/widget/transferable;1"].createInstance(Ci.nsITransferable); tr.init(null);
          var str = function (v) { var x = Cc["@mozilla.org/supports-string;1"].createInstance(Ci.nsISupportsString); x.data = v; return x; };
          tr.addDataFlavor("text/html"); tr.setTransferData("text/html", str('<b style="color:#000;font-family:Comic Sans MS">PASTED</b>'));
          tr.addDataFlavor("text/plain"); tr.setTransferData("text/plain", str("PASTED"));
          Services.clipboard.setData(tr, null, Services.clipboard.kGlobalClipboard);
          sel.collapse(p.editor.firstChild.firstChild, 0);
          ctrl("v"); ed.keys.richPaste = p.editor.firstChild.innerHTML.slice(0, 160);
          ctrl("z");
          sel.collapse(p.editor.firstChild.firstChild, 0);
          ctrl("V", true); ed.keys.plainPaste = p.editor.firstChild.innerHTML.slice(0, 160);
          ctrl("z"); ed.keys.afterPaste = p.editor.firstChild.textContent;
        } catch (e) { ed.keys.pasteError = String(e); }
        ed.focusAll = still();
        // a long text with empty lines, scrolled to its middle: an arrow with the caret in sight never moves the scroll
        // (an empty line's caret has no box; Jim 2026-12-04), one that takes the caret out of sight follows it
        var long = []; for (var li = 0; li < 80; li++) long.push(li % 3 == 1 ? "" : "line " + li);
        p.setText(long.join("\n")); await wait(win, 100);
        var ls = p.editor.querySelectorAll("div");
        var sc = ed.scroll = { scrolls: p.editor.scrollHeight > p.editor.clientHeight + 100, moved: [] };
        var mid = ls[40]; mid.scrollIntoView({ block: "center" }); await wait(win, 50);
        sel.collapse(mid, 0);   // line 40 is an empty one
        ["ArrowUp", "ArrowDown", "ArrowDown", "ArrowLeft", "ArrowRight", "ArrowRight", "ArrowUp", "Home", "End"].forEach(function (k) {
          var before = p.editor.scrollTop; press(k); sc.moved.push(p.editor.scrollTop - before);
        });
        var inSight = function () {
          var n = sel.focusNode, el = n.nodeType == 3 ? n.parentNode : n, r = el.getBoundingClientRect(), b = p.editor.getBoundingClientRect();
          return r.bottom > b.top && r.top < b.bottom;
        };
        for (var d = 0; d < 30; d++) press("ArrowDown");
        sc.followsDown = inSight(); sc.downScrolled = p.editor.scrollTop;
        for (var u = 0; u < 60; u++) press("ArrowUp");
        sc.followsUp = inSight(); sc.upScrolled = p.editor.scrollTop;
        out.keys.editor = ed;

        // suggestions: the people written with, ranked; name and address; keys
        var sug = out.suggest = {};
        var rows = function () { var l = p.toRow.querySelector(".ec-suggest"); return l ? [...l.children].map(function (r) { return { text: r.textContent, on: r.classList.contains("on") }; }) : []; };
        p.toIn.focus(); p.toIn.value = ""; await wait(win, 100);
        await type("sa");
        await until(win, function () { return rows().length; }, 20);
        sug.sa = rows();
        press("ArrowDown"); sug.afterDown = rows().findIndex(function (r) { return r.on; });
        press("ArrowUp"); sug.afterUp = rows().findIndex(function (r) { return r.on; });
        press("Enter"); await wait(win, 100);
        sug.picked = p.toIn.value;
        await type("ann");
        await until(win, function () { return rows().length; }, 20);
        sug.afterComma = rows();
        press("Tab"); await wait(win, 100);
        sug.picked2 = p.toIn.value;
        await type("zz");
        await wait(win, 600);
        sug.none = rows().length;
        p.toIn.value = ""; await type("bo");
        await until(win, function () { return rows().length; }, 20);
        sug.book = rows();
        press("Escape"); await wait(win, 50);
        sug.escClosed = rows().length == 0;
        // one person, two addresses: years of mail at the one they left, a little and lately at the one in use
        p.bccBtn && p.bccBtn.click(); await wait(win, 100);
        p.bccIn.focus(); p.bccIn.value = ""; await type("dana");
        await until(win, function () { var l = p.bccRow.querySelector(".ec-suggest"); return l && l.children.length; }, 20);
        var lb = p.bccRow.querySelector(".ec-suggest");
        sug.dana = lb ? [...lb.children].map(function (r) { return r.textContent; }) : [];
        press("Escape"); p.bccIn.value = "";
        // Cc too
        p.ccIn.focus(); p.ccIn.value = ""; await type("tom");
        await until(win, function () { var l = p.ccRow.querySelector(".ec-suggest"); return l && l.children.length; }, 20);
        var lc = p.ccRow.querySelector(".ec-suggest");
        sug.cc = lc ? [...lc.children].map(function (r) { return r.textContent; }) : [];

        // From: one address → no row, ⋯ offers another; a second one added → the row, both offered
        var fr = out.from = {};
        fr.oneHidden = p.fromRow.hidden;
        var popup = function () { return doc.getElementById("eumail-compose-menu"); };
        p.moreMenu(); await wait(win, 300);
        fr.menu = [...popup().children].map(function (m) { return m.getAttribute("label"); });
        // the addresses the sent mail shows (EumailAddresses.sys.mjs): listed there and under the gear, one click adds one
        var found = function (pp) { return [...pp.querySelectorAll(".eumail-found-address:not([disabled])")]; };
        var says = function (pp) { return found(pp).map(function (m) { return m.getAttribute("label"); }); };
        await until(win, function () { return found(popup()).length; }, 20);
        fr.found = says(popup());
        popup().hidePopup();
        // …and eumail's settings page lists them too, once asked to look in the sent mail
        var UIm = ChromeUtils.importESModule("resource://eumail-ui/EumailUi.sys.mjs"), tmb = doc.getElementById("tabmail");
        var onPage = async function () {
          UIm.openSettings(win);
          var br = await until(win, function () { var t = tmb.currentTabInfo, d = t.browser && t.browser.contentDocument; return d && d.querySelector('[id^="addresses-"]') && t.browser; }, 40);
          var d = br.contentDocument, row = d.querySelector('[id^="addresses-"]');
          row.querySelector("button").click();
          await until(win, function () { return Array.from(d.querySelectorAll("[data-of]")).some(function (r) { return /Another address|Nothing in your/.test(r.textContent); }); }, 40);
          await wait(win, 300);
          var of = function (c) { return Array.from(d.querySelectorAll("[data-of]")).filter(function (r) { return c.test(r.className); }); };
          return { of: of, text: function (r) { return Array.from(r.querySelectorAll(".words > div, button")).map(function (x) { return x.textContent; }).join(" | "); },
            close: async function () { var t = tmb.tabInfo.find(function (x) { return x.browser == br; }); tmb.switchToTab(0); if (t) tmb.closeTab(t); await wait(win, 300); } };
        };
        var pg = await onPage();
        fr.page = pg.of(/address|all/).map(function (r) { return r.querySelector(".words > div").textContent; });
        await pg.close();
        var defId = MailServices.accounts.defaultAccount.defaultIdentity;
        defId.htmlSigText = "Robin, account signature";
        p.moreMenu(); await until(win, function () { return found(popup()).length; }, 20);
        found(popup())[0].doCommand(); await wait(win, 300);
        var nid = p.identity; fr.added = [nid.email, nid.fullName, nid.htmlSigText, !p.fromRow.hidden];
        popup().hidePopup(); p.moreMenu(); await until(win, function () { return found(popup()).length; }, 20);
        fr.left = says(popup()); popup().hidePopup();
        defId.htmlSigText = "";
        MailServices.accounts.defaultAccount.removeIdentity(nid); p.freshIdentities(); await wait(win, 200);
        p.moreMenu(); await wait(win, 300); popup().hidePopup();   // with one address again
        // "Send from another address…": Thunderbird's account settings, its identities list opened there
        var item = [...popup().children].find(function (m) { return /another address/.test(m.getAttribute("label")); });
        if (item) item.doCommand();
        var tabmail = doc.getElementById("tabmail");
        var settings = await until(win, function () { return tabmail.tabInfo.find(function (t) { return t.browser && t.browser.currentURI && t.browser.currentURI.spec == "about:accountsettings"; }); }, 40);
        fr.settingsTab = !!settings;
        var dlg = await until(win, function () {
          var d = settings.browser.contentWindow.gSubDialog;
          var top = d && d._topDialog;
          return top && top._frame && top._frame.contentWindow && /am-identities-list/.test(top._frame.contentWindow.location.href) && top;
        }, 40);
        fr.identitiesList = !!dlg;
        if (dlg) { try { dlg.close(); } catch (e) {} }
        // a second address, as Thunderbird's identities list would add it
        var account = MailServices.accounts.defaultAccount;
        var id2 = MailServices.accounts.createIdentity();
        id2.fullName = "Robin Hale"; id2.email = "robin.alias@hale.invalid"; id2.valid = true;
        account.addIdentity(id2);
        tabmail.switchToTab(0);
        p.subjectIn.focus(); await wait(win, 200);
        fr.twoShown = !p.fromRow.hidden;
        fr.options = [...p.fromSel.options].map(function (o) { return o.textContent; });
        var p2 = win.eumailCompose.open({ kind: "new" });
        await wait(win, 500);
        fr.newPaneShown = !p2.fromRow.hidden;
        p2.fromSel.value = id2.key; p2.fromSel.dispatchEvent(new win.Event("change"));
        fr.chosen = p2.identity && p2.identity.email;
        // signatures (Jim 2026-12-18): an address added takes the signature found in its sent mail; one set up already
        // is offered the one found, changed only by the click; a script or a remote picture never comes with it
        var sg = out.sig = {};
        try {
          var acct = MailServices.accounts.defaultAccount, me = acct.defaultIdentity;
          me.htmlSigText = ""; me.htmlSigFormat = false;
          var byMail = function (m) { return acct.identities.find(function (i) { return (i.email || "").toLowerCase() == m; }); };
          var addVia = async function (label) {
            p.moreMenu(); await until(win, function () { return found(popup()).length; }, 20);
            var it = found(popup()).find(function (m) { return m.getAttribute("label").indexOf(label) >= 0; });
            if (!it) { popup().hidePopup(); return null; }
            it.doCommand();
            var id = await until(win, function () { return byMail(label); }, 40);
            popup().hidePopup(); await wait(win, 300);
            return id;
          };
          var s1 = await addVia("sig@hale.invalid");
          sg.html = s1 ? [s1.htmlSigText, s1.htmlSigFormat] : null;
          sg.paneFrom = p.identity && p.identity.email;
          var box = p.editor.querySelector(".moz-signature");
          sg.paneSig = box ? box.innerHTML : null;
          var s2 = await addVia("dash@hale.invalid");
          sg.plain = s2 ? [s2.htmlSigText, s2.htmlSigFormat] : null;
          var s3 = await addVia("club@hale.invalid");
          sg.none = s3 ? [s3.htmlSigText, s3.htmlSigFormat] : null;
          // the address set up from the start: offered on the settings page, not changed until clicked
          var sigs = async function () { var g = await onPage(), l = g.of(/signature/); return { g: g, items: l, labels: l.map(g.text) }; };
          var o = await sigs();
          sg.offered = o.labels;
          sg.untouched = [me.htmlSigText, me.htmlSigFormat];
          if (o.items[0]) { o.items[0].querySelector("button").click(); await wait(win, 1500); }
          sg.taken = [me.htmlSigText, me.htmlSigFormat];
          await o.g.close();
          o = await sigs(); sg.afterTaken = o.labels; await o.g.close();
          me.htmlSigText = "My own words"; me.htmlSigFormat = false;
          o = await sigs(); sg.differs = o.labels; await o.g.close();
          sg.keptOwn = [me.htmlSigText, me.htmlSigFormat];
          me.htmlSigText = ""; me.htmlSigFormat = false;
          for (var x of [s1, s2, s3]) if (x) acct.removeIdentity(x);
          p.freshIdentities(); p2.freshIdentities && p2.freshIdentities();
          p.fromSel.value = me.key; p.fromSel.dispatchEvent(new win.Event("change"));
        } catch (e) { sg.error = String(e) + " @ " + e.stack; }
        // right click on a misspelt word in the text: suggestions, Add to dictionary, the editing commands
        var sp = out.spell = {};
        p.setText("The quick brown fox is mispeled today"); p.editor.focus();
        var word = function () {
          var w = doc.createTreeWalker(p.editor, 4), n;
          while ((n = w.nextNode())) { var i = n.data.indexOf("mispeled"); if (i >= 0) { var r = doc.createRange(); r.setStart(n, i + 2); r.setEnd(n, i + 3); return r; } }
          return null;
        };
        var marked = function () {
          try {
            var sc = win.docShell.editor.selectionController;
            return sc.getSelection(sc.SELECTION_SPELLCHECK).rangeCount;
          } catch (e) { return 0; }
        };
        await until(win, marked, 40);
        sp.underlined = marked();
        var r0 = word(), box = r0 && r0.getBoundingClientRect();
        sp.found = !!box;
        if (box) {
          // the caret into the word, then the menu asked for at that place (as the Menu key or a right click does)
          win.getSelection().collapse(r0.startContainer, r0.startOffset);
          var cm = new win.MouseEvent("contextmenu", { bubbles: true, cancelable: true, view: win, button: 2, clientX: box.left + box.width / 2, clientY: box.top + box.height / 2,
            screenX: win.mozInnerScreenX + box.left, screenY: win.mozInnerScreenY + box.top });
          sp.rangeParent = !!cm.rangeParent;
          r0.startContainer.parentNode.dispatchEvent(cm);
          var tm = await until(win, function () { var m = doc.getElementById("eumail-compose-text-menu"); return m && m.state == "open" && m; }, 20);
          sp.opened = !!tm;
          if (tm) {
            sp.items = [...tm.children].map(function (m) { return m.localName == "menuseparator" ? "-" : m.getAttribute("label"); });
            var fix = [...tm.children].find(function (m) { return m.getAttribute("label") == "misspelled"; });
            if (fix) fix.doCommand();
            tm.hidePopup();
            await wait(win, 300);
            sp.after = p.editor.innerText.trim();
          }
        }
        // THE LINES OF A MAIL AS SENT (Jim, 2026-12-08: "the message sent was entirely f***ed with no linebreaks"):
        // a plain mail of several paragraphs, and one with bold in it, queued for sending (Outbox, nothing goes
        // anywhere), then read back as the bytes that would go.
        var ln = out.lines = {};
        try {
          var EC = ChromeUtils.importESModule("resource://eumail-ui/EumailCompose.sys.mjs");
          var p3 = win.eumailCompose.open({ kind: "new" });
          await wait(win, 400);
          p3.toIn.value = "anna@berg.invalid"; p3.subjectIn.value = "Lines plain";
          p3.setText(""); p3.editor.focus();
          await type("Hello Anna,"); press("Enter"); press("Enter"); await type("First paragraph."); press("Enter"); await type("Second line."); press("Enter"); press("Enter"); await type("Robin");
          ln.typedHtml = p3.editor.innerHTML;
          var c1 = p3.collect();
          ln.text = c1.text;
          await EC.deliver(c1, Ci.nsIMsgCompDeliverMode.Later);
          p3.subjectIn.value = "Lines rich";
          var b = doc.createElement("b"); b.textContent = "bold"; p3.editor.lastChild.appendChild(b);
          await EC.deliver(p3.collect(), Ci.nsIMsgCompDeliverMode.Later);
          // and with "Plain text only" chosen by the person
          p3.editor.lastChild.lastChild.remove();
          p3.setPlain(true); await wait(win, 200);
          p3.subjectIn.value = "Lines chosen plain";
          ln.chosenPlain = p3.plain;
          ln.chosenPlainText = p3.collect().text; ln.chosenPlainHtml = p3.editor.innerHTML;
          await EC.deliver(p3.collect(), Ci.nsIMsgCompDeliverMode.Later);
          p3.dirty = false; p3.remove();
          await wait(win, 1500);
          var q = MailServices.accounts.localFoldersServer.rootFolder.getFolderWithFlags(Ci.nsMsgFolderFlags.Queue);
          ln.queued = q ? q.getTotalMessages(false) : -1;
          ln.raw = q ? await win.IOUtils.readUTF8(q.filePath.path) : "";
        } catch (e) { ln.error = String(e) + " @ " + e.stack; }
        // ATTACH… WITH EUFILES (Jim, 2026-12-21): compose_test.py put a stand-in eufiles and its "in GNOME Files' place"
        // switch; it hands back two files, the second of them a PDF, and is asked once more and closed without a choice
        var at = out.attach = {};
        try {
          var p4 = win.eumailCompose.open({ kind: "new" });
          await wait(win, 400);
          p4.pickFiles();
          await until(win, function () { return p4.attachments.length >= 2; }, 60);
          at.names = p4.attachments.map(function (a) { return a.name; });
          at.asked = await win.IOUtils.readUTF8(Services.env.get("EUMAIL_EUFILES") + ".args").catch(function () { return ""; });
          Services.env.set("EUFILES_STANDIN_CANCEL", "1");
          p4.pickFiles();
          await wait(win, 2500);
          at.afterCancel = p4.attachments.length;
          p4.dirty = false; p4.remove();
        } catch (e) { at.error = String(e) + " @ " + e.stack; }
        // EumailPdf.sys.mjs took its place in front of Thunderbird's way of opening an attachment
        try { out.pdfWrapped = String(ChromeUtils.importESModule("resource:///modules/AttachmentInfo.sys.mjs").AttachmentInfo.prototype.open).includes("toHolder"); } catch (e) { out.pdfWrapped = String(e); }
        p2.dirty = false; p2.remove(); p.dirty = false; p.remove();
      } catch (e) { out.errors.push(String(e) + " @ " + e.stack); }
      out.stage = "done"; save();
    })();
  }, "mail-startup-done");
})();
