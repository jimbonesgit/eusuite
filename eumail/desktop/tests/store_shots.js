// store_shots.py: appended to the throwaway install's eumail.cfg. Opens a few screens and draws them.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  function write(name, bytes) {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append(name);
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream); s.init(f, 0x02 | 0x08 | 0x20, 0o644, 0);
    var b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream); b.setOutputStream(s); b.writeByteArray(bytes); s.close();
  }
  function wait(win, ms) { return new Promise(function (r) { win.setTimeout(r, ms); }); }
  async function until(win, fn, ms) { var e = Date.now() + (ms || 15000); while (Date.now() < e) { try { var v = fn(); if (v) return v; } catch (x) {} await wait(win, 50); } return null; }
  async function shot(win, name) {
    await wait(win, 900);
    var bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black");
    var c = win.document.createElementNS("http://www.w3.org/1999/xhtml", "canvas"); c.width = bmp.width; c.height = bmp.height; c.getContext("2d").drawImage(bmp, 0, 0);
    write(name, new Uint8Array(await (await new Promise(function (r) { c.toBlob(r, "image/png"); })).arrayBuffer()));
  }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane"), out = { errors: [] };
    (async function () {
      try { await run(win, out); } catch (e) { out.errors.push(String(e) + "\n" + e.stack); }
      write("eumail-shots.json", new win.TextEncoder().encode(JSON.stringify(out)));
    })();
  }, "mail-startup-done");
  async function run(win, out) {
    win.resizeTo(1680, 1050);
    var tabmail = win.document.getElementById("tabmail"), folder = {};
    var about = await until(win, function () { var a = tabmail.currentAbout3Pane; return a && a.threadTree && a.eumailConversation && a.eumailGrid && a; });
    for (var acct of MailServices.accounts.accounts) for (var f of acct.incomingServer.rootFolder.descendants) { if (acct.incomingServer.type == "pop3") folder[f.name] = f; }
    for (var n in folder) { try { folder[n].updateFolder(null); } catch (e) {} }
    await wait(win, 2000);
    about.displayFolder(folder.Inbox.URI);
    await until(win, function () { return about.gFolder == folder.Inbox && about.gDBView && about.gDBView.rowCount > 4; });
    await wait(win, 2500);
    win.document.getElementById("statusText") && (win.document.getElementById("statusText").value = "");
    await shot(win, "eumail-tiles.png");
    for (var i = 0; i < about.gDBView.rowCount; i++) if (/island/.test(about.gDBView.getMsgHdrAt(i).mime2DecodedSubject)) { about.threadTree.selectedIndex = i; break; }
    await wait(win, 2500);
    await shot(win, "eumail-conversation.png");
    var g = about.document.querySelector('[data-cmd="cmd_replyall"]') || about.eumailConversation.foot.querySelector('[data-cmd="cmd_reply"]');
    g.click(); await wait(win, 2500);
    var ed = win.document.querySelector(".ec-editor");
    out.editor = ed && (ed.className || ed.id);
    if (ed) { var d = win.document.createElementNS("http://www.w3.org/1999/xhtml", "div"); d.textContent = "Torch and cards packed. See you at the harbour clock!"; ed.insertBefore(d, ed.firstChild); }
    await shot(win, "eumail-write.png");
  }
})();
