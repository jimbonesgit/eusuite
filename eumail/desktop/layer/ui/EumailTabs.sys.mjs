/* eumail AS A TAB OF ANOTHER FAMILY APP (Jim, 2026-11-29: "pin it to my eubrowser so i can keep
   the workflow that came from gmail but then it's locally available and has all the great
   thunderbird/eumail features"; docs/SHARED_TABS.md §12). eumail stays eumail: this program, its
   profile, its own main window. Lent, that window is laid by eushell (the family's GNOME
   extension) over the other app's page area while its tab is the one open there, and hidden
   while another is; nothing of eumail goes into the other program, and nothing of it reaches
   eumail. Given back (its tab closed there, that app closed or crashed), the window is eumail's own
   again, where it was.

   The door: $XDG_RUNTIME_DIR/eu/eumail-tabs.sock (folder 0700, socket 0600), one JSON line in, one
   out, on a connection the other app keeps open. Its ending is the lending's ending.
     {op:"tab", act:"lend", host, mirror}  → {ok, key, title}   eumail's main window lent; key: for eushell
     {op:"tab", act:"back", close}         → {ok}   eumail's own again, and in front; close: the person
                                                    closed its last tab there, so eumail closes (below)
     {op:"tab", act:"pick"|"shut", sub}, {op:"tab", act:"new"}   one of eumail's own tabs (mirror, below)
   eumail tells the holder, on that connection:
     {act:"closed"}   eumail is quitting
     {act:"tabs", tabs:[{id, title, on, fixed}]}   its own tabs, when the holder mirrors them
     {act:"badge", on}   something new came while it was lent (a new mail): the holder's tab wears the orb; off once all
                         the mails it was for are read (§28)
     {act:"notify", id, title, body}   its new-mail alert, for the holder to show as its own (§19); the holder says
                                       {op:"tab", act:"clicked", id} when the person clicked it
     {act:"unnotify", id}   the mails that alert was about are all read (or gone): the holder takes it down (§28)
     {act:"open", id, url, bg}   a link clicked in a mail, to open as a tab of the holder's (eubrowser) window right after
                                 eumail's tab, chosen unless bg (§23); the holder says {op:"tab", act:"opened", id, ok}

   ONE ROW OF TABS (Jim, 2026-12-01: "when one tab is in another, like eumail in eubrowser, shouldnt
   have its own tab row in addition"): a holder that asks with `mirror` shows each of Thunderbird's tabs
   as a tab of its own strip, and eumail's strip is hidden while lent there (`eu-mirrored`,
   eumail-chrome.css). Choosing one of those tabs there is `pick` (Thunderbird switches to it), closing
   one is `shut` (Thunderbird closes it; its first tab, which Thunderbird never closes, has no ✕ there
   while others are open: `fixed`), the holder's own "New eumail tab" is `new`. eumail tells every change
   (`tabs`). A holder that does not ask to mirror (the Java apps) keeps eumail's own strip in its page.

   CLOSED THERE, CLOSED (Jim, 2026-12-01: "if i close eumail tab and none others open it means i
   wanted eumail fully closed"): `back` with `close` (the person closed eumail's last tab in the
   holder) quits eumail, as its own window's ✕ would (Thunderbird asks first about anything unsent); with
   another eumail window open, only the lent window closes. The holder closing the window eumail is in, or
   quitting, is the same (CLOSING A WINDOW CLOSES WHAT IS IN IT, docs/SHARED_TABS.md §25: it says `back` with
   `close`); only the holder crashing gives eumail its own window again (the line ends with no word).
   Nothing here does anything until another family app asks; with eushell absent or off it
   answers "no eushell" and eumail's window stays its own.

   THE FAMILY'S OWN TAB WORDS (2026-11-29, docs/SHARED_TABS.md §14): the same door also speaks the
   protocol every family app speaks (eu-desk TabWire; eubrowser's EubrowserFamily.sys.mjs), so eumail
   can go into ANY family app's strip, not only eubrowser's. eumail's one tab is its main window
   (Thunderbird's own tabs live inside it and go with it):
     list                      → its tab, and where it is
     give {host}               the gear's "Move to <app>", euhome's "Bring here": a ticket offered to host
     take {ticket, host}       → {tab, lease, how:"glued"}: the window is laid by eushell under that lease
     here / place / pinned / wake / back {tab, lease}   as every owner answers them
     pick / shut {tab, lease, sub}, new {tab, lease}      a host that took it with `mirror` (eubrowser)
   and tells that host `tabs` {tab, lease, tabs}, `badge` {tab, lease, on}, `notify`, and (eubrowser only) `open`
   {tab, lease, url, bg}, as on eubrowser's line.
   A host that stops saying `here` for 15 s has gone: eumail's window is its own again. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const SOCK = "eumail-tabs.sock";
const SHELL = "eushell.sock";
const HOSTS = new Set(["eubrowser", "eumeter", "eufiles", "euview", "euweather", "eumessages", "eutime", "euoffice"]);

let lent = null;      // { conn, key, win, host } (eubrowser's ask) or { wire: true, key (= the lease), win, host, until }
let started = false;
/** UNSEEN: eumail was started only to be [host]'s tab: its key, asked of eushell before any window was made. */
let unseen = null;    // { host, key, timer }

function report(what, e) { console.error("eumail tabs: " + what, e); }

function runDir() {
  const d = Services.env.get("XDG_RUNTIME_DIR");
  if (!d) return null;
  const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
  f.initWithPath(d); f.append("eu");
  if (!f.exists()) f.create(Ci.nsIFile.DIRECTORY_TYPE, 0o700);
  return f;
}

function ascii(o) { return JSON.stringify(o).replace(/[\u007f-￿]/g, c => "\\u" + c.charCodeAt(0).toString(16).padStart(4, "0")) + "\n"; }

/** One line-at-a-time connection over a transport: [send] writes one, [onLine] hears each, [onEnd] once. */
class Line {
  constructor(transport, onLine, onEnd) {
    this.t = transport;
    this.out = transport.openOutputStream(0, 0, 0);
    this.in = transport.openInputStream(0, 0, 0).QueryInterface(Ci.nsIAsyncInputStream);
    this.bin = Cc["@mozilla.org/binaryinputstream;1"].createInstance(Ci.nsIBinaryInputStream);
    this.bin.setInputStream(this.in);
    this.buf = [];
    this.onLine = onLine; this.onEnd = onEnd; this.ended = false;
    this.wait();
  }
  wait() {
    this.in.asyncWait({
      onInputStreamReady: () => {
        try {
          const n = this.in.available();
          if (n === 0) throw new Error("closed");
          for (const b of this.bin.readByteArray(n)) {
            if (b === 10) { const text = new TextDecoder().decode(new Uint8Array(this.buf)); this.buf = []; try { this.onLine(text); } catch (e) { report("line", e); } }
            else if (this.buf.length < 65536) this.buf.push(b);
          }
          this.wait();
        } catch (e) { this.end(); }
      },
    }, 0, 0, Services.tm.mainThread);
  }
  send(o) { if (this.ended) return; try { const s = ascii(o); this.out.write(s, s.length); } catch (e) { this.end(); } }
  end() { if (this.ended) return; this.ended = true; try { this.t.close(Cr.NS_OK); } catch (e) {} try { this.onEnd(); } catch (e) { report("end", e); } }
}

