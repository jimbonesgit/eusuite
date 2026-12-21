// unified_test.py: appended to the throwaway install's eumail.cfg. Two accounts (one POP on a .invalid host, one on the
// stand-in mail server of this machine): the one inbox (EumailUnified) and the name receivers see (EumailNames).
// Writes <profile>/eumail-test-unified.json.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var out = { errors: [] };
  function save() {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-unified.json");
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
      var part = function (name, fn) { out.stage = name; save(); return fn().catch(function (e) { out.errors.push(name + ": " + e + " @ " + (e && e.stack)); }); };
      var doc = win.document, xs = Services.xulStore, M = "chrome://messenger/content/messenger.xhtml";
      var U = ChromeUtils.importESModule("resource://eumail-ui/EumailUnified.sys.mjs");
      var N = ChromeUtils.importESModule("resource://eumail-ui/EumailNames.sys.mjs");
      var C = ChromeUtils.importESModule("resource://eumail-ui/EumailCompose.sys.mjs");
      var UI = ChromeUtils.importESModule("resource://eumail-ui/EumailUi.sys.mjs");
      var F = Ci.nsMsgFolderFlags;
      var tm = doc.getElementById("tabmail");
      var id1 = MailServices.accounts.allIdentities.find(function (i) { return i.email == "me@example.invalid"; });
      var id3 = MailServices.accounts.allIdentities.find(function (i) { return i.email == "jim@example.invalid"; });
      var acct3 = MailServices.accounts.accounts.find(function (a) { return a.identities.includes(id3); });
      var server3 = acct3.incomingServer, server1 = MailServices.accounts.accounts.find(function (a) { return a.identities.includes(id1); }).incomingServer;
      Services.prefs.setIntPref("eumail.compose.autosave_seconds", 0);
      Services.prefs.setIntPref("eumail.send.undo_seconds", 0);
      var about = null, one = null;
      // TEST ONLY: the stand-in server lets any password in; the first check of the account, as at a start with the password kept
      server3.password = "x";
      try { server3.getNewMessages(server3.rootFolder, win.msgWindow, null); } catch (e) { out.errors.push("first check: " + e); }

      // the name, before anything of Sent is on this computer
      await part("names before", async function () {
        var s = N.says(id3);
        out.before = { name: id3.fullName, label: s.label, note: s.note, button: s.button };
      });

      // ── the one inbox ──
      await part("unified first", async function () {
        about = await until(win, function () { var a = tm.currentAbout3Pane; return a && a.folderPane && a.folderPane._initialized && a; }, 120);
        one = U.inbox();
        await until(win, function () { return about.gFolder && about.gFolder.URI == one.URI; }, 60);
        out.first = { accounts: U.accounts(), modes: about.folderPane.activeModes, kept: xs.getValue(M, "folderTree", "mode"), folder: about.gFolder && about.gFolder.URI, one: one.URI, on: U.on() };
      });
      var rowsNow = function () {
        var v = about.gDBView, rows = [];
        for (var i = 0; i < (v ? v.rowCount : 0); i++) {
          var h = v.getMsgHdrAt(i), newest = h.date;
          try { var t = v.getThreadContainingIndex(i); for (var n = 0; n < t.numChildren; n++) { var c = t.getChildHdrAt(n); if (c && c.date > newest) newest = c.date; } } catch (e) {}
          var row = about.threadTree.getRowAtIndex(i), cell = row && (row.senderLine || row.querySelector(".correspondentcol-column, .sendercol-column"));
          rows.push({ server: h.folder.server.type, subject: h.mime2DecodedSubject, newest: newest / 1e6, says: cell ? cell.textContent : null });
        }
        return rows;
      };
      await part("unified list", async function () {
        // the server account's Inbox arrives with its first check; the list is looked at again until its mails are in
        for (var n = 0; n < 20; n++) {
          if (rowsNow().some(function (r) { return r.server == "imap"; }) && rowsNow().length >= 6) break;
          await wait(win, 1500);
          if (about.gFolder && about.gFolder.URI == one.URI && n % 3 == 2) { about.displayFolder(server1.rootFolder.getFolderWithFlags(F.Inbox).URI); await wait(win, 400); about.displayFolder(one.URI); await wait(win, 600); }
        }
        await until(win, function () { return one.getStringProperty("eumail.threadsMode"); }, 200);
        await wait(win, 1200);
        out.loading = about.gViewWrapper.isFolderLoading();
        out.rows = rowsNow();
        var inbox1 = server1.rootFolder.getFolderWithFlags(F.Inbox), inbox3 = server3.rootFolder.getFolderWithFlags(F.Inbox);
        var fp = about.folderPane;
        out.list = { threaded: !!about.gViewWrapper.showThreaded, mode: one.getStringProperty("eumail.threadsMode"),
          own: [!!fp.getRowForFolder(inbox1, "all"), !!(inbox3 && fp.getRowForFolder(inbox3, "all"))], unified: !!fp.getRowForFolder(one, "smart"),
          under: [!!fp.getRowForFolder(inbox1, "smart"), !!(inbox3 && fp.getRowForFolder(inbox3, "smart"))],
          unread: [one.getNumUnread(false), inbox1.getNumUnread(false), inbox3 ? inbox3.getNumUnread(false) : -1],
          tiles: !!about.eumailGrid && !about.eumailGrid.root.hidden };
        // a folder of the person's own with an unread mail, looked into once so its count is known
        var keptF = server1.rootFolder.getChildNamed("Kept");
        about.displayFolder(keptF.URI); await wait(win, 900); about.displayFolder(one.URI); await wait(win, 900);
        out.list.newestFirst = one.getStringProperty("eumail.newestFirst");
        out.counts = Array.from(about.document.querySelectorAll("#folderTree li")).filter(function (li) { return !li.dataset.serverType && li.querySelector(":scope > .container > .unread-count") && li.classList.contains("unread"); }).map(function (li) {
          var cs = about.getComputedStyle(li.querySelector(":scope > .container > .unread-count"));
          return { mode: (li.closest("[data-mode]") || { dataset: {} }).dataset.mode || "", type: li.dataset.folderType || "", plain: cs.backgroundColor == "rgba(0, 0, 0, 0)" || cs.backgroundColor == "transparent" };
        });
      });

      // ── the composer picks the address the mail came to ──
      var tip = Cc["@mozilla.org/text-input-processor;1"].createInstance(Ci.nsITextInputProcessor);
      tip.beginInputTransactionForTests(win);
      var key = function (k, code, kc) { var ev = new win.KeyboardEvent("", { key: k, code: code, keyCode: kc }); tip.keydown(ev); tip.keyup(ev); };
      var replyTo = async function (subject) {
        var v = about.gDBView;
        // (a folded conversation: opened out so the mail itself can be chosen)
        about.commandController.doCommand("cmd_expandAllThreads"); await wait(win, 400);
        for (var i = 0; i < v.rowCount; i++) { if (v.getMsgHdrAt(i).mime2DecodedSubject == subject) about.threadTree.selectedIndex = i; }
        await wait(win, 700);
        about.threadTree.table.body.focus();
        var n0 = C._panes().length;
        key("r", "KeyR", 82);
        var p = await until(win, function () { return C._panes().length > n0 && C._panes()[C._panes().length - 1].subjectIn.value && C._panes()[C._panes().length - 1]; }, 40);
        await wait(win, 800);
        var got = p ? { from: p.identity && p.identity.email, subject: p.subjectIn.value, shown: p.fromSel.selectedOptions[0] && p.fromSel.selectedOptions[0].textContent } : null;
        if (p) await p.discard();
        await wait(win, 500);
        return got;
      };
      await part("from", async function () {
        out.from = { server: await replyTo("Hello Jim"), pop: await replyTo("The plan for the garden"), folder: about.gFolder && about.gFolder.URI == one.URI };
        about.eumailCloseMail && about.eumailCloseMail(); await wait(win, 300);
        about.commandController.doCommand("cmd_collapseAllThreads"); await wait(win, 300);
        var n0 = C._panes().length;
        win.MsgNewMessage(null);
        var p = await until(win, function () { return C._panes().length > n0 && C._panes()[C._panes().length - 1]; }, 40);
        await wait(win, 500);
        out.from.fresh = p && p.identity && p.identity.email;
        out.from.choices = p ? Array.from(p.fromSel.options).map(function (o) { return o.textContent; }) : null;
        if (p) await p.discard();
      });

      // ── the name receivers see ──
      var write = async function (subject) {
        var n0 = C._panes().length;
        win.MsgNewMessage(null);
        var p = await until(win, function () { return C._panes().length > n0 && C._panes()[C._panes().length - 1]; }, 40);
        await wait(win, 500);
        p.fromSel.value = id3.key;
        p.toIn.value = "Anna <anna@example.invalid>"; p.subjectIn.value = subject; p.retitle(); p.setText("One."); p.changed();
        var ok = await p.sendNow();
        await wait(win, 2500);
        return ok;
      };
      var bar = function () { return doc.querySelector(".eumail-name-told"); };
      await part("names", async function () {
        var NM = out.names = {};
        var sent = server3.rootFolder.getFolderWithFlags(F.SentMail);
        NM.sentFolder = !!sent;
        // an account just added: the list of its Sent is read at once, unasked (what the accounts' change starts; the
        // account here was there from the start, so the test says "added" itself). Switched off, nothing is read.
        Services.prefs.setBoolPref("eumail.names.readSent", false);
        N.added(true); await wait(win, 4000);
        NM.readOff = [id3.fullName, sent ? sent.getTotalMessages(false) : -1];
        Services.prefs.setBoolPref("eumail.names.readSent", true);
        N.added(true);
        NM.applied = !!(await until(win, function () { return id3.fullName == "Jim B"; }, 80));
        await until(win, bar, 20);
        NM.shown = about.gFolder && about.gFolder.URI == one.URI;   // Sent was never opened by hand
        NM.name = id3.fullName;
        NM.bar = bar() ? bar().querySelector(".eumail-undo-text").textContent : null;
        NM.barButtons = bar() ? Array.from(bar().querySelectorAll("button")).map(function (b) { return b.textContent; }) : null;
        NM.kept = [id3.getUnicharAttribute("eumail_name_typed"), id3.getUnicharAttribute("eumail_name_sent"), id3.getCharAttribute("eumail_name_choice")];
        NM.other = id1.fullName;
        about.displayFolder(one.URI); await wait(win, 800);
        NM.sent1 = await write("Name from sent");
        // the settings page says it, for each address
        UI.openSettings(win);
        var sb = await until(win, function () { var t = tm.currentTabInfo, d = t.browser && t.browser.contentDocument; return d && d.querySelector("#groups .row.name") && t.browser; }, 40);
        var sd = sb.contentDocument;
        await wait(win, 1200);
        var lines = function () { return Array.from(sd.querySelectorAll("#groups .row.name")).map(function (r) { var b = r.querySelector("button"); return [r.querySelector(".words > div").textContent, r.querySelector(".note").textContent, b.hidden ? null : b.textContent]; }); };
        NM.page = lines();
        NM.pageSelect = sd.defaultView.getComputedStyle(sd.querySelector("#groups .row.name .note")).userSelect;
        // …and the one inbox's switch there: off takes it out of the folder list, on puts it back and shows it
        var box = Array.from(sd.querySelectorAll("#groups .row")).find(function (r) { return (r.querySelector(".words > div") || r).textContent == "One inbox for every account"; }).querySelector("input");
        var sw = out.switch = { was: box.checked };
        box.click(); await wait(win, 500);
        sw.off = [about.folderPane.activeModes, Services.prefs.getBoolPref("eumail.unified"), box.checked, U.on()];
        about.displayFolder(server1.rootFolder.getFolderWithFlags(F.Inbox).URI); await wait(win, 400);
        box.click(); await wait(win, 900);
        sw.on = [about.folderPane.activeModes, Services.prefs.getBoolPref("eumail.unified"), box.checked, about.gFolder && about.gFolder.URI == one.URI];
        // one click keeps the typed name: on the line at the foot of the window
        tm.switchToTab(0); await wait(win, 300);
        var keep = bar() && Array.from(bar().querySelectorAll("button")).find(function (b) { return /^Keep/.test(b.textContent); });
        NM.keepThere = !!keep;
        if (keep) keep.click();
        await wait(win, 400);
        NM.afterKeep = [id3.fullName, id3.getCharAttribute("eumail_name_choice"), !!bar()];
        NM.sent2 = await write("Name kept typed");
        await N.sweep(); await N.look(acct3);
        NM.afterSweep = id3.fullName;
        NM.pageKept = lines();
        // …and the settings page's button takes the sent mail's name again
        var use = Array.from(sd.querySelectorAll("#groups .row.name button")).find(function (b) { return !b.hidden && /^Use “Jim B”/.test(b.textContent); });
        if (use) use.click();
        await wait(win, 500);
        NM.afterUse = [id3.fullName, id3.getCharAttribute("eumail_name_choice")];
        NM.pageUsed = lines();
        NM.sent3 = await write("Name from sent again");
        // switched off: nothing is looked for (a fresh address keeps what was typed)
      });
      await part("account page", async function () {
        UI.addressSettings(win, server3);
        var note = await until(win, function () {
          var t = tm.currentTabInfo, d = t.browser && t.browser.contentDocument, f = d && d.getElementById("contentFrame");
          var n = f && f.contentDocument && f.contentDocument.getElementById("eumail-name-note");
          return n && n.textContent && n;
        }, 60);
        out.accountPage = note ? { text: note.textContent, button: (note.querySelector("button") || {}).textContent || null, afterName: note.previousElementSibling && note.previousElementSibling.id } : null;
      });
      out.console = (function () { try { return Services.console.getMessageArray().map(function (m) { return String(m.message || m); }).filter(function (t) { return /eumail ui|Eumail(Unified|Names)/i.test(t); }).slice(-12); } catch (e) { return [String(e)]; } })();
      out.stage = "done";
      save();
    })();
  }, "mail-startup-done");
})();
