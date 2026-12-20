// grid_test.py: appended to the throwaway install's eumail.cfg. Drives the empty mail area's tiles
// (EumailGrid.sys.mjs) and writes what it saw to <profile>/eumail-test-grid.json (first start) or
// eumail-test-grid-2.json (second start).
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var out = { errors: [] };
  function file(name) { var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append(name); return f; }
  var second = file("eumail-test-grid.json").exists();
  var NAME = second ? "eumail-test-grid-2.json" : "eumail-test-grid.json";
  function save(win) {
    var t = new win.TextEncoder().encode(JSON.stringify(out));
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream); s.init(file(NAME), 0x02 | 0x08 | 0x20, 0o644, 0);
    var b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream); b.setOutputStream(s); b.writeByteArray(t); s.close();
  }
  function wait(win, ms) { return new Promise(function (r) { win.setTimeout(r, ms); }); }
  async function until(win, fn, ms) { var e = Date.now() + (ms || 15000); while (Date.now() < e) { try { var v = fn(); if (v) return v; } catch (x) {} await wait(win, 50); } return null; }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    (async function () {
      try { await (second ? run2(win) : run(win)); } catch (e) { out.errors.push(String(e) + "\n" + e.stack); }
      out.console = Services.console.getMessageArray().map(function (m) { return String(m.message || m); }).filter(function (t) { return /eumail ui: grid|EumailGrid/i.test(t); }).slice(-20);
      out.stage = "done"; save(win);
    })();
  }, "mail-startup-done");

  function ids(g) { return g.layout.tiles.map(function (t) { return t.id; }); }
  function barLabels(g) { return Array.from(g.bar.querySelectorAll("button")).map(function (b) { return b.textContent; }); }
  function press(g, label) { var b = Array.from(g.bar.querySelectorAll("button")).find(function (x) { return x.textContent == label; }); if (!b) throw new Error("no button " + label + " in " + barLabels(g)); b.click(); }
  function tileEl(g, id) { return g.tiles.get(id).el; }
  function items(popup) { return Array.from(popup.children).filter(function (m) { return m.localName != "menuseparator"; }).map(function (m) { return m.getAttribute("label"); }); }
  function command(popup, label) {
    var all = popup.querySelectorAll("menuitem");
    var it = Array.from(all).find(function (m) { return m.getAttribute("label").trim() == label; });
    if (!it) throw new Error("no menu item " + label);
    it.dispatchEvent(new (it.ownerDocument.defaultView.CustomEvent)("command", { bubbles: true }));
  }

  // --look: a picture of the window as it is drawn (headless), to see the tiles
  async function look(win, name) {
    await wait(win, 400);
    var bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black");
    var c = win.document.createElementNS("http://www.w3.org/1999/xhtml", "canvas");
    c.width = bmp.width; c.height = bmp.height; c.getContext("2d").drawImage(bmp, 0, 0);
    var blob = await new Promise(function (r) { c.toBlob(r, "image/png"); });
    var bytes = new Uint8Array(await blob.arrayBuffer());
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream); s.init(file(name), 0x02 | 0x08 | 0x20, 0o644, 0);
    var b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream); b.setOutputStream(s); b.writeByteArray(bytes); s.close();
  }

  async function ready(win) {
    win.resizeTo(1400, 900);
    var tabmail = win.document.getElementById("tabmail");
    var about = await until(win, function () { var a = tabmail.currentAbout3Pane; return a && a.threadTree && a.eumailGrid && a; }, 30000);
    var folder = {};
    for (var acct of MailServices.accounts.accounts) for (var f of acct.incomingServer.rootFolder.descendants) { if (acct.incomingServer.type == "pop3") folder[f.name] = f; }
    for (var n in folder) { try { folder[n].updateFolder(null); } catch (e) {} }
    await wait(win, 1500);
    return { tabmail: tabmail, about: about, folder: folder };
  }

  async function run(win) {
    var R = ChromeUtils.importESModule("resource://eumail-ui/EumailGridRules.sys.mjs");
    var x = await ready(win), about = x.about, folder = x.folder, inbox = folder.Inbox, g = about.eumailGrid;
    // the first folder shown brings our start page (mailnews.start_page.enabled, a file beside the engine)
    var web = about.document.getElementById("webBrowser");
    about.displayFolder(inbox.URI);
    await until(win, function () { return about.gFolder == inbox && about.gDBView && about.gDBView.rowCount >= 5; });
    await until(win, function () { return web && !web.hidden && /start\.html$/.test(web.currentURI.spec); }, 8000);
    await wait(win, 600);
    out.plain = { startPage: !!(web && !web.hidden && /start\.html$/.test(web.currentURI.spec)) };
    Object.assign(out.plain, { shown: !g.root.hidden, tiles: g.tiles.size, filled: g.root.classList.contains("eg-filled"), arrange: !g.arrange.hidden, pref: Services.prefs.prefHasUserValue("eumail.grid.tiles") });

    // a mail shown: the area gives way; closed with the ✕'s own function: back
    // a mail already read (Ben's), so the unread counts below are the made-up mail's own
    for (var i = 0; i < about.gDBView.rowCount; i++) if (about.gDBView.getMsgHdrAt(i).mime2DecodedSubject == "Lunch") about.threadTree.selectedIndex = i;
    await until(win, function () { return g.root.hidden; }, 5000);
    out.mailShown = !g.root.hidden;
    about.eumailCloseMail();
    await until(win, function () { return !g.root.hidden; }, 5000);
    out.closedAgain = !g.root.hidden;

    // Arrange; every tile; a folder from the folder menu
    g.arrange.click();
    out.bar = barLabels(g);
    out.chipBefore = g.chip.hidden;
    press(g, "+ Unread"); press(g, "+ Recent from people"); press(g, "+ Search");
    g.folderMenu(g.menu);
    out.folderMenu = Array.from(g.menu.querySelectorAll("menu, menuitem")).map(function (m) { return m.getAttribute("label"); });
    command(g.menu, "Projects");
    out.added = ids(g);
    out.keptPref = JSON.parse(Services.prefs.getStringPref("eumail.grid.tiles", "{\"tiles\":[]}")).tiles.length;
    await wait(win, 300);
    var rows = function (id, sel) { return Array.from(tileEl(g, id).querySelectorAll(sel)); };
    out.unread = rows("unread", ".eg-frow").map(function (r) { return [r.querySelector(".eg-name").textContent, (r.querySelector(".eg-count") || { textContent: "" }).textContent]; });
    out.people = rows("people", ".eg-mrow .eg-from").map(function (e) { return e.textContent; });
    out.subject = rows("people", ".eg-mrow")[0]?.querySelector(".eg-subj").textContent;
    var ft = tileEl(g, "folder1");
    out.folder = { name: ft.querySelector("h2").textContent, count: (ft.querySelector(".eg-head .eg-count") || {}).textContent, rows: Array.from(ft.querySelectorAll(".eg-mrow .eg-from")).map(function (e) { return e.textContent; }) };

    if (Services.prefs.getBoolPref("eumail.test.look", false)) { await look(win, "grid-look-arranging.png"); }
    // drag Search to the top
    var se = tileEl(g, "search"), r = se.getBoundingClientRect(), gr = g.grid.getBoundingClientRect();
    var P = function (type, target, cx, cy) { target.dispatchEvent(new about.PointerEvent(type, { bubbles: true, cancelable: true, composed: true, clientX: cx, clientY: cy, pointerId: 1, button: 0, buttons: type == "pointerup" ? 0 : 1, isPrimary: true, pointerType: "mouse" })); };
    var cx = r.left + r.width / 2, cy = r.top + r.height / 2;
    P("pointerdown", se, cx, cy); P("pointermove", se, cx, gr.top + 5); P("pointerup", se, cx, gr.top + 5);
    var lay = g.layout, s = R.tile(lay, "search");
    var overlap = function (a, b) { return a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h; };
    out.moved = { search: s && [s.x, s.y, s.w, s.h], unreadY: R.tile(lay, "unread").y, sound: lay.tiles.every(function (a, i) { return lay.tiles.every(function (b, j) { return i == j || !overlap(a, b); }); }) };
    // Shift+→ on the focused tile, then Undo
    var ue = tileEl(g, "unread");
    ue.focus();
    ue.dispatchEvent(new about.KeyboardEvent("keydown", { key: "ArrowRight", shiftKey: true, bubbles: true, cancelable: true }));
    out.wider = R.tile(g.layout, "unread").w;
    g.chip.click();
    out.undone = R.tile(g.layout, "unread").w;
    var cr = g.chip.getBoundingClientRect(), br = g.bar.getBoundingClientRect();
    out.chip = { shown: !g.chip.hidden, text: g.chip.textContent, overBar: cr.height > 0 && cr.bottom <= br.top, inBar: barLabels(g).includes("Undo") };
    // × on a tile, + offers it again; Undo brings it back
    tileEl(g, "people").querySelector(".eg-away").click();
    out.away = { gone: !R.tile(g.layout, "people"), offered: barLabels(g).includes("+ Recent from people") };
    g.chip.click();
    press(g, "Done");
    out.done = { arranging: g.arranging, tiles: g.layout.tiles.length };
    // the chip outlives Done, still takes back, and goes by itself
    g.arrange.click(); tileEl(g, "people").querySelector(".eg-away").click(); press(g, "Done");
    var after = { gone: !R.tile(g.layout, "people"), shown: !g.chip.hidden };
    g.chip.click();
    after.back = !!R.tile(g.layout, "people");
    await wait(win, 10600);
    after.hidden = g.chip.hidden; after.left = g.undo.length;
    out.chipAfter = after;
    if (Services.prefs.getBoolPref("eumail.test.look", false)) { await look(win, "grid-look.png"); }
    var anyRow = tileEl(g, "people").querySelector(".eg-mrow");
    out.selectable = about.getComputedStyle(anyRow).userSelect;

    // a mail from a tile; a folder from a tile; the count follows
    var anna = rows("people", ".eg-mrow").find(function (e) { return e.querySelector(".eg-from").textContent == "Anna"; });
    anna.click();
    var shown = await until(win, function () { return !about.document.getElementById("messageBrowser").hidden || about.document.querySelector("#eumailConversation:not([hidden])"); }, 8000);
    await wait(win, 300);
    out.openedMail = { shown: !!shown, subject: about.gDBView?.hdrForFirstSelectedMessage?.mime2DecodedSubject, gridHidden: g.root.hidden };
    about.eumailCloseMail();
    await until(win, function () { return !g.root.hidden; }, 5000);
    await wait(win, 900);
    out.countFollows = (rows("unread", ".eg-inbox .eg-count")[0] || {}).textContent;
    rows("unread", ".eg-frow").find(function (e) { return e.querySelector(".eg-name").textContent == "Projects"; }).click();
    await until(win, function () { return about.gFolder && about.gFolder.name == "Projects"; }, 5000);
    out.openedFolder = about.gFolder && about.gFolder.name;
    await until(win, function () { return !g.root.hidden; }, 5000);

    // a hold on an empty part arranges; Esc is Done
    var sr = g.scroller.getBoundingClientRect();
    P("pointerdown", g.scroller, sr.right - 20, sr.bottom - 60);
    await wait(win, 750);
    var held = g.arranging;
    P("pointerup", g.scroller, sr.right - 20, sr.bottom - 60);
    about.document.documentElement.dispatchEvent(new about.KeyboardEvent("keydown", { key: "Escape", bubbles: true, cancelable: true }));
    out.hold = [held, g.arranging];

    // a right click
    g.scroller.dispatchEvent(new about.MouseEvent("contextmenu", { bubbles: true, cancelable: true, clientX: sr.right - 20, clientY: sr.bottom - 60, screenX: 600, screenY: 600, button: 2 }));
    await wait(win, 300);
    out.menu = items(g.menu);
    g.menu.hidePopup();
    // take a tile off from its right click
    var pr = tileEl(g, "people").getBoundingClientRect();
    tileEl(g, "people").dispatchEvent(new about.MouseEvent("contextmenu", { bubbles: true, cancelable: true, clientX: pr.left + 20, clientY: pr.top + 10, screenX: 600, screenY: 600, button: 2 }));
    await wait(win, 300);
    command(g.menu, "Take this tile off");
    g.menu.hidePopup();
    press(g, "Done");

    // a second tab shows the same
    x.tabmail.openTab("mail3PaneTab", { folderURI: inbox.URI, background: false });
    var about2 = await until(win, function () { var a = x.tabmail.currentAbout3Pane; return a && a != about && a.eumailGrid && a; }, 10000);
    out.secondTab = about2 && ids(about2.eumailGrid);
    x.tabmail.closeTab(x.tabmail.currentTabInfo);
    await wait(win, 300);

    // the gear's switch
    Services.prefs.setBoolPref("eumail.grid", false);
    await wait(win, 100);
    var off = g.root.hidden;
    Services.prefs.clearUserPref("eumail.grid");
    await wait(win, 100);
    out.gearOff = { hidden: off, back: !g.root.hidden };
  }

  async function run2(win) {
    var x = await ready(win), about = x.about, g = about.eumailGrid;
    out.kept = ids(g);
    about.displayFolder(x.folder.Inbox.URI);
    await until(win, function () { return !g.root.hidden; }, 8000);
    g.arrange.click();
    press(g, "Suggested arrangement");
    press(g, "Done");
    out.suggested = { tiles: g.layout.tiles.length, pref: Services.prefs.prefHasUserValue("eumail.grid.tiles"), filled: g.root.classList.contains("eg-filled") };
  }
})();