/** The holder of the lending keeps this connection to eushell too: its ending ends what eumail asked there. */
let shellLine = null;
const shellHeard = new Set();
/** [f] hears every line eushell says unasked (a window moved over the strip, let go there: EumailWindows). */
export function onShell(f) { shellHeard.add(f); }
/** One question to eushell on eumail's line to it. */
export function shellAsk(ask) {
  return new Promise(done => {
    if (!shellLine || shellLine.ended) {
      const dir = runDir(); const f = dir?.clone(); f?.append(SHELL);
      if (!f || !f.exists()) { done(null); return; }
      const t = Cc["@mozilla.org/network/socket-transport-service;1"].getService(Ci.nsISocketTransportService).createUnixDomainTransport(f);
      const waiting = [];
      shellLine = new Line(t, text => {
        let a = null; try { a = JSON.parse(text); } catch (e) {}
        // said unasked (no `ok`): for whoever listens, never taken for an answer
        if (a && a.act && !("ok" in a)) { for (const f of shellHeard) try { f(a); } catch (e) { report("eushell said", e); } return; }
        waiting.shift()?.(a);
      }, () => { while (waiting.length) waiting.shift()(null); });
      shellLine.waiting = waiting;
    }
    shellLine.waiting.push(done);
    shellLine.send(ask);
  });
}

function mainWindow() { return Services.wm.getMostRecentWindow("mail:3pane"); }

/** The main window once it is up and named (eumail may have been started just for this): up to 20 s. */
async function readyWindow() {
  for (let i = 0; i < 80; i++) {
    const w = mainWindow();
    if (w && w.document.readyState == "complete" && w.document.title) return w;
    await new Promise(r => setTimeout(r, 250));   // (Timer.sys.mjs keeps its timers alive)
  }
  return null;
}

function key() {
  const a = Cc["@mozilla.org/security/random-generator;1"].getService(Ci.nsIRandomGenerator).generateRandomBytes(18);
  return ChromeUtils.base64URLEncode(new Uint8Array(a), { pad: false });
}

/** The look of a lent window: no window buttons and no moving it by its own bar (eumail-chrome.css, `eu-lent`). */
function mark(win, on) { try { on ? win.document.documentElement.setAttribute("eu-lent", "true") : win.document.documentElement.removeAttribute("eu-lent"); } catch (e) {} if (on) keepOwn(win, true); }

/**
 * ITS OWN WINDOW STATE IS ITS OWN (2026-12-02: eumail remembering it was maximised opened maximised for eubrowser's
 * tab and stood over the whole screen). Thunderbird keeps the main window's size, place and maximised in the profile
 * (xulstore) for the names in the window's `persist`; it restores them as the window is made and saves them as they
 * change. A lent window's size and place are its host's page: while lent, those names are taken out of `persist`, so
 * nothing of the tab is saved as eumail's own and (born for a tab, [unpersist] before it is laid out) nothing of eumail's
 * own — maximised above all — is applied to the tab. Given back, `persist` is whole again; a window born for a tab then
 * takes its own size, place and maximised from what was kept (one lent while open is put back by eushell).
 */
const SIZE_NAMES = ["screenX", "screenY", "width", "height", "sizemode"];
const kept = new WeakMap();   // window → { persist, born }
function unpersist(doc, born) {
  const root = doc?.documentElement;
  if (!root || kept.has(doc)) return;
  const persist = root.getAttribute("persist");
  if (persist == null) return;
  kept.set(doc, { persist, born });
  root.setAttribute("persist", persist.split(/\s+/).filter(n => n && !SIZE_NAMES.includes(n)).join(" "));
}
function keepOwn(win, on) {
  try {
    const doc = win.document;
    if (on) { unpersist(doc, false); return; }
    const k = kept.get(doc);
    if (!k) return;
    kept.delete(doc);
    doc.documentElement.setAttribute("persist", k.persist);
    if (k.born) ownPlace(win);
  } catch (e) { report("own window state", e); }
}
/** A window born for a tab, given back: the size, place and maximised eumail's own window was left with. */
function ownPlace(win) {
  const xs = Services.xulStore, M = "chrome://messenger/content/messenger.xhtml", get = n => xs.getValue(M, "messengerWindow", n);
  const w = Number(get("width")), h = Number(get("height")), x = get("screenX"), y = get("screenY");
  if (w > 0 && h > 0) { win.innerWidth = w; win.innerHeight = h; }
  if (x !== "" && y !== "" && Number.isFinite(Number(x)) && Number.isFinite(Number(y))) win.moveTo(Number(x), Number(y));
  if (get("sizemode") === "maximized") win.maximize();
}

/**
 * EumailUi: a main window's document element was just made, before Thunderbird reads its kept state (`persist`) and
 * lays it out. Started for a tab (UNSEEN) and the only main window: none of eumail's own size, place or maximised.
 */
export function beforeLayout(doc) {
  if (!unseen || Services.wm.getMostRecentWindow("mail:3pane")) return;
  unpersist(doc, true);
}

/** Lent now (to an app that still holds it). */
function busy() { return !!lent && (lent.wire ? lent.until >= Date.now() : !lent.conn.ended); }

async function lend(conn, host, wire, mirror = false) {
  if (busy() && (wire || lent.conn !== conn)) return { ok: false, error: "elsewhere" };
  // started for this host's tab: the page eushell already holds the window for (UNSEEN, below) is this one
  const pre = !wire && unseen?.host === host ? unseen : null;
  if (pre) { unseen = null; pre.timer?.cancel(); }
  const win = await readyWindow();
  if (!win) return { ok: false, error: "no window" };
  if (!wire && lent?.conn === conn) return { ok: true, key: lent.key, title: win.document.title };
  const k = pre?.key || key();
  // taken at once: a second ask while eushell answers finds it taken
  const mine = lent = wire ? { wire: true, key: k, win, host, until: Date.now() + LEASE_MS } : { conn, key: k, win, host };
  // nothing eushell does to it from now (unmaximised, laid over the page) is saved as its own
  keepOwn(win, true);
  const said = await shellAsk(pre ? { op: "lend", key: k, window: 0, title: "", newest: true, after: 0, unseen: true } : { op: "lend", key: k, window: 0, title: win.document.title });
  if (!said?.ok) { if (lent === mine) lent = null; if (pre) unlent(win); else keepOwn(win, false); return { ok: false, error: said ? "eushell: " + said.error : "no eushell" }; }
  mark(win, true);
  if (mirror) mirrorOn(mine); else try { win.document.documentElement.removeAttribute("eu-mirrored"); } catch (e) {}
  // eushell knows a Wayland window by its title, which follows the folder open: told again as it changes
  // (told once it has stood for a tick. The document has a new title a moment before the window does: Gecko hands it to
  // the window in a later turn, and the desktop hears it later still, on another line than this one. eushell, told a
  // title its held window does not carry yet, took the window for another and let go of it: back at its own place and
  // size, maximised if it was. A title a tick old is the window's own, on the desktop too.)
  let saidTitle = win.document.title, stood = saidTitle;
  mine.timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
  mine.timer.initWithCallback(() => {
    if (lent !== mine) { mine.timer.cancel(); return; }
    const t = win.document.title;
    if (t && t !== saidTitle && t === stood) { saidTitle = t; shellAsk({ op: "lend", key: k, window: 0, title: t }); }
    stood = t;
    // whether it can go back or forward changes with each mail shown, which no tab event says (the conversation view
    // shows mails without Thunderbird's message page): asked each second, told only when it changed
    if (mine.mirror) tellTabs(mine);
  }, 1000, Ci.nsITimer.TYPE_REPEATING_SLACK);
  return { ok: true, key: k, title: win.document.title };
}

