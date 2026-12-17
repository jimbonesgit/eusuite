
// search_test.py: appended to the throwaway install's eumail.cfg. Indexes the made-up mailbox, measures Thunderbird's
// own search (ordered as its results tab orders it) against eumail's, and drives eumail's search and in-place opening;
// writes what it saw to <profile>/eumail-test-search.json.
(function () {
  var Ci = Components.interfaces;
  var out = { errors: [] }, IO = null;
  async function save() { var f = Services.dirsvc.get("ProfD", Ci.nsIFile); f.append("eumail-test-search.json"); await IO.writeUTF8(f.path, JSON.stringify(out)); }
  Services.obs.addObserver(function go() {
    Services.obs.removeObserver(go, "mail-startup-done");
    var win = Services.wm.getMostRecentWindow("mail:3pane");
    IO = win.IOUtils;   // (not in this file's own scope)
    (async function () {
      try { await run(win); } catch (e) { out.errors.push(String(e) + "\n" + e.stack); }
      out.console = Services.console.getMessageArray().map(function (m) { return String(m.message || m); }).filter(function (t) { return /eumail ui|EumailSearch/i.test(t); }).slice(-20);
      out.stage = "done"; await save();
    })();
  }, "mail-startup-done");
  async function run(win) {
    const sleep = ms => new Promise(r => win.setTimeout(r, ms));
    const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
    const { GlodaMsgIndexer } = ChromeUtils.importESModule("resource:///modules/gloda/IndexMsg.sys.mjs");
    const { GlodaIndexer } = ChromeUtils.importESModule("resource:///modules/gloda/GlodaIndexer.sys.mjs");
    const { GlodaDatastore } = ChromeUtils.importESModule("resource:///modules/gloda/GlodaDatastore.sys.mjs");
    const { GlodaMsgSearcher } = ChromeUtils.importESModule("resource:///modules/gloda/GlodaMsgSearcher.sys.mjs");
    const { ConversationOpener } = ChromeUtils.importESModule("resource:///modules/ConversationOpener.sys.mjs");
    const S = ChromeUtils.importESModule("resource://eumail-ui/EumailSearch.sys.mjs");
    const doc = win.document, tabmail = doc.getElementById("tabmail");
    // 1. the mailbox read and indexed
    for (const f of MailServices.accounts.allFolders) { try { f.updateFolder(null); } catch (e) {} }
    await sleep(4000);
    for (const f of MailServices.accounts.allFolders) { try { GlodaMsgIndexer.indexFolder(f, { force: true }); } catch (e) {} }
    const count = () => { const st = GlodaDatastore.syncConnection.createStatement("SELECT count(*) AS n FROM messages WHERE folderID IS NOT NULL AND deleted = 0"); st.executeStep(); const n = st.row.n; st.finalize(); return n; };
    out.expected = Services.prefs.getIntPref("eumail.test.count", 0);
    await sleep(1000);
    for (let i = 0; i < 300 && (GlodaIndexer.indexing || count() < out.expected); i++) await sleep(500);
    out.indexed = count(); out.stage = "indexed"; await save();
    // 2. the questions: each person's full name, surname, and each first name (several people share one)
    const truth = JSON.parse(await IO.readUTF8(Services.prefs.getCharPref("eumail.test.truth")));
    const Q = [], byFirst = new Map();
    for (const p of truth.people) {
      Q.push({ kind: "full name", q: p.name, target: p.newest });
      Q.push({ kind: "surname", q: p.name.split(" ")[1], target: p.newest });
      const f = p.name.split(" ")[0], had = byFirst.get(f);
      if (!had || p.date > had.date) byFirst.set(f, p);
    }
    for (const [f, p] of byFirst) Q.push({ kind: "first name", q: f, target: p.newest });
    const convOf = mid => { const st = GlodaDatastore.syncConnection.createStatement("SELECT conversationID AS c FROM messages WHERE headerMessageID = :m"); st.params.m = mid; st.executeStep(); const c = st.row.c; st.finalize(); return c; };
    const tbSearch = q => new Promise(res => {
      const s = new GlodaMsgSearcher({ onItemsAdded() {}, onItemsModified() {}, onItemsRemoved() {}, onQueryCompleted(c) {
        // glodaFacetView.js: relevance (gloda.facetview.sortby 2), ties newest first, one of each Message-ID
        const scored = c.items.map((it, i) => [s.scores[i] ?? 0, it]).sort((a, b) => b[0] - a[0] || b[1].date - a[1].date);
        const seen = new Set(), list = [];
        for (const [, it] of scored) { if (!seen.has(it.headerMessageID)) { seen.add(it.headerMessageID); list.push(it.headerMessageID); } }
        res(list);
      } }, q);
      s.getCollection();
    });
    out.rank = []; out.stage = "rank"; await save();
    for (const x of Q) {
      const before = (await tbSearch(x.q)).indexOf(x.target) + 1 || null;
      const r = await S.search(x.q), tc = convOf(x.target);
      const best = r.results.map(o => o.conv).indexOf(tc) + 1 || null;
      const newest = r.results.slice().sort((a, b) => b.date - a.date).map(o => o.conv).indexOf(tc) + 1 || null;
      out.rank.push({ kind: x.kind, q: x.q, before, best, newest, ms: r.ms });
    }
    // 3. as you type
    out.suggest = [];
    for (const q of ["s", "sa", "sar", "sarah", "sarah o", "tom", "alex", "okafor", "budget", "garden plan"]) {
      const t0 = ChromeUtils.now(), s = await S.suggest(q);
      out.suggest.push({ q, ms: Math.round(ChromeUtils.now() - t0), people: (s?.people || []).map(p => p.name), mails: (s?.mails || []).length });
    }
    // every name an address goes by, in the box and in To
    out.names = {};
    for (const q of ["wanda", "wan", "wanda quill", "quill", "wquill", "zoe", "zoë", "beatrix", "beatrix vance", "pension alder 42"])
      out.names[q] = { box: ((await S.suggest(q))?.people || []).map(p => p.addr), to: (await S.people(q)).map(p => [p.addr, p.name]) };
    out.namesSearch = (await S.search("wanda")).results.slice(0, 12).map(o => o.hdr?.mime2DecodedAuthor || "");
    out.auto = ["noreply@a.b", "no-reply@a.b", "messages-noreply@a.b", "do_not_reply@a.b", "notifications@a.b", "noreen.plya@a.b", "noah.reply@a.b", "info@a.b"].map(S.noReply);
    out.tiny = await (async () => { const st = GlodaDatastore.syncConnection.createStatement("SELECT count(*) AS n FROM messagesText WHERE messagesText MATCH '42'"); st.executeStep(); const n = st.row.n; st.finalize(); return n; })();
    out.bo = [(await S.people("bo lindberg")).map(p => p.addr), (await S.search("bo lindberg")).results.length];
    out.hotel = (await S.search("pension alder 42")).results.length;
    out.namesIn = S.namesIn('a@b.c, Doe, Jane <j@x.y>, "Roe, R." <r@x.y>, Ann <a@x.y> undefined');
    // 4. in place: searches, a folder chosen, Back / Forward, a mail read whole, Thunderbird's own ways to its tabs
    const about = tabmail.currentAbout3Pane, cc = about.commandController;
    const F = n => MailServices.accounts.allFolders.find(f => f.URI.endsWith("corpus.invalid/" + n));
    const where = () => ({ search: about.eumailSearch?.text || (about.eumailSearch ? about.eumailSearch.kind : null), folder: about.eumailSearch ? null : (about.gFolder?.name || null), reading: about.document.body.hasAttribute("eumail-reading"), tabs: tabmail.tabInfo.length });
    about.eumailNav = { back: [], fwd: [] };
    about.displayFolder(F("Inbox").URI); await sleep(800);
    const step = async (name, fn, ms = 900) => { out.stage = "flow " + name; await save(); await fn(); await sleep(ms); out.flow[name] = where(); };
    out.flow = {};
    await step("search", () => S.runSearch(win, "okafor"));
    out.flowRows = about.gDBView?.rowCount;
    const card = about.document.querySelector("tr[is=thread-card]");
    out.dressed = { line: !!card?.querySelector(".eumail-line"), hits: about.document.querySelectorAll(".eumail-hit").length, bar: !!about.document.getElementById("eumailSearchBar") && !about.document.getElementById("eumailSearchBar").hidden };
    await step("back", () => win.goDoCommand("cmd_goBack"));
    await step("forward", () => win.goDoCommand("cmd_goForward"));
    await step("folderChosen", () => about.displayFolder(F("Sent").URI));
    await step("backToResults", () => win.goDoCommand("cmd_goBack"));
    // a folded conversation in a folder (one row, several mails): read here too, not a tab per mail
    about.displayFolder(F("Inbox").URI); await sleep(600);
    const folded = [...Array(about.gDBView.rowCount).keys()].find(i => about.gDBView.isContainer(i) && !about.gDBView.isContainerOpen(i));
    about.threadTree.selectedIndex = folded; await sleep(400);
    await step("doubleClickConversation", () => cc.doCommand("cmd_openMessage", new about.MouseEvent("dblclick")), 500);
    about.dispatchEvent(new about.KeyboardEvent("keydown", { key: "Escape", bubbles: true })); await sleep(300);
    await step("backToResultsAgain", () => win.goDoCommand("cmd_goBack"));
    about.threadTree.selectedIndex = 0; await sleep(400);
    await step("doubleClick", () => cc.doCommand("cmd_openMessage", new about.MouseEvent("dblclick")), 500);
    await step("escape", () => about.dispatchEvent(new about.KeyboardEvent("keydown", { key: "Escape", bubbles: true })), 400);
    await step("addressBook", () => tabmail.openTab("glodaFacet", { searcher: new GlodaMsgSearcher(null, "sarah.chen@northwind.invalid", false) }));
    await step("conversation", () => new ConversationOpener(win).openConversationForMessages([about.gDBView.getMsgHdrAt(0)]), 1200);
    out.flow.conversation.synthetic = !!about.gViewWrapper?.isSynthetic;
    await step("backAgain", () => win.goDoCommand("cmd_goBack"));
    // order: best match keeps eumail's order
    await step("best", () => about.document.querySelector("#eumailSearchBar .esr-seg[data-order=best]").click(), 600);
    const st = about.eumailSearch;
    out.bestInOrder = !!st?.result && st.result.results.slice(0, 8).every((r, i) => about.gDBView.getMsgHdrAt(i).messageId == r.hdr.messageId);
    Services.prefs.setCharPref("eumail.search.order", "newest");
    // a person chosen: the box keeps the name AND the address; the folded conversation rows' hover names people in full
    try {
      const ps = await S.people("sarah");
      const one = ps.find(x => x.name && x.addr) || ps[0];
      await S.showPerson(win, one); await sleep(900);
      const box = win.document.querySelector("global-search-bar")?.shadowRoot?.querySelector("input");
      out.personBox = { name: one.name, addr: one.addr, box: box ? box.value : null, state: about.eumailSearch && about.eumailSearch.text };
      about.displayFolder(F("Inbox").URI); await sleep(700);
      const cells = [...about.document.querySelectorAll("#threadTree [is=thread-card], #threadTree [is=thread-row]")].map(r => r.senderLine || r.querySelector(".correspondentcol-column, .sendercol-column")).filter(Boolean);
      out.hover = { n: cells.length, withAddress: cells.filter(c => /@/.test(c.title || "")).length, sample: cells.slice(0, 3).map(c => [c.textContent, c.title]) };
    } catch (e) { out.personBox = { error: String(e) }; }
    // asked for: a middle click just before, Alt+Enter in the box
    win.eumailWantTab = Date.now();
    await step("asked", () => tabmail.openTab("glodaFacet", { searcher: new GlodaMsgSearcher(null, "garden") }));
    out.flow.asked.mode = tabmail.currentTabInfo.mode.name;
    tabmail.closeTab(tabmail.currentTabInfo); await sleep(300);
    win.eumailWantTab = 0;
    tabmail.switchToTab(tabmail.tabInfo[0]); await sleep(200);
    await step("altEnter", () => S.runSearch(win, "patel", { newTab: true }));
    out.flow.altEnter.newTabSearch = tabmail.currentAbout3Pane?.eumailSearch?.text || null;
    while (tabmail.tabInfo.length > 1) tabmail.closeTab(tabmail.tabInfo[1]);
    await sleep(300);
    // a mail picked from the suggestions: in its folder, in this tab
    const sug = await S.suggest("saturday");
    await step("mailPicked", () => S.openMail(win, sug.mails[0].hdr));
    out.flow.mailPicked.sel = about.gDBView?.hdrForFirstSelectedMessage?.mime2DecodedSubject || null;
    // switched off: Thunderbird's own double click (a tab) again
    Services.prefs.setBoolPref("eumail.inPlace", false);
    about.threadTree.selectedIndex = 0; await sleep(300);
    out.tabsBeforeOff = tabmail.tabInfo.length;
    await step("offDoubleClick", () => cc.doCommand("cmd_openMessage", new about.MouseEvent("dblclick")));
    Services.prefs.setBoolPref("eumail.inPlace", true);
  }
})();
