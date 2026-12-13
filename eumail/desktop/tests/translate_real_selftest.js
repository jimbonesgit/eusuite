// translate_real_test.py: appended to the throwaway install's eumail.cfg. ONE real translation: a German
// mail, Mozilla's own lists and language files fetched from Mozilla (the only test that asks anything of
// Mozilla; run by hand, with Jim's word). Writes what happened to <profile>/eumail-test-translate.json.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var out = { errors: [] };
  function save(win) {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-translate.json");
    var t = new win.TextEncoder().encode(JSON.stringify(out));
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream); s.init(f, 0x02 | 0x08 | 0x20, 0o644, 0);
    var b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream); b.setOutputStream(s); b.writeByteArray(t); s.close();
  }
  function wait(win, ms) { return new Promise(function (r) { win.setTimeout(r, ms); }); }
  async function until(win, fn, ms) { var e = Date.now() + (ms || 15000); while (Date.now() < e) { try { var v = fn(); if (v) return v; } catch (x) {} await wait(win, 100); } return null; }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    (async function () {
      try { await run(win); } catch (e) { out.errors.push(String(e) + "\n" + e.stack); }
      out.console = Services.console.getMessageArray().map(function (m) { return String(m.message || m); }).filter(function (t) { return /eumail|translat|bergamot/i.test(t); }).slice(-30);
      out.stage = "done"; save(win);
    })();
  }, "mail-startup-done");
  async function run(win) {
    win.resizeTo(1300, 860);
    var tabmail = win.document.getElementById("tabmail");
    var about = await until(win, function () { var a = tabmail.currentAbout3Pane; return a && a.threadTree && a; });
    var inbox;
    for (var acct of MailServices.accounts.accounts) for (var f of acct.incomingServer.rootFolder.descendants) { if (acct.incomingServer.type == "pop3" && f.name == "Inbox") inbox = f; }
    try { inbox.updateFolder(null); } catch (e) {}
    await wait(win, 1500);
    about.displayFolder(inbox.URI);
    await until(win, function () { return about.gFolder == inbox && about.gDBView && about.gDBView.rowCount > 1; });
    await wait(win, 1000);
    var rowOf = function (subject) { for (var i = 0; i < about.gDBView.rowCount; i++) if (about.gDBView.getMsgHdrAt(i).mime2DecodedSubject == subject) return i; return -1; };
    var mw = function () { return about.messageBrowser.contentWindow; };
    var body = function () { return mw().getMessagePaneBrowser().contentDocument.body; };
    var txt = function () { var c = body().cloneNode(true); c.querySelectorAll('[class*="header-part"], .moz-main-header').forEach(function (x) { x.remove(); }); return c.textContent.replace(/\s+/g, " ").trim(); };
    var line = function () { var l = mw().document.getElementById("eumailTranslate"); if (!l) return null;
      return { hidden: l.hidden, text: l.querySelector(".eumail-translate-text").textContent, act: l.querySelector(".eumail-translate-act").hidden ? "" : l.querySelector(".eumail-translate-act").textContent }; };
    var settled = function () { var l = line(); return l && !l.hidden && l.act && !/^Translat(e|ing)/.test(l.text) ? l : (l && /could not|failed|not/i.test(l.text) && l.act ? l : null); };
    var show = async function (subject, ms) {
      about.threadTree.selectedIndex = -1; await wait(win, 300);
      var t0 = Date.now();
      about.threadTree.selectedIndex = rowOf(subject);
      await wait(win, 1500);
      var seen = []; var e = Date.now() + ms, l;
      while (Date.now() < e) { l = line(); var s = l ? l.text + " | " + l.act : "(no line)"; if (seen[seen.length - 1] != s) seen.push(s);
        if (l && l.act == "Show original") break; if (l && /could not|couldn.t|failed/i.test(l.text)) break; await wait(win, 200); }
      var a = body().querySelector("a");
      return { ms: Date.now() - t0, seen: seen, line: line(), text: txt(), link: a ? a.getAttribute("href") + " = " + a.textContent : null };
    };
    out.german = await show("Gartenplan", 420000);
    // the same mail again: the files are kept, so nothing is fetched and it is quick
    out.second = await show("Le jardin", 5000);   // French: only looked at long enough to see what the line offers
    out.again = await show("Gartenplan", 120000);
    // the original is the mail as it came
    mw().document.querySelector("#eumailTranslate .eumail-translate-act").click(); await wait(win, 300);
    out.original = { line: line(), text: txt().slice(0, 80) };
    var dir = Services.dirsvc.get("ProfD", Ci.nsIFile); dir.append("eumail-translate");
    out.kept = [];
    var walk = function (d, pre) { if (!d.exists()) return; for (var f of d.directoryEntries) { if (f.isDirectory()) walk(f, pre + f.leafName + "/"); else out.kept.push(pre + f.leafName + " " + f.fileSize); } };
    walk(dir, "");
  }
})();