async function giveBack(front, closing = false) {
  const l = lent;
  lent = null;
  if (!l) return;
  l.timer?.cancel();
  // closed there (eumail closes now): eushell keeps the window out of sight on its way out, never shown at its own place
  // for a moment first (CLOSING A WINDOW CLOSES WHAT IS IN IT, docs/SHARED_TABS.md §25)
  if (closing) await shellAsk({ op: "ending", key: l.key });
  mirrorOff(l);
  mark(l.win, false);
  await shellAsk({ op: "drop", key: l.key });
  // its own state again only once eushell has let it go (laid, it would be put back over the page)
  if (!closing) keepOwn(l.win, false);
  if (front) try { l.win.focus(); } catch (e) {}
}

function serve(transport) {
  const conn = new Line(transport, async text => {
    let req = {};
    try { req = JSON.parse(text); } catch (e) { conn.send({ ok: false, error: "bad ask" }); return; }
    if (req.op === "hello") { conn.send({ ok: true, app: "eumail", offers: ["tab"] }); return; }
    if (req.op !== "tab") { conn.send({ ok: false, error: "unknown" }); return; }
    try {
      // the family's words (every act but eubrowser's own "lend", and a "back" that carries a lease)
      if (req.v === V && (req.act !== "back" || req.lease)) { conn.send(await wireAnswer(req)); return; }
      if (req.act === "lend") {
        if (!HOSTS.has(req.host)) { conn.send({ ok: false, error: "not family" }); return; }
        conn.send(await lend(conn, req.host, false, !!req.mirror));
        if (lent?.conn === conn && lent.mirror) tellTabs(lent);
      } else if (req.act === "back") {
        const l = lent?.conn === conn ? lent : null;
        if (l) await giveBack(!req.close, !!req.close);
        conn.send({ ok: true });
        if (l && req.close) closedThere(l.win);
      } else if (["pick", "shut", "new", "go", "reload"].includes(req.act) && lent?.conn === conn) conn.send(subAct(lent, req));
      else if (req.act === "clicked" && lent?.conn === conn) { opened(String(req.id || "")); conn.send({ ok: true }); }
      else if (req.act === "opened" && lent?.conn === conn) { const f = opening.get(String(req.id || "")); opening.delete(String(req.id || "")); f?.(!!req.ok); conn.send({ ok: true }); }
      else conn.send({ ok: false, error: "unknown" });
    } catch (e) { report("ask", e); conn.send({ ok: false, error: "failed" }); }
  }, () => { if (lent && !lent.wire && lent.conn === conn) giveBack(false).catch(e => report("back", e)); });
}

/**
 * UNSEEN (Jim, 2026-12-01: "when it opens via having browser tab open like a window jumps open dances around
 * closes"). eubrowser starts eumail for a tab of its own (`--eu-tab=eubrowser`, the launcher). Before, eumail's
 * window opened where Thunderbird keeps it, maximised or not, was then unmaximised and moved over eubrowser's
 * page by eushell and, the tab not being the one open, hidden: seen all the way. Now eumail asks eushell for the
 * page before it has any window (`unseen`): eushell keeps the window out of sight from its first frame until
 * eubrowser says where it goes, and shows it only once it stands there. And the window is born lent (`eu-lent`,
 * `eu-mirrored`, set as its document is made, [early]): no window buttons, no strip of its own, never Thunderbird's
 * look first. Not asked for by eubrowser within 20 s of the window being up: eumail's own window, shown.
 */
function startUnseen() {
  const host = Services.env.get("EUMAIL_TAB_FOR");
  if (!host) return;
  Services.env.set("EUMAIL_TAB_FOR", "");   // (Thunderbird's own restarts would inherit it)
  if (!HOSTS.has(host)) return;
  const u = unseen = { host, key: key(), timer: null };
  shellAsk({ op: "lend", key: u.key, window: 0, title: "", newest: true, after: 0, unseen: true }).then(a => { if (!a?.ok && unseen === u) { unseen = null; unlent(mainWindow()); } });
  readyWindow().then(() => {
    if (unseen !== u) return;
    u.timer = Cc["@mozilla.org/timer;1"].createInstance(Ci.nsITimer);
    u.timer.initWithCallback(() => { if (unseen !== u) return; unseen = null; unlent(mainWindow()); shellAsk({ op: "drop", key: u.key }); }, 20000, Ci.nsITimer.TYPE_ONE_SHOT);
  });
}
function unlent(win) { if (!win || lent?.win === win) return; mark(win, false); keepOwn(win, false); try { win.document.documentElement.removeAttribute("eu-mirrored"); } catch (e) {} }

/** EumailUi: a main window's document was just made (before its first paint). Born for a tab: lent from the start. */
export function early(win) {
  if (!unseen || Services.wm.getMostRecentWindow("mail:3pane") && Services.wm.getMostRecentWindow("mail:3pane") !== win) return;
  mark(win, true);
  try { win.document.documentElement.setAttribute("eu-mirrored", "true"); } catch (e) {}
}

/** Called once from EumailUi.init. */
export function init() {
  if (started) return;
  started = true;
  const dir = runDir();
  if (!dir) return;
  try { startUnseen(); } catch (e) { report("unseen", e); }
  const f = dir.clone(); f.append(SOCK);
  // a copy of eumail that is already running keeps its door (Thunderbird lets only one run per profile anyway)
  try { if (f.exists()) f.remove(false); } catch (e) {}
  try {
    const server = Cc["@mozilla.org/network/server-socket;1"].createInstance(Ci.nsIServerSocket);
    server.initWithFilename(f, 0o600, 4);
    server.asyncListen({ onSocketAccepted: (_, t) => { try { serve(t); } catch (e) { report("accept", e); } }, onStopListening: () => {} });
    setTimeout(function tick() { try { wireTick(); } catch (e) { report("tick", e); } setTimeout(tick, 5000); }, 5000);
    setTimeout(function look() { seeHosts().catch(() => {}).finally(() => setTimeout(look, 10000)); }, 1000);
    watchNewMail();
    watchRead();
    routeAlerts();
    Services.obs.addObserver(() => {
      try { if (lent?.wire) askApp(lent.host, { op: "tab", v: V, act: "closed", tab: TAB_ID, lease: lent.key, asleep: true }, 500); else lent?.conn.send({ act: "closed" }); } catch (e) {}
      try { server.close(); f.remove(false); } catch (e) {}
    }, "quit-application-granted");
  } catch (e) { report("door", e); }
}

