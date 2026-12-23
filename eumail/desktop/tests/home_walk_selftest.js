// home_walk_test.py: appended to the throwaway install's eumail.cfg. Five made-up accounts, two of them on stand-in
// servers of this machine: a first-time person's walk through the folder list. Writes <profile>/eumail-test-walk.json,
// and with eumail.test.look the window as eumail-walk-*.png.
(function () {
  var Cc = Components.classes, Ci = Components.interfaces;
  var Services = globalThis.Services || ChromeUtils.importESModule("resource://gre/modules/Services.sys.mjs").Services;
  var { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
  var out = { errors: [] };
  function write(name, bytes) {
    var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append(name);
    var s = Cc["@mozilla.org/network/file-output-stream;1"].createInstance(Ci.nsIFileOutputStream); s.init(f, 0x02 | 0x08 | 0x20, 0o644, 0);
    var b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream); b.setOutputStream(s); b.writeByteArray(bytes); s.close();
  }
  function save() { write("eumail-test-walk.json", new (Services.wm.getMostRecentWindow(null) || globalThis).TextEncoder().encode(JSON.stringify(out))); }
  function wait(win, ms) { return new Promise(function (r) { win.setTimeout(r, ms); }); }
  async function until(win, fn, tries) {
    for (var i = 0; i < (tries || 60); i++) { try { var v = fn(); if (v) return v; } catch (e) {} await wait(win, 250); }
    return null;
  }
  var look = Services.prefs.getBoolPref("eumail.test.look", false);
  async function shot(win, name) {
    if (!look) return;
    await wait(win, 900);
    var bmp = await win.browsingContext.currentWindowGlobal.drawSnapshot(null, 1, "black");
    var c = win.document.createElementNS("http://www.w3.org/1999/xhtml", "canvas"); c.width = bmp.width; c.height = bmp.height; c.getContext("2d").drawImage(bmp, 0, 0);
    write(name, new Uint8Array(await (await new Promise(function (r) { c.toBlob(r, "image/png"); })).arrayBuffer()));
  }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    (async function () {
      var part = function (name, fn) { out.stage = name; save(); return fn().catch(function (e) { out.errors.push(name + ": " + e + " @ " + (e && e.stack)); }); };
      var doc = win.document, tm = doc.getElementById("tabmail"), about = null;
      if (look) win.resizeTo(1500, 1000);
      var rows; rows = function () {
        return Array.from(about.document.querySelectorAll("#folderTree li")).filter(function (li) { return li.getClientRects().length; }).map(function (li) {
          var c = li.querySelector(":scope > .container"), n = c && c.querySelector(".unread-count"), name = c && c.querySelector(".name"), icon = c && c.querySelector(".icon");
          var cs = n && about.getComputedStyle(n), shown = !!(n && n.getClientRects().length && n.textContent.trim());
          return { mode: (li.closest("[data-mode]") || { dataset: {} }).dataset.mode || "", name: name ? name.textContent : "", type: li.dataset.folderType || "",
            server: li.dataset.serverType || "", depth: (function () { var d = 0, p = li.parentElement; while (p && p.id != "folderTree") { if (p.localName == "li") d++; p = p.parentElement; } return d; })(),
            open: !li.classList.contains("collapsed"), count: shown ? n.textContent.trim() : "", pill: shown && !(cs.backgroundColor == "rgba(0, 0, 0, 0)" || cs.backgroundColor == "transparent") ? cs.backgroundColor : "",
            bold: name ? about.getComputedStyle(name).fontWeight : "", ink: name ? about.getComputedStyle(name).color : "", fresh: li.classList.contains("new-messages"), icon: icon ? (about.getComputedStyle(icon).fill + " / " + about.getComputedStyle(icon).stroke + " / " + about.getComputedStyle(icon).color) : "", uri: li.uri || "" };
        });
      };
      var H = ChromeUtils.importESModule("resource://eumail-ui/EumailHome.sys.mjs");
      var R = ChromeUtils.importESModule("resource://eumail-ui/EumailHomeRules.sys.mjs");
      var F = Ci.nsMsgFolderFlags, prefs = Services.prefs;
      var server = function (host) { return MailServices.accounts.accounts.map(function (a) { return a.incomingServer; }).find(function (s) { return s && (s.rootFolder.URI.endsWith("@pop." + host + ".invalid") || s.username == host); }); };
      var seen = function () { return rows().filter(function (r) { return r.name; }); };
      var row = function (list, name, where) { return list.find(function (r) { return r.name == name && (where === undefined || r.under == where); }) || null; };
      rows = (function (plain) { return function () {
        // each row with the account it stands under ("" at the top)
        var list = plain(), lis = Array.from(about.document.querySelectorAll("#folderTree li")).filter(function (li) { return li.getClientRects().length; });
        list.forEach(function (r, i) { var p = lis[i].parentElement.closest("li[data-server-type]"); r.under = p ? p.querySelector(":scope > .container > .name").textContent : ""; r.head = !!lis[i].eumailHead; });
        return list;
      }; })(rows);
      var imaps = function () { return MailServices.accounts.accounts.map(function (a) { return a.incomingServer; }).filter(function (s) { return s.type == "imap"; }); };
      var fig = function (name) { var r = row(seen(), name); return r ? r.count : null; };
      var want = JSON.parse(prefs.getStringPref("eumail.test.want", "{}"));
      var child = function (s, path) { var f = s.rootFolder; for (var p of path.split("/")) { f = f && f.getChildNamed(p == "INBOX" ? "Inbox" : p) || (f && p == "INBOX" && f.getFolderWithFlags(F.Inbox)); } return f; };
      var expandAll = async function () { for (var i = 0; i < 3; i++) { for (var li of about.document.querySelectorAll('#folderTree > li[data-mode="all"] li.collapsed')) { if (li.getClientRects().length) about.folderTree.expandRow(li); } await wait(win, 400); } };
      var foldAll = async function () { for (var li of about.document.querySelectorAll('#folderTree > li[data-mode="all"] > ul > li[data-server-type]')) about.folderTree.collapseRow(li); await wait(win, 600); };
      await part("start", async function () {
        about = await until(win, function () { var a = tm.currentAbout3Pane; return a && a.folderPane && a.folderPane._initialized && a; }, 120);
        // TEST ONLY: the stand-in servers let any password in; a headless run cannot answer a password question
        for (var s of imaps()) { s.password = "x"; s.QueryInterface(Ci.nsIImapIncomingServer).performExpand(win.msgWindow); }
        await until(win, function () { return Object.keys(want).every(function (k) { return Object.keys(want[k]).every(function (p) { return child(server(k), p); }); }); }, 160);
        // every folder looked into once, as after a first check: Thunderbird then knows what is unread in each
        var settle = function () { return Object.keys(want).every(function (k) { return Object.keys(want[k]).every(function (p) { var f = child(server(k), p); return f && f.getNumUnread(false) == want[k][p]; }); }); };
        for (var round = 0; round < 6 && !settle(); round++) {
          for (var acct of MailServices.accounts.accounts) for (var f of acct.incomingServer.rootFolder.descendants) {
            if (f.flags & F.ImapNoselect) continue;
            try { f.updateFolder(win.msgWindow); } catch (e) {}
            if (acct.incomingServer.type == "imap") await wait(win, 500);
          }
          await until(win, settle, 24);
        }
        await until(win, function () { var sp = server("orchard").rootFolder.getChildNamed("Spam"); return sp && sp.getNumUnread(false) == prefs.getIntPref("eumail.test.spam"); }, 120);
        await wait(win, 2500);
        var got = {}; Object.keys(want).forEach(function (k) { got[k] = {}; Object.keys(want[k]).forEach(function (p) { var f = child(server(k), p); got[k][p] = f ? f.getNumUnread(false) : null; }); });
        out.known = { ok: settle(), got: got };
        var quay = server("quay"), gull = server("gull");
        out.flags = { quarantine: H.aside(child(quay, "Quarantine")), gspam: H.aside(child(gull, "[Gmail]/Spam")), allmail: H.aside(child(gull, "[Gmail]/All Mail")), important: H.aside(child(gull, "[Gmail]/Important")),
          receipts: H.aside(child(gull, "Receipts")), projects: H.aside(child(quay, "Projects")), quarantineFlag: !!(child(quay, "Quarantine").flags & F.Junk), allFlag: child(gull, "[Gmail]/All Mail").flags };
        var st = win.document.getElementById("statusText"); if (st) st.value = "";
        await foldAll();
        out.modes = about.folderPane.activeModes;
        out.headers = Array.from(about.document.querySelectorAll("#folderTree .mode-container")).filter(function (h) { return h.getClientRects().length; }).length;
        out.rows = seen();
        out.theirs = ["harbour", "orchard", "lantern", "quay", "gull"].map(function (k) { return server(k).rootFolder.getNumUnread(true); });
        var U = ChromeUtils.importESModule("resource://eumail-ui/EumailUnified.sys.mjs");
        about.displayFolder(U.inbox().URI); await wait(win, 2500);
        var unread = 0; for (var i = 0; i < about.gDBView.rowCount; i++) { if (!about.gDBView.getMsgHdrAt(i).isRead) unread++; }
        out.inboxRows = { mails: about.gDBView.rowCount, unread: unread };
        await shot(win, "eumail-walk-1-start.png");
      });
      await part("opened", async function () {
        await expandAll();
        var list = seen(), lis = Array.from(about.document.querySelectorAll("#folderTree li")).filter(function (li) { return li.getClientRects().length && li.querySelector(":scope > .container > .name"); });
        list.forEach(function (r) { r.gmail = /\/%5BGmail%5D\/|\/\[Gmail\]\//.test(r.uri); });
        out.opened = list;
        var uris = list.map(function (r) { return r.uri; });
        out.twice = uris.filter(function (u, i) { return u && uris.indexOf(u) != i; });
        await shot(win, "eumail-walk-2-open.png");
        // [Gmail] alone folded: what is under it is all put aside or a copy
        var g = Array.from(about.document.querySelectorAll('#folderTree > li[data-mode="all"] li')).find(function (li) { var n = li.querySelector(":scope > .container > .name"); return n && n.textContent == "[Gmail]"; });
        if (g) { about.folderTree.collapseRow(g); await wait(win, 600); out.gmailFolded = (row(seen(), "[Gmail]") || { count: null }).count; }
        await foldAll();
      });
      await part("tile", async function () {
        // the Unread tile, put on the empty mail area as a person would (Arrange tiles, + Unread, Done)
        var g = about.eumailGrid, press = function (label) { var b = Array.from(g.bar.querySelectorAll("button")).find(function (x) { return x.textContent == label; }); if (b) b.click(); return !!b; };
        g.arrange.click(); out.tilePressed = [press("+ Unread"), press("Done")]; await wait(win, 1200);
        out.tile = Array.from(g.tiles.get("unread").el.querySelectorAll(".eg-frow")).map(function (r) { return r.querySelector(".eg-name").textContent + " " + (r.querySelector(".eg-count") || { textContent: "" }).textContent; });
      });
      await part("door", async function () {
        // home_walk_test.py asks the family door now, then says go
        var go = Services.dirsvc.get("ProfD", Ci.nsIFile); go.append("eumail-test-walk.go");
        save();
        await until(win, function () { return go.exists(); }, 360);
      });
      await part("fresh", async function () {
        // nothing is "new" any more (as after the person looked); then home_walk_test.py puts one mail into Quay's bin,
        // one into its Quarantine, one into Gmail's Important, and one into Gull's INBOX, and says go
        for (var acct of MailServices.accounts.accounts) for (var f of [acct.incomingServer.rootFolder].concat(acct.incomingServer.rootFolder.descendants)) {
          try { f.clearNewMessages(); } catch (e) {} try { f.hasNewMessages = false; } catch (e) {} try { f.biffState = Ci.nsIMsgFolder.nsMsgBiffState_NoMail; } catch (e) {}
        }
        await foldAll(); await wait(win, 800);
        out.fresh = { before: seen().filter(function (r) { return r.fresh; }).map(function (r) { return r.name; }) };
        var go = Services.dirsvc.get("ProfD", Ci.nsIFile); go.append("eumail-test-walk.go2");
        save();
        await until(win, function () { return go.exists(); }, 360);
        var quay = server("quay"), gull = server("gull");
        var took = function () { return child(quay, "Trash").getNumUnread(false) == 4 && child(quay, "Quarantine").getNumUnread(false) == 41 && child(gull, "[Gmail]/Important").getNumUnread(false) == 2 && child(gull, "INBOX").getNumUnread(false) == 2; };
        for (var round = 0; round < 6 && !took(); round++) {
          for (var ff of [child(quay, "Trash"), child(quay, "Quarantine"), child(gull, "[Gmail]/Important"), child(gull, "INBOX")]) { try { ff.updateFolder(win.msgWindow); } catch (e) {} await wait(win, 700); }
          await until(win, took, 16);
        }
        await wait(win, 1500);
        var rr = seen();
        out.fresh.took = took();
        out.fresh.theirs = { quay: quay.rootFolder.hasFolderOrSubfolderNewMessages, gull: gull.rootFolder.hasFolderOrSubfolderNewMessages, trash: child(quay, "Trash").hasNewMessages, quarantine: child(quay, "Quarantine").hasNewMessages, important: child(gull, "[Gmail]/Important").hasNewMessages };
        out.fresh.folded = { quay: row(rr, "Quay office"), gull: row(rr, "Gull") };
        await expandAll();
        out.fresh.opened = seen().filter(function (r) { return r.under == "Quay office" || r.under == "Gull"; }).map(function (r) { return [r.name, r.fresh, r.ink]; });
        // the mail list: a mail just fetched into a folder put aside wears no spark; one in an inbox does
        var marks = async function (f) {
          about.displayFolder(f.URI); await wait(win, 2500);
          var cs = about.getComputedStyle(about.document.documentElement), list = Array.from(about.threadTree.querySelectorAll('[data-properties~="new"]')).filter(function (e) { return e.getClientRects().length; });
          var icons = list.map(function (e) { var s = about.getComputedStyle(e); return s.getPropertyValue("--read-status-icon").trim(); });
          var st = list[0] && list[0].querySelector(".read-status");
          return { aside: about.document.documentElement.classList.contains("eumail-shown-aside"), fresh: list.length, spark: icons.filter(function (v) { return /sparkle/.test(v); }).length, drawn: st ? about.getComputedStyle(st).content : "" };
        };
        out.fresh.quarantine = await marks(child(quay, "Quarantine"));
        out.fresh.bin = await marks(child(quay, "Trash"));
        out.fresh.inbox = await marks(child(gull, "INBOX"));
        await shot(win, "eumail-walk-6-new-mail.png");
        await foldAll();
      });
      await part("more", async function () {
        var pop = about.document.getElementById("folderPaneMoreContext"), item = about.document.getElementById("eumailHomeMore");
        out.more = { viaMenu: false };
        if (pop && item) { pop.dispatchEvent(new about.Event("popupshowing")); if (!item.hidden) { item.doCommand ? item.doCommand() : item.click(); out.more.viaMenu = prefs.getBoolPref("eumail.home.more", false); } }
        if (!out.more.viaMenu) prefs.setBoolPref("eumail.home.more", true);
        await wait(win, 1200);
        out.more.rows = seen();
        var open = async function (name) {
          var li = Array.from(about.document.querySelectorAll("#folderTree li.eumail-head")).find(function (x) { return x.querySelector(":scope > .container > .name").textContent == name; });
          if (!li) return { shown: false };
          var i = about.folderTree.rows.indexOf(li); about.folderTree.selectedIndex = i; await wait(win, 3000);
          return { shown: !!(about.gFolder && about.gFolder.URI == li.uri), mails: about.gDBView ? about.gDBView.rowCount : -1 };
        };
        var spamRow = Array.from(about.document.querySelectorAll("#folderTree li.eumail-head")).find(function (x) { return x.querySelector(":scope > .container > .name").textContent == "Spam"; });
        out.more.says = spamRow ? spamRow.querySelector(":scope > .container").getAttribute("title") : null;
        out.more.sent = await open("Sent");
        out.more.trash = await open("Trash");
        out.more.spam = await open("Spam");
        await shot(win, "eumail-walk-3-more.png");
        prefs.setBoolPref("eumail.home.more", false); await wait(win, 900);
      });
      await part("off", async function () {
        prefs.setBoolPref("eumail.home.once", false); await wait(win, 1500);
        out.off = { modes: about.folderPane.activeModes, headers: Array.from(about.document.querySelectorAll("#folderTree .mode-container")).filter(function (h) { return h.getClientRects().length; }).length,
          accountsShown: seen().filter(function (r) { return r.server && r.server != "none"; }).length };
        await shot(win, "eumail-walk-4-off.png");
        prefs.setBoolPref("eumail.home.once", true); await wait(win, 1500);
        out.off.on = seen().map(function (r) { return r.name; });
      });
      await part("colours", async function () {
        // a probe to read each account's colour with. NOT a child of the body: the body is the grid of the three panes,
        // and one more child there is one more row (it halved the window in this test's first pictures)
        var probe = about.document.createElementNS("http://www.w3.org/1999/xhtml", "span"); probe.hidden = true; about.document.getElementById("folderPane").appendChild(probe);
        var colourOf = function (s) { probe.style.color = "var(--server-" + about.CSS.escape(s.key) + "-color, rgb(1, 2, 3))"; return about.getComputedStyle(probe).color; };
        var all = ["harbour", "orchard", "lantern", "quay", "gull"].map(server);
        out.colours = { before: all.map(colourOf), kept: prefs.getStringPref("eumail.home.colourOf", "") };
        await expandAll();
        var ob = Array.from(about.document.querySelectorAll("#folderTree li")).find(function (li) { return li.dataset.folderType == "outbox" && li.getClientRects().length; });
        out.colours.outbox = ob ? about.getComputedStyle(ob.querySelector(":scope > .container > .icon")).stroke : null;
        await foldAll();
        var acct = MailServices.accounts.accounts.find(function (a) { return a.incomingServer == all[1]; });
        MailServices.accounts.removeAccount(acct, false);
        await wait(win, 6000);
        var hh = function (e) { return e ? Math.round(e.getBoundingClientRect().height) : null; };
        out.colours.sizes = { win: win.innerHeight, outer: win.outerHeight, root: hh(doc.documentElement), tabbox: hh(doc.getElementById("tabmail-tabbox")), panels: hh(doc.getElementById("tabpanelcontainer")),
          browser: hh(about.browsingContext.embedderElement), body: hh(about.document.body), inner: about.innerHeight,
          parts: Array.from(about.document.body.children).filter(function (e) { return e.getClientRects().length; }).map(function (e) { return e.localName + "#" + e.id + " " + hh(e); }),
          panes: ["paneLayout", "folderPane", "threadPane", "messagePane", "folderTree", "accountCentralBrowser"].map(function (id) { var e = about.document.getElementById(id); return id + " " + (e ? hh(e) + (e.hidden ? " hidden" : "") : "none"); }),
          dpr: win.devicePixelRatio, scroll: [win.scrollY, about.scrollY, about.document.documentElement.scrollTop], notif: Array.from(doc.querySelectorAll("notification-message, dialog, .dialogBox, window-modal-dialog")).filter(function (e) { return e.getClientRects().length; }).map(function (e) { return e.localName + "#" + e.id; }),
          wins: Array.from(Services.wm.getEnumerator(null)).map(function (w) { return w.location.href; }) };
        out.colours.after = [all[0], all[2], all[3], all[4]].map(colourOf);
        out.colours.keptAfter = prefs.getStringPref("eumail.home.colourOf", "");
        out.colours.rowsAfter = seen().map(function (r) { return r.name; });
        about.displayFolder(ChromeUtils.importESModule("resource://eumail-ui/EumailUnified.sys.mjs").inbox().URI); await wait(win, 2500);
        var un = 0; for (var j = 0; j < about.gDBView.rowCount; j++) { if (!about.gDBView.getMsgHdrAt(j).isRead) un++; }
        out.colours.inboxAfter = fig("Inbox"); out.colours.inboxAfterMails = un;
        await shot(win, "eumail-walk-5-one-gone.png");
        probe.remove();
      });
      out.stage = "done"; save();
    })().catch(function (e) { out.errors.push("" + e + " @ " + (e && e.stack)); out.stage = "done"; save(); });
  }, "mail-startup-done");
})();
