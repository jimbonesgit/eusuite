// drop_test.sh: appended to the throwaway install's eumail.cfg. Opens the composer and, twice a second, writes where it
// is in the window and what is attached: <profile>/eumail-test-drop.json. Says of every drag event what it carried.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var seen = [];
  var errors = [];   // what our layer says went wrong
  Cc["@mozilla.org/consoleAPI-storage;1"].getService(Ci.nsIConsoleAPIStorage).addLogEventListener(function (m) {
    var e = m.wrappedJSObject || m; if (e.level == "error") errors.push([...e.arguments].map(a => String(a) + (a && a.stack ? "\n" + a.stack : "")).join(" "));
  }, Services.scriptSecurityManager.getSystemPrincipal());
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    var pane = null;
    for (let kind of ["dragenter", "dragover", "drop", "dragleave"]) win.addEventListener(kind, function (e) {
      var d = e.dataTransfer, row = { kind: kind, on: e.target.className || e.target.localName || "", types: [...d.types], effect: d.effectAllowed + "/" + d.dropEffect, n: d.mozItemCount, files: d.files ? d.files.length : -1 };
      win.setTimeout(function () { row.prevented = e.defaultPrevented; }, 0);
      if (kind != "dragover" || !seen.length || seen[seen.length - 1].kind != "dragover") seen.push(row);
      if (seen.length > 60) seen.shift();
    }, true);
    // the made-up mail with a file in it, shown: its row and its file are dragged too
    var show = { row: null, file: null }, opened = false;
    var place = function (n, frames) { var r = n.getBoundingClientRect(), x = r.left, y = r.top; for (var f of frames) { var b = f.getBoundingClientRect(); x += b.left; y += b.top; } return r.width ? [x, y, r.width, r.height].map(Math.round) : null; };
    var look = function () {
      var b3 = win.document.getElementById("tabmail").tabInfo[0].chromeBrowser, w3 = b3 && b3.contentWindow;
      if (!w3 || !w3.threadTree) return;
      if (!opened) {
        var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
        var inbox = MailServices.accounts.defaultAccount.incomingServer.rootFolder.getFolderWithFlags(Ci.nsMsgFolderFlags.Inbox);
        if (!inbox) return;
        if (!inbox.getTotalMessages(false)) { inbox.updateFolder(null); return; }
        w3.displayFolder(inbox.URI); opened = true; return;
      }
      if (w3.threadTree.selectedIndex != 0) { w3.threadTree.selectedIndex = 0; return; }
      var row = w3.threadTree.getRowAtIndex(0); show.row = row && place(row, [b3]);
      var mb = w3.messageBrowser || w3.document.getElementById("messageBrowser"), d = mb && mb.contentDocument, n = d && d.getElementById("attachmentName");
      show.file = n ? place(n, [mb, b3]) : null;
    };
    // what a forwarded mail, a mail forwarded whole and a reopened draft have with them (kept[...] = names and sizes)
    var kept = null, through = false;
    var wait = async f => { for (var i = 0; i < 40; i++) { if (f()) return; await new Promise(r => win.setTimeout(r, 250)); } };
    var keep = async function () {
      var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
      var inbox = MailServices.accounts.defaultAccount.incomingServer.rootFolder.getFolderWithFlags(Ci.nsMsgFolderFlags.Inbox);
      var hdr = [...inbox.messages][0], files = async function (what) { var p = win.eumailCompose.open(what); await wait(() => p.attachments.length || !p.noteEl.hidden); return p; };
      var say = p => p.attachments.map(a => [a.name, a.size]).concat(p.noteEl.hidden ? [] : [p.noteEl.textContent]);
      var p = await files({ kind: "forward-attached", hdrs: [hdr], hdr: hdr }); kept = { whole: say(p) }; await p.discard();
      p = await files({ kind: "forward", hdrs: [hdr], hdr: hdr }); kept.forward = say(p);
      await p.save(); var d = p.draft, folder = MailServices.folderLookup.getFolderForURL(d.folder); p.draft = null; p.dirty = false; p.remove();
      var find = () => [...folder.messages].find(h => h.messageId == d.id); await wait(find);
      p = await files({ kind: "draft", hdr: find() }); kept.draft = say(p); await p.discard();
    };
    win.setInterval(function () {
      try {
        try { look(); } catch (e) { show.error = String(e); }
        if (!show.file) return;
        if (!kept) { kept = {}; keep().catch(e => { kept.error = String(e) + e.stack; }).then(() => { through = true; }); }
        if (!through) return;
        if (!pane && win.eumailCompose) pane = win.eumailCompose.open({ kind: "new" });
        if (!pane) return;
        var box = n => { var r = n.getBoundingClientRect(); return [r.left, r.top, r.width, r.height].map(Math.round); };
        win.IOUtils.writeJSON(win.PathUtils.join(win.PathUtils.profileDir, "eumail-test-drop.json"), {
          pane: box(pane.root), editor: box(pane.editor), to: box(pane.toIn), inner: [win.innerWidth, win.innerHeight],
          files: pane.attachments.map(a => [a.name, a.type, a.size, a.file.path]), show: show, kept: kept, note: pane.noteEl.hidden ? "" : pane.noteEl.textContent, text: pane.editor.innerText, seen: seen, errors: errors.slice(-5) });
        if (Services.prefs.getBoolPref("eumail.test.clear", false)) { Services.prefs.clearUserPref("eumail.test.clear"); pane.attachments = []; pane.drawFiles(); seen.length = 0; }
      } catch (e) { Cu.reportError(e); }
    }, 500);
  }, "mail-startup-done");
})();