/** For the gear: lent, and to which app. */
export function lentTo() { return busy() ? lent.host : null; }
/** The gear's "Back to its own window": the holder is told (by the line ending, or the family's `recall`). */
export function takeBack() {
  const l = lent; if (!l) return;
  if (l.wire) { askApp(l.host, { op: "tab", v: V, act: "recall", tab: TAB_ID, lease: l.key }); giveBack(true).catch(e => report("take back", e)); return; }
  giveBack(true).then(() => l.conn.end()).catch(e => report("take back", e));
}

// ── one row of tabs: Thunderbird's tabs as the holder's (ONE ROW OF TABS, at the top) ──────────────
/** Thunderbird's tabs in [win], as the holder shows them: its own id for each (tabmail's tabId), the label, open or not, closable or not. */
function subTabs(win) {
  const tabmail = win.document.getElementById("tabmail");
  if (!tabmail) return [];
  const cur = tabmail.currentTabInfo;
  return tabmail.tabInfo.map(i => Object.assign({
    id: "m" + i.tabId,
    title: String(i.tabNode?.getAttribute("label") || i.title || "eumail").replace(/[\u0000-\u001f\u007f]/g, " ").slice(0, 200),
    on: i === cur,
    fixed: !i.canClose,
  }, i === cur ? { nav: navOf(win) } : {}));
}

/** Back / Forward in the tab shown: Thunderbird's own Go Back / Go Forward (the mails it showed), for the host's
 *  buttons (docs/SHARED_TABS.md §18). */
function controllerOf(win) {
  const tabmail = win.document.getElementById("tabmail");
  return (tabmail?.currentAbout3Pane || tabmail?.currentAboutMessage)?.commandController || null;
}
function navOf(win) {
  const c = controllerOf(win);
  try { return { back: !!c?.isCommandEnabled("cmd_goBack"), fwd: !!c?.isCommandEnabled("cmd_goForward") }; } catch (e) { return { back: false, fwd: false }; }
}
/** The host's Reload: new mail looked for in the folder shown (Thunderbird's Get Messages for it) and the open mail drawn again. */
function reloadView(win) {
  const tabmail = win.document.getElementById("tabmail");
  const about = tabmail?.currentAbout3Pane, msg = tabmail?.currentAboutMessage;
  const folder = about?.gFolder || msg?.gMessage?.folder || null;
  win.eumailReloads = (win.eumailReloads || 0) + 1;   // (for the tests)
  try { if (folder) win.GetFolderMessages([folder]); else win.goDoCommand("cmd_getNewMessages"); } catch (e) { report("reload: get", e); }
  try { if (msg?.gMessageURI && typeof msg.displayMessage === "function") msg.displayMessage(msg.gMessageURI, msg.gViewWrapper); } catch (e) { report("reload: mail", e); }
}
function infoOf(win, id) { return win.document.getElementById("tabmail")?.tabInfo.find(i => "m" + i.tabId === id) || null; }

/** Tells the holder of [l] eumail's tabs now (one word for every change, a moment after it, so a burst is one). */
function tellTabs(l) {
  if (lent !== l || !l.mirror) return;
  const tabs = subTabs(l.win);
  const said = JSON.stringify(tabs);
  if (said === l.saidTabs) return;
  l.saidTabs = said;
  if (l.wire) askApp(l.host, { op: "tab", v: V, act: "tabs", tab: TAB_ID, lease: l.key, tabs }, 2000);
  else l.conn.send({ act: "tabs", tabs });
}
function mirrorOn(l) {
  l.mirror = true;
  try { l.win.document.documentElement.setAttribute("eu-mirrored", "true"); } catch (e) {}
  const tabmail = l.win.document.getElementById("tabmail");
  if (!tabmail) return;
  let soon = null;
  const changed = () => { if (soon) return; soon = setTimeout(() => { soon = null; tellTabs(l); }, 60); };
  l.monitor = {
    monitorName: "eumailMirror",
    onTabTitleChanged: changed, onTabSwitched: changed, onTabOpened: changed, onTabClosing: changed,
    onTabPersist() { return null; }, onTabRestored() {},
  };
  try { tabmail.registerTabMonitor(l.monitor); } catch (e) { report("tab monitor", e); }
  // (a tab moved inside Thunderbird changes no monitor: the strip is watched for that)
  try { l.order = new l.win.MutationObserver(changed); l.order.observe(l.win.document.getElementById("tabmail-arrowscrollbox") || tabmail, { childList: true }); } catch (e) {}
  // Thunderbird says whether it can go back or forward on these two commands: the host's buttons follow
  try { for (const id of ["cmd_goBack", "cmd_goForward"]) { const c = l.win.document.getElementById(id); if (c) l.order.observe(c, { attributes: true, attributeFilter: ["disabled"] }); } } catch (e) {}
}
function mirrorOff(l) {
  if (!l.mirror) return;
  l.mirror = false;
  try { l.win.document.documentElement.removeAttribute("eu-mirrored"); } catch (e) {}
  try { l.win.document.getElementById("tabmail")?.unregisterTabMonitor(l.monitor); } catch (e) {}
  try { l.order?.disconnect(); } catch (e) {}
}

/** The holder chose ([pick]), closed ([shut]) or asked for ([new]) one of eumail's tabs. */
function subAct(l, o) {
  const tabmail = l.win.document.getElementById("tabmail");
  if (!tabmail) return { ok: false, error: "no window" };
  if (o.act === "new") { newTab(l.win); return { ok: true, app: "eumail" }; }
  if (o.act === "reload") { reloadView(l.win); return { ok: true, app: "eumail" }; }
  if (o.act === "go") {
    const cmd = o.dir === "forward" ? "cmd_goForward" : "cmd_goBack", c = controllerOf(l.win);
    if (!c?.isCommandEnabled(cmd)) return { ok: false, error: "nowhere" };
    c.doCommand(cmd);
    setTimeout(() => { l.saidTabs = null; tellTabs(l); }, 150);
    return { ok: true, app: "eumail" };
  }
  const info = infoOf(l.win, String(o.sub || ""));
  if (!info) { setTimeout(() => { l.saidTabs = null; tellTabs(l); }, 0); return { ok: false, error: "no tab" }; }
  if (o.act === "pick") { if (tabmail.currentTabInfo !== info) tabmail.switchToTab(info); return { ok: true, app: "eumail" }; }
  // Thunderbird's first tab never closes: the holder is told its tabs again, so its tab for it comes back
  if (!info.canClose) { setTimeout(() => { l.saidTabs = null; tellTabs(l); }, 0); return { ok: false, error: "fixed" }; }
  tabmail.closeTab(info);
  return { ok: true, app: "eumail" };
}

/** Something new came while eumail is lent (a new mail): the holder's tab wears the family's orb until it is looked at
 *  there (the holder takes it off when the person chooses the tab). Only while lent: in its own window eumail shows
 *  its new mail as it always has. */
