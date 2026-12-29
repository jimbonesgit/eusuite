// home_test.py: appended to the throwaway install's eumail.cfg. Three made-up accounts kept on this computer: what the
// folder list shows at a start (each inbox once, no figure that counts spam, no folder in the colour of news).
// Writes <profile>/eumail-test-home.json, and with eumail.test.look the window as eumail-home*.png.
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
  function save() { write("eumail-test-home.json", new (Services.wm.getMostRecentWindow(null) || globalThis).TextEncoder().encode(JSON.stringify(out))); }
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
            bold: name ? about.getComputedStyle(name).fontWeight : "", icon: icon ? (about.getComputedStyle(icon).fill + " / " + about.getComputedStyle(icon).stroke + " / " + about.getComputedStyle(icon).color) : "", uri: li.uri || "" };
        });
      };
      var H = ChromeUtils.importESModule("resource://eumail-ui/EumailHome.sys.mjs");
      var R = ChromeUtils.importESModule("resource://eumail-ui/EumailHomeRules.sys.mjs");
      var F = Ci.nsMsgFolderFlags, prefs = Services.prefs;
      var server = function (host) { return MailServices.accounts.accounts.map(function (a) { return a.incomingServer; }).find(function (s) { return s && s.rootFolder.URI.endsWith("@pop." + host + ".invalid"); }); };
      var seen = function () { return rows().filter(function (r) { return r.name; }); };
      var row = function (list, name, where) { return list.find(function (r) { return r.name == name && (where === undefined || r.under == where); }) || null; };
      rows = (function (plain) { return function () {
        // each row with the account it stands under ("" at the top)
        var list = plain(), lis = Array.from(about.document.querySelectorAll("#folderTree li")).filter(function (li) { return li.getClientRects().length; });
        list.forEach(function (r, i) { var p = lis[i].parentElement.closest("li[data-server-type]"); r.under = p ? p.querySelector(":scope > .container > .name").textContent : ""; r.head = !!lis[i].eumailHead; });
        return list;
      }; })(rows);
      await part("start", async function () {
        about = await until(win, function () { var a = tm.currentAbout3Pane; return a && a.folderPane && a.folderPane._initialized && a; }, 120);
        // every folder looked into once, as after a first check: Thunderbird then knows what is unread in each
        for (var acct of MailServices.accounts.accounts) for (var f of acct.incomingServer.rootFolder.descendants) { try { f.updateFolder(null); } catch (e) {} }
        await until(win, function () { var s = server("orchard").rootFolder.getChildNamed("Spam"); return s && s.getNumUnread(false) == prefs.getIntPref("eumail.test.spam"); }, 120);
        await wait(win, 2500);
        var st = win.document.getElementById("statusText"); if (st) st.value = "";
        out.flags = Object.keys(R.FLAGS).every(function (k) { return R.FLAGS[k] == F[k]; });
        out.modes = about.folderPane.activeModes;
        out.once = H.once(about);
        out.shown = about.gFolder && about.gFolder.URI;
        out.selected = { uri: about.folderTree.selectedRow && about.folderTree.selectedRow.uri, head: !!(about.folderTree.selectedRow && about.folderTree.selectedRow.eumailHead), inSight: !!(about.folderTree.selectedRow && about.folderTree.selectedRow.getClientRects().length) };
        out.headers = Array.from(about.document.querySelectorAll("#folderTree .mode-container")).filter(function (h) { return h.getClientRects().length; }).length;
        out.rows = seen();
        out.keyboard = about.folderTree.rows.map(function (r) { return (r.closest("[data-mode]") || { dataset: {} }).dataset.mode; });
        await shot(win, "eumail-home.png");
      });
      await part("opened", async function () {
        // every account opened out: each folder once, the spam folders plain
        for (var li of about.document.querySelectorAll('#folderTree > li[data-mode="all"] > ul > li[data-server-type]')) about.folderTree.expandRow(li);
        await wait(win, 900);
        out.opened = seen();
        var uris = out.opened.map(function (r) { return r.uri; });
        out.twice = uris.filter(function (u, i) { return u && uris.indexOf(u) != i; });
        var orchard = server("orchard").rootFolder;
        out.aside = { spam: H.aside(orchard.getChildNamed("Spam")), bulk: H.aside(server("lantern").rootFolder.getChildNamed("Bulk Mail")), junk: H.aside(server("harbour").rootFolder.getChildNamed("Junk")),
          choir: H.aside(server("harbour").rootFolder.getChildNamed("Choir")), inbox: H.aside(orchard.getFolderWithFlags(F.Inbox)), flagged: !!(orchard.getChildNamed("Spam").flags & F.Junk),
          figure: [H.figure(server("harbour").rootFolder), H.figure(orchard), H.figure(server("lantern").rootFolder)], theirs: orchard.getNumUnread(true) };
        var M = ChromeUtils.importESModule("resource:///modules/MailNotificationManager.sys.mjs").MailNotificationManager;
        out.alert = { wrapped: !!M._getNewMsgKeysNotNotified.eumailHome, spam: M._getNewMsgKeysNotNotified(orchard.getChildNamed("Spam")).length };
        await shot(win, "eumail-home-open.png");
        for (var li2 of about.document.querySelectorAll('#folderTree > li[data-mode="all"] > ul > li[data-server-type]')) about.folderTree.collapseRow(li2);
        await wait(win, 600);
      });
      await part("news", async function () {
        // new mail comes to a folded account's spam folder and to its inbox: the figure follows the inbox alone
        var orchard = server("orchard").rootFolder, spam = orchard.getChildNamed("Spam"), inbox = orchard.getFolderWithFlags(F.Inbox);
        var before = row(seen(), "Orchard").count;
        var hdr = inbox.messages.getNext ? inbox.messages.getNext() : null, read = [];
        for (var h of inbox.messages) read.push(h);
        inbox.markMessagesRead(read, true); await wait(win, 700);
        var none = row(seen(), "Orchard").count;
        inbox.markMessagesRead(read.slice(0, 2), false); await wait(win, 700);
        var two = row(seen(), "Orchard").count;
        var junk = []; for (var j of spam.messages) { junk.push(j); if (junk.length == 5) break; }
        spam.markMessagesRead(junk, true); await wait(win, 700);
        out.follows = { before: before, none: none, two: two, afterSpam: row(seen(), "Orchard").count, spamNow: spam.getNumUnread(false) };
        spam.markMessagesRead(junk, false); inbox.markMessagesRead(read, true); inbox.markMessagesRead(read.filter(function (x) { return x.mime2DecodedSubject == "Pruning day"; }), false); await wait(win, 700);
        // the setting off: Thunderbird's own sums; on again
        prefs.setBoolPref(H.P.news, false); await wait(win, 600);
        out.newsOff = { orchard: row(seen(), "Orchard").count, aside: H.aside(spam) };
        about.folderTree.expandRow(about.document.querySelector('#folderTree > li[data-mode="all"] > ul > li[data-server-key="' + server("orchard").key + '"]')); await wait(win, 500);
        out.newsOff.spam = row(seen(), "Spam", "Orchard");
        prefs.setBoolPref(H.P.news, true); await wait(win, 600);
        out.newsOn = { spam: row(seen(), "Spam", "Orchard") };
        about.folderTree.collapseRow(about.document.querySelector('#folderTree > li[data-mode="all"] > ul > li[data-server-key="' + server("orchard").key + '"]')); await wait(win, 500);
        out.newsOn.orchard = row(seen(), "Orchard").count;
      });
      await part("more", async function () {
        var pop = about.document.getElementById("folderPaneMoreContext"), item = about.document.getElementById("eumailHomeMore");
        out.menu = { there: !!item, label: item && item.getAttribute("label"), last: !!item && pop.lastElementChild == item };
        item.doCommand(); await wait(win, 900);
        out.more = seen();
        out.moreSelected = !!(about.folderTree.selectedRow && about.folderTree.selectedRow.eumailHead && about.folderTree.selectedRow.classList.contains("selected") && about.gFolder.URI == about.folderTree.selectedRow.uri);
        await shot(win, "eumail-home-more.png");
        // Sent of every account shown, then More off: its row goes, the one Inbox is shown
        var sentRow = Array.from(about.document.querySelectorAll("#folderTree li.eumail-head")).find(function (li) { return li.dataset.folderType == "sent"; });
        about.folderTree.selectedIndex = about.folderTree.rows.indexOf(sentRow); await wait(win, 700);
        out.moreSent = about.gFolder && about.gFolder.URI;
        // one of them shown, then More off again: what is shown stays, as Thunderbird leaves a folder whose row went
        prefs.setBoolPref(H.P.more, false); await wait(win, 900);
        out.moreOff = seen().filter(function (r) { return r.head; }).map(function (r) { return r.name; });
        out.moreOffShown = [about.gFolder && about.gFolder.URI, !!(about.folderTree.selectedRow && about.folderTree.selectedRow.eumailHead)];
      });
      await part("off", async function () {
        prefs.setBoolPref(H.P.once, false); await wait(win, 1200);
        out.off = { modes: about.folderPane.activeModes, once: H.once(about), headers: Array.from(about.document.querySelectorAll("#folderTree .mode-container")).filter(function (h) { return h.getClientRects().length; }).length,
          heads: seen().filter(function (r) { return r.head; }).length, smart: seen().filter(function (r) { return r.mode == "smart"; }).length,
          keyboard: about.folderTree.rows.some(function (r) { return r.closest('[data-mode="smart"]'); }), kept: Services.xulStore.getValue("chrome://messenger/content/messenger.xhtml", "folderTree", "mode") };
        await shot(win, "eumail-home-off.png");
        prefs.setBoolPref(H.P.once, true); await wait(win, 1200);
        out.on = { modes: about.folderPane.activeModes, once: H.once(about), rows: seen().map(function (r) { return r.name; }), selected: !!(about.folderTree.selectedRow && about.folderTree.selectedRow.getClientRects().length) };
        // a choice of the person's own (a third section): Thunderbird's look, nothing hidden
        about.folderPane.activeModes = ["all", "smart", "unread"]; await wait(win, 900);
        out.theirs = { once: H.once(about), heads: seen().filter(function (r) { return r.head; }).length, smart: seen().filter(function (r) { return r.mode == "smart"; }).length };
        about.folderPane.activeModes = ["all", "smart"]; await wait(win, 900);
        out.back = { once: H.once(about), heads: seen().filter(function (r) { return r.head; }).length };
      });
      await part("colours", async function () {
        var P = ChromeUtils.importESModule("resource:///modules/FolderTreeProperties.sys.mjs").FolderTreeProperties;
        var rgb = function (hex) { return "rgb(" + [1, 3, 5].map(function (i) { return parseInt(hex.slice(i, i + 2), 16); }).join(", ") + ")"; };
        var probe = about.document.createElementNS("http://www.w3.org/1999/xhtml", "span"); about.document.body.appendChild(probe);
        var colourOf = function (s) { probe.style.color = "var(--server-" + about.CSS.escape(s.key) + "-color, rgb(1, 2, 3))"; return about.getComputedStyle(probe).color; };
        var keys = ["harbour", "orchard", "lantern"].map(server);
        var icon = function (s) { var li = about.document.querySelector('#folderTree > li[data-mode="all"] > ul > li[data-server-key="' + s.key + '"] > .container > .icon'); return about.getComputedStyle(li).stroke; };
        out.colours = { scheme: about.matchMedia("(prefers-color-scheme: dark)").matches, given: keys.map(colourOf), kept: keys.map(function (s) { return P.getColor(s.rootFolder.URI) || null; }), note: prefs.prefHasUserValue("eumail.home.colourOf"), mark: prefs.getBoolPref("eumail.home.coloursSet", false), lanternWas: keys[2].rootFolder.URI.split(":")[0] + (keys[2].rootFolder.URI == "mailbox://me@pop.lantern.invalid" ? "" : " " + keys[2].rootFolder.URI),
          icons: keys.map(icon), amber: rgb(R.AMBER[1]), local: about.getComputedStyle(about.document.querySelector('#folderTree li[data-server-type="none"] > .container > .icon')).stroke,
          inboxIcon: about.getComputedStyle(about.document.querySelector('#folderTree li.eumail-head > .container > .icon')).stroke };
        var U = ChromeUtils.importESModule("resource://eumail-ui/EumailUnified.sys.mjs");
        about.displayFolder(U.inbox().URI); await wait(win, 1500);
        var bars = Array.from(about.threadTree.querySelectorAll(".account-indicator")).filter(function (b) { return b.getClientRects().length; });
        out.colours.barsSeen = [about.gFolder && about.gFolder.URI, about.threadTree.querySelectorAll(".account-indicator").length, bars.length, about.gDBView && about.gDBView.rowCount];
        out.colours.bars = Array.from(new Set(bars.map(function (b) { return about.getComputedStyle(b).backgroundColor; })));
        // a colour the person chose (Thunderbird's account settings) wins, and comes back out when reset
        P.setColor(keys[0].rootFolder.URI, "#123456"); Services.obs.notifyObservers(MailServices.accounts.findAccountForServer(keys[0]), "server-color-changed", "#123456"); await wait(win, 600);
        out.colours.chosen = [colourOf(keys[0]), icon(keys[0]), colourOf(keys[1])];
        out.colours.chosenKept = P.getColor(keys[0].rootFolder.URI);
        // the list drawn again, as at any later start: the mark holds, nothing is touched
        ChromeUtils.importESModule("resource://eumail-ui/EumailHome.sys.mjs").colours(about); await wait(win, 300);
        out.colours.again = [colourOf(keys[0]), P.getColor(keys[0].rootFolder.URI), colourOf(keys[1]), colourOf(keys[2])];
        // one that can be seen as it is, is drawn as it is
        P.setColor(keys[0].rootFolder.URI, "#4a90d9"); Services.obs.notifyObservers(MailServices.accounts.findAccountForServer(keys[0]), "server-color-changed", "#4a90d9"); await wait(win, 600);
        out.colours.chosenSeen = [colourOf(keys[0]), icon(keys[0])];
        P.setColor(keys[0].rootFolder.URI, undefined); Services.obs.notifyObservers(MailServices.accounts.findAccountForServer(keys[0]), "server-color-changed"); await wait(win, 600);
        out.colours.reset = [colourOf(keys[0]), icon(keys[0])];
        probe.remove();
      });
      out.stage = "done"; save();
    })();
  }, "mail-startup-done");
})();
