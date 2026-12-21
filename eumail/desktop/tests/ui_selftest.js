
// ui_test.py: appended to the throwaway install's eumail.cfg. Looks at what eumail's own
// module (layer/ui) did to the windows and writes it to <profile>/eumail-test-ui-<run>.json.
(function () {
  // the config's own scope has none of these names; take them from the program
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var run = getenv("EUMAIL_TEST_RUN_NO") || "1";
  var out = { run: run, errors: [] };
  function save() {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-ui-" + run + ".json");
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
  function consoleLines() {
    try {
      return Services.console.getMessageArray().map(function (m) { return String(m.message || m); })
        .filter(function (t) { return /eumail|EumailUi/i.test(t); }).slice(-20);
    } catch (e) { return [String(e)]; }
  }
  // The third start (Jim, 2026-12-14: "when i hit send, eumail was in browser tab, got glitchy jumped out full screened
  // appeared in drafts and deleted and again then finally in sent"): eumail lent to a stand-in host, with a stand-in
  // eushell, and an account whose Drafts and Sent are on a mail server (imap_standin.py, on this machine).
  async function lentAndServer(win) {
    var doc = win.document, root = doc.documentElement;
    var C = ChromeUtils.importESModule("resource://eumail-ui/EumailCompose.sys.mjs");
    var { MailUtils } = ChromeUtils.importESModule("resource:///modules/MailUtils.sys.mjs");
    // TEST ONLY: the stand-in server lets any password in. Given at once: with two accounts the one inbox is the first
    // thing shown (EumailUnified), which looks into the server's Inbox, and a headless run cannot answer a password question
    try { MailServices.accounts.accounts.find(function (a) { return a.identities.some(function (i) { return i.email == "server@example.invalid"; }); }).incomingServer.password = "x"; } catch (e) { out.errors.push("password: " + e); }
    Services.prefs.setIntPref("eumail.compose.autosave_seconds", 0);
    Services.prefs.setIntPref("eumail.send.undo_seconds", 1);
    var write = async function (subject, identity) {
      var n0 = C._panes().length;
      win.MsgNewMessage(null);
      await until(win, function () { return C._panes().length > n0; }, 40);
      var p = C._panes()[C._panes().length - 1];
      await wait(win, 400);
      if (identity) p.fromSel.value = identity.key;
      p.toIn.value = "Anna <anna@example.invalid>"; p.subjectIn.value = subject; p.retitle(); p.setText("One."); p.changed();
      return p;
    };
    // lent: the test's host asks for eumail once this stage is written
    var L = out.lent = {};
    try {
      out.stage = "lend-me"; save();
      L.lent = !!(await until(win, function () { return root.hasAttribute("eu-lent"); }, 120));
      await wait(win, 1500);
      // a mail written in the docked pane and sent: nothing is said to the host or to eushell about the window
      var p = await write("Lent docked");
      await wait(win, 500);
      L.state0 = win.windowState; L.t0 = Date.now();
      p.send();
      await until(win, function () { return p.gone; }, 120);
      await wait(win, 3000);
      L.t1 = Date.now(); L.sent = !!p.sent; L.stillLent = root.hasAttribute("eu-lent"); L.state1 = win.windowState;
      // written in a tab of its own, sent, Undo: the mail is back, in its tab, to be written on
      p = await write("Lent tabbed");
      p.popOut(); await wait(win, 1200);
      L.inTab = !!p.tab;
      p.send();
      await until(win, function () { return p.held; }, 20);
      await wait(win, 300);
      p.held.finish(false);
      await wait(win, 1200);
      L.undo = { hidden: p.root.hidden, gone: !!p.gone, connected: p.root.isConnected, tab: !!p.tab, width: Math.round(p.root.getBoundingClientRect().width) };
      try { await p.discard(); } catch (e) {}
    } catch (e) { out.errors.push("lent: " + e + " @ " + e.stack); }
    // Drafts on a mail server: every copy the pane keeps there is listed once and gone once, at Send too
    var V = out.server = {};
    try {
      var id3 = MailServices.accounts.allIdentities.find(function (i) { return i.email == "server@example.invalid"; });
      var server = MailServices.accounts.accounts.find(function (a) { return a.identities.includes(id3); }).incomingServer;
      server.password = "x";
      server.QueryInterface(Ci.nsIImapIncomingServer).performExpand(null);
      var drafts = await until(win, function () { return MailUtils.getExistingFolder("imap://me@127.0.0.1/Drafts"); }, 120);
      V.found = !!drafts;
      await wait(win, 1500);
      var seen = {}, gone = {}, order = [];
      MailServices.mfn.addListener({
        msgAdded: function (h) { if (h.folder != drafts) return; seen[h.messageKey] = (seen[h.messageKey] || 0) + 1; order.push("seen " + h.messageKey); },
        msgsDeleted: function (hs) { for (var h of hs) { if (h.folder != drafts) continue; gone[h.messageKey] = (gone[h.messageKey] || 0) + 1; order.push("gone " + h.messageKey); } },
      }, MailServices.mfn.msgAdded | MailServices.mfn.msgsDeleted);
      var listed = function () { var l = []; try { for (var h of drafts.messages) l.push(h.messageKey); } catch (e) {} return l; };
      var ps = await write("Server mail", id3);
      V.from = ps.identity && ps.identity.email;
      for (var text of ["One.", "One.\nTwo.", "One.\nTwo.\nThree."]) {
        ps.setText(text); ps.changed();
        await ps.save();
        await wait(win, 2000);
      }
      await wait(win, 3000);
      V.beforeSend = listed();
      order.push("SEND");
      ps.send();
      await wait(win, 500);
      V.heldListed = listed();           // waiting out the Undo: the draft is still there, once
      await until(win, function () { return ps.gone; }, 160);
      await wait(win, 6000);
      V.sent = !!ps.sent; V.afterSend = listed(); V.seen = seen; V.gone = gone; V.order = order;
      // Send pressed while a save is still on its way to a slow server: the save's copy does not stay behind
      Services.prefs.setIntPref("eumail.send.undo_seconds", 0);
      out.stage = "slow-drafts"; save();
      await wait(win, 1500);
      var pw = await write("Slow mail", id3);
      pw.save().catch(function () {});
      await wait(win, 300);
      V.slowSaving = !!pw.saving;
      V.slowSent = await pw.sendNow();
      await wait(win, 8000);
      V.slowListed = listed().length;
    } catch (e) { out.errors.push("server drafts: " + e + " @ " + e.stack); }
  }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    out.stage = "mail-startup-done"; save();
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    (async function () {
      try {
        var doc = win.document, xs = Services.xulStore, M = "chrome://messenger/content/messenger.xhtml";
        out.title = doc.title;
        out.outer = [win.outerWidth, win.outerHeight];
        out.stored = { width: xs.getValue(M, "messengerWindow", "width"), height: xs.getValue(M, "messengerWindow", "height"),
                       sizemode: xs.getValue(M, "messengerWindow", "sizemode"), spaces: xs.getValue(M, "spacesToolbar", "hidden") };
        if (run == "3") { await lentAndServer(win); out.console = consoleLines(); out.stage = "done"; save(); return; }
        if (run != "1") { out.stage = "done"; save(); return; }
        // brand
        out.brandProps = Services.strings.createBundle("chrome://branding/locale/brand.properties").GetStringFromName("brandShortName");
        out.brandFluent = await new win.Localization(["branding/brand.ftl", "messenger/preferences/preferences.ftl"]).formatValue("trademarkInfo");
        var l10n = new win.Localization(["branding/brand.ftl", "messenger/aboutDialog.ftl"]);
        out.aboutTitle = await l10n.formatValue("about-dialog-title");
        var reg = Cc["@mozilla.org/chrome/chrome-registry;1"].getService(Ci.nsIChromeRegistry);
        out.logo = reg.convertChromeURL(Services.io.newURI("chrome://branding/content/icon48.png")).spec;
        out.logoSvg = reg.convertChromeURL(Services.io.newURI("chrome://branding/content/about-logo.svg")).spec;
        // defaults
        out.startPage = Services.prefs.getCharPref("mailnews.start_page.url", "");
        out.autoHide = Services.prefs.getBoolPref("mail.tabs.autoHide");
        out.openBehavior = Services.prefs.getIntPref("mail.openMessageBehavior");
        out.conversation = Services.prefs.getBoolPref("eumail.conversation", false);
        // the gear and the side bar
        await until(win, function () { return doc.getElementById("eumail-gear"); });
        var gear = doc.getElementById("eumail-gear");
        // the tones (EuTones.sys.mjs): the family's grounds as they stand now, on the window and in the start page's own document; off by the gear's switch and back
        try {
          var tide = ChromeUtils.importESModule("resource://eumail-ui/eu-tide.mjs").euTideVars();
          var d1 = function () { return win.getComputedStyle(root0).getPropertyValue("--eu-d1").trim().toUpperCase(); };
          var root0 = doc.documentElement;
          out.tones = { now: d1(), want: tide["--eu-d1"] };
          var mails = win.document.getElementById("tabmail").currentAbout3Pane;
          out.tones.list = mails.getComputedStyle(mails.document.getElementById("folderPane")).backgroundColor;
          out.tones.want0 = tide["--eu-d0"];
          Services.prefs.setBoolPref("eu.tones", false);
          await wait(win, 600); out.tones.off = d1();
          var said = win.PathUtils.join(Services.env.get("XDG_CONFIG_HOME"), "eu", "tones", "eumail");
          out.tones.file = (await win.IOUtils.readUTF8(said)).trim();
          Services.prefs.setBoolPref("eu.tones", true);
          await wait(win, 600); out.tones.again = d1(); out.tones.file2 = (await win.IOUtils.readUTF8(said)).trim();
        } catch (e) { out.errors.push("tones: " + e); }
        out.gear = !!gear;
        out.gearBeforeAppMenu = !!gear && gear.nextElementSibling && gear.nextElementSibling.id == "button-appmenu";
        out.spacesHidden = win.gSpacesToolbar.isHidden;
        try {
          var shown = function (id) { var e = doc.getElementById(id); return e ? !e.hidden && win.getComputedStyle(e).display != "none" : null; };
          var ids = ["spacesToolbar", "spacesPinnedButton", "today-pane-panel", "tasksMenu", "menu_goChat", "appmenu-new-calendar"];
          var look = function () { var o = {}; ids.forEach(function (i) { o[i] = shown(i); }); return o; };
          out.mailOnly = { on: look(), keyOff: doc.getElementById("key_addressbook") ? doc.getElementById("key_addressbook").hasAttribute("disabled") : null };
          Services.prefs.setBoolPref("eumail.mailOnly", false); await wait(win, 400);
          out.mailOnly.off = look();
          out.mailOnly.keyBack = doc.getElementById("key_addressbook") ? !doc.getElementById("key_addressbook").hasAttribute("disabled") : null;
          Services.prefs.clearUserPref("eumail.mailOnly"); await wait(win, 400);
          out.mailOnly.again = look();
        } catch (e) { out.errors.push("mail only: " + e); }
        if (gear) {
          gear.click();
          out.gearMenu = Array.from(doc.getElementById("eumail-gear-menu").children).map(function (m) { return m.getAttribute("label") || "-"; });
          out.gearArrives = Array.from(doc.querySelectorAll("#eumail-gear-arrives > menupopup > *")).map(function (m) { return m.getAttribute("label") || "-"; });
          var shot = async function (w, name) {   // --look: a picture of what is drawn
            if (!Services.prefs.getBoolPref("eumail.test.look", false)) return;
            await wait(win, 500);
            var bmp = await w.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black");
            var c = w.document.createElementNS("http://www.w3.org/1999/xhtml", "canvas"); c.width = bmp.width; c.height = bmp.height; c.getContext("2d").drawImage(bmp, 0, 0);
            var bytes = new Uint8Array(await (await new Promise(function (r) { c.toBlob(r, "image/png"); })).arrayBuffer());
            await win.IOUtils.write(win.PathUtils.join(Services.dirsvc.get("ProfD", Ci.nsIFile).path, name), bytes);
          };
          await shot(win, "look-gear.png");
          doc.getElementById("eumail-gear-menu").hidePopup();
          // eumail's settings page, opened from the gear: its groups, a switch both ways, the search, one tab of it
          try {
            var SP = out.settings = {}, tm0 = doc.getElementById("tabmail"), tabs0 = tm0.tabInfo.length;
            var gearItem = async function (label) {
              gear.click(); await wait(win, 200);
              var m = Array.from(doc.getElementById("eumail-gear-menu").children).find(function (x) { return x.getAttribute("label") == label; });
              doc.getElementById("eumail-gear-menu").hidePopup(); m.doCommand();
            };
            await gearItem("Open eumail's settings");
            var sb = await until(win, function () { var t = tm0.currentTabInfo, d = t.browser && t.browser.contentDocument; return d && d.querySelector("#groups .row") && t.browser; }, 40);
            SP.opened = !!sb; SP.url = tm0.currentTabInfo.browser.currentURI.spec;
            var sw = sb.contentWindow, sd = sb.contentDocument;
            SP.tabTitle = tm0.currentTabInfo.title;
            var rowsOf = function () { return Array.from(sd.querySelectorAll("#groups .row, #groups .kind")).filter(function (r) { return !r.hidden; }); };
            var label = function (r) { return (r.querySelector(".words > div") || r).textContent; };
            SP.groups = {};
            for (var g of sd.querySelectorAll("#groups section")) SP.groups[g.querySelector("h2").textContent] = Array.from(g.querySelectorAll(".row, .kind")).map(label);
            SP.says = sd.body.textContent;
            var rowOf = function (t) { return rowsOf().find(function (r) { return label(r) == t; }); };
            var boxOf = function (t) { return rowOf(t).querySelector("input, select, button"); };
            // a switch on the page turns the setting; the setting changed elsewhere turns the switch
            SP.live = [boxOf("Show empty folders").checked]; boxOf("Show empty folders").click();
            SP.live.push(Services.prefs.getBoolPref("eumail.folders.show_empty"));
            Services.prefs.setBoolPref("eumail.folders.show_empty", false); await wait(win, 300);
            SP.live.push(boxOf("Show empty folders").checked);
            // every yes/no line turns what it says, and back
            SP.flips = {};
            var before = function () { var o = {}; for (var b of ["eumail.", "eu."]) for (var n of Services.prefs.getChildList(b)) if (Services.prefs.getPrefType(n) == 128) o[n] = Services.prefs.getBoolPref(n); return o; };
            for (var r of rowsOf()) {
              var x = r.querySelector("input.switch"); if (!x || x.disabled || /Side bar/.test(label(r))) continue;
              var a = before(), was = x.checked; x.click(); await wait(win, 120); var b2 = before();
              SP.flips[label(r)] = Object.keys(b2).filter(function (n) { return a[n] !== b2[n]; });
              if (x.checked == was) SP.flips[label(r)].push("the switch did not stay");
              x.click(); await wait(win, 120);
              var c2 = before(); if (Object.keys(c2).some(function (n) { return a[n] !== c2[n]; })) SP.flips[label(r)].push("not back");
            }
            // one that needs another
            Services.prefs.setBoolPref("eumail.compose.pane", false); await wait(win, 300);
            SP.needs = [boxOf("Replies and forwards there too").disabled]; Services.prefs.setBoolPref("eumail.compose.pane", true); await wait(win, 300);
            SP.needs.push(boxOf("Replies and forwards there too").disabled);
            // choices
            var choose = function (box, v) { box.value = v; box.dispatchEvent(new sw.Event("change", { bubbles: true })); };
            choose(boxOf("Undo send"), "0"); SP.undo = [Services.prefs.getIntPref("eumail.send.undo_seconds")]; choose(boxOf("Undo send"), "10"); SP.undo.push(Services.prefs.getIntPref("eumail.send.undo_seconds"));
            boxOf("Each mail separately, no conversations").click(); SP.threads = [Services.prefs.getCharPref("eumail.threads")]; boxOf("One entry per conversation, everyone in it named").click(); SP.threads.push(Services.prefs.getCharPref("eumail.threads"));
            var tr0 = Services.prefs.getCharPref("eumail.translate"); boxOf("Offer to translate").click(); SP.translate = Services.prefs.getCharPref("eumail.translate"); Services.prefs.setCharPref("eumail.translate", tr0);
            boxOf("Light").click(); SP.light = await until(win, function () { return Services.prefs.getCharPref("extensions.activeThemeID") == "thunderbird-compact-light@mozilla.org"; }, 20);
            await shot(sw, "look-settings-light.png");
            boxOf("Dark").click(); SP.dark = await until(win, function () { return Services.prefs.getCharPref("extensions.activeThemeID") == "thunderbird-compact-dark@mozilla.org" && boxOf("Dark").checked; }, 20);
            // how an account's new mail arrives, changed here and said again
            choose(boxOf("Test account"), "15"); await wait(win, 400);
            SP.arrives = [rowOf("Test account").querySelector(".note").textContent]; choose(boxOf("Test account"), "0"); await wait(win, 400);
            SP.arrives.push(rowOf("Test account").querySelector(".note").textContent);
            await shot(sw, "look-settings.png");
            sd.scrollingElement.scrollTop = 900; await shot(sw, "look-settings-2.png"); sd.scrollingElement.scrollTop = 99999; await shot(sw, "look-settings-3.png");
            SP.scrolls = sd.scrollingElement.scrollTop > 300; SP.wide = sd.documentElement.scrollWidth <= sd.documentElement.clientWidth;
            sd.scrollingElement.scrollTop = 0;
            SP.select = sw.getComputedStyle(rowOf("Gmail's keys").querySelector(".note")).userSelect; SP.ground = sw.getComputedStyle(sd.body).backgroundColor;
            // the search
            var find = sd.getElementById("find"), ask = function (t) { find.value = t; find.dispatchEvent(new sw.Event("input")); return rowsOf().map(label); };
            SP.find = ask("gmail label"); await shot(sw, "look-settings-find.png");
            SP.findNone = [ask("zebra").length, sd.getElementById("none").textContent]; SP.findAll = ask("").length;
            // opened again: the same tab
            tm0.switchToTab(0); await gearItem("Open eumail's settings"); await wait(win, 400);
            SP.tabs = tm0.tabInfo.length - tabs0; SP.there = tm0.currentTabInfo.browser == sb;
            // Arrange tiles, from this page: the first folder tab's empty mail area, being arranged
            await gearItem("Arrange tiles");
            var ar = await until(win, function () { var a3 = tm0.currentAbout3Pane; return a3 && a3.eumailGrid && a3.eumailGrid.arranging && a3; }, 20);
            SP.arranging = !!ar; if (ar) ar.eumailGrid.setArranging(false);
            for (var t of tm0.tabInfo.slice()) if (t.browser == sb) tm0.closeTab(t);
          } catch (e) { out.errors.push("settings page: " + e + " @ " + e.stack); }
        }
        // the 3-pane: folders, a mail open, closed again
        var tabmail = doc.getElementById("tabmail");
        var about = await until(win, function () { return tabmail.currentAbout3Pane && tabmail.currentAbout3Pane.folderTree && tabmail.currentAbout3Pane; });
        var inbox = null;
        for (var acct of MailServices.accounts.accounts) {
          inbox = inbox || acct.incomingServer.rootFolder.getFolderWithFlags(Ci.nsMsgFolderFlags.Inbox);
        }
        // the made-up folders have no summary yet: build each one's (as opening it would)
        for (var sub of inbox.server.rootFolder.descendants) { try { sub.updateFolder(null); } catch (e) {} }
        about.displayFolder(inbox.URI);
        await until(win, function () { return about.gDBView && about.gDBView.rowCount > 0; });
        await wait(win, 800);
        about.eumailSweepFolders();
        var rows = {};
        for (var row of about.folderTree.querySelectorAll("li[is='folder-tree-row']")) {
          var f = MailServices.folderLookup.getFolderForURL(row.uri);
          if (f && !f.isServer) rows[f.name] = { hidden: row.classList.contains("eumail-empty"), total: f.getTotalMessages(true),
                                                 display: about.getComputedStyle(row).display };
        }
        out.folders = rows;
        Services.prefs.setBoolPref("eumail.folders.show_empty", true);
        await wait(win, 600);
        out.foldersShownAll = Array.from(about.folderTree.querySelectorAll("li.eumail-empty")).length == 0;
        Services.prefs.clearUserPref("eumail.folders.show_empty");
        out.closeBar = !!about.document.getElementById("eumailCloseMail");
        out.closeBarBefore = about.getComputedStyle(about.document.getElementById("eumailCloseBar")).display;
        about.threadTree.selectedIndex = 0;
        await until(win, function () { return !about.document.getElementById("messageBrowser").hidden || !about.document.getElementById("multiMessageBrowser").hidden
          || about.document.querySelector("conversation-view:not([hidden]), #eumailConversation:not([hidden])"); }, 40);
        out.mailShown = !about.document.getElementById("messageBrowser").hidden || !about.document.getElementById("multiMessageBrowser").hidden
          || !!about.document.querySelector("conversation-view:not([hidden]), #eumailConversation:not([hidden])");
        out.closeBarWhileShown = about.getComputedStyle(about.document.getElementById("eumailCloseBar")).display;
        out.conversationShown = !!about.eumailConversation && about.eumailConversation.visible;
        about.document.getElementById("eumailCloseMail").click();
        await wait(win, 500);
        out.afterClose = { selected: about.gDBView.selection.count, message: about.document.getElementById("messageBrowser").hidden,
                           multi: about.document.getElementById("multiMessageBrowser").hidden, web: about.document.getElementById("webBrowser").hidden,
                           bar: about.getComputedStyle(about.document.getElementById("eumailCloseBar")).display };
        var UI = ChromeUtils.importESModule("resource://eumail-ui/EumailUi.sys.mjs");
        // defaults brought from Gmail
        out.defaults = {
          replyOnTop: Services.prefs.getIntPref("mail.identity.default.reply_on_top"),
          sigBottom: Services.prefs.getBoolPref("mail.identity.default.sig_bottom"),
          archive: Services.prefs.getIntPref("mail.identity.default.archive_granularity"),
          rows: Services.prefs.getIntPref("mail.threadpane.cardsview.rowcount"),
          theme: Services.prefs.getCharPref("extensions.activeThemeID", ""),
          scan: Services.prefs.getIntPref("extensions.startupScanScopes"),
          autoDisable: Services.prefs.getIntPref("extensions.autoDisableScopes"),
          managed: Services.policies.status == Services.policies.ACTIVE,
        };
        Services.prefs.setBoolPref("eumail.layout.gmail", false);
        out.defaults.rowsOff = Services.prefs.getIntPref("mail.threadpane.cardsview.rowcount");
        Services.prefs.clearUserPref("eumail.layout.gmail");
        // the dark look
        out.dark = win.matchMedia("(prefers-color-scheme: dark)").matches;
        // Gmail's keys, pressed as a person would (trusted key events)
        try {
          var inboxRows = function () { return about.gDBView.rowCount; };
          about.displayFolder(inbox.URI);
          await until(win, function () { return about.gDBView && about.gDBView.rowCount > 0; });
          win.focus(); about.threadTree.table.body.focus();
          about.threadTree.selectedIndex = 0;
          await wait(win, 300);
          // only the inbox's count is the amber pill (Jim, 2026-12-09); every other folder's is plain figures
          out.counts = Array.from(about.document.querySelectorAll("#folderTree li")).filter(function (li) { return !li.dataset.serverType && li.querySelector(":scope > .container > .unread-count"); }).map(function (li) {
            var cs = about.getComputedStyle(li.querySelector(":scope > .container > .unread-count"));
            return { type: li.dataset.folderType || "", plain: cs.backgroundColor == "rgba(0, 0, 0, 0)" || cs.backgroundColor == "transparent" };
          });
          var tip = Cc["@mozilla.org/text-input-processor;1"].createInstance(Ci.nsITextInputProcessor);
          tip.beginInputTransactionForTests(win);
          var press = function (key, code, keyCode) { var ev = new win.KeyboardEvent("", { key: key, code: code, keyCode: keyCode }); tip.keydown(ev); tip.keyup(ev); };
          var first = about.gDBView.getMsgHdrAt(0);
          var rowsBefore = inboxRows();
          press("j", "KeyJ", 74); await wait(win, 400);
          out.keyJ = { index: about.threadTree.selectedIndex, junked: first.getStringProperty("junkscore") == "100", rows: inboxRows(), rowsBefore: rowsBefore };
          press("k", "KeyK", 75); await wait(win, 400);
          out.keyK = about.threadTree.selectedIndex;
          var flaggedBefore = about.gDBView.getMsgHdrAt(0).isFlagged;
          press("s", "KeyS", 83); await wait(win, 400);
          out.keyS = about.gDBView.getMsgHdrAt(0).isFlagged != flaggedBefore;
          press("s", "KeyS", 83); await wait(win, 300);
          Services.prefs.setBoolPref("eumail.keys.gmail", false);
          about.threadTree.selectedIndex = 0; await wait(win, 300);
          press("f", "KeyF", 70); await wait(win, 400);   // Thunderbird's own f: next message
          out.keysOff = about.threadTree.selectedIndex;
          Services.prefs.clearUserPref("eumail.keys.gmail");
          out.keyMap = ["j", "k", "e", "#", "r", "a", "c", "s", "/", "u"].map(function (k) { return UI.gmailKeyFor(k, k == "#"); });
          out.keyShiftLetter = UI.gmailKeyFor("j", true);
        } catch (e) { out.errors.push("keys: " + e + " @ " + e.stack); }
        // snooze: away now, back unread when its time comes
        try {
          var garden = null;
          for (var h of inbox.messages) { if (h.subject == "The plan for the garden") garden = h; }
          var mid = garden.messageId;
          inbox.markMessagesRead([garden], true);
          await UI.snoozeMessages([garden], Date.now() + 1200);
          await wait(win, 600);
          var snoozedF = inbox.server.rootFolder.getChildNamed("Snoozed");
          out.snoozeAway = { inInbox: !!inbox.msgDatabase.getMsgHdrForMessageID(mid), inSnoozed: !!(snoozedF && snoozedF.msgDatabase.getMsgHdrForMessageID(mid)) };
          await wait(win, 1200);
          out.snoozeWoke = await UI.wakeSnoozed();
          await wait(win, 600);
          var back = inbox.msgDatabase.getMsgHdrForMessageID(mid);
          out.snoozeBack = { inInbox: !!back, unread: !!back && !back.isRead, inSnoozed: !!snoozedF.msgDatabase.getMsgHdrForMessageID(mid) };
          out.snoozeTimes = UI.snoozeTimes(new Date(2026, 10, 23, 10, 0)).map(function (t) { return t[0] + " " + t[1].toISOString(); });
        } catch (e) { out.errors.push("snooze: " + e + " @ " + e.stack); }
        // Gmail labels under a mail's header
        try {
          var g2 = null;
          for (var h2 of inbox.messages) { if (h2.subject == "The plan for the garden") g2 = h2; }
          g2.setStringProperty("X-GM-LABELS", '"\\\\Inbox" Work "\\\\Important"');
          about.displayFolder(inbox.URI);
          await until(win, function () { return about.gDBView && about.gDBView.rowCount > 0; });
          var idx = -1;
          for (var i = 0; i < about.gDBView.rowCount; i++) { if (about.gDBView.getMsgHdrAt(i).messageId == g2.messageId) idx = i; }
          about.threadTree.selectedIndex = idx;
          var amWin = await until(win, function () { var mw = about.messageBrowser.contentWindow; return mw && mw.gMessage && mw.gMessage.messageId == g2.messageId && mw; }, 40);
          await wait(win, 500);
          var line = amWin && amWin.document.getElementById("eumailLabels");
          out.labels = line ? { text: line.querySelector(".eumail-labels-text").textContent, hidden: line.hidden } : null;
          out.labelNames = UI.labelNames('"\\\\Inbox" "My label" \\Starred');
          about.eumailCloseMail();
        } catch (e) { out.errors.push("labels: " + e + " @ " + e.stack); }
        // search with Gmail's words: a saved search "Search"
        try {
          var count = async function (text) {
            UI.gmailSearch(win, text);
            await until(win, function () { return about.gFolder && about.gFolder.name == "Search" && about.gDBView; }, 20);
            await wait(win, 1500);
            return about.gDBView ? about.gDBView.rowCount : -1;
          };
          out.search = {
            words: UI.hasGmailWords("from:anna lunch") && !UI.hasGmailWords("plain words"),
            none: await count("from:nobody-at-all"),
            attachmentFirst: await count("has:attachment"),
            fromAnna: await count("from:anna"),
            subject: await count("subject:garden"),
            plain: await count("from:carla garden"),
            plainString: (function () { try { return ChromeUtils.importESModule("resource:///modules/VirtualFolderWrapper.sys.mjs").VirtualFolderHelper.wrapVirtualFolder(about.gFolder).searchString; } catch (e) { return String(e); } })(),
            attachment: await count("has:attachment"),
            inKept: await count("in:kept"),
            folder: about.gFolder && about.gFolder.name,
          };
          var box = doc.querySelector("global-search-bar");
          out.search.box = !!box;
          if (box) {
            box.dispatchEvent(new win.CustomEvent("search", { detail: "from:ben" }));
            await wait(win, 1500);
            out.search.fromBox = about.gDBView ? about.gDBView.rowCount : -1;
          }
        } catch (e) { out.errors.push("search: " + e + " @ " + e.stack); }
        // undo send: held, then Undo brings the window back and nothing leaves
        try {
          var fields = Cc["@mozilla.org/messengercompose/composefields;1"].createInstance(Ci.nsIMsgCompFields);
          fields.to = "someone@example.invalid"; fields.subject = "Undo test"; fields.body = "Hello.";
          var params = Cc["@mozilla.org/messengercompose/composeparams;1"].createInstance(Ci.nsIMsgComposeParams);
          params.composeFields = fields; params.type = Ci.nsIMsgCompType.New; params.format = Ci.nsIMsgCompFormat.PlainText;
          params.identity = MailServices.accounts.defaultAccount.defaultIdentity;
          MailServices.compose.OpenComposeWindowWithParams(null, params);
          var cw = await until(win, function () { var w = Services.wm.getMostRecentWindow("msgcompose"); return w && w.document.readyState == "complete" && w.gMsgCompose && w; }, 60);
          await wait(win, 1500);
          cw.GenericSendMessage(Ci.nsIMsgCompDeliverMode.Now);
          await until(win, function () { return cw.eumailHeld; }, 20);
          var bar = doc.querySelector(".eumail-undo-send");
          out.undo = { held: !!cw.eumailHeld, bar: bar ? bar.textContent : null };
          cw.eumailHeld.finish(false);
          await wait(win, 1000);
          out.undo.afterUndo = { open: !cw.closed, bar: !!doc.querySelector(".eumail-undo-send"), sending: !!cw.gSendOperationInProgress };
          try { cw.SetContentAndBodyAsUnmodified(); } catch (e) {}
          cw.gMsgCompose && (cw.gMsgCompose.bodyModified = false);
          cw.close();
        } catch (e) { out.errors.push("undo send: " + e + " @ " + e.stack); }
        // ── the composer in the main window (MAIL-6), Send later, labels, eumeter, Open with ──
        var C = ChromeUtils.importESModule("resource://eumail-ui/EumailCompose.sys.mjs");
        var composeWindows = function () { var n = 0; for (var w of Services.wm.getEnumerator("msgcompose")) { if (!w.closed) n++; } return n; };
        var foldersWith = function (flag, subject) {
          var n = 0;
          for (var srv of MailServices.accounts.allServers) {
            for (var f of srv.rootFolder.descendants) {
              if (!(f.flags & flag)) continue;
              try { for (var h of f.messages) { if (h.mime2DecodedSubject == subject) n++; } } catch (e) {}
            }
          }
          return n;
        };
        var D = Ci.nsMsgFolderFlags.Drafts, S = Ci.nsMsgFolderFlags.SentMail;
        var cm = out.compose = {};
        try {
          cm.dock = !!doc.getElementById("eumail-compose-dock");
          cm.routed = !!(win.ComposeMessage && win.ComposeMessage.eumail);
          cm.commandLine = (function () { try { return Services.catMan.getCategoryEntry("command-line-handler", "a-eumail-compose"); } catch (e) { return null; } })();
          var before = composeWindows();
          win.MsgNewMessage(null);   // Thunderbird's own Write
          await until(win, function () { return C._panes().length == 1; }, 20);
          var p = C._panes()[0];
          await wait(win, 400);
          cm.opened = !!p;
          cm.noWindow = composeWindows() == before;
          cm.parent = p.root.parentNode && p.root.parentNode.id;
          var r1 = p.root.getBoundingClientRect(), tp = doc.getElementById("tabpanelcontainer").getBoundingClientRect();
          cm.corner = { right: Math.round(win.innerWidth - r1.right), gapBottom: Math.round(tp.bottom - r1.bottom), overMail: r1.top >= tp.top && r1.bottom <= tp.bottom + 1 };
          cm.focusTo = doc.activeElement == p.toIn;
          // typing a j in the text writes a j and moves nothing in the mail list
          var tip2 = Cc["@mozilla.org/text-input-processor;1"].createInstance(Ci.nsITextInputProcessor);
          tip2.beginInputTransactionForTests(win);
          var key = function (k, code, kc) { var ev = new win.KeyboardEvent("", { key: k, code: code, keyCode: kc }); tip2.keydown(ev); tip2.keyup(ev); };
          about.threadTree.selectedIndex = 0;
          await wait(win, 300);
          p.editor.focus();
          var selBefore = about.threadTree.selectedIndex;
          key("j", "KeyJ", 74); key("k", "KeyK", 75); await wait(win, 300);
          cm.typed = p.editor.textContent;
          cm.listStill = about.threadTree.selectedIndex == selBefore;
          // the title, folding, the tab and back
          p.toIn.value = "Anna <anna@example.invalid>"; p.subjectIn.value = "Pane test"; p.retitle(); p.changed();
          cm.title = p.titleEl.textContent;
          p.minimise(true); await wait(win, 100);
          cm.folded = p.root.classList.contains("min") && p.bodyEl.getBoundingClientRect().height == 0 && p.root.getBoundingClientRect().height < 60;
          p.minimise(false);
          p.popOut(); await wait(win, 300);
          cm.tab = { mode: tabmail.currentTabInfo.mode.name, title: tabmail.currentTabInfo.title, inside: p.root.parentNode == tabmail.currentTabInfo.panel, windows: composeWindows() == before };
          p.popIn(); await wait(win, 300);
          cm.back = p.root.parentNode.id == "eumail-compose-dock" && !tabmail.tabInfo.some(function (t) { return t.mode.name == "eumailCompose"; });
          // Drafts: saved, saved again = still one copy
          p.setText("Hello from the pane.\nSecond line.");
          await p.save();
          await wait(win, 800);
          cm.draft1 = foldersWith(D, "Pane test");
          p.editor.appendChild(doc.createElementNS("http://www.w3.org/1999/xhtml", "div")).textContent = "Third line.";
          await p.save();
          await wait(win, 1500);
          cm.draft2 = foldersWith(D, "Pane test");
          // a second pane stands to the left of the first
          win.MsgNewMessage(null);
          await until(win, function () { return C._panes().length == 2; }, 20);
          var p2 = C._panes()[1];
          await wait(win, 300);
          cm.stacked = p2.root.getBoundingClientRect().right <= p.root.getBoundingClientRect().left + 1;
          await p2.discard();
          cm.afterDiscard = C._panes().length;
          // a file attached, sent: Undo first, then the real send (the test's SMTP server), a Sent copy, the draft gone
          var file = Services.dirsvc.get("ProfD", Ci.nsIFile); file.append("notes.txt");
          var fo = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream);
          fo.init(file, 0x02 | 0x08 | 0x20, 0o644, 0); fo.write("eumail notes\n", 13); fo.close();
          p.addFile(file);
          p.send();
          await until(win, function () { return p.held; }, 10);
          cm.held = { hidden: p.root.hidden, bar: (doc.querySelector(".eumail-undo-send:not(.quiet)") || {}).textContent || null };
          p.held.finish(false);
          await wait(win, 300);
          cm.undone = !p.root.hidden && !p.gone;
          p.send();
          await until(win, function () { return p.held; }, 10);
          p.held.finish(true);
          await until(win, function () { return p.gone; }, 60);
          await wait(win, 2500);
          cm.sent = { gone: !!p.gone, sentFlag: !!p.sent, sentCopy: foldersWith(S, "Pane test"), drafts: foldersWith(D, "Pane test"), note: (doc.querySelector(".eumail-undo-send") || {}).textContent || null };
          if (!p.sent) cm.sendNote = p.noteEl.textContent;
          // a reply with Gmail's r, from the list: To, Re:, the quote, the replied mark after sending
          var garden = null;
          for (var gh of inbox.messages) { if (gh.subject == "The plan for the garden") garden = gh; }
          about.displayFolder(inbox.URI);
          await until(win, function () { return about.gDBView && about.gDBView.rowCount > 0; });
          for (var gi = 0; gi < about.gDBView.rowCount; gi++) { if (about.gDBView.getMsgHdrAt(gi).messageId == garden.messageId) about.threadTree.selectedIndex = gi; }
          await wait(win, 600);
          about.threadTree.table.body.focus();
          key("r", "KeyR", 82);
          await until(win, function () { return C._panes().length == 1 && C._panes()[0].subjectIn.value; }, 30);
          var pr = C._panes()[0];
          await wait(win, 1000);
          cm.reply = { to: pr.toIn.value, subject: pr.subjectIn.value, quote: !!pr.quote && pr.quote.includes("wrote:"), quoteBtn: !pr.quoteBtn.hidden,
                       references: pr.references, windows: composeWindows() == before, focus: doc.activeElement == pr.editor };
          pr.setText("Sounds good.");
          await pr.sendNow();
          await wait(win, 1500);
          cm.reply.replied = !!(garden.flags & Ci.nsMsgMessageFlags.Replied);
          // forward with Gmail's f
          about.threadTree.table.body.focus();
          key("f", "KeyF", 70);
          await until(win, function () { return C._panes().length == 1 && C._panes()[0].subjectIn.value; }, 30);
          var pf = C._panes()[0];
          await wait(win, 800);
          cm.forward = { subject: pf.subjectIn.value, body: pf.editor.textContent.includes("Forwarded Message"), to: pf.toIn.value };
          await pf.discard();
          // typed lines with blank lines between, no formatting, through the real send (the test's SMTP server):
          // the mail on the wire must have every line break (Jim, 2026-12-08 and again 2026-12-14)
          win.MsgNewMessage(null);
          await until(win, function () { return C._panes().length == 1; }, 20);
          var pl = C._panes()[0];
          pl.toIn.value = "anna@example.invalid"; pl.subjectIn.value = "Lines on the wire"; pl.setText("Hello Anna,\n\nFirst paragraph.\nSecond line.\n\nRobin");
          cm.linesSent = await pl.sendNow();
          await wait(win, 1500);
          // a draft opened from Drafts comes back into a pane
          win.MsgNewMessage(null);
          await until(win, function () { return C._panes().length == 1; }, 20);
          var pd = C._panes()[0];
          pd.toIn.value = "ben@example.invalid"; pd.subjectIn.value = "Draft again"; pd.setText("Kept for later.");
          await pd.save(); await pd.close();
          await wait(win, 1500);
          var dh = null, df = null;
          for (var srv2 of MailServices.accounts.allServers) { for (var f2 of srv2.rootFolder.descendants) { if (f2.flags & D) { for (var h2 of f2.messages) { if (h2.mime2DecodedSubject == "Draft again") { dh = h2; df = f2; } } } } }
          if (dh) {
            win.ComposeMessage(Ci.nsIMsgCompType.Draft, Ci.nsIMsgCompFormat.Default, df, [df.getUriForMsg(dh)]);
            await until(win, function () { return C._panes().length == 1 && C._panes()[0].subjectIn.value; }, 30);
            var pd2 = C._panes()[0];
            await wait(win, 500);
            cm.reopened = { subject: pd2.subjectIn.value, to: pd2.toIn.value, text: pd2.editor.textContent.includes("Kept for later."), windows: composeWindows() == before };
            await pd2.discard();
            await wait(win, 1500);
            cm.reopened.draftsAfterDiscard = foldersWith(D, "Draft again");
          }
          // a mailto: link and the command line
          var mt = C.parseMailto("mailto:anna@example.invalid?subject=Hi%20there&cc=ben@example.invalid&body=Line%201");
          cm.mailto = [mt.to, mt.subject, mt.cc, mt.body];
          var ca = C.parseComposeArg("to=carla@example.invalid,subject='Dinner tonight?'");
          cm.composeArg = [ca.to, ca.subject];
          if (Components.utils.createCommandLine) {
            var cl = Components.utils.createCommandLine(["-compose", "to=dora@example.invalid,subject='From outside'"], null, Ci.nsICommandLine.STATE_REMOTE_EXPLICIT);
            Cc["@eumeter.com/eumail/compose-command-line;1"].getService(Ci.nsICommandLineHandler).handle(cl);
            await until(win, function () { return C._panes().length == 1 && C._panes()[0].subjectIn.value; }, 30);
            var po = C._panes()[0];
            cm.fromOutside = po ? { to: po.toIn.value, subject: po.subjectIn.value, prevented: cl.preventDefault, windows: composeWindows() == before } : null;
            if (po) await po.discard();
          }
          // templates (canned replies): saved from a pane, put into another
          win.MsgNewMessage(null);
          await until(win, function () { return C._panes().length == 1; }, 20);
          var pt1 = C._panes()[0];
          pt1.subjectIn.value = "Canned answer"; pt1.setText("Thanks, I will answer this week.");
          await pt1.saveTemplate();
          await pt1.discard();
          await wait(win, 1500);
          win.MsgNewMessage(null);
          await until(win, function () { return C._panes().length == 1; }, 20);
          var pt2 = C._panes()[0];
          var th = null;
          for (var srv6 of MailServices.accounts.allServers) { for (var f6 of srv6.rootFolder.descendants) { if (f6.flags & Ci.nsMsgFolderFlags.Templates) { for (var h6 of f6.messages) { if (h6.mime2DecodedSubject == "Canned answer") th = h6; } } } }
          if (th) await pt2.insertTemplate(th);
          cm.template = { found: !!th, subject: pt2.subjectIn.value, text: pt2.editor.textContent.includes("Thanks, I will answer this week.") };
          await pt2.discard();
          // the pane off: Thunderbird's own window again
          Services.prefs.setBoolPref("eumail.compose.pane", false);
          cm.offTakes = C.enabled();
          Services.prefs.clearUserPref("eumail.compose.pane");
          cm.takes = [C.takes(Ci.nsIMsgCompType.New, 0, null, []), C.takes(Ci.nsIMsgCompType.New, Ci.nsIMsgCompFormat.OppositeOfDefault, null, []),
                      C.takes(Ci.nsIMsgCompType.Template, 0, null, ["x"])];
          // the gear says it
        } catch (e) { out.errors.push("compose: " + e + " @ " + e.stack); }
        // Send later: kept in Drafts, sent at its time, off the list
        var sl = out.later = {};
        try {
          sl.times = C.scheduleTimes(new Date(2026, 10, 23, 10, 0)).map(function (t) { return t[0] + " " + t[1].getDay() + " " + t[1].getHours(); });
          win.MsgNewMessage(null);
          await until(win, function () { return C._panes().length == 1; }, 20);
          var ps = C._panes()[0];
          ps.toIn.value = "carla@example.invalid"; ps.subjectIn.value = "Scheduled test"; ps.setText("Later, please.");
          await ps.schedule(Date.now() + 2500);
          await wait(win, 1200);
          var list = await C.readSchedule();
          sl.listed = list.map(function (e) { return e.subject; });
          sl.paneGone = !!ps.gone;
          sl.inDrafts = foldersWith(D, "Scheduled test");
          sl.early = await C.sendDue(false);
          await wait(win, 2500);
          sl.sent = await C.sendDue(false);
          await wait(win, 2000);
          sl.after = (await C.readSchedule()).length;
          sl.draftsAfter = foldersWith(D, "Scheduled test");
          sl.sentCopy = foldersWith(S, "Scheduled test");
          // cancelled: stays in Drafts, not sent
          win.MsgNewMessage(null);
          await until(win, function () { return C._panes().length == 1; }, 20);
          var ps2 = C._panes()[0];
          ps2.toIn.value = "carla@example.invalid"; ps2.subjectIn.value = "Cancelled test"; ps2.setText("Never mind.");
          await ps2.schedule(Date.now() + 1000);
          var l2 = await C.readSchedule();
          await C.cancelSchedule(l2[0].id);
          await wait(win, 1500);
          sl.cancelled = { sent: await C.sendDue(false), list: (await C.readSchedule()).length, drafts: foldersWith(D, "Cancelled test") };
        } catch (e) { out.errors.push("send later: " + e + " @ " + e.stack); }
        // labels: added (a copy in the label's folder), removed (only that copy), Thunderbird's copy of the labels kept up
        var lb2 = out.labelEdit = {};
        try {
          var srv3 = inbox.server, receipts = srv3.rootFolder.getChildNamed("Receipts");
          var dora = null;
          for (var h3 of inbox.messages) { if (h3.subject == "Lunch on Friday?") dora = h3; }
          lb2.choices = UI.labelChoices(srv3).map(function (c) { return c.name; });
          await UI.setLabel(dora, receipts, true, "Receipts");
          await wait(win, 800);
          lb2.added = { inReceipts: !!receipts.msgDatabase.getMsgHdrForMessageID(dora.messageId), inInbox: !!inbox.msgDatabase.getMsgHdrForMessageID(dora.messageId), labels: dora.getStringProperty("X-GM-LABELS") };
          await UI.setLabel(dora, receipts, false, "Receipts");
          await wait(win, 800);
          lb2.removed = { inReceipts: !!receipts.msgDatabase.getMsgHdrForMessageID(dora.messageId), inInbox: !!inbox.msgDatabase.getMsgHdrForMessageID(dora.messageId), labels: dora.getStringProperty("X-GM-LABELS") };
          lb2.withLabel = [UI.withLabel('"\\\\Inbox" Work', "Work", false), UI.withLabel('"\\\\Inbox"', "My label", true), UI.withLabel("", "Inbox", true)];
        } catch (e) { out.errors.push("labels edit: " + e + " @ " + e.stack); }
        // eumeter from a mail: the reminder over eumeter's family socket (the test's stand-in eumeter), the link
        var fm = out.family = {};
        try {
          var lunch = null;
          for (var h4 of inbox.messages) { if (h4.messageId == "lunch1@example.invalid") lunch = h4; }
          fm.link = UI.mailLink(lunch);
          fm.reply = await UI.remindInEumeter(lunch, new Date(2026, 10, 24, 8, 0).getTime());
          fm.menu = ["eumailCopyLink", "eumailRemind", "eumailPin", "eumailLabelsMenu"].map(function (id) { return !!about.document.getElementById(id); });
        } catch (e) { out.errors.push("family: " + e + " @ " + e.stack); }
        // Open with: the programs that take the kind, the attachment opened with one
        var ow = out.openWith = {};
        try {
          // the kind is the file's, not the sender's label
          var sys = function (e) { return { csv: "text/csv", md: "text/markdown", zip: "application/zip", bin: "application/octet-stream" }[e] || ""; };
          ow.kinds = [UI.kindOf("a.csv", "application/vnd.ms-excel", sys), UI.kindOf("notes.MD", "text/plain; charset=utf-8", sys), UI.kindOf("x.zip", "application/x-zip-compressed", sys),
            UI.kindOf("photo.heic", "application/octet-stream", sys), UI.kindOf("fwd.eml", "message/rfc822", sys), UI.kindOf("noext", "IMAGE/PNG", sys), UI.kindOf("x.bin", "image/png", sys), UI.kindOf(".hidden", "", sys)];
          ow.live = UI.attachmentKind({ name: "table.csv", contentType: "application/vnd.ms-excel" });
          var { AttachmentInfo: AI0 } = ChromeUtils.importESModule("resource:///modules/AttachmentInfo.sys.mjs");
          ow.wrapped = AI0.prototype.eumailKinds === true;
          var seenKind = null, probe = new AI0({ contentType: "application/vnd.ms-excel", url: "about:blank", name: "table.csv", uri: "", isExternalAttachment: false });
          Object.defineProperty(probe, "hasFile", { get: function () { seenKind = this.contentType; return false; } });
          await probe.open(win.browsingContext);
          ow.asked = seenKind; ow.after = probe.contentType;
          var apps = await UI.appsFor("text/plain");
          ow.apps = apps.map(function (a) { return a.name; });
          var testApp = apps.find(function (a) { return a.name == "Test viewer"; });
          var sentMsg = null;
          for (var srv5 of MailServices.accounts.allServers) { for (var f5 of srv5.rootFolder.descendants) { if (f5.flags & S) { for (var h5 of f5.messages) { if (h5.mime2DecodedSubject == "Pane test") sentMsg = h5; } } } }
          if (sentMsg && testApp) {
            var { MsgHdrToMimeMessage } = ChromeUtils.importESModule("resource:///modules/gloda/MimeMessage.sys.mjs");
            var mm = await new Promise(function (res) { MsgHdrToMimeMessage(sentMsg, null, function (h, m) { res(m); }, true, {}); });
            var a0 = mm && mm.allUserAttachments[0];
            ow.attachment = a0 ? a0.name : null;
            if (a0) {
              var { AttachmentInfo } = ChromeUtils.importESModule("resource:///modules/AttachmentInfo.sys.mjs");
              var info = new AttachmentInfo({ contentType: a0.contentType, url: a0.url, name: a0.name, uri: sentMsg.folder.getUriForMsg(sentMsg), isExternalAttachment: false });
              var tmp = await UI.openWith(info, testApp);
              ow.temp = tmp.path;
            }
          }
          ow.menu = !!about.messageBrowser.contentDocument.getElementById("eumailOpenWith") || !!(about.messageBrowser.contentWindow && about.messageBrowser.contentWindow.document.getElementById("eumailOpenWith"));
        } catch (e) { out.errors.push("open with: " + e + " @ " + e.stack); }
        // how often mail is checked, in words
        out.checked = ChromeUtils.importESModule("resource://eumail-ui/EumailUi.sys.mjs").checked().map(function (s) { return s.name + ": " + s.says; });
        // ── lent to another program: a single key does nothing until eumail itself was touched ──
        try {
          var kl = {}, rootEl = doc.documentElement, n0 = C._panes().length;
          var tip3 = Cc["@mozilla.org/text-input-processor;1"].createInstance(Ci.nsITextInputProcessor);
          tip3.beginInputTransactionForTests(win);
          var press = function (key, code, keyCode) { var ev = new win.KeyboardEvent("", { key: key, code: code, keyCode: keyCode }); tip3.keydown(ev); tip3.keyup(ev); };
          tabmail.switchToTab(0); await wait(win, 300);
          win.focus(); about.threadTree.table.body.focus(); await wait(win, 200);
          rootEl.setAttribute("eu-lent", "true");
          win.dispatchEvent(new win.Event("activate"));
          press("c", "KeyC", 67); await wait(win, 800);
          kl.untouched = C._panes().length - n0;
          about.threadTree.table.body.dispatchEvent(new about.MouseEvent("mousedown", { bubbles: true, composed: true }));
          press("c", "KeyC", 67); await until(win, function () { return C._panes().length > n0; }, 20);
          kl.touched = C._panes().length - n0;
          rootEl.removeAttribute("eu-lent");
          for (var px of C._panes().slice(n0)) { try { await px.discard(); } catch (e) {} }
          out.keysLent = kl;
        } catch (e) { out.errors.push("keys while lent: " + e + " @ " + e.stack); }
        // ── the split between list and mail is the person's, as shares of the width, in every size ──
        try {
          var sp = {}, pb = about.document.getElementById("paneLayout"), el3 = function (id) { return about.document.getElementById(id); };
          var shares = function () { var W = pb.clientWidth; return { W: W, folders: Math.round(el3("folderPane").getBoundingClientRect().width / W * 1000) / 1000, list: Math.round(el3("threadPane").getBoundingClientRect().width / W * 1000) / 1000, mail: Math.round(el3("messagePane").getBoundingClientRect().width / W * 1000) / 1000,
            inside: el3("messagePane").getBoundingClientRect().right <= W + 1 }; };
          Services.prefs.setIntPref("mail.pane_config.dynamic", 2); await wait(win, 600);
          about.threadTree.selectedIndex = 0; await wait(win, 600);
          sp.layout = pb.className;
          // Thunderbird's kept pixels from a large window, none of the person's shares yet, a smaller window: the list is not crushed
          win.resizeTo(1300, 860); await wait(win, 900);
          el3("messagePaneSplitter").width = 1000; await wait(win, 300);
          win.resizeTo(1000, 700); await wait(win, 1200);
          sp.noShare = shares();
          // the person's shares, laid at three sizes
          Services.prefs.setStringPref("eumail.panes.shape", JSON.stringify({ folders: 0.15, mail: 0.4 }));
          win.resizeTo(1300, 860); await wait(win, 1200); sp.at1300 = shares();
          win.resizeTo(1000, 700); await wait(win, 1200); sp.at1000 = shares();
          win.resizeTo(1150, 800); await wait(win, 1200); sp.at1150 = shares();
          // a splitter let go: what is seen becomes the shares kept
          var ms = el3("messagePaneSplitter"), Wn = pb.clientWidth;
          ms.width = Math.round(Wn * 0.55); await wait(win, 300);
          ms.dispatchEvent(new about.CustomEvent("splitter-resized", { bubbles: true })); await wait(win, 500);
          sp.kept = JSON.parse(Services.prefs.getStringPref("eumail.panes.shape", "{}"));
          win.resizeTo(1000, 700); await wait(win, 1200); sp.afterDrag = shares();
          Services.prefs.clearUserPref("eumail.panes.shape"); Services.prefs.clearUserPref("mail.pane_config.dynamic");
          out.split = sp;
        } catch (e) { out.errors.push("split: " + e + " @ " + e.stack); }
        // Ctrl+Shift+T (Thunderbird's own "reopen closed tab") under our layer: a closed tab of eumail's comes back at its
        // place; a tab that held another program's window is not kept for it (what would come back is its empty page)
        try {
          var tm = doc.getElementById("tabmail"), uc = {};
          var keyNode = doc.getElementById("key_undoCloseTab");
          uc.key = keyNode ? [keyNode.getAttribute("key") || "", keyNode.getAttribute("modifiers") || ""] : null;
          var n0 = tm.tabInfo.length;
          tm.openTab("mail3PaneTab", { folderURI: inbox.URI, background: false }); await wait(win, 1200);
          tm.openTab("mail3PaneTab", { folderURI: inbox.URI, background: true }); await wait(win, 800);
          var mine = tm.currentTabInfo, at = tm.tabInfo.indexOf(mine);
          uc.opened = tm.tabInfo.length - n0;
          tm.closeTab(mine); await wait(win, 500);
          uc.closed = tm.tabInfo.length - n0;
          tm.undoCloseTab(); await wait(win, 1200);
          uc.back = tm.tabInfo.length - n0;
          uc.atItsPlace = tm.tabInfo.indexOf(tm.currentTabInfo) == at;
          uc.kind = tm.currentTabInfo.mode.name;
          var W = ChromeUtils.importESModule("resource://eumail-ui/EumailWindows.sys.mjs");
          var kept0 = tm.recentlyClosedTabs.length, tabs0 = tm.tabInfo.length;
          var held = tm.openTab("contentTab", { url: "about:blank?eu-window=selftest", background: true });
          await wait(win, 500);
          held = (held && held.tabNode) ? held : tm.tabInfo[tm.tabInfo.length - 1];
          held.euWindowKey = "selftestselftestselftest";
          W._letGo(win, held); await wait(win, 500);
          uc.windowTab = { gone: tm.tabInfo.length == tabs0, kept: tm.recentlyClosedTabs.length - kept0 };
          while (tm.tabInfo.length > n0) { tm.closeTab(tm.tabInfo[tm.tabInfo.length - 1], true); await wait(win, 200); }
          out.undoClose = uc;
        } catch (e) { out.errors.push("undo close: " + e + " @ " + e.stack); }
        // Settings > Export for Mobile says what the phone will ask for (EumailUi exportNote)
        try {
          var tmp = doc.getElementById("tabmail");
          win.openPreferencesTab("paneQrExport"); await wait(win, 1500);
          var pt = tmp.currentTabInfo, pdoc = await until(win, function () { var d = pt.browser.contentDocument; return d.getElementById("qrExportIntroForm") && d; });
          await wait(win, 800);
          var nt = pdoc && pdoc.getElementById("eumail-export-note");
          out.exportNote = { uri: pdoc && pdoc.documentURI, text: nt ? nt.textContent : null, seen: !!nt && nt.getBoundingClientRect().height > 0,
            aboveExport: !!nt && !!(nt.compareDocumentPosition(pdoc.getElementById("qrExportStart")) & 4),
            store: pdoc && /euinstaller/.test(pdoc.getElementById("qrExportIntro").textContent) && !pdoc.querySelector('#qrExportIntro a[href*="play.google.com"]') };
          tmp.closeTab(pt, true); await wait(win, 300);
        } catch (e) { out.errors.push("export note: " + e + " @ " + e.stack); }
        // a size the person gives the window is kept for the next start
        win.resizeTo(940, 640);
        await wait(win, 4000);
        out.afterResize = { outer: [win.outerWidth, win.outerHeight], width: xs.getValue(M, "messengerWindow", "width"), height: xs.getValue(M, "messengerWindow", "height") };
      } catch (e) {
        out.errors.push(String(e) + " @ " + (e && e.stack));
      }
      out.console = consoleLines();
      out.stage = "done";
      save();
    })();
  }, "mail-startup-done");
})();