function badge(hdr) {
  const l = busy() ? lent : null;
  if (!l) return;
  if (hdr) { orbFor.push({ folder: hdr.folder, key: hdr.messageKey }); if (orbFor.length > 500) orbFor.shift(); }
  orbOn = l;
  sayBadge(l, true);
}
function sayBadge(l, on) {
  if (l.wire) askApp(l.host, { op: "tab", v: V, act: "badge", tab: TAB_ID, lease: l.key, on }, 2000);
  else l.conn.send({ act: "badge", on });
}
const QUIET = ["Junk", "Trash", "SentMail", "Drafts", "Templates", "Queue", "Archive"];
function watchNewMail() {
  try {
    const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
    MailServices.mfn.addListener({
      msgAdded(hdr) {
        try {
          if (!busy() || hdr.isRead || !(hdr.flags & Ci.nsMsgMessageFlags.New)) return;
          const f = hdr.folder;
          if (QUIET.some(n => f?.getFlag?.(Ci.nsMsgFolderFlags[n]))) return;
          badge(hdr);
        } catch (e) { report("new mail", e); }
      },
    }, MailServices.mfn.msgAdded);
  } catch (e) { report("new mail watch", e); }
}

/**
 * A LENT APP'S NOTIFICATIONS (Jim, 2026-12-02: "when eumail or other apps are open only in another app, notifs should
 * either come from the app its open in or be silent"; docs/SHARED_TABS.md §19). While eumail is lent its window is the
 * holder's page, so the desktop must not show "eumail" as a program of its own: Thunderbird's new-mail alert (both its
 * kinds: the desktop's notification, and its own little alert window) is handed to the holder, which shows it as its
 * own ("eumail: 1 new message" from eubrowser) and, clicked, comes forward with eumail's tab chosen; eumail then opens
 * that mail. A holder that cannot show it (an older one, gone): nothing is shown. Its own window again: Thunderbird's
 * alerts as always. The sound Thunderbird plays for new mail is the person's own setting and stays.
 */
const alertClicks = new Map();   // id → the first new mail's header (what a click opens)
let noteN = 0;
function routeAlerts() {
  let M = null;
  try { ({ MailNotificationManager: M } = ChromeUtils.importESModule("resource:///modules/MailNotificationManager.sys.mjs")); } catch (e) { report("alerts", e); }
  if (!M || M.__eu) return;
  M.__eu = true;
  const show = M._showAlert, custom = M._showCustomizedAlert;
  if (typeof show === "function") M._showAlert = function (hdr, title, body, n) {
    if (!busy()) return show.call(this, hdr, title, body, n);
    // the mails this alert is about: Thunderbird's own list for it (taken before it saves the time, right after this)
    let keys = [];
    try { keys = this._getNewMsgKeysNotNotified(hdr.folder); } catch (e) {}
    if (!keys.length && hdr) keys = [hdr.messageKey];
    tellHost(title, body, hdr, keys.map(key => ({ folder: hdr.folder, key })));
  };
  if (typeof custom === "function") M._showCustomizedAlert = function (folder) {
    if (!busy() || !folder) return custom.call(this, folder);
    try {
      const keys = this._getNewMsgKeysNotNotified(folder);
      if (!keys.length) return;
      const hdr = folder.msgDatabase.getMsgHdrForKey(keys[0]);
      const title = this._getAlertTitle(folder, keys.length);
      this._saveNotificationTime(folder, keys);
      tellHost(title, [hdr?.mime2DecodedAuthor, hdr?.mime2DecodedSubject].filter(Boolean).join(" — "), hdr, keys.map(key => ({ folder, key })));
    } catch (e) { report("alert", e); }
  };
  if (typeof show !== "function" || typeof custom !== "function") report("alerts", new Error("Thunderbird's alert code moved: lent eumail's alerts stay its own"));
}
function tellHost(title, body, hdr, mails = []) {
  const l = busy() ? lent : null;
  if (!l) return;
  const id = "m" + (++noteN) + "." + Date.now().toString(36);
  if (hdr) { alertClicks.set(id, hdr); if (alertClicks.size > 100) alertClicks.delete(alertClicks.keys().next().value); }
  if (mails.length) { told.set(id, { l, mails }); if (told.size > 100) told.delete(told.keys().next().value); }
  const o = { id, title: String(title || "").replace(/[\u0000-\u001f\u007f]/g, " ").slice(0, 200), body: String(body || "").slice(0, 2000) };
  if (l.wire) askApp(l.host, Object.assign({ op: "tab", v: V, act: "notify", tab: TAB_ID, lease: l.key, urgent: false }, o), 2000);
  else l.conn.send(Object.assign({ act: "notify" }, o));
}

/**
 * WHAT WAS TOLD FOLLOWS eumail's UNREAD STATE (Jim, 2026-12-03: "notifs in eubrowser dont clear when eumail tab mail has
 * been opened and read"; docs/SHARED_TABS.md §28). CAUSE: eumail handed the holder each new-mail alert (`notify`) and the
 * orb (`badge`), and never took either back: nothing here said `unnotify`, and `badge` was only ever `on`. Now each alert
 * told keeps the mails it was about (Thunderbird's own list for that alert), and the orb the mails that raised it; whenever
 * a mail's read state changes, any way (opened, marked read, read elsewhere and synced: all change the header's flags and
 * the folder's unread count), or one is deleted or moved away, an alert all of whose mails are read or gone is withdrawn
 * (`unnotify {id}`), and the orb goes (`badge` off) once none of its mails is still unread. Only on the lending it was told
 * on: a lending that ended took its words with it.
 */
const told = new Map();   // id → { l (the lending it was told on), mails: [{folder, key}] }
const orbFor = [];        // [{folder, key}]: the unread new mails the orb on the holder's tab is for
let orbOn = null;         // the lending the orb was said on
/** Still there and unread. Unknown (the folder's database can't be read now) counts as still unread: never withdrawn on a guess. */
function stillNew(m) {
  let db = null;
  try { db = m.folder.msgDatabase; } catch (e) { return true; }
  if (!db) return true;
  try { return db.containsKey(m.key) ? !db.getMsgHdrForKey(m.key).isRead : false; } catch (e) { return true; }
}
let sweepTimer = null;
function sweepSoon() {
  if (sweepTimer || (!told.size && !orbOn)) return;
  sweepTimer = setTimeout(() => { sweepTimer = null; try { sweep(); } catch (e) { report("read sweep", e); } }, 250);
}
function sweep() {
  const l = busy() ? lent : null;
  for (const [id, t] of [...told]) {
    if (t.l !== l) { told.delete(id); continue; }
    if (t.mails.some(stillNew)) continue;
    told.delete(id);
    alertClicks.delete(id);
    if (l.wire) askApp(l.host, { op: "tab", v: V, act: "unnotify", tab: TAB_ID, lease: l.key, id }, 2000);
    else l.conn.send({ act: "unnotify", id });
  }
  if (!orbOn) return;
  for (let i = orbFor.length - 1; i >= 0; i--) if (!stillNew(orbFor[i])) orbFor.splice(i, 1);
  if (orbOn !== l) { orbOn = null; orbFor.length = 0; return; }
  if (orbFor.length) return;
  orbOn = null;
  sayBadge(l, false);
}
function watchRead() {
  try {
    const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
    const none = () => {};
    MailServices.mailSession.AddFolderListener({
      QueryInterface: ChromeUtils.generateQI(["nsIFolderListener"]),
      onFolderAdded: none, onMessageAdded: none, onFolderRemoved: none, onMessageRemoved: sweepSoon, onFolderPropertyChanged: none,
      onFolderBoolPropertyChanged: none, onFolderUnicharPropertyChanged: none, onFolderEvent: none,
      // a header's flags (Read among them), and a folder's unread count: every way a mail becomes read moves one of these
      onFolderPropertyFlagChanged: sweepSoon,
      onFolderIntPropertyChanged(_f, property) { if (property === "TotalUnreadMessages") sweepSoon(); },
    }, Ci.nsIFolderListener.propertyFlagChanged | Ci.nsIFolderListener.intPropertyChanged | Ci.nsIFolderListener.removed);
    MailServices.mfn.addListener({ msgsDeleted: sweepSoon, msgsMoveCopyCompleted: sweepSoon, folderDeleted: sweepSoon },
      MailServices.mfn.msgsDeleted | MailServices.mfn.msgsMoveCopyCompleted | MailServices.mfn.folderDeleted);
  } catch (e) { report("read watch", e); }
}
/**
 * A LINK IN A MAIL WHILE LENT TO eubrowser (EumailLinks.sys.mjs; docs/SHARED_TABS.md §23): the holder opens it as a tab of
 * the window eumail is shown in, right after eumail's tab ([bg]: not chosen). eubrowser's own line: `open {id, url, bg}`,
 * answered by its `opened {id, ok}`; the family's words: `open {tab, lease, url, bg}`, answered as every ask. True when the
 * holder took it; false (no answer within 1.5 s: an older eubrowser) and the caller opens it the usual way.
 */
