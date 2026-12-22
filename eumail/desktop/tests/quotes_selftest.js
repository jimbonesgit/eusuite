// quotes_test.py: appended to the throwaway install's eumail.cfg. Opens made-up mails that end in a quote, in a
// conversation and alone, and writes what it saw to <profile>/eumail-test-quotes.json.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var out = { errors: [], cases: {} };
  function save(win) {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-quotes.json");
    var t = new win.TextEncoder().encode(JSON.stringify(out));
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream); s.init(f, 0x02 | 0x08 | 0x20, 0o644, 0);
    var b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream); b.setOutputStream(s); b.writeByteArray(t); s.close();
  }
  function wait(win, ms) { return new Promise(function (r) { win.setTimeout(r, ms); }); }
  async function until(win, fn, ms) { var e = Date.now() + (ms || 15000); while (Date.now() < e) { try { var v = fn(); if (v) return v; } catch (x) {} await wait(win, 50); } return null; }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    (async function () {
      try { await run(win); } catch (e) { out.errors.push(String(e) + "\n" + e.stack); }
      out.console = Services.console.getMessageArray().map(function (m) { return String(m.message || m); }).filter(function (t) { return /eumail ui|EumailConversation|EumailQuotes/i.test(t); }).slice(-20);
      out.stage = "done"; save(win);
    })();
  }, "mail-startup-done");
  var text = function (doc) { return doc.body.innerText.replace(/\s+/g, " "); };
  var shownNone = function (n) { return n.ownerDocument.defaultView.getComputedStyle(n).display == "none"; };
  async function run(win) {
    win.resizeTo(1300, 860);
    var tabmail = win.document.getElementById("tabmail");
    var about = await until(win, function () { var a = tabmail.currentAbout3Pane; return a && a.threadTree && a.eumailConversation && a; });
    var inbox, folder = {};
    for (var acct of MailServices.accounts.accounts) for (var f of acct.incomingServer.rootFolder.descendants) { if (acct.incomingServer.type == "pop3") folder[f.name] = f; }
    inbox = folder.Inbox;
    for (var n in folder) { try { folder[n].updateFolder(null); } catch (e) {} }
    await wait(win, 1500);
    about.displayFolder(inbox.URI);
    await until(win, function () { return about.gFolder == inbox && about.gDBView && about.gDBView.rowCount > 1; });
    await wait(win, 1500);
    var C = about.eumailConversation;
    about.commandController.doCommand("cmd_collapseAllThreads"); await wait(win, 300);
    var asked = [], realCompose = win.ComposeMessage;
    win.ComposeMessage = function (type, format, fld, uris) { asked.push(uris.map(function (u) { return MailServices.messageServiceFromURI(u).messageURIToMsgHdr(u).messageId; }).join()); };
    var rowOf = function (subject) { for (var i = 0; i < about.gDBView.rowCount; i++) if (about.gDBView.getMsgHdrAt(i).mime2DecodedSubject == subject) return i; return -1; };
    var show = async function (subject) {
      about.threadTree.selectedIndex = -1; await wait(win, 150);
      about.threadTree.selectedIndex = rowOf(subject);
      await wait(win, 1800);
    };
    var idOf = function (h) { return h.messageId.split("@")[0]; };

    // 1. the conversation: the newest open, its quote closed from the first look
    await show("Quotes");
    out.conversation = { visible: C.visible, mails: C.headers.length, open: C.headers.filter(function (h) { return C.slotOf(h); }).map(idOf).join(",") };
    // 2. every earlier mail opened where it stands (a press on its line, as a person opens one)
    for (var h of C.headers) { if (!C.slotOf(h)) { C.allShown = true; C.cards.get(h.messageId).main.click(); await wait(win, 120); } }
    var ready = function (h) { var s = C.slotOf(h), d = s && s.pane && s.pane.contentDocument; return d && d.body && d.readyState == "complete" && s.win.gMessage && s.win.gMessage.messageId == h.messageId && s.box.style.height; };
    await until(win, function () { return C.headers.every(ready); }, 40000);
    await wait(win, 2000);
    out.allOpen = C.headers.every(ready);
    for (var hd of C.headers) {
      var s = C.slotOf(hd); if (!s) continue;
      var d = s.pane.contentDocument, b = d.querySelectorAll(".eumail-quote-toggle"), q = Array.from(d.querySelectorAll("[eumail-quoted]"));
      var c = out.cases[idOf(hd)] = { toggles: b.length, quoted: q.length, closed: text(d), hClosed: s.box.getBoundingClientRect().height };
      if (!b.length) continue;
      // a forward under a note starts open: seen so, then closed by hand, and from there as every other
      c.starts = b[0].getAttribute("aria-expanded"); c.startLabel = b[0].textContent;
      if (c.starts == "true") { c.startShown = !q.some(shownNone); c.startText = text(d); c.hStart = s.box.getBoundingClientRect().height; b[0].click(); await wait(win, 350); c.closed = text(d); c.hClosed = s.box.getBoundingClientRect().height; }
      c.label = b[0].textContent; c.expanded = b[0].getAttribute("aria-expanded"); c.hiddenAll = q.every(shownNone);
      var cs = d.defaultView.getComputedStyle(b[0]); c.look = [cs.backgroundColor, cs.color, cs.fontSize, cs.display];
      b[0].click(); await wait(win, 350);
      c.open = text(d); c.hOpen = s.box.getBoundingClientRect().height; c.labelOpen = b[0].textContent; c.expandedOpen = b[0].getAttribute("aria-expanded"); c.shownAll = !q.some(shownNone);
      if (idOf(hd) == "gmail_reply") {
        // open: search in the mail, select and copy reach the quoted text; print carries it open or closed; Reply is for this mail
        var w = d.defaultView;
        w.getSelection().removeAllRanges(); c.findOpen = w.find("Shall we meet"); w.getSelection().selectAllChildren(d.body); c.copyOpen = w.getSelection().toString().includes("Shall we meet"); w.getSelection().removeAllRanges();
        b[0].click(); await wait(win, 300);
        c.findClosed = w.find("Shall we meet"); w.getSelection().removeAllRanges();
        s.pane.browsingContext.mediumOverride = "print"; await wait(win, 300);
        c.print = { quoted: !q.some(shownNone), control: shownNone(b[0]) };
        s.pane.browsingContext.mediumOverride = ""; await wait(win, 300);
        s.win.commandController.doCommand("cmd_reply"); c.reply = asked.pop();
        // closed: the mail's own find bar. Words that stand only in the quote open it and are found there; closed by
        // hand it stays closed; a word in the writer's text and in the quote: found above first, the next step is inside
        var bar = s.win.document.getElementById("findToolbar").findbar, aria = function () { return b[0].getAttribute("aria-expanded"); };
        var inQuote = function () { var sel = w.getSelection(), n = sel.rangeCount && sel.anchorNode; n = n && (n.nodeType == 1 ? n : n.parentElement); return !!(n && n.closest("[eumail-quoted]")); };
        bar.open(); bar._findField.value = "Shall we meet"; bar._find("Shall we meet"); await wait(win, 700);
        c.find1 = { open: aria(), sel: w.getSelection().toString(), inQuote: inQuote(), status: bar._findField.getAttribute("status") || "", h: s.box.getBoundingClientRect().height };
        b[0].click(); await wait(win, 500);
        c.find1.byHand = aria() == "false" && q.every(shownNone);
        bar._findField.value = "Tuesday"; bar._find("Tuesday"); await wait(win, 700);
        c.find2 = { open: aria(), first: w.getSelection().toString(), firstInQuote: inQuote() };
        bar.onFindAgainCommand(false); await wait(win, 500);
        c.find2.second = w.getSelection().toString(); c.find2.secondInQuote = inQuote();
        bar._findField.value = "no such words anywhere"; bar._find("no such words anywhere"); await wait(win, 500);
        c.find3 = { status: bar._findField.getAttribute("status") || "" };
        bar.close(); w.getSelection().removeAllRanges();
        if (aria() == "true") { b[0].click(); await wait(win, 300); }
        b[0].click(); await wait(win, 300);
      }
      b[0].click(); await wait(win, 350);
      c.again = text(d); c.hAgain = s.box.getBoundingClientRect().height;
    }
    out.fetched = "see the test's server";
    // 3. a mail read on its own (Thunderbird's own view, no conversation): the same
    await show("Solo");
    var solo = function () { return about.messagePane.messageBrowser.contentWindow.getMessagePaneBrowser().contentDocument; };
    await until(win, function () { return !C.visible && solo().querySelector(".eumail-quote-toggle"); }, 6000);
    var sd = solo(), sb = sd.querySelector(".eumail-quote-toggle");
    out.solo = { conversation: C.visible, stock: !about.messagePane.messageBrowser.hidden, toggle: !!sb, closed: text(sd) };
    if (sb) { sb.click(); await wait(win, 300); out.solo.open = text(sd); sb.click(); await wait(win, 300); out.solo.again = text(sd); }
    // 4. the setting, turned while the mail is shown: whole, no control; and back
    Services.prefs.setBoolPref("eumail.quotes.fold", false); await wait(win, 400);
    out.off = { toggle: !!sd.querySelector(".eumail-quote-toggle"), quoted: sd.querySelectorAll("[eumail-quoted]").length, text: text(sd) };
    await show("Quotes");
    var newest = C.slotOf(C.headers.at(-1)); await until(win, function () { return newest.pane.contentDocument.body && newest.box.style.height; }); await wait(win, 600);
    out.offConversation = { toggle: !!newest.pane.contentDocument.querySelector(".eumail-quote-toggle"), text: text(newest.pane.contentDocument) };
    Services.prefs.clearUserPref("eumail.quotes.fold"); await wait(win, 400);
    out.onAgain = { toggle: !!newest.pane.contentDocument.querySelector(".eumail-quote-toggle"), text: text(newest.pane.contentDocument) };
    win.ComposeMessage = realCompose;
  }
})();
