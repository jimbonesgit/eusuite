// translate_test.py: appended to the throwaway install's eumail.cfg. Opens mails in several languages and
// writes what eumail's translate line did to <profile>/eumail-test-translate.json. The translator itself is
// a stand-in (it writes the words in capitals): the real one needs a language's files from Mozilla, and a
// test fetches nothing. Telling the language, the engine's own lists and its process are the real ones.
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
  async function until(win, fn, ms) { var e = Date.now() + (ms || 15000); while (Date.now() < e) { try { var v = fn(); if (v) return v; } catch (x) {} await wait(win, 50); } return null; }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    (async function () {
      try { await run(win); } catch (e) { out.errors.push(String(e) + "\n" + e.stack); }
      out.console = Services.console.getMessageArray().map(function (m) { return String(m.message || m); }).filter(function (t) { return /eumail ui|eumail translate|EumailTranslate/i.test(t); }).slice(-20);
      out.stage = "done"; save(win);
    })();
  }, "mail-startup-done");
  async function run(win) {
    var T = ChromeUtils.importESModule("resource://eumail-ui/EumailTranslate.sys.mjs");
    var asked = [];
    T.hooks.translator = async function (from, to) {
      asked.push(from + ">" + to);
      return { translate: async function (html) { return html.replace(/(^|>)([^<]*)/g, function (m, a, b) { return a + b.toUpperCase(); }); } };
    };
    win.resizeTo(1300, 860);
    var tabmail = win.document.getElementById("tabmail");
    var about = await until(win, function () { var a = tabmail.currentAbout3Pane; return a && a.threadTree && a; });
    var inbox;
    for (var acct of MailServices.accounts.accounts) for (var f of acct.incomingServer.rootFolder.descendants) { if (acct.incomingServer.type == "pop3" && f.name == "Inbox") inbox = f; }
    try { inbox.updateFolder(null); } catch (e) {}
    await wait(win, 1500);
    about.displayFolder(inbox.URI);
    await until(win, function () { return about.gFolder == inbox && about.gDBView && about.gDBView.rowCount > 3; });
    await wait(win, 1000);
    var rowOf = function (subject) { for (var i = 0; i < about.gDBView.rowCount; i++) if (about.gDBView.getMsgHdrAt(i).mime2DecodedSubject == subject) return i; return -1; };
    var mw = function () { return about.messageBrowser.contentWindow; };
    var body = function () { return mw().getMessagePaneBrowser().contentDocument.body; };
    var txt = function () { var c = body().cloneNode(true); c.querySelectorAll('[class*="header-part"], .moz-main-header').forEach(function (x) { x.remove(); }); return c.textContent.replace(/\s+/g, " ").trim(); };
    var headers = function () { var h = body().querySelector('[class*="header-part"], .moz-main-header'); return h ? h.textContent.replace(/\s+/g, " ").trim().slice(0, 30) : "(none)"; };
    var line = function () { var l = mw().document.getElementById("eumailTranslate"); if (!l) return null;
      return { hidden: l.hidden, text: l.querySelector(".eumail-translate-text").textContent, act: l.querySelector(".eumail-translate-act").hidden ? "" : l.querySelector(".eumail-translate-act").textContent,
               never: l.querySelector(".eumail-translate-never").hidden ? "" : l.querySelector(".eumail-translate-never").textContent }; };
    var click = function (cls) { mw().document.querySelector("#eumailTranslate ." + cls).click(); };
    var show = async function (subject) {
      about.threadTree.selectedIndex = -1; await wait(win, 200);
      about.threadTree.selectedIndex = rowOf(subject);
      await wait(win, 2500);
    };
    out.engineSwitch = Services.prefs.getBoolPref("browser.translations.enable", false);
    out.own = ChromeUtils.importESModule("resource://gre/actors/TranslationsParent.sys.mjs").TranslationsParent.getPreferredLanguages();

    // 1. a German mail (HTML): translated at once, the line says so, the mail's own markup kept
    await show("Gartenplan");
    var b = body(), a = b.querySelector("a");
    out.german = { line: line(), text: txt().slice(0, 60), link: a ? a.getAttribute("href") : null, headers: headers(), html: b.innerHTML.slice(0, 300), asked: asked.slice() };
    // 2. back to the original, and to the translation again
    click("eumail-translate-act"); await wait(win, 200);
    out.original = { line: line(), text: txt().slice(0, 60) };
    click("eumail-translate-act"); await wait(win, 200);
    out.again = { line: line(), text: txt().slice(0, 60), asked: asked.length };
    // 3. a mail in the person's language: nothing shown, nothing touched
    await show("Garden plan");
    out.english = { line: line(), text: txt().slice(0, 40), asked: asked.length };
    // 4. too few words to tell
    await show("Kurz");
    out.short = { line: line(), text: txt() };
    // 5. a plain-text French mail: its paragraphs stay paragraphs
    await show("Le jardin");
    var pre = body().querySelector("pre") || body();
    out.french = { line: line(), blank: (pre.textContent.match(/\n[ \t]*\n/g) || []).length, text: pre.textContent.trim().slice(0, 40), asked: asked.slice(-1)[0] };
    // 6. "ask": the line offers, nothing is done until asked
    T.setMode("ask");
    var n = asked.length;
    await show("Gartenplan");
    out.ask = { line: line(), text: txt().slice(0, 30), asked: asked.length - n };
    click("eumail-translate-act"); await wait(win, 800);
    out.asked = { line: line(), text: txt().slice(0, 30) };
    // 7. never German: the original is back, the language is kept, the next German mail is left alone
    click("eumail-translate-never"); await wait(win, 300);
    out.never = { line: line(), text: txt().slice(0, 30), pref: Services.prefs.getCharPref("eumail.translate.never", "") };
    T.setMode("auto");
    await show("Le jardin"); await show("Gartenplan");
    out.neverAfter = { line: line(), text: txt().slice(0, 30) };
    // 8. off: French is left alone too
    T.setMode("off");
    await show("Garden plan"); await show("Le jardin");
    out.off = { line: line(), text: txt().slice(0, 30) };
    T.setMode("auto");
    // 8½. the mail's own menu: "Translate this mail" is there on any mail, and translates even a language set to never
    await show("Gartenplan");
    var ctx = mw().document.getElementById("mailContext"), item = mw().document.getElementById("eumailTranslateItem");
    if (ctx && item) ctx.dispatchEvent(new (mw().Event)("popupshowing"));
    out.menu = { exists: !!item, hidden: item ? item.hidden : null, label: item ? item.getAttribute("label") : null, lineBefore: line() };
    if (item) { item.doCommand ? item.doCommand() : item.dispatchEvent(new (mw().Event)("command")); }
    await wait(win, 1200);
    if (ctx && item) ctx.dispatchEvent(new (mw().Event)("popupshowing"));
    out.menuAsked = { line: line(), text: txt().slice(0, 30), label: item ? item.getAttribute("label") : null };
    // 8¾. the family's door asks (translate_test.py does, as eumessages would): the stand-in translator still answers
    Services.prefs.clearUserPref("eumail.translate.never");
    var asksBefore = asked.length;
    out.stage = "door"; save(win);
    var over = Services.dirsvc.get("ProfD", Ci.nsIFile); over.append("door-asked");
    await until(win, function () { return over.exists(); }, 60000);
    out.door = { made: asked.length - asksBefore, never: Services.prefs.getCharPref("eumail.translate.never", "") };
    // 9. the real parts, as far as they go without a language's files: the translator's code loads here, the
    // engine's own process starts, and the real plan for German words names a pair
    T.hooks.translator = null;
    try { out.module = typeof ChromeUtils.importESModule("chrome://global/content/translations/Translator.mjs").Translator.create; } catch (e) { out.module = String(e); }
    Services.prefs.clearUserPref("eumail.translate.never");
    // 9b. the file source: a file is taken only if it is the one the list names; kept; not fetched twice
    try {
      var src = T.source("translations-models-v2"), port = Services.prefs.getIntPref("eumail.test.port");
      Services.prefs.setCharPref("eumail.translate.files", "http://127.0.0.1:" + port + "/");
      var rec = function (loc, hash) { return { id: "test-" + loc, attachment: { location: loc, size: 11, hash: hash } }; };
      var okHash = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9";   // of "hello world"
      var first = await src.attachments.download(rec("good.bin", okHash));
      var second = await src.attachments.download(rec("good.bin", okHash));
      var refused = ""; try { await src.attachments.download(rec("bad.bin", okHash)); } catch (e) { refused = String(e.message); }
      out.files = { first: first._source, bytes: first.buffer.byteLength, second: second._source, kept: await src.attachments.isDownloaded(rec("good.bin", okHash)), refused: refused,
                    badKept: await src.attachments.isDownloaded(rec("bad.bin", okHash)), list: (await src.get()).length, filtered: (await src.get({ filters: { sourceLanguage: "de", targetLanguage: "en" } })).length };
      Services.prefs.clearUserPref("eumail.translate.files");
    } catch (e) { out.files = "threw: " + e; }
    try { out.plan = await T.plan("Das ist ein Brief über den Garten und die Bäume, die wir im Herbst pflanzen wollen, bevor der Winter kommt."); } catch (e) { out.plan = String(e); }
    try { out.planOwn = await T.plan("This is a letter about the garden and the trees that we want to plant in autumn before the winter comes."); } catch (e) { out.planOwn = String(e); }
    try {
      var EP = ChromeUtils.importESModule("chrome://global/content/ml/EngineProcess.sys.mjs").EngineProcess;
      var got = await Promise.race([EP.getTranslationsEngineParent().then(function (p) { return p ? "started" : "nothing"; }), wait(win, 25000).then(function () { return "no answer in 25 s"; })]);
      out.process = got;
    } catch (e) { out.process = "threw: " + e; }
  }
})();