const opening = new Map();   // id → done(took)
export function openInHolder(url, bg, extra = null, wait = 1500) {
  const l = busy() ? lent : null;
  if (!l || l.host !== "eubrowser") return Promise.resolve(false);
  // [extra]: {saved, name} for a PDF attachment written to a file (EumailPdf.sys.mjs): the holder saves it as a download
  // of its own and opens that. An older eubrowser reads only the url, which is not a web address: it says no.
  const more = extra && extra.saved ? { saved: String(extra.saved), name: String(extra.name || "") } : {};
  if (l.wire) return askApp(l.host, { op: "tab", v: V, act: "open", tab: TAB_ID, lease: l.key, url, bg: !!bg, ...more }, wait).then(a => !!a?.ok);
  return new Promise(done => {
    const id = "o" + (++noteN) + "." + Date.now().toString(36);
    opening.set(id, done);
    l.conn.send({ act: "open", id, url, bg: !!bg, ...more });
    setTimeout(() => { if (opening.delete(id)) done(false); }, wait);
  });
}

/** The person clicked it in the holder (which came forward with eumail's tab chosen): that mail, in eumail. */
function opened(id) {
  const hdr = alertClicks.get(id);
  alertClicks.delete(id);
  if (!hdr) return;
  try { ChromeUtils.importESModule("resource:///modules/MailUtils.sys.mjs").MailUtils.displayMessageInFolderTab(hdr, true); } catch (e) { report("open mail", e); }
}

/** The person closed eumail's last tab in the holder: eumail closes, as its own window's ✕ would. Another eumail
 *  window open (a second main window, a mail in a window of its own): only [win] closes. */
function closedThere(win) {
  setTimeout(() => {
    try {
      const others = [...Services.wm.getEnumerator(null)].filter(w => w !== win && !w.closed && w.document?.documentElement?.getAttribute("windowtype") !== "navigator:browser");
      if (others.length) win.close();
      else Services.startup.quit(Ci.nsIAppStartup.eAttemptQuit);
    } catch (e) { report("close", e); }
  }, 150);
}

// ── the family's own tab words ────────────────────────────────────────────────
const V = 1, LEASE_MS = 15000, TICKET_MS = 60000, TAB_ID = "eumail-main";
const APPS = new Set(["eumeter", "eusync", "euhome", "euview", "eufiles", "euweather", "eumessages", "eubrowser", "eusafe", "eutime", "eumail", "euoffice", "eubooks", "eucalendar", "eustudio", "eureferences"]);
const tickets = new Map();   // ticket → { until, tab (the strip's tab dragged, to open when it is taken) }
const pins = new Map();      // pin key → host (this run only)
let hostsNow = [];

/** An app's door for tabs: its family socket; eumail's own is this one. */
function sockOf(app) { const f = runDir(); if (!f) return null; f.append(app === "eumail" ? SOCK : app + ".sock"); return f; }

/** One question to another family app over its door: its one-line answer, or null. */
function askApp(app, o, ms = 4000) {
  const f = sockOf(app);
  if (!f || !f.exists()) return Promise.resolve(null);
  return new Promise(done => {
    let settled = false;
    const end = a => { if (settled) return; settled = true; try { l.end(); } catch (e) {} done(a); };
    const t = Cc["@mozilla.org/network/socket-transport-service;1"].getService(Ci.nsISocketTransportService).createUnixDomainTransport(f);
    const l = new Line(t, text => { let a = null; try { a = JSON.parse(text); } catch (e) {} end(a); }, () => end(null));
    l.send(o);
    setTimeout(() => end(null), ms);
  });
}

/** The family apps that take tabs now (they answer `hello` with `tab`), for the gear's "Move to". */
async function seeHosts() {
  const found = [];
  for (const a of APPS) {
    if (a === "eumail") continue;
    const h = await askApp(a, { op: "hello" }, 500);
    if (h?.ok && (h.offers || []).includes("tab")) found.push(a);
  }
  hostsNow = found;
}
export function hosts() { return busy() ? hostsNow.filter(h => h !== lent.host) : hostsNow; }

function ticket(tab = null) { const t = Date.now(); for (const [k, v] of tickets) if (v.until < t) tickets.delete(k); const k = key(); tickets.set(k, { until: t + TICKET_MS, tab }); return k; }
/** What a drag of eumail carries (the family's drag words, as `offer` takes them). */
function dragText(k) { return JSON.stringify({ v: V, owner: "eumail", tab: TAB_ID, ticket: k }); }
function linkNow() { return "eu://eumail/inbox"; }
function titleNow() { const w = mainWindow(); return String(w?.document.title || "eumail").replace(/[\u0000-\u001f\u007f]/g, " ").slice(0, 200); }

/** The gear's "Move to [host]": a ticket offered there, as a drag let go over it would be. */
export async function moveTo(host) {
  if (!APPS.has(host) || host === "eumail") return false;
  const k = ticket();
  const a = await askApp(host, { op: "tab", v: V, act: "offer", drag: dragText(k) });
  if (!a?.ok) tickets.delete(k);
  return !!a?.ok;
}

async function give(host, mirror = false) {
  if (!APPS.has(host) || host === "eumail") return { ok: false, error: "bad host" };
  // in another app already (by its lending, or eubrowser's own ask): that one gives it up first
  if (busy()) {
    // (lent to that very app by its family words: it has it already. Lent to eubrowser by its own ask (about:eumail) and now
    // asked for by eubrowser's family words (about:eutab, a drag or "Move to" or its address bar): a move like any other,
    // so the about:eumail tab goes ("moved", below) and never stays behind to close eumail later)
    if (lent.host === host && lent.wire) return { ok: false, error: "elsewhere", host };
    const was = lent;
    // (eubrowser is told it moved, so its tab goes rather than asking eumail back when chosen)
    if (was.wire) askApp(was.host, { op: "tab", v: V, act: "recall", tab: TAB_ID, lease: was.key }); else { was.conn.send({ act: "moved", host }); setTimeout(() => was.conn.end(), 500); }   // (said before the line ends)
    await giveBack(false);
  }
  const a = await lend(null, host, true, mirror);
  if (!a.ok) return a;
  // its tabs told a moment after the host has the lease (it shows them as its own)
  if (lent.mirror) { const l = lent; setTimeout(() => { if (lent === l) tellTabs(l); }, 300); }
  return { ok: true, app: "eumail", tab: TAB_ID, lease: lent.key, link: linkNow(), title: a.title, how: "glued", window: 0 };
}

