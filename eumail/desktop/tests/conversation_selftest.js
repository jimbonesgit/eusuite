// conversation_test.py: appended to the throwaway install's eumail.cfg. Drives eumail's
// conversation view and writes what it saw to <profile>/eumail-test-conversation.json.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var out = { errors: [] };
  function save(win) {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-conversation.json");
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
      out.console = Services.console.getMessageArray().map(function (m) { return String(m.message || m); }).filter(function (t) { return /eumail ui|EumailConversation/i.test(t); }).slice(-20);
      out.stage = "done"; save(win);
    })();
  }, "mail-startup-done");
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
    await until(win, function () { return about.gFolder == inbox && about.gDBView && about.gDBView.rowCount > 4; });
    await wait(win, 1500);
    var C = about.eumailConversation;
    // the list's dates: the family's form, and a folded conversation's is its newest mail's (as Thunderbird writes that mail's own)
    var dates = async function (list) {
      Services.prefs.setIntPref("mail.threadpane.listview", list); await wait(win, 900);
      var o = {}, rows = {}, at = [];
      for (var i = 0; i < about.gDBView.rowCount; i++) {
        var h = about.gDBView.getMsgHdrAt(i), row = about.threadTree.getRowAtIndex(i), cell = row && (row.dateLine || row.querySelector(".datecol-column"));
        rows[h.mime2DecodedSubject] = [h.messageId.split("@")[0], cell && cell.textContent]; at.push(h.messageId.split("@")[0]);
      }
      o.rows = rows; o.order = at; return o;
    };
    out.dates = { cards: await dates(0), table: await dates(1) };
    about.gViewWrapper.showUnthreaded = true; await wait(win, 900);
    var own = out.dates.own = {}, col = about.gDBView;
    for (var j = 0; j < col.rowCount; j++) { var t = {}, l = {}; own[col.getMsgHdrAt(j).messageId.split("@")[0]] = col.cellDataForColumns(j, ["dateCol"], t, l)[0]; }
    about.gViewWrapper.showThreaded = true; Services.prefs.setIntPref("mail.threadpane.listview", 0); await wait(win, 900);
    about.commandController.doCommand("cmd_collapseAllThreads"); await wait(win, 300);
    var asked = [], realCompose = win.ComposeMessage;
    win.ComposeMessage = function (type, format, fld, uris) { asked.push([type, uris.map(function (u) { return MailServices.messageServiceFromURI(u).messageURIToMsgHdr(u).messageId; }).join()]); };
    var rowOf = function (subject) { for (var i = 0; i < about.gDBView.rowCount; i++) if (about.gDBView.getMsgHdrAt(i).mime2DecodedSubject == subject) return i; return -1; };
    var show = async function (subject) {
      about.threadTree.selectedIndex = -1; await wait(win, 150);
      about.threadTree.selectedIndex = rowOf(subject);
      await wait(win, 1800);
    };
    var ids = function () { return C.headers.map(function (h) { return h.messageId.split("@")[0]; }).join(","); };
    var openIds = function () { return C.headers.filter(function (h) { return C.slotOf(h); }).map(function (h) { return h.messageId.split("@")[0]; }).join(","); };
    var hdr = function (id) { return C.headers.find(function (h) { return h.messageId.startsWith(id + "@"); }); };
    var body = function (id) { return C.slotOf(hdr(id)).pane.contentDocument; };

    // 1. a thread: all its mails, my own from Sent too, the newest open, the older ones folded
    out.unreadBefore = [];
    await show("Garden plan");
    out.thread = { visible: C.visible, ids: ids(), open: openIds(), stock: about.messagePane.messageBrowser.hidden && about.messagePane.multiMessageBrowser.hidden, title: C.title.textContent, count: C.count.textContent,
      sub: C.cards.get("g1@example.invalid").sub.textContent.slice(0, 30), me: C.cards.get("g2@example.invalid").el.querySelector(".ec-name").textContent };
    out.read = C.headers.map(function (h) { return h.isRead; });
    // 2. heights, scrolling
    var s = C.slotOf(hdr("g4"));
    out.height = { box: s.box.getBoundingClientRect().height, text: body("g4").body.textContent.trim().slice(0, 12), inner: s.pane.clientHeight >= body("g4").body.scrollHeight - 1, scroll: C.scroller.scrollHeight > 0 };
    // 3. quote folded, opened by a click
    var q = body("g4").querySelector(".eumail-quote-toggle"), quoted = body("g4").querySelectorAll("[eumail-quoted]");
    var h0 = s.box.getBoundingClientRect().height;
    out.quote = { there: !!q, n: quoted.length, hidden: quoted.length && Array.from(quoted).every(function (x) { return x.ownerDocument.defaultView.getComputedStyle(x).display == "none"; }) };
    if (q) { q.click(); await wait(win, 400); out.quote.open = Array.from(quoted).some(function (x) { return x.ownerDocument.defaultView.getComputedStyle(x).display != "none"; }); out.quote.grew = s.box.getBoundingClientRect().height > h0 + 10; }
    // 4. an older one opened; a reply from it answers IT; from the foot the newest; keys too
    C.cards.get("g1@example.invalid").main.click(); await wait(win, 1200);
    out.older = { open: openIds(), text: body("g1").body.textContent.includes("First of the garden") };
    C.cards.get("g1@example.invalid").reply.click();
    out.replyOld = asked.pop();
    C.foot.querySelector('[data-cmd="cmd_reply"]').click(); out.replyFoot = asked.pop();
    C.foot.querySelector('[data-cmd="cmd_forward"]').click(); out.forwardFoot = asked.pop();
    C.slotOf(hdr("g1")).win.commandController.doCommand("cmd_replyall"); out.replyInside = asked.pop();
    C.aim(hdr("g4")); win.goDoCommand("cmd_reply"); out.replyWindow = asked.pop();
    // 5. a mail inside told to go: that one, whatever the list has selected; nothing else
    C.cards.get("g3@example.invalid").main.click(); await wait(win, 1000);
    var before = inbox.getTotalMessages(false);
    C.slotOf(hdr("g3")).win.commandController.doCommand("cmd_delete"); await wait(win, 1500);
    out.deleted = { ids: ids(), inbox: before - inbox.getTotalMessages(false), trash: folder.Trash ? folder.Trash.getTotalMessages(false) : -1,
      still: ["g1", "g4"].every(function (i) { return !!inbox.msgDatabase.getMsgHdrForMessageID(i + "@example.invalid"); }) };
    // 6. star and unread on one mail of another folder (Sent)
    C.cards.get("g2@example.invalid").star.click(); await wait(win, 500);
    out.star = [hdr("g2").isFlagged, hdr("g1").isFlagged, C.cards.get("g2@example.invalid").el.classList.contains("starred")];
    // a mail of another folder opens too, and its own commands act on it
    C.cards.get("g2@example.invalid").main.click(); await wait(win, 1500);
    out.sentOpen = { text: body("g2").body.textContent.includes("My own answer"), folder: C.slotOf(hdr("g2")).win.gMessage.folder.name };
    // 7. one row whose answer is only in Sent: becomes a conversation
    await show("Lunch");
    out.sentOnly = { visible: C.visible, ids: ids() };
    // 8. no relatives: Thunderbird's own view
    await show("Alone");
    out.alone = { visible: C.visible, stock: !about.messagePane.messageBrowser.hidden };
    // 9. a hostile mail: nothing runs, nothing is fetched, Thunderbird's bar says so
    await show("Evil");
    var d = body("e2"), img = d.querySelector("img");
    out.evil = { visible: C.visible, title: d.title, script: d.documentElement.getAttribute("data-ran"), top: String(win.evilRan || about.evilRan || ""), img: img ? img.naturalWidth : -1,
      bar: !!C.slotOf(hdr("e2")).win.document.querySelector('#mail-notification-top notification-message[value="remoteContent"], #mail-notification-top [value="remoteContent"]'),
      ours: !!C.root.querySelector("img, script, iframe, b"), snippet: C.cards.get("e1@example.invalid").sub.textContent };
    // 10. an answer written between the quotes stays open
    await show("Inline");
    out.inline = { toggle: !!body("i2").querySelector(".eumail-quote-toggle"), visible: C.visible };
    // 10b. a mail filed elsewhere, known only to the search index, joins the page
    if (Services.prefs.getBoolPref("mailnews.database.global.indexer.enabled")) {
      for (var t = 0; t < 12 && ids() != "f1,f2,f3"; t++) { await show("Far"); }
      out.far = { ids: ids(), place: C.cards.get("f3@example.invalid") ? C.cards.get("f3@example.invalid").place.textContent : "" };
    }
    // 11. the switch: plain view and back
    Services.prefs.setBoolPref("eumail.conversation", false);
    await show("Garden plan");
    out.off = { visible: C.visible, multi: !about.messagePane.multiMessageBrowser.hidden };
    Services.prefs.clearUserPref("eumail.conversation");
    await show("Garden plan");
    out.onAgain = C.visible;
    // 12. the wheel over a mail scrolls the page
    for (var c of C.cards.values()) if (!c.slot) c.main.click();
    await wait(win, 2500);
    C.scrollTo = null; C.scroller.scrollTop = 0;
    var r = C.slotOf(hdr("g1")).box.getBoundingClientRect();
    out.scrollable = C.scroller.scrollHeight - C.scroller.clientHeight;
    var off = { x: 0, y: 0 }; for (var w = about; w != win; w = w.parent) { var fr = w.frameElement.getBoundingClientRect(); off.x += fr.left; off.y += fr.top; }
    for (var k = 0; k < 4; k++) { win.windowUtils.sendWheelEvent(off.x + r.left + 60, off.y + Math.max(r.top + 30, 120), 0, 120, 0, 0, 0, 0, 0, win.windowUtils.WHEEL_EVENT_EXPECTED_OVERFLOW_DELTA_Y_POSITIVE); await wait(win, 250); }
    await wait(win, 800);
    out.wheel = C.scroller.scrollTop;
    C.scroller.scrollTop = 0; await wait(win, 200);
    var r2 = C.cards.get("g1@example.invalid").el.getBoundingClientRect(); out.wheelAt = [off, r.left, r.top, r2.left, r2.top];
    for (k = 0; k < 4; k++) { win.windowUtils.sendWheelEvent(off.x + r2.left + 60, off.y + r2.top + 10, 0, 120, 0, 0, 0, 0, 0, 0); await wait(win, 250); }
    await wait(win, 600); out.wheelCard = C.scroller.scrollTop;
    // 13. Esc / ✕
    about.eumailCloseMail(); await wait(win, 400);
    out.closed = { visible: C.visible, sel: about.gDBView.selection.count, pages: C.slots.filter(function (x) { return x.hdr; }).length };
    // 14. the whole conversation archived from its bar: the folder's mails of it, not Sent's
    await show("Garden plan");
    out.beforeArchive = ids();
    C.bArchive.click(); await wait(win, 3500);
    out.archived = { inbox: ["g1", "g4"].map(function (i) { return !!inbox.msgDatabase.getMsgHdrForMessageID(i + "@example.invalid"); }), sent: !!folder.Sent.msgDatabase.getMsgHdrForMessageID("g2@example.invalid"), next: C.visible ? ids() : String(about.gDBView.numSelected) };
    win.ComposeMessage = realCompose;
  }
})();