function held(o) { return lent?.wire && o.tab === TAB_ID && o.lease === lent.key ? lent : null; }

async function wireAnswer(o) {
  const ok = x => Object.assign({ ok: true, app: "eumail" }, x || {});
  switch (o.act) {
    case "list": return ok({ tabs: [{ tab: TAB_ID, title: titleNow(), link: linkNow(), host: busy() ? lent.host : null }] });
    case "give": { const h = String(o.host || ""); return (await moveTo(h)) ? ok() : { ok: false, error: "not taken" }; }
    // eumail's tab was shown in [host] and closed there (which closed eumail), and is wanted back (the host's Ctrl+Shift+T,
    // docs/SHARED_TABS.md §30; eumail started again first): what the host takes it by, as a drop
    case "again": {
      const h = String(o.host || "");
      if (!APPS.has(h) || h === "eumail") return { ok: false, error: "bad host" };
      if (busy()) return { ok: false, error: "elsewhere", host: lent.host };
      return ok({ drag: dragText(ticket()) });
    }
    case "offer": {
      let d = null; try { d = JSON.parse(String(o.drag || "")); } catch (e) {}
      // its own tab let go over its own window: home
      if (d?.owner === "eumail") { if (lent?.wire && d.ticket === lent.key) { askApp(lent.host, { op: "tab", v: V, act: "recall", tab: TAB_ID, lease: lent.key }); await giveBack(true); } return ok(); }
      // another program's window, passed on from another family app's strip (docs/SHARED_TABS.md §22): a tab here
      if (d?.owner === "window") return (await windowsModule()?.takeOffered(d)) ? ok() : { ok: false, error: "not taken" };
      return { ok: false, error: "hosts nothing" };
    }
    case "take": {
      const t = String(o.ticket || ""), host = String(o.host || "");
      const u = tickets.get(t);
      if (u) {
        tickets.delete(t);
        if (u.until < Date.now()) return { ok: false, error: "no ticket" };
        // a tab of the strip was dragged: eumail goes with that tab the one open
        if (u.tab?.isConnected) try { u.tab.ownerDocument.getElementById("tabmail")?.switchToTab(u.tab); } catch (e) {}
        return give(host, !!o.mirror);
      }
      // dragged on from the app it is in: its lease is the ticket
      if (lent?.wire && lent.key === t && lent.host !== host) return give(host, !!o.mirror);
      return { ok: false, error: "no ticket" };
    }
    case "wake": { const h = pins.get(String(o.pin || "")); if (!h || h !== o.host) return { ok: false, error: "no pin" }; return give(h, !!o.mirror); }
    case "here": { const l = held(o); if (!l) return { ok: false, error: "no lease" }; l.until = Date.now() + LEASE_MS; return ok(); }
    case "place": return held(o) ? ok() : { ok: false, error: "no lease" };
    case "pinned": {
      const l = held(o); if (!l) return { ok: false, error: "no lease" };
      for (const [k, h] of pins) if (h === l.host) pins.delete(k);
      if (!o.on) return ok();
      const k = key(); pins.set(k, l.host); return ok({ pin: k });
    }
    case "back": {
      if (!held(o)) return { ok: false, error: "no lease" };
      const w = lent.win;
      await giveBack(!o.close, !!o.close);
      // closed there: the person closed eumail (CLOSED THERE, CLOSED, at the top)
      if (o.close) closedThere(w);
      return ok();
    }
    case "pick": case "shut": case "new": case "go": case "reload": { const l = held(o); if (!l) return { ok: false, error: "no lease" }; return subAct(l, o); }
    case "clicked": { if (!held(o)) return { ok: false, error: "no lease" }; opened(String(o.id || "")); return ok(); }
  }
  return { ok: false, error: "unknown" };
}

/** A host that stopped saying `here`: gone, and eumail's window is its own again. */
function wireTick() {
  if (lent?.wire && lent.until < Date.now()) giveBack(false).catch(e => report("lapsed", e));
  for (const w of Services.wm.getEnumerator("mail:3pane")) try { attach(w); } catch (e) { report("attach", e); }
}

const sleep = ms => new Promise(r => setTimeout(r, ms));

/** EumailWindows.sys.mjs (it imports this module, so it is asked for when needed); null if it failed to load. */
let windowsMod;
function windowsModule() {
  if (windowsMod === undefined) { try { windowsMod = ChromeUtils.importESModule("resource://eumail-ui/EumailWindows.sys.mjs"); windowsMod.init(); } catch (e) { report("windows module", e); windowsMod = null; } }
  return windowsMod;
}

/** The family's drag type. A drag of eumail carries its ticket under it, so a Mozilla program of the family
 *  (eubrowser) sees a family tab coming, shows that it takes it, and takes it on its own drop: no eushell
 *  needed (docs/SHARED_TABS.md §15). The ticket alone is nothing: only `take` on eumail's door, which no
 *  page can reach, turns it into eumail's window, and it lapses in a minute or once taken. */
const DRAG_TYPE = "application/x-eu-tab";

/**
 * eumail's strip in each main window (EumailUi calls this for every main window; wireTick again):
 * - always there, also with one tab (Thunderbird hides it with one tab when mail.tabs.autoHide is on; the
 *   rule is in eumail-chrome.css);
 * - a round + after the last tab, as in every family strip: a new tab of the folder shown (newTab);
 * - A TAB DRAGGED OUT OF IT: the drag is eumail (Thunderbird's tabs live in its one main window, so the
 *   window is what goes, with that tab the one open). It is shown as the tab under the pointer and carries
 *   the family's drag words: let go on eubrowser's strip, eubrowser takes it itself. Let go over another
 *   family app's window, eushell says whose and eumail is offered there. Anywhere else: Thunderbird's own
 *   tear-off, as always (never for the first tab, which Thunderbird never moves). A Wayland drag let go over
 *   an X11 (Java) window may never end (no `dragend` until the next click), so while a tab is dragged
 *   eushell is asked whether the button is still down, as eubrowser does (EubrowserFamily.sys.mjs).
 */
export function attach(win) {
  if (win.closed || win.__euTabsDrag) return;
  const strip = win.document.getElementById("tabmail-tabs");
  const tabmail = win.document.getElementById("tabmail");
  if (!strip || !tabmail) return;
  win.__euTabsDrag = true;
  try { newTabButton(win, strip); } catch (e) { report("new tab button", e); }
  // any program's window as a tab of this strip (EumailWindows.sys.mjs, §22)
  try { windowsModule()?.attach(win); } catch (e) { report("windows in tabs", e); }
  let mine = null;
  const tabOf = (dt, target) => {
    let t = null; try { t = dt?.mozGetDataAt("application/x-moz-tabmail-tab", 0); } catch (e) {}
    const node = target?.nodeType === 1 ? target : target?.parentElement;
    return t?.localName === "tab" ? t : node?.closest?.("tab");
  };
  const go = (tab, host) => {
    try { if (tab) tabmail.switchToTab(tab); } catch (e) {}
    moveTo(host).catch(e => report("move", e));
  };
  // (taken already by a Mozilla program's own drop: nothing more to do)
  const taken = m => !tickets.has(m.ticket);
  strip.addEventListener("dragstart", e => {
    // (the press may land on the tab's text: a text node, not an element)
    const node = e.target?.nodeType === 1 ? e.target : e.target?.parentElement;
    const tab = node?.closest?.("tab") ?? e.originalTarget?.parentElement?.closest?.("tab");
    if (!tab) return;
    // a tab holding another program's window is that window's, not eumail's (EumailWindows takes its drag)
    if (windowsModule()?.holdingNode(tab)) return;
    const k = ticket(tab);
    // set first, so a tab Thunderbird does not drag itself (the first) is dragged all the same, as eumail
    try { e.dataTransfer.mozSetDataAt(DRAG_TYPE, dragText(k), 0); e.dataTransfer.effectAllowed = "move"; } catch (er) { report("drag data", er); }
    const m = mine = { done: false, tab, ticket: k };
    (async () => {
      await sleep(300);
      for (let i = 0; i < 600 && mine === m && !m.done; i++) {
        const u = await shellAsk({ op: "under" });
        if (!u || u.button !== false) { await sleep(120); continue; }
        await sleep(400);
        // over eubrowser its own drop takes it (a Wayland drop): only when that never came, by the pointer
        if (u.app === "eubrowser") await sleep(1200);
        if (m.done || mine !== m || taken(m) || !u.app || u.app === "eumail" || !APPS.has(u.app)) return;
        m.done = true;
        try { Cc["@mozilla.org/widget/dragservice;1"].getService(Ci.nsIDragService).getCurrentSession?.(win)?.endDragSession?.(true); } catch (er) {}
        go(tab, u.app);
        return;
      }
    })().catch(er => report("drag watch", er));
  }, true);
  // after Thunderbird's own dragstart (same element, registered later): the tab itself is what is seen
  // under the pointer, and the pointer may show where it can go (Thunderbird keeps it plain otherwise)
  strip.addEventListener("dragstart", e => {
    const m = mine, dt = e.dataTransfer;
    if (!m || !dt) return;
    try {
      const r = m.tab.getBoundingClientRect();
      dt.setDragImage(m.tab, Math.max(0, Math.round(e.clientX - r.left)), Math.max(0, Math.round(e.clientY - r.top)));
      dt.mozCursor = "auto";
    } catch (er) { report("drag image", er); }
  });
  strip.addEventListener("dragend", e => {
    const m = mine; mine = null;
    if (m?.done) { e.stopImmediatePropagation(); return; }
    if (m) m.done = true;
    const dt = e.dataTransfer;
    if (!dt || dt.dropEffect !== "none") return;
    const tab = tabOf(dt, e.target);
    if (!tab || windowsModule()?.holdingNode(tab)) return;
    const cancelled = dt.mozUserCancelled;
    // decided by where the pointer is, which only eushell knows: Thunderbird's own handling waits for that answer
    e.stopImmediatePropagation();
    shellAsk({ op: "under" }).then(async u => {
      if (m && taken(m)) return;
      if (u?.app && u.app !== "eumail" && APPS.has(u.app)) { if (u.app === "eubrowser") { await sleep(800); if (m && taken(m)) return; } go(tab, u.app); return; }
      // a drop another program took reaches eumail a moment after the drag ends: never torn off then
      await sleep(600);
      if (m && taken(m)) return;
      // anywhere else: Thunderbird's own tear-off (never after Escape, never the first tab)
      if (!cancelled && u?.app !== "eumail") try { const info = tabmail.tabInfo.find(i => i.tabNode === tab); if (info?.canClose && tabmail.tabInfo.length > 1) tabmail.replaceTabWithWindow(info); } catch (er) { report("tear off", er); }
    });
  }, true);
}

/** The family strip's round + after the last tab (docs/FAMILY_UI.md §16). Thunderbird has no new-tab button. */
function newTabButton(win, strip) {
  const doc = win.document;
  if (doc.getElementById("eumail-newtab-button")) return;
  const b = doc.createXULElement("toolbarbutton");
  b.id = "eumail-newtab-button";
  b.className = "toolbarbutton-1";
  b.setAttribute("tooltiptext", "New tab");
  b.setAttribute("aria-label", "New tab");
  b.addEventListener("command", () => { try { newTab(win); } catch (e) { report("new tab", e); } });
  strip.after(b);
  // the strip is no wider than its tabs, so the + follows the last tab; with more tabs than fit it is as
  // wide as the bar allows and scrolls, as before (Thunderbird lets it fill the bar; a cap, not a new
  // layout: each tab at its widest, the family's 120 px or Thunderbird's own max-width)
  const box = strip.querySelector("#tabmail-arrowscrollbox");
  const fit = () => {
    if (win.closed) return;
    let w = 4;
    for (const t of strip.allTabs || []) {
      const cs = win.getComputedStyle(t);
      const most = parseFloat(cs.maxWidth);
      w += (Number.isFinite(most) ? most : t.getBoundingClientRect().width) + (parseFloat(cs.marginInlineStart) || 0) + (parseFloat(cs.marginInlineEnd) || 0);
    }
    strip.style.maxWidth = Math.ceil(w) + "px";
  };
  if (box) new win.MutationObserver(() => win.requestAnimationFrame(fit)).observe(box, { childList: true });
  Services.prefs.addObserver("eumail.familyTabs", () => win.setTimeout(fit, 50));
  fit();
}

/**
 * A new tab, the Thunderbird way: a new folder tab of the folder shown now, opened in front (exactly what
 * Thunderbird's own "Open in New Tab" on a folder, or a middle click on it, opens: tabmail.openTab
 * "mail3PaneTab" with that folder). Over a mail's tab, that mail's folder; with nothing shown, the default
 * account's Inbox.
 */
export function newTab(win) {
  const tabmail = win.document.getElementById("tabmail");
  if (!tabmail) return;
  let folder = null;
  try { folder = tabmail.currentAbout3Pane?.gFolder || tabmail.currentAboutMessage?.gMessage?.folder || null; } catch (e) {}
  if (!folder) try { folder = tabmail.tabInfo.find(t => t.mode.name == "mail3PaneTab")?.chromeBrowser?.contentWindow?.gFolder || null; } catch (e) {}
  if (!folder) try {
    const { MailServices } = ChromeUtils.importESModule("resource:///modules/MailServices.sys.mjs");
    folder = MailServices.accounts.defaultAccount?.incomingServer?.rootFolder?.getFolderWithFlags(Ci.nsMsgFolderFlags.Inbox) || null;
  } catch (e) {}
  tabmail.openTab("mail3PaneTab", folder ? { folderURI: folder.URI, background: false } : { background: false });
}
