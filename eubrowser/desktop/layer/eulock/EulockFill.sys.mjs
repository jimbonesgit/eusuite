/* eubrowser × eusafe — filling logins from eusafe (docs/EUSAFE.md).
 *
 * Part of eubrowser's LAYER: loaded by eubrowser.cfg, laid beside the engine
 * by the launcher, never a change to Firefox itself. It does NOTHING unless
 * the person switched on "Fill logins from eusafe" (eubrowser options), which
 * sets eubrowser.eulock.fill — so with it off eubrowser is exactly Firefox,
 * but for one thing (2026-12-20): where eusafe is on this computer and was
 * never connected, eubrowser offers to connect it ("Connecting, in one go").
 *
 * The 1Password model: the browser asks, the unlocked eusafe answers. eusafe
 * desktop listens on a Unix socket only this user can reach
 * ($XDG_RUNTIME_DIR/eusafe/agent.sock); one JSON request, one JSON answer.
 * eubrowser pairs once (the person allows it in eusafe) and keeps the token
 * in its profile. Passwords travel only for the page being filled, only when
 * the person asked for them (a click, Ctrl+\), and are never stored here.
 *
 * What the person sees, when it's on:
 *   - an eusafe button in the toolbar, and Ctrl+\ — fill the page you're on;
 *   - a short list under a login box when it gets focus (eusafe's setting);
 *   - after signing in somewhere new, a bar: "Save … to eusafe?";
 *   - in a new-password box, a password eusafe suggests, adjusted right
 *     there (length, symbols; capitals and digits behind "More"). eusafe
 *     makes it, never this file, and HOLDS it the moment it is filled or
 *     copied, before the page gets it; the bar "Save it as a login?" comes
 *     right then. Off with "No password suggestions from eusafe"
 *     (eubrowser.eulock.suggest false) or eusafe's own switch.
 *
 *   - in an address or card field, after the person's own click or key
 *     there, the list offers eusafe's identities or cards by name (a card:
 *     its network and last four figures). Picking one fills, in that frame,
 *     the part of the form the person is in (the name; phone and email; the
 *     address; the card), where the fields are empty and can be seen; the
 *     list names what else the form asks for and one row fills that too. A
 *     card only on https, its security code after a yes in eusafe's window. After a form with a new address or card is sent, a bar: "Save
 *     this address / card in eusafe?". Off with "No cards or identities from
 *     eusafe" (eubrowser.eulock.forms false) or eusafe's own switch.
 *     See "Identities and cards" below and docs/EUSAFE.md §14.7.
 *
 *   - nothing at all of this: where the person switched on eusafe's
 *     known-breach check (in eusafe, off by default), this browser fetches
 *     for eusafe, which has no internet, the range answers that check needs
 *     and nothing else (EulockBreach.sys.mjs says exactly what, and what
 *     this browser learns by it). Off with "No known-breach check for
 *     eusafe" (eubrowser.eulock.breach false). docs/EUSAFE.md §14.9.
 *
 * And what the person stops seeing: while eusafe's filling is truly in use
 * here (the switch on AND this browser paired with an eusafe that lets it
 * fill), Firefox's own password manager stands down, because two of them at
 * one box conflict (Jim, 2026-12-14), and so do its own saving and filling
 * of addresses and cards while eusafe fills those. See "Firefox's own stands
 * down".
 */

import { setTimeout, clearTimeout, setInterval } from "resource://gre/modules/Timer.sys.mjs";
import { IDENTITY, CARD, digest } from "resource://eubrowser-eulock/EulockForms.sys.mjs";
import { start as startBreach } from "resource://eubrowser-eulock/EulockBreach.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  NetUtil: "resource://gre/modules/NetUtil.sys.mjs",
  // (EubrowserTabs' line to eushell)
  shell: "resource://eubrowser-tabs/EubrowserTabs.sys.mjs",
});

/** CustomizableUI as every browser window carries it (its module path moves between Firefox versions). */
function cui() {
  return Services.wm.getMostRecentWindow("navigator:browser")?.CustomizableUI;
}

const PREF_ON = "eubrowser.eulock.fill";
const PREF_TOKEN = "eubrowser.eulock.token";
const PREF_SUGGEST = "eubrowser.eulock.suggest";
const PREF_KEEP_OWN = "eubrowser.eulock.keepOwn";
const PREF_PAIRED = "eubrowser.eulock.paired";
const PREF_STOOD = "eubrowser.eulock.stoodDown";
const PREF_FORMS = "eubrowser.eulock.forms";
const PREF_FORMS_OK = "eubrowser.eulock.formsOk";
const PREF_SCOPE = "eubrowser.autofill.scope";   // the gentle filling's own choice of how much (layer/autofill); here only its "Only this field" (2) is read and set
const PREF_SEEN = "eubrowser.eulock.lastSeen";   // when eusafe last answered (seconds)
const PREF_OFFER = "eubrowser.eulock.offer";     // may eubrowser offer to connect to eusafe by itself ("Don't ask again" clears it for good)
const PREF_OFFERING = "eubrowser.eulock.offering"; // ours: it is offering in this run (the page side reads it: only then is it told of login boxes with the filling off)
const WIDGET = "eubrowser-eulock-button";
const HTML = "http://www.w3.org/1999/xhtml";

// ── Talking to eusafe ──────────────────────────────────────────────────────

export const Agent = {
  socketPath() {
    const runtime = Services.env.get("XDG_RUNTIME_DIR");
    const base = runtime || PathUtils.join(Services.dirsvc.get("Home", Ci.nsIFile).path, ".cache");
    return PathUtils.join(base, "eusafe", "agent.sock");
  },

  /**
   * One request → one answer. Never throws: an unreachable eusafe is { ok:false, error:"unreachable" }.
   *
   * WHO LISTENS IS LOOKED AT FIRST (2026-12-25, docs/EUSAFE.md §14.49). The socket's place is this account's own
   * folder: with eusafe not running, any program of the account could listen there in its stead and be handed the
   * pairing token with the first request, and a password with the first `save`. So before anything is sent, the
   * program that listens is asked of the kernel (SO_PEERCRED on a connection of our own, then /proc/<pid>/exe), and
   * where eusafe is installed as the package (`/opt/eusafe/bin/eusafe`, a place only an administrator writes) the
   * listener must RUN that file, by device and inode, in the same mounts as this browser (`listener`: a name alone can
   * be arranged; 2026-12-25, docs/EUSAFE.md §14.50): anything else is { ok:false, error:"stranger" } and NOTHING is sent, the token least
   * of all. Where eusafe is not installed there (a build of one's own under the home folder) no file vouches for
   * it, and it is asked as before. Not closed: a listener that changes between this look and the sending (the look
   * is made on a connection of its own: the engine's socket gives its number to no script).
   */
  async ask(request, timeoutMs = 10000) {
    const path = this.socketPath();
    const must = this.trusted();
    if (must) {
      const who = listener(path);
      if (who === null) { noteOpen(request, { ok: false, error: "unreachable" }); return Promise.resolve({ ok: false, error: "unreachable" }); }
      if (!must.includes(who.exe) || !who.named) {
        if (!this.strangerSaid) { this.strangerSaid = true; console.error("eusafe: the program answering at eusafe's place is not eusafe (" + who.exe + (who.here ? "" : ", in a sandbox of its own") + "). Nothing was sent to it."); }
        noteOpen(request, { ok: false, error: "stranger" });
        return Promise.resolve({ ok: false, error: "stranger" });
      }
    }
    const token = Services.prefs.getStringPref(PREF_TOKEN, "");
    const at = RAISES.has(request.op) ? await sayWhere() : null;
    if (at) request = Object.assign({ at }, request);
    // (it answered: started, and once quit it may be started again at once, [launch])
    return askSocket(path, Object.assign({ token, door: DOOR }, request), timeoutMs)
      .then(r => { if (r.error !== "unreachable" && r.error !== "timeout") this.launchedAt = 0; noteOpen(request, r); return r; });
  },

  /** The programs that may listen at eusafe's place; null: none can be named on this computer, and nothing is checked. */
  trusted() {
    // (a test's own stand-in, or a build of one's own, named by whoever starts eubrowser: "*" is "do not look".
    // Whoever sets eubrowser's environment decides everything it does, this included: nothing is given away here.)
    const own = Services.env.get("EULOCK_SELFTEST_AGENT");
    if (own) return own === "*" ? null : own.split(":");
    try {
      const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(PACKAGED);
      return f.exists() ? [PACKAGED] : null;
    } catch (e) { return null; }
  },

  /** Pair once; the person answers in eusafe (up to two minutes). */
  async pair() {
    const r = await this.ask({ op: "pair", name: "eubrowser" }, 150000);
    if (r.ok && r.token) Services.prefs.setStringPref(PREF_TOKEN, r.token);
    return r;
  },

  places() { return ["/opt/eusafe/bin/eusafe", PathUtils.join(Services.dirsvc.get("Home", Ci.nsIFile).path, ".local", "bin", "eusafe")]; },

  /** It was started from here a moment ago and has not answered yet. */
  starting() { return Date.now() - (this.launchedAt || 0) < LAUNCH_MS; },

  /** Whether eusafe's program is on this computer. */
  installed() {
    return this.places().some(path => {
      try { const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile); f.initWithPath(path); return f.exists(); } catch (e) { return false; }
    });
  },

  /**
   * Start eusafe if it isn't running (its installed launcher). "--fill": it was asked for from here, and goes out of the way once unlocked.
   * STARTED ONCE FOR ALL WHO ASK (2026-12-26): a second press, another window's list or a double click while it is on its
   * way starts no second one; on Jim's computer two ran side by side. (eusafe itself lets only one stay; an older one did not.)
   */
  launch() {
    if (this.starting()) return true;
    for (const path of this.places()) {
      try {
        const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
        f.initWithPath(path);
        if (!f.exists()) continue;
        sayWhere();
        const p = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess);
        p.init(f);
        p.run(false, ["--fill"], 1);
        this.launchedAt = Date.now();
        return true;
      } catch (e) {}
    }
    return false;
  },
};


// ── Where eusafe's panel drops down ─────────────────────────────────────────
//
// What eubrowser asks of eusafe comes up in eusafe's own small panel, and that drops down from where it was asked for
// (Jim, 2027-01-01: "drops down from there if clicked (from there, not tray)"): under the button, or at the login box
// whose list was pressed. On Wayland no program knows where its window stands, so eubrowser says the place INSIDE its
// window to eushell, which knows the window, and eusafe asks eushell for it. Elsewhere (X11) the place on the screen is
// real and goes with the request. A place, and nothing else: eusafe keeps it on a screen.

/** What may bring eusafe's panel up. */
const RAISES = new Set(["pair", "logins", "forms", "secret", "form", "save", "formSave", "passkeys", "passkeyGet", "passkeyCreate"]);
/** win → the place under a login box its list stands at; none: the button. */
const boxes = new WeakMap();
/** The button as it can be seen in [win] (the overflow's arrow where it is in there); null: it is not in the toolbar. */
function buttonIn(win) {
  const a = cui()?.getWidget(WIDGET)?.forWindow?.(win)?.anchor;
  return a?.getBoundingClientRect().width ? a : null;
}
/** Said to eushell; on X11 the place on the screen (in its pixels), for the request. */
async function sayWhere() {
  try {
    const win = Services.wm.getMostRecentWindow("navigator:browser"), box = win && boxes.get(win);
    if (!win) return null;
    const button = buttonIn(win), r = (button || win.document.getElementById("urlbar") || win.document.documentElement).getBoundingClientRect();
    const x = box ? box.x - win.mozInnerScreenX : button ? r.right : r.left, y = box ? box.y - win.mozInnerScreenY : r.bottom;
    const z = win.devicePixelRatio / (win.windowUtils?.screenPixelsPerCSSPixel || win.devicePixelRatio) || 1;
    const end = !box && !!button;
    await Promise.race([lazy.shell({ op: "from", x: Math.round(x * z), y: Math.round(y * z), end }), wait(300)]);
    if (Cc["@mozilla.org/gfx/info;1"].getService(Ci.nsIGfxInfo).windowProtocol === "wayland") return null;
    const d = win.devicePixelRatio;
    return { x: Math.round((win.mozInnerScreenX + x) * d), y: Math.round((win.mozInnerScreenY + y) * d), end };
  } catch (e) { return null; }
}

// ── Who listens on a Unix socket ───────────────────────────────────────────

const PACKAGED = "/opt/eusafe/bin/eusafe";
/** How long a started eusafe may take to answer before it is started again. */
const LAUNCH_MS = 20000;
/** This layer's door, and the oldest eusafe's it can work with (eusafe's own word is Bridge.DOOR; one that says none is from before the number: 0). */
export const DOOR = 1, NEEDS = 0;
/** One line where the fill would be, when the two cannot work together; "" where they can. */
export function mismatch(status) {
  if (!status?.ok) return "";
  if ((Number.isInteger(status.door) ? status.door : 0) < NEEDS) return "eusafe on this computer is older than eubrowser. Update eusafe, then fill again.";
  if (Number.isInteger(status.needs) && status.needs > DOOR) return "eusafe was updated while eubrowser was open. Close eubrowser and open it again to fill.";
  return "";
}
let libc = null;
function c() {
  if (libc) return libc;
  const { ctypes } = ChromeUtils.importESModule("resource://gre/modules/ctypes.sys.mjs");
  const lib = ctypes.open("libc.so.6");
  const abi = ctypes.default_abi, int = ctypes.int;
  libc = {
    ctypes,
    ucred: new ctypes.StructType("ucred", [{ pid: ctypes.int32_t }, { uid: ctypes.uint32_t }, { gid: ctypes.uint32_t }]),
    socket: lib.declare("socket", abi, int, int, int, int),
    connect: lib.declare("connect", abi, int, int, ctypes.voidptr_t, ctypes.uint32_t),
    getsockopt: lib.declare("getsockopt", abi, int, int, int, int, ctypes.voidptr_t, ctypes.uint32_t.ptr),
    readlink: lib.declare("readlink", abi, ctypes.ssize_t, ctypes.char.ptr, ctypes.char.ptr, ctypes.size_t),
    // (statx and not stat: its answer is laid out the same on every kind of processor)
    statx: lib.declare("statx", abi, int, int, ctypes.char.ptr, int, ctypes.unsigned_int, ctypes.voidptr_t),
    close: lib.declare("close", abi, int, int),
  };
  return libc;
}

/** What the link [path] says; null: nothing, or it may not be read. */
function linkOf(path) {
  const l = c(), buf = l.ctypes.char.array(4096)();
  return Number(l.readlink(path, buf, 4095)) > 0 ? buf.readString() : null;
}

/**
 * Which file stands at [path]: "device:inode", links followed; null: none, or not to be looked at. For
 * /proc/<pid>/exe the kernel goes straight to the file the process was started from, and does not walk the link's
 * text; any other path is walked in THIS browser's own mounts.
 */
function fileOf(path) {
  const l = c(), buf = l.ctypes.uint8_t.array(256)();
  if (l.statx(-100 /* AT_FDCWD */, path, 0, 0x100 /* STATX_INO */, buf.address()) !== 0) return null;
  const v = new DataView(new Uint8Array(buf).buffer);
  return v.getUint32(136, true) + "," + v.getUint32(140, true) + ":" + v.getBigUint64(32, true);
}

/**
 * The program listening at [path], as the kernel names it: { pid, uid, exe, here, same, named }; null where nothing listens
 * or it cannot be told (which is never read as "eusafe"). A connection of its own, closed at once with nothing sent.
 *
 * [exe] IS A NAME AND NO MORE: a program of the account can make mounts of its own, bind itself over eusafe's file in
 * there, and be read as "/opt/eusafe/bin/eusafe". So (2026-12-25, eusafe's seventh read; the same three questions as
 * the family's FamilyProgram.kt asks) [here]: it lives in the same mount and user namespace as this browser, by the
 * kernel's numbers; [same]: the file at [exe]'s place, as this browser finds it, is the one it runs; [named]: both.
 */
export function listener(path) {
  try {
    const l = c(), ctypes = l.ctypes;
    const bytes = new TextEncoder().encode(path);
    if (bytes.length > 107) return null;
    // AF_UNIX, SOCK_STREAM | SOCK_NONBLOCK | SOCK_CLOEXEC (a listener that takes no one is not waited for)
    const fd = l.socket(1, 1 | 0o4000 | 0o2000000, 0);
    if (fd < 0) return null;
    try {
      const addr = ctypes.uint8_t.array(110)();
      addr[0] = 1;
      for (let i = 0; i < bytes.length; i++) addr[2 + i] = bytes[i];
      if (l.connect(fd, addr.address(), 110) !== 0) return null;
      const cred = new l.ucred(), len = new ctypes.uint32_t(l.ucred.size);
      if (l.getsockopt(fd, 1 /* SOL_SOCKET */, 17 /* SO_PEERCRED */, cred.address(), len.address()) !== 0 || cred.pid <= 0) return null;
      const of = "/proc/" + cred.pid, exe = linkOf(of + "/exe");
      if (!exe) return null;
      const file = fileOf(of + "/exe");
      // (where it lives is read last: a program that left these namespaces cannot come back into them)
      const here = ["mnt", "user"].every(ns => { const mine = linkOf("/proc/self/ns/" + ns); return !!mine && mine === linkOf(of + "/ns/" + ns); });
      const same = !!file && file === fileOf(exe);
      return { pid: cred.pid, uid: cred.uid, exe, here, same, named: here && same };
    } finally { l.close(fd); }
  } catch (e) { return null; }
}

// ── One JSON line to a Unix socket, one JSON line back ─────────────────────

/** eusafe's agent and eusync's family socket alike. Never throws: unreachable is { ok:false, error:"unreachable" }. */
function askSocket(path, request, timeoutMs) {
  return new Promise(resolve => {
    let done = false;
    const finish = answer => { if (!done) { done = true; resolve(answer); } };
    try {
      const file = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
      file.initWithPath(path);
      if (!file.exists()) return finish({ ok: false, error: "unreachable" });
      const sts = Cc["@mozilla.org/network/socket-transport-service;1"].getService(Ci.nsISocketTransportService);
      const transport = sts.createUnixDomainTransport(file);
      const body = Cc["@mozilla.org/io/string-input-stream;1"].createInstance(Ci.nsIStringInputStream);
      body.setUTF8Data(JSON.stringify(request) + "\n");
      const out = transport.openOutputStream(0, 0, 0);
      lazy.NetUtil.asyncCopy(body, out, () => {});
      const input = transport.openInputStream(0, 0, 0);
      const pump = Cc["@mozilla.org/network/input-stream-pump;1"].createInstance(Ci.nsIInputStreamPump);
      pump.init(input, 0, 0, true);
      const chunks = [];
      pump.asyncRead({
        onStartRequest() {},
        onDataAvailable(_req, stream, _offset, count) {
          chunks.push(lazy.NetUtil.readInputStreamToString(stream, count, { charset: "UTF-8" }));
        },
        onStopRequest() {
          try { finish(JSON.parse(chunks.join("").trim())); } catch (e) { finish({ ok: false, error: "unreachable" }); }
        },
      });
      setTimeout(() => { try { transport.close(Cr.NS_BINDING_ABORTED); } catch (e) {} finish({ ok: false, error: "timeout" }); }, timeoutMs);
    } catch (e) {
      finish({ ok: false, error: "unreachable" });
    }
  });
}

// ── A one-time code from the phone (eusync's Nearby, docs/DEVICE_LINK.md L3) ──
//
// eumessages on the phone offers a code that just arrived; eusync on this
// computer keeps it a few minutes and answers its family socket's `linkCode`.
// The only opt-in is eusync's "One-time codes" switch (on at both ends): with
// it off, or no fresh code, nothing here shows.

export const Nearby = {
  socketPath() {
    const runtime = Services.env.get("XDG_RUNTIME_DIR");
    const base = runtime || PathUtils.join(PathUtils.tempDir || "/tmp", "eu-" + (Services.env.get("USER") || ""));
    return PathUtils.join(base, "eu", "eusync.sock");
  },
  ask(request, timeoutMs = 4000) { return askSocket(this.socketPath(), request, timeoutMs); },
  async code() {
    const r = await this.ask({ op: "linkCode" }, 1000);
    return r && r.ok && typeof r.code === "string" && /^[0-9A-Za-z-]{3,12}$/.test(r.code) ? r : null;
  },
};

/** Under a one-time code box: the phone's code as one row that fills it. True when shown. */
async function offerPhoneCode(win, actor, screen) {
  const current = begin(win);
  const r = await Nearby.code();
  if (!r || !current()) return false;
  const panel = panelFor(win);
  const doc = win.document;
  const b = el(doc, "button", "eulock-row");
  b.append(el(doc, "span", "eulock-name", "Code from your phone: " + r.code), el(doc, "span", "eulock-user", r.from || ""));
  b.onclick = async () => {
    try { await actor.sendQuery("EulockFill:Code", { code: r.code }); } catch (e) { console.error("eubrowser: code fill failed", e); }
    panel.hidePopup();
  };
  panel.firstChild.replaceChildren(b);
  arm(win);
  if (panel.state !== "open" && panel.state !== "showing") panel.openPopupAtScreen(screen.x, screen.y, false);
  return true;
}

// ── Firefox's own stands down ──────────────────────────────────────────────
//
// Jim, 2026-12-14: "when eusafe is being used, we dont need eubrowsers own
// password manager … they conflict". So while eusafe's filling is in use here
// (the switch on, and eusafe last said this browser is paired and may fill),
// Firefox's own login features are switched off: offering to save, filling
// and listing saved logins, its own password suggestion, the Relay offer in
// a login box. And while eusafe fills identities and cards here (the same
// conditions, eusafe's own switch for it on, "No cards or identities from
// eusafe" not chosen), Firefox's own saving and filling of addresses and
// cards (2026-12-15; Jim: "saving identities and stuff, they conflict").
//
// Reversible and honest: what each setting was is written down first
// (eubrowser.eulock.stoodDown, ours), and exactly that is put back when the
// filling is switched off, the browser is no longer paired, or the person
// chooses "Keep eubrowser's own password saving too". A setting the person
// changes themselves meanwhile is theirs: it is not set again, and not
// "restored" over. Nothing is touched for a person who does not use eusafe.
// Passwords, addresses and cards Firefox already saved are not touched at all
// (about:logins; Settings › Autofill).
//
// And when eusafe is GONE (uninstalled, or not answering for a long while)
// Firefox's own comes back by itself: seven days after eusafe last answered
// where its program is no longer on this computer, thirty where it is. The
// day eusafe answers again it stands down again (docs/EUSAFE.md §14.13).

const OWN = [
  ["signon.rememberSignons", false],
  ["signon.autofillForms", false],
  ["signon.generation.enabled", false],
  ["signon.firefoxRelay.feature", "disabled"],
];
// Checked in Firefox 161.0.1 (greprefs.js): with these two off Firefox neither recognises, fills nor offers to
// save an address or a card ("…addresses.capture.enabled" is only read while the first is on).
const OWN_FORMS = [
  ["extensions.formautofill.addresses.enabled", false],
  ["extensions.formautofill.creditCards.enabled", false],
];

function prefGet(name) {
  const p = Services.prefs;
  switch (p.getPrefType(name)) {
    case p.PREF_BOOL: return p.getBoolPref(name);
    case p.PREF_STRING: return p.getStringPref(name);
    case p.PREF_INT: return p.getIntPref(name);
  }
  return undefined;
}
function prefSet(name, value) {
  if (typeof value === "boolean") Services.prefs.setBoolPref(name, value);
  else if (typeof value === "number") Services.prefs.setIntPref(name, value);
  else Services.prefs.setStringPref(name, String(value));
}

/** Whether eusafe fills identities and cards here: the filling on, this switch not turned off, and eusafe last said it does. */
function formsOn() {
  return isOn() && Services.prefs.getBoolPref(PREF_FORMS, true);
}

const DAY = 86400;
/** eusafe has not answered for so long that it is taken to be gone. Counted from the first time this is asked where it was never noted. */
function eusafeGone() {
  const p = Services.prefs, now = Math.floor(Date.now() / 1000);
  const last = Number(p.getStringPref(PREF_SEEN, "0"));
  if (!(last > 0) || last > now) { p.setStringPref(PREF_SEEN, String(now)); return false; }
  if (now - last < 7 * DAY) return false;
  return now - last > 30 * DAY || !Agent.installed();
}

/**
 * Bring Firefox's own settings in line with whether eusafe's filling is in use. Cheap; called on every change.
 * Each setting stands down and comes back by itself: the logins' with the filling, the addresses' and cards' with
 * the filling of those. What is written down (PREF_STOOD) is one entry per setting that is standing down now.
 */
export function standDown() {
  const p = Services.prefs;
  const inUse = isOn() && p.getBoolPref(PREF_PAIRED, false) && !!p.getStringPref(PREF_TOKEN, "") && !p.getBoolPref(PREF_KEEP_OWN, false) && !eusafeGone();
  const want = new Map(inUse ? [...OWN, ...(formsOn() && p.getBoolPref(PREF_FORMS_OK, false) ? OWN_FORMS : [])] : []);
  let stood = null;
  try { stood = JSON.parse(p.getStringPref(PREF_STOOD, "") || "null"); } catch (e) {}
  if (!stood || typeof stood !== "object") stood = {};
  let changed = false;
  for (const [name, off] of want) {
    if (stood[name] || prefGet(name) === undefined) continue;          // standing down already; or an engine without it
    // had: the person's own value before (null: none, the default stood); set: what was put in its place
    stood[name] = { had: p.prefHasUserValue(name) ? prefGet(name) : null, set: off };
    prefSet(name, off);
    changed = true;
  }
  for (const [name, w] of Object.entries(stood)) {
    if (want.has(name)) continue;
    delete stood[name];
    changed = true;
    if (![...OWN, ...OWN_FORMS].some(o => o[0] === name) || !w || prefGet(name) !== w.set) continue;   // changed since by the person: theirs
    if (w.had === null || w.had === undefined) p.clearUserPref(name); else prefSet(name, w.had);
  }
  if (!changed) return;
  if (Object.keys(stood).length) p.setStringPref(PREF_STOOD, JSON.stringify(stood)); else p.clearUserPref(PREF_STOOD);
}

/** What eusafe says of this browser, kept (an eusafe that isn't running says nothing, and nothing changes). */
function noteStatus(status) {
  if (status && status.ok) {
    const now = Math.floor(Date.now() / 1000);
    if (Math.abs(now - Number(Services.prefs.getStringPref(PREF_SEEN, "0"))) > 3600) Services.prefs.setStringPref(PREF_SEEN, String(now));
    if (Number.isInteger(status.clipSeconds) && status.clipSeconds >= 5 && status.clipSeconds <= 3600) clipSeconds = status.clipSeconds;
    const paired = !!(status.enabled && status.paired);
    if (Services.prefs.getBoolPref(PREF_PAIRED, false) !== paired) Services.prefs.setBoolPref(PREF_PAIRED, paired);
    // (an eusafe from before identities and cards says nothing of them: Firefox's own stay)
    const forms = paired && status.forms === true;
    if (Services.prefs.getBoolPref(PREF_FORMS_OK, false) !== forms) Services.prefs.setBoolPref(PREF_FORMS_OK, forms);
  }
  standDown();
}

/** Ask eusafe now (only with the filling on: with it off eusafe is never asked anything). */
export async function refreshStatus() {
  if (isOn()) noteStatus(await Agent.ask({ op: "status" }, 3000));
  else standDown();
}

// ── Setting it up ─────────────────────────────────────────────────────────

let started = false;

/** Called once by eubrowser.cfg, which has already mapped resource://eubrowser-eulock/ to this folder. */
export function init() {
  if (started) return;
  started = true;

  ChromeUtils.registerWindowActor("EulockFill", {
    parent: { esModuleURI: "resource://eubrowser-eulock/EulockFillParent.sys.mjs" },
    child: {
      esModuleURI: "resource://eubrowser-eulock/EulockFillChild.sys.mjs",
      events: {
        focusin: {},
        // the person's own press or key, seen before the focus it moves: one list for one press (EulockFillChild)
        mousedown: { capture: true },
        keydown: { capture: true },
        input: { createActor: false },
        change: { createActor: false },
        DOMFormBeforeSubmit: {},
        pagehide: { createActor: false },
      },
    },
    matches: ["http://*/*", "https://*/*"],
    allFrames: true,
    // Required to run in web page processes. It means: treat everything the
    // page side says as untrusted — and this file does. The address used to
    // match, fill and save is always the one the browser itself knows
    // (actor.manager.documentURI), never one a page process reports.
    safeForUntrustedWebProcess: true,
  });

  // PASSKEYS (docs/EUSAFE.md §14.10): our function in front of navigator.credentials.create/get, in the page, before its
  // scripts run; the engine's own is behind it and takes everything eusafe is not to answer. The engine is not touched.
  ChromeUtils.registerWindowActor("EulockPasskey", {
    parent: { esModuleURI: "resource://eubrowser-eulock/EulockPasskeyParent.sys.mjs" },
    child: {
      esModuleURI: "resource://eubrowser-eulock/EulockPasskeyChild.sys.mjs",
      events: { DOMDocElementInserted: { capture: true } },
    },
    matches: ["https://*/*", "http://localhost/*"],
    allFrames: true,
    safeForUntrustedWebProcess: true,   // everything the page side says is untrusted: EulockPasskey.sys.mjs takes where the page is from the browser
  });

  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { console.error("eusafe: window setup failed", e); } }, "browser-delayed-startup-finished");
  Services.prefs.addObserver(PREF_ON, () => { applyOnOff(); refreshStatus(); });
  Services.prefs.addObserver(PREF_TOKEN, () => refreshStatus());
  Services.prefs.addObserver(PREF_KEEP_OWN, () => standDown());
  Services.prefs.addObserver(PREF_FORMS, () => standDown());
  Services.obs.addObserver(() => clearCopied(), "quit-application-granted");
  setInterval(() => { if (Services.focus.activeWindow?.gBrowser) look(); }, 2000);
  let asked = false;
  Services.obs.addObserver(() => {
    if (asked) return;
    asked = true;
    refreshStatus();
    // eusafe's known-breach check: asked for work only with the filling on and this browser one eusafe allowed
    startBreach((request, ms) => Agent.ask(request, ms), () => isOn() && !!Services.prefs.getStringPref(PREF_TOKEN, "") && Services.prefs.getBoolPref(PREF_PAIRED, false));
  }, "browser-delayed-startup-finished");
}

function isOn() { return Services.prefs.getBoolPref(PREF_ON, false); }

// ── Connecting, in one go (Jim, 2026-12-20: "1password was nice and easy, we want to match that smoothness") ──
//
// Until then it took a switch in eusafe, a switch in eubrowser's options, a restart, and "Connect" behind a
// toolbar button; with any one of them missing a login box simply stayed silent. Now eubrowser OFFERS, where it is
// wanted, and one yes in eusafe's own window does all of it, at once and with no restart:
//   - under a login box the person clicked into, where eusafe is on this computer and was never connected;
//   - as a bar, when the person has switched the filling on in eusafe and then comes to eubrowser.
// "Not now" is until the next start, "Don't ask again" for good. What gives the right to anything is still only
// eusafe's own question (docs/EUSAFE.md §14.15); nothing here can answer it.

/** win-independent: said "Not now" in this run. */
let later = false;

/** Whether eubrowser may offer: eusafe is here, nothing was ever connected, the person has not declined. Not in eumessages' unseen instance. */
function mayOffer() {
  const p = Services.prefs;
  return !later && !isOn() && !p.getStringPref(PREF_TOKEN, "") && p.getBoolPref(PREF_OFFER, true) && !!Services.env.get("EUBROWSER_LAUNCHER") && Agent.installed();
}
/** The filling is on here and was connected, but eusafe does not know this browser just now; the person has not put the offer away. */
function lostByItself() {
  const p = Services.prefs;
  return !later && isOn() && !!p.getStringPref(PREF_TOKEN, "") && !p.getBoolPref(PREF_PAIRED, false) && p.getBoolPref(PREF_OFFER, true) && !!Services.env.get("EUBROWSER_LAUNCHER");
}
function noteOffer() {
  const yes = mayOffer();
  if (Services.prefs.getBoolPref(PREF_OFFERING, false) !== yes) Services.prefs.setBoolPref(PREF_OFFERING, yes);
  return yes;
}
function notNow() { later = true; noteOffer(); }
function neverAgain() { Services.prefs.setBoolPref(PREF_OFFER, false); noteOffer(); }

const wait = ms => new Promise(res => setTimeout(res, ms));
/** Ask eusafe's status until [good] likes it, at most [ms]; the last answer. */
async function statusUntil(good, ms, still = () => true) {
  const end = Date.now() + ms;
  let s;
  do {
    s = await Agent.ask({ op: "status" }, 3000);
    if (good(s) || !still()) return s;
    await wait(150);   // (this computer's own socket: a look costs a millisecond or two, and the login should stand there as eusafe opens)
  } while (Date.now() < end);
  return s;
}

let connecting = false;
/**
 * The person said yes here: start eusafe if need be, have it ask in its own window, and switch the filling on when it
 * says yes. Returns { ok } or { ok: false, why } in words.
 */
async function connect() {
  if (connecting) return { ok: false, why: "eusafe is already asking, in its own window." };
  connecting = true;
  try {
    let s = await Agent.ask({ op: "status" }, 3000);
    if (!s.ok) {
      if (!Agent.launch()) return { ok: false, why: "eusafe isn't installed on this computer." };
      s = await statusUntil(x => x.ok, 60000);
      if (!s.ok) return { ok: false, why: "eusafe didn't start. Open it from your apps and try again." };
    }
    const r = await Agent.pair();
    if (!r.ok) {
      return { ok: false, why: r.error === "declined" ? "Not allowed in eusafe. Nothing was changed." :
        r.error === "busy" ? "eusafe is already asking you something in its window. Answer that first." :
        r.error === "locked" ? "eusafe is locked. Unlock it in its window, then try again." :
        r.error === "no-vault" ? "eusafe has no vault on this computer yet. Set it up in its window, then try again." :
        r.error === "stranger" ? "Another program, not eusafe, is answering at eusafe\u2019s place on this computer. Nothing was sent to it. Close it, start eusafe from your apps, then try again." :
        r.error === "sandboxed" ? "This eubrowser runs in a sandbox of its own (a Flatpak or a Snap). eusafe cannot tell there which program is asking, so it is not connected." :
        r.error === "replaced" ? "eubrowser was updated while it was running. Close it, start it again, then try again." :
        r.error === "read-only" ? "eusafe\u2019s vault can only be read just now, so it cannot note a new browser. eusafe\u2019s window says why. Nothing was changed." :
        r.error === "off" ? "This eusafe is an older one: switch on \u201cLet eubrowser fill and save logins\u201d in its Settings, then try again." : "eusafe didn't answer." };
    }
    Services.prefs.setBoolPref(PREF_ON, true);
    noteOffer();
    const now = await Agent.ask({ op: "status" }, 3000);
    noteStatus(now);
    return { ok: true, words: connectedWords(now) };
  } finally { connecting = false; }
}

/** What is true once it is connected, by eusafe's own switches as they stand: never "click a box" where no list comes (2026-12-26). */
export function connectedWords(status) {
  const box = status?.inline !== false, save = status?.offerSave !== false;
  return "eusafe is connected. " +
    (box ? "Click a login box to fill it" : "Press the eusafe button or Ctrl+\\ on a page to fill it (the list under a login box is switched off in eusafe's Settings)") +
    (save ? "; a new login is offered to eusafe when you sign in." : ". Offering to save new logins is switched off in eusafe's Settings.");
}

/** Still the same page in the same tab, in front: what was begun for it may be shown. */
function stillThere(win, actor) {
  try { return !win.closed && (!actor || (!!frameOrigin(actor) && actor.browsingContext.top === win.gBrowser.selectedBrowser.browsingContext)); } catch (e) { return false; }
}

/** Connect from a list or a bar, say how it went where the person is, and go on with the list that was wanted. */
async function connectHere(win, opts) {
  const doc = win.document, panel = panelFor(win);
  panel.firstChild.replaceChildren(el(doc, "p", "eulock-note", "Say yes in eusafe's window…"));
  const r = await connect();
  if (win.closed) return;
  if (r.ok && !isOn()) return;
  win.focus();
  if (r.ok && opts && stillThere(win, opts.actor)) { openMenu(win, Object.assign({}, opts, { field: opts.field || null })); return; }
  panel.hidePopup();
  ask(win.gNotificationBox, "eubrowser-eulock-connected", r.ok ? r.words : r.why,
    [{ label: "OK", callback: () => false }]).catch(() => {});
}

/** Under a login box the person clicked into, with nothing connected yet. */
function offerAtBox(win, opts) {
  const doc = win.document, panel = panelFor(win), box = panel.firstChild;
  begin(win);
  const rowOf = (text, act, note, does) => {
    const b = el(doc, "button", "eulock-row");
    b.append(el(doc, "span", "eulock-name", text));
    if (note) b.append(el(doc, "span", "eulock-user", note));
    b.setAttribute("data-act", act);
    b.onclick = does;
    return b;
  };
  box.replaceChildren(el(doc, "p", "eulock-title", "Fill your logins from eusafe?"),
    rowOf("Connect eusafe", "connect", "It asks you once, in its own window", () => connectHere(win, opts)),
    rowOf("Not now", "later", "", () => { notNow(); panel.hidePopup(); }),
    rowOf("Don't ask again", "never", "", () => { neverAgain(); panel.hidePopup(); }));
  arm(win);
  if (panel.state !== "open" && panel.state !== "showing") panel.openPopupAtScreen(opts.screen.x, opts.screen.y, false);
}

/**
 * The person came to this window. With the filling switched on in eusafe and nothing connected here, say so at once:
 * that switch was the yes to the idea. (eusafe is only asked whether it is there and switched on; it is never started.)
 */
let looked = 0;
async function onActivated(win) {
  // (connected once, and eusafe has let go of it by itself: the person did nothing, so it is said here and not only at a box)
  const again = lostByItself();
  if (!win.gBrowser || Date.now() - looked < 4000 || !(noteOffer() || again)) return;
  looked = Date.now();
  const s = await Agent.ask({ op: "status" }, 2000);
  if (again) noteStatus(s);
  if (!s.ok || s.paired || win.closed || !(again ? s.asks && lostByItself() : s.enabled && mayOffer())) return;
  const id = "eubrowser-eulock-offer";
  if (win.gNotificationBox.getNotificationWithValue(id)) return;
  ask(win.gNotificationBox, id, again ? "eusafe no longer fills your logins here: it switched that off itself, because its settings were from before an update or changed from outside. Connect it again?"
    : "eusafe is ready to fill your logins in eubrowser.", [
    { label: "Connect", callback: () => { connectHere(win, null); return false; } },
    { label: "Not now", callback: () => { notNow(); return false; } },
    { label: "Don't ask again", callback: () => { neverAgain(); return false; } },
  ]).catch(() => {});
}

/**
 * eusafe is being unlocked in its own window, which has the keyboard: any list here closed as it came. Wait for it
 * wherever the focus is (two minutes), then come forward with the list that was wanted.
 * (Until 2026-12-20 this stopped as soon as the list closed, which was always: nothing came after an unlock.)
 */
// (THE LATEST THAT WAS WANTED, 2026-12-26: asked for once, put away, and asked for again on another page, the first one's page
// was still what was waited for, and after the unlock nothing came up on the page the person was at)
const waiting = new WeakMap();
async function goOnOnceOpen(win, opts, then = () => openMenu(win, opts)) {
  const mine = {}, last = () => waiting.get(win) === mine;
  waiting.set(win, mine);
  // (eusafe's panel gone, the focus goes back to a box of the page: that brings no list of its own in this one's place)
  listOf(win).quiet = win.gBrowser.selectedBrowser.innerWindowID;
  const s = await statusUntil(x => x.ok && x.locked === false, 120000, () => !win.closed && isOn() && last());
  if (!last()) return;
  waiting.delete(win);
  if (!s.ok || s.locked !== false || !stillThere(win, opts.actor)) return;
  win.focus();
  then(s);
}

/**
 * THE BUTTON (OR CTRL+\) WHILE EUSAFE IS LOCKED OR NOT RUNNING BRINGS UP ITS UNLOCK AT ONCE, whatever page is in front
 * (Jim, 2026-12-30); what was pressed for goes on once it is open. True: it is on its way, and said.
 */
async function bringUp(win, opts, status, current, say) {
  const tab = win.gBrowser.selectedBrowser, url = tab.currentURI.spec, web = /^https?:/.test(url);
  const goOn = words => { say(words); goOnOnceOpen(win, opts, () => { if (web && win.gBrowser.selectedBrowser === tab) openMenu(win, opts); }); return true; };
  const after = web ? " The logins for " + (hostOf(url) || "this page") + " come up here once it is unlocked." : "";
  if (status.error === "unreachable") return Agent.installed() && Agent.launch() && goOn("eusafe is opening." + after);
  if (!status.ok || !status.enabled || !status.paired || !status.locked || mismatch(status)) return false;
  const r = await Agent.ask({ op: "logins", url: web ? url : "" });
  if (!current()) return true;
  // ("resting": eusafe was asked for its unlock box several times and it was not used, so it brings none up for a while)
  return !!r.locked && goOn(r.resting ? "eusafe is locked. Unlock it from its icon in the tray." + after : "eusafe is locked: unlock it in its panel." + after);
}

/** ↓ in a login box with its list open goes into the list, ↑ ↓ walk it, Enter picks, Esc closes: never a key the page sees. */
function onKeys(win, e) {
  if (!["ArrowDown", "ArrowUp", "Escape"].includes(e.key) || e.ctrlKey || e.altKey || e.metaKey || e.shiftKey) return;
  const panel = win.document.getElementById("eubrowser-eulock-panel");
  if (panel?.state !== "open") return;
  const inside = panel.contains(win.document.activeElement);
  if (e.key === "Escape") { if (inside) return; panel.hidePopup(); e.preventDefault(); e.stopPropagation(); return; }
  const at = win.document.activeElement;
  if (inside && at.localName === "input" && at.type !== "text" && at.type !== "search") return;   // a slider's own keys
  const rows = [...panel.querySelectorAll("button.eulock-row, input.eulock-search")].filter(b => b.getClientRects().length);
  if (!rows.length || (!inside && e.key === "ArrowUp")) return;
  const i = inside ? rows.indexOf(at) : -1;
  const next = rows[Math.max(0, Math.min(rows.length - 1, i + (e.key === "ArrowDown" ? 1 : -1)))];
  next.focus({ focusVisible: true });
  e.preventDefault();
  e.stopPropagation();
}

// ── The button's picture: locked or unlocked ──────────────────────────────
//
// Jim, 2026-12-30: "i dont see any image. if possible to have that button show the locked/unlocked like tray". The two
// pictures ARE the tray's (eusafe-desktop SafeTray.picture, written out as shapes; SafeTrayTest holds them to it). What
// is shown is what eusafe last answered: "unlocked" only once it said so to this browser, which it allowed; not
// running, not connected or not known is the mark as it is. Nothing new is asked of eusafe for it: the same "status",
// every two seconds while a window of eubrowser's is in front (so it follows a lock or an unlock made elsewhere, as the
// tray's does), as one comes to the front and as the pointer comes to the button.

/** true: unlocked; false: locked; null: not known. */
let openNow = null;
function noteOpen(request, r) {
  const was = openNow;
  if (r.error === "unreachable" || r.error === "stranger") openNow = null;
  else if (request.op === "status" && r.ok) openNow = r.enabled && r.paired ? r.locked === false : null;
  else if (r.ok && r.locked === true) openNow = false;
  if (openNow !== was) for (const win of Services.wm.getEnumerator("navigator:browser")) paint(win.document.getElementById(WIDGET));
}
function paint(node) {
  if (!node) return;
  node.setAttribute("eusafe", openNow === true ? "unlocked" : "locked");
  node.setAttribute("tooltiptext", (openNow === null ? "" : openNow ? "eusafe: unlocked. " : "eusafe: locked. ") + "Fill a login from eusafe (Ctrl+\\)");
}
/** Ask how eusafe stands, for the picture alone: only an eusafe that was connected here. */
function look() { if (isOn() && Services.prefs.getStringPref(PREF_TOKEN, "")) Agent.ask({ op: "status" }, 3000); }

function applyOnOff() {
  const on = isOn();
  const CUI = cui();
  if (!CUI) return;
  // getWidget answers for any id; only PROVIDER_API means we created it.
  const exists = CUI.getWidget(WIDGET)?.provider === CUI.PROVIDER_API;
  if (on && !exists) {
    CUI.createWidget({
      id: WIDGET,
      label: "eusafe",
      tooltiptext: "Fill a login from eusafe (Ctrl+\\)",
      defaultArea: CUI.AREA_NAVBAR,
      onCreated: node => { paint(node); node.addEventListener("mouseenter", look); },
      overflows: false,      // (always to be seen, however narrow the window)
      onCommand: e => openMenu(e.target.documentGlobal || e.target.ownerGlobal, {}),
    });
  } else if (!on && exists) {
    CUI.destroyWidget(WIDGET);
  }
  for (const win of Services.wm.getEnumerator("navigator:browser")) setKey(win, on);
}

function onWindow(win) {
  if (!win.gBrowser) return;
  const style = win.document.createProcessingInstruction("xml-stylesheet",
    'href="data:text/css,' + encodeURIComponent(STYLE) + '" type="text/css"');
  win.document.insertBefore(style, win.document.documentElement);
  applyOnOff();
  win.addEventListener("keydown", e => { try { onKeys(win, e); } catch (err) { console.error("eusafe: key", err); } }, true);
  win.addEventListener("activate", () => { look(); onActivated(win).catch(() => {}); });
  noteOffer();
}

function setKey(win, on) {
  const doc = win.document;
  let key = doc.getElementById("eubrowser-eulock-key");
  if (on && !key) {
    const set = doc.getElementById("mainKeyset");
    if (!set) return;
    key = doc.createXULElement("key");
    key.id = "eubrowser-eulock-key";
    key.setAttribute("key", "\\");
    key.setAttribute("modifiers", "accel");
    key.addEventListener("command", () => openMenu(win, {}));
    set.appendChild(key);
    // A keyset only notices new keys when it is re-inserted.
    set.parentNode.insertBefore(set, set.nextSibling);
  } else if (!on && key) {
    key.remove();
  }
}

// ── The menu ───────────────────────────────────────────────────────────────

function panelFor(win) {
  const doc = win.document;
  let panel = doc.getElementById("eubrowser-eulock-panel");
  if (!panel) {
    panel = doc.createXULElement("panel");
    panel.id = "eubrowser-eulock-panel";
    panel.setAttribute("type", "arrow");
    panel.setAttribute("noautofocus", "true");
    panel.setAttribute("level", "parent");
    const box = doc.createElementNS(HTML, "div");
    box.className = "eulock-box";
    panel.appendChild(box);
    panel.addEventListener("popuphidden", e => { if (e.target === panel) boxes.delete(win); });
    // A LIST TAKES NO CLICK FOR THE FIRST HALF SECOND after it came or changed under the pointer (arm(), below),
    // whatever row it is: a click meant for what was there before picks nothing (docs/EUSAFE.md §14.13).
    let down = 0;
    box.addEventListener("mousedown", () => { down = Date.now(); }, true);
    box.addEventListener("click", e => {
      const at = armedAt.get(win) || 0;
      if (Date.now() >= at && (e.detail === 0 || down >= at)) return;
      if (e.target.localName === "input") return;      // (the search box and the sliders only change what is shown)
      e.stopImmediatePropagation();
      e.preventDefault();
    }, true);
    (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(panel);
  }
  // (whoever takes the panel gets it at its ordinary size; the list under a login box makes it small, openMenu)
  panel.firstChild.classList.remove("eulock-small");
  return panel;
}

function el(doc, tag, cls, text) {
  const e = doc.createElementNS(HTML, tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}

/** A press not answered by eusafe in this time gets a word of eubrowser's own. */
const SLOW_MS = 60;
/** win → when its list takes clicks. */
const armedAt = new WeakMap();
function arm(win) { armedAt.set(win, Date.now() + ARM_MS); }

/**
 * win → { turn, key, quiet }. [turn]: counts every list that is begun, so that an answer of eusafe's that comes
 * after another list was begun draws nothing. [key]: the box the open list was made for (null: asked for by
 * hand). [quiet]: the focus moved to another box by no press of the person's while a list was open: nothing
 * comes up by itself on that page (its number is kept here) until they press again.
 */
const lists = new WeakMap();
function listOf(win) { if (!lists.has(win)) lists.set(win, { turn: 0, key: null, quiet: null }); return lists.get(win); }
/** Begin a list: the function that says whether it is still the one wanted. */
function begin(win) { const l = listOf(win), mine = ++l.turn; return () => l.turn === mine; }

/**
 * Open the menu for the selected tab, at the toolbar button, or at
 * [opts.screen] = {x,y} under a login box, [opts.actor] = the frame whose box
 * it is (else the frame with login boxes is found). [opts.force]: pressed for.
 */
export async function openMenu(win, opts) {
  if (!isOn()) return;
  const panel = panelFor(win);
  const box = panel.firstChild;
  const doc = win.document;
  const current = begin(win);
  if (!opts.screen) listOf(win).key = null;
  box.classList.toggle("eulock-small", !!opts.screen);
  if (opts.screen) boxes.set(win, opts.screen); else boxes.delete(win);
  let slow = 0;
  const render = (...nodes) => { clearTimeout(slow); box.replaceChildren(...nodes); arm(win); };
  const show = () => {
    if (panel.state === "open" || panel.state === "showing") return;
    arm(win);
    if (opts.screen) panel.openPopupAtScreen(opts.screen.x, opts.screen.y, false);
    else if (buttonIn(win)) panel.openPopup(buttonIn(win), "bottomright topright");
    else panel.openPopup(doc.getElementById("urlbar") || doc.documentElement, "bottomleft topleft");
  };
  // a press is answered at once, however long eusafe takes
  if (!opts.screen || opts.force) slow = setTimeout(() => { if (current()) { render(el(doc, "p", "eulock-note", "Asking eusafe…")); show(); } }, SLOW_MS);

  // asked for by hand, eusafe locked or not running: its unlock first, whatever the page
  if (!opts.screen && !opts.actor) {
    const s = await Agent.ask({ op: "status" }, 3000);
    noteStatus(s);
    if (!current() || await bringUp(win, opts, s, current, words => { render(el(doc, "p", "eulock-note", words)); show(); })) return;
  }
  // asked for by hand with an address or card field in focus: the identities or cards, where there is something to say
  if (!opts.screen && !opts.actor && formsOn()) {
    const f = await findFormFrame(win);
    if (!current()) return;
    if (f && (await openForms(win, { screen: f.screen, actor: f.actor, form: f.form, byHand: true }))) return;
  }
  const actor = opts.actor || (await findLoginFrame(win));
  const url = actor ? actor.manager.documentURI?.spec : win.gBrowser.currentURI.spec;
  if (!/^https?:/.test(url || "")) { if (!opts.screen) { render(el(doc, "p", "eulock-note", "Nothing to fill on this page.")); show(); } return; }
  const host = hostOf(url);

  const status = await Agent.ask({ op: "status" }, 3000);
  noteStatus(status);
  if (!current()) return;
  if (status.error === "unreachable" || status.error === "timeout") {
    // Under a box only where eusafe is in use here (connected, and on this computer): one quiet line, as when it is locked.
    const inUse = Services.prefs.getBoolPref(PREF_PAIRED, false) && Agent.installed();
    if (opts.screen && !inUse) return;
    if (!Agent.installed()) { render(el(doc, "p", "eulock-note", "eusafe isn't running on this computer.")); return show(); }
    // ON ITS WAY, AND SAID (2026-12-27): the press closed this list, the login box had the keyboard again, and the list came back as it had
    // been, offering to open eusafe, for as long as eusafe took to come up. It read as "nothing happened", and people pressed again.
    const coming = () => render(el(doc, "p", "eulock-note", "eusafe is opening. The logins for " + (host || "this page") + " come up here once it is unlocked."));
    if (Agent.starting()) { coming(); show(); goOnOnceOpen(win, Object.assign({}, opts, { actor })); return; }
    const open = el(doc, "button", "eulock-row", opts.screen ? "Open eusafe to fill" : "Open eusafe");
    open.setAttribute("data-act", "open");
    open.onclick = () => { if (!Agent.launch()) { panel.hidePopup(); return; } coming(); goOnOnceOpen(win, Object.assign({}, opts, { actor })); };
    render(...(opts.screen ? [] : [el(doc, "p", "eulock-note", status.error === "timeout" ? "eusafe does not answer." : "eusafe isn't running.")]), open);
    return show();
  }
  // (the two cannot work together: said where the fill would be, with what to do, never half a fill)
  const apart = mismatch(status);
  if (apart) { render(el(doc, "p", "eulock-note", apart)); return show(); }
  if (opts.screen && status.enabled && !status.inline) return;
  // Switched on here, but eusafe does not know this browser (it was never connected, or was taken off there), or its
  // own switch is off: one line connects, at the box too. It used to say nothing there at all.
  if (!status.enabled || !status.paired) {
    if (opts.screen && (later || !Services.prefs.getBoolPref(PREF_OFFER, true) || (!status.enabled && !status.asks && Services.prefs.getStringPref(PREF_TOKEN, "")))) return;   // switched off in eusafe by the person: not asked at every box ("asks": eusafe switched it off itself)
    if (opts.screen) return offerAtBox(win, Object.assign({}, opts, { actor }));
    const go = el(doc, "button", "eulock-row", "Connect eusafe");
    go.setAttribute("data-act", "connect");
    go.onclick = () => connectHere(win, Object.assign({}, opts, { actor }));
    render(el(doc, "p", "eulock-note", "eusafe asks you once, in its own window."), go);
    return show();
  }

  // Under a login box while locked: one quiet line, not eusafe leaping forward.
  if (opts.screen && status.locked && !opts.force) {
    const go = el(doc, "button", "eulock-row", "eusafe is locked. Unlock to fill");
    go.onclick = () => openMenu(win, Object.assign({}, opts, { force: true }));
    render(go);
    return show();
  }

  const r = await Agent.ask({ op: "logins", url });
  if (!current()) return;
  if (r.locked) {
    // ("resting": eusafe was asked for its unlock box several times and it was not used, so it brings none up for a while)
    render(el(doc, "p", "eulock-note", r.resting ? "eusafe is locked. Unlock it from its icon in the tray; the logins for " + (host || "this page") + " come up here then."
      : "Unlock eusafe to fill " + (host || "this page") + "…"));
    show();
    goOnOnceOpen(win, Object.assign({}, opts, { actor }));   // carries on by itself once the person has unlocked
    return;
  }
  if (!r.ok) { render(el(doc, "p", "eulock-note", "eusafe said: " + r.error)); return show(); }

  // A password box: what eusafe holds for this site that is not yet a login, and (in a new-password box, or when
  // asked for) a suggestion. Under a box that takes the password the person already has, the saved logins come first.
  let field = opts.field || null;
  if (!field && actor) {
    try {
      const f = await actor.sendQuery("EulockFill:Find");
      if (f?.password) field = { role: "password", fresh: !!f.fresh, rules: f.rules };
    } catch (e) { console.error("eusafe: couldn't look into a frame", e); }
  }
  let made = null;
  if (field?.role === "password") {
    const rules = cleanRules(field.rules);
    // With suggestions switched off (here or in eusafe) nothing new is made; what eusafe already holds for this
    // site is still shown, so it is never out of reach where it is needed.
    const can = suggestOn(status);
    let s = await Agent.ask({ op: "suggest", url });
    // nothing held here yet, and the box asks for a new password: the suggestion is there without asking
    if (can && s.ok && !s.locked && !s.held && field.fresh && opts.screen) s = await Agent.ask(Object.assign({ op: "suggest", url, make: true }, rules));
    // Asked for by hand on a page whose box takes the password the person has, with a login saved: nothing to add.
    // (A held password is always shown; "Suggest a password" where the box is new or the site has no login yet.)
    const wanted = !!s.held || !!s.candidate || (can && !opts.screen && (field.fresh || !r.items.length));
    if (s.ok && !s.locked && wanted) made = madeBox(win, panel, { actor, url, host, rules, held: s.held || null, cand: s.candidate || null, logins: r.items, status, can });
  }

  if (!current()) return;
  // a login box in a frame of another site than the tab's: the list is for the frame's site, and says whose page it sits in
  const topHost = hostOf(win.gBrowser.selectedBrowser?.currentURI?.spec || "");
  // SMALL UNDER A BOX (Jim, 2026-12-23: "box is big clunky can be less obstrusive"): there the list is one line per login,
  // as a password manager's is, and its heading is one quiet word; the site is named only where it is not the tab's own
  // (a frame of another site), which is the one case the person must read. Asked for by hand, the heading names the site.
  const framed = actor && topHost && topHost !== host;
  const nodes = [el(doc, "p", "eulock-title", opts.screen && !framed ? "eusafe" : "eusafe · " + (host || "") + (framed ? " (a frame in " + topHost + ")" : ""))];
  if (made && field.fresh) nodes.push(made);
  if (!r.items.length && !(made && opts.screen)) nodes.push(el(doc, "p", "eulock-note", "No login saved for " + host + "."));
  for (const item of r.items) nodes.push(row(doc, item, () => fill(win, panel, actor, url, item, false)));
  if (made && !field.fresh) nodes.push(made);
  const search = el(doc, "input", "eulock-search");
  search.placeholder = "Another login…";
  const results = el(doc, "div");
  search.oninput = async () => {
    const q = search.value.trim();
    // eusafe answers a search of two characters or more, with a few names, and only so many a minute (docs/EUSAFE.md §14.12)
    if (q.length < 2) return results.replaceChildren();
    const s = await Agent.ask({ op: "search", url, query: q });
    if (search.value.trim() !== q) return undefined;
    if (!s.ok) return results.replaceChildren(el(doc, "p", "eulock-note eulock-quiet", s.error === "slow-down" ? "Too many searches at once. Wait a moment and type again." : "eusafe said: " + s.error));
    results.replaceChildren(...(s.items || []).map(it => row(doc, it, () => fill(win, panel, actor, url, it, !it.matches))));
  };
  // under a box, by itself (not pressed for): only with something to offer (a saved login, a held password, a suggestion)
  if (!opts.screen || opts.force || r.items.length || (made && made.childNodes.length)) {
    nodes.push(search, results);
    // by hand only: eubrowser's own saved addresses, out of reach at the box while eusafe fills identities, can be copied into eusafe
    const saved = !opts.screen && formsOn() && status.forms === true ? (await savedAddresses()).length : 0;
    if (!current()) return;
    if (saved) {
      const bring = el(doc, "button", "eulock-row", "Bring eubrowser's saved addresses into eusafe…");
      bring.setAttribute("data-act", "bring");
      bring.onclick = () => bringAddresses(win, url, text => render(el(doc, "p", "eulock-note", text)));
      nodes.push(bring);
    }
    render(...nodes);
    show();
  }
}

// ── A suggested password (docs/EUSAFE.md, "Suggested passwords") ───────────
//
// eusafe makes it and says what the controls may reach; this only draws it.
// While it is a suggestion it protects nothing and is shown as it is. The
// moment the person fills or copies it eusafe HOLDS it ("hold", answered
// before the page gets it), and from then on it is a secret: the list says
// only that it is there, and it comes again only when the person asks.

function suggestOn(status) {
  return Services.prefs.getBoolPref(PREF_SUGGEST, true) && status.suggest !== false;
}

/** What the page said its box takes: numbers and a short text, whatever it sent. */
function cleanRules(r) {
  const n = v => (Number.isInteger(v) && v > 0 && v < 100000 ? v : -1);
  return { max: n(r?.max), min: n(r?.min), rules: typeof r?.rules === "string" ? r.rules.slice(0, 500) : "" };
}

function whenMade(at) {
  const d = new Date(at);
  const time = d.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  return d.toDateString() === new Date().toDateString() ? "today at " + time : "on " + d.toLocaleDateString() + " at " + time;
}

/** A secret this window copied: cleared again after as long as eusafe's own copies are ("Clear copies after" in eusafe), and when eubrowser quits, if the clipboard still holds it. */
let clipSeconds = 45;
let copied = null;

function copySecret(text) {
  const h = Cc["@mozilla.org/widget/clipboardhelper;1"].getService(Ci.nsIClipboardHelper);
  try { h.copyString(text, null, Ci.nsIClipboardHelper.Sensitive); } catch (e) { h.copyString(text); }
  willClear(text);
}

function willClear(text) {
  const mine = (copied = { text });
  setTimeout(() => { if (copied === mine) clearCopied(); }, clipSeconds * 1000);
}

/** What was copied since, here or in any other program, is the person's and stays. */
export function clearCopied() {
  const mine = copied;
  copied = null;
  if (!mine) return;
  try {
    const c = Services.clipboard, t = Cc["@mozilla.org/widget/transferable;1"].createInstance(Ci.nsITransferable);
    t.init(null);
    t.addDataFlavor("text/plain");
    c.getData(t, c.kGlobalClipboard);
    const data = {};
    t.getTransferData("text/plain", data);
    if (data.value?.QueryInterface(Ci.nsISupportsString).data === mine.text) c.emptyClipboard(c.kGlobalClipboard);
  } catch (e) {}
}

/**
 * The part of the menu for a password eusafe made: the one it holds for this
 * site ([ctx.held]: fill again, show, copy, save as a login, make another),
 * or a suggestion with its controls ([ctx.cand]), or the one row that asks
 * for a suggestion.
 */
function madeBox(win, panel, ctx) {
  const doc = win.document;
  const box = el(doc, "div", "eulock-made");
  const st = { held: ctx.held, cand: ctx.cand, adjusted: false, more: false, shown: null, error: null, said: null, seq: 0 };
  const button = (text, act, onClick) => {
    const b = el(doc, "button", "eulock-act", text);
    b.setAttribute("data-act", act);
    b.onclick = onClick;
    return b;
  };
  const failed = a => (a.locked ? "eusafe is locked. Unlock it and try again." : "eusafe said: " + a.error);

  /** A new suggestion from eusafe, as the controls stand. */
  const make = async () => {
    const mine = ++st.seq;
    const c = st.cand;
    const how = st.adjusted && c ? { adjusted: true, length: c.length, upper: c.upper, digits: c.digits, symbols: c.symbols } : {};
    const a = await Agent.ask(Object.assign({ op: "suggest", url: ctx.url, make: true }, ctx.rules, how));
    if (mine !== st.seq) return;
    if (a.ok && a.candidate) { st.cand = a.candidate; st.held = a.held || st.held; st.error = null; } else st.error = failed(a);
    draw();
  };
  const set = patch => { st.adjusted = true; Object.assign(st.cand, patch); make(); };

  /** eusafe holds it FIRST; only then does the page (or the clipboard) get it, and the offer to save comes right then. */
  const use = async copy => {
    const c = st.cand;
    // (nothing is held for a fill that has nowhere to go)
    if (!copy) { const t = await targetFor(win, ctx.actor, ctx.url); if (!t.actor) { st.error = t.refused; return draw(); } }
    const h = await Agent.ask({ op: "hold", url: ctx.url, id: c.id, copied: !!copy });
    if (!h.ok || h.locked || !h.held) { st.error = failed(h); return draw(); }
    let sent = { actor: ctx.actor, user: "" };
    if (copy) copySecret(c.password);
    else { sent = await send(c.password); if (!sent) return undefined; }
    panel.hidePopup();
    offerKeep(win, sent.actor, ctx.url, h.held, h.logins || ctx.logins, sent.user, ctx.status);
    return undefined;
  };

  /** The password into the frame it was made for, checked at this moment ([targetFor]); null and the reason shown when that frame is not there. */
  const send = async password => {
    const t = await targetFor(win, ctx.actor, ctx.url);
    if (!t.actor) { st.error = t.refused; draw(); return null; }
    let user = "";
    try { user = (await t.actor.sendQuery("EulockFill:Made", { password }))?.user || ""; } catch (e) { console.error("eusafe: fill failed", e); }
    return { actor: t.actor, user };
  };

  /** The held password itself, asked of eusafe when the person asks for it. */
  const heldPassword = async () => {
    const a = await Agent.ask({ op: "held", url: ctx.url, id: st.held.id });
    if (!a.ok || a.locked || typeof a.password !== "string") { st.error = failed(a); draw(); return null; }
    return a.password;
  };

  function draw() {
    const nodes = [];
    if (st.error) nodes.push(el(doc, "p", "eulock-note", st.error));
    if (st.cand) {
      const c = st.cand;
      if (st.held) nodes.push(el(doc, "p", "eulock-note", "Using this one replaces the password made " + whenMade(st.held.at) +
        ". That one stays in its history in eusafe."));
      const shownPw = el(doc, "div", "eulock-pw", c.password);
      // selected and copied by hand is copied all the same: held, like the Copy button's
      shownPw.addEventListener("copy", () => { Agent.ask({ op: "hold", url: ctx.url, id: c.id, copied: true }); if (String(win.getSelection()) === c.password) willClear(c.password); });
      nodes.push(shownPw);
      const acts = el(doc, "div", "eulock-acts");
      acts.append(button("Fill", "fill", () => use(false)), button("Copy", "copy", () => use(true)), button("Make another", "another", () => make()));
      nodes.push(acts);

      const len = el(doc, "div", "eulock-len");
      const label = el(doc, "span", "eulock-len-label", c.length + " characters");
      const range = el(doc, "input", "eulock-range");
      range.type = "range"; range.min = c.min; range.max = c.max; range.value = c.length;
      range.setAttribute("aria-label", "Length");
      range.oninput = () => { label.textContent = range.value + " characters"; };
      range.onchange = () => set({ length: Number(range.value) });
      const minus = button("−", "shorter", () => { if (c.length > c.min) set({ length: c.length - 1 }); });
      const plus = button("+", "longer", () => { if (c.length < c.max) set({ length: c.length + 1 }); });
      minus.title = "Shorter"; plus.title = "Longer";
      minus.disabled = c.length <= c.min; plus.disabled = c.length >= c.max;
      if (c.max > c.min) len.append(minus, range, plus);
      len.append(label);
      nodes.push(len);

      const tick = (text, key) => {
        const l = el(doc, "label", "eulock-tick");
        const box = el(doc, "input");
        box.type = "checkbox"; box.checked = !!c[key];
        box.setAttribute("data-set", key);
        box.onchange = () => set({ [key]: box.checked });
        l.append(box, el(doc, "span", null, text));
        return l;
      };
      const free = c.free || {};
      const sets = el(doc, "div", "eulock-sets");
      if (free.symbols) sets.append(tick("Symbols", "symbols"));
      if (free.upper || free.digits) {
        if (st.more) {
          if (free.upper) sets.append(tick("Capitals", "upper"));
          if (free.digits) sets.append(tick("Digits", "digits"));
        } else sets.append(button("More", "more", () => { st.more = true; draw(); }));
      }
      if (sets.childNodes.length) nodes.push(sets);
      if (c.note) nodes.push(el(doc, "p", "eulock-note eulock-quiet", c.note));
      if (c.remembered && !st.adjusted) nodes.push(el(doc, "p", "eulock-note eulock-quiet", "As you last set it for this site."));
    } else if (st.held) {
      const h = st.held;
      nodes.push(el(doc, "p", "eulock-note", "Made for " + ctx.host + " " + whenMade(h.at) + ". Kept in eusafe, not yet a login."));
      nodes.push(el(doc, "div", "eulock-pw", st.shown ?? "•".repeat(Math.min(h.length || 12, 24))));
      if (st.said) nodes.push(el(doc, "p", "eulock-note eulock-quiet", st.said));
      const acts = el(doc, "div", "eulock-acts");
      acts.append(
        button("Fill again", "again", async () => {
          const pw = await heldPassword();
          if (pw == null) return;
          const sent = await send(pw);
          if (!sent) return;
          panel.hidePopup();
          offerKeep(win, sent.actor, ctx.url, h, ctx.logins, sent.user, ctx.status);
        }),
        button(st.shown == null ? "Show" : "Hide", "show", async () => {
          st.shown = st.shown == null ? await heldPassword() : null;
          draw();
        }),
        button("Copy", "copy", async () => {
          const pw = await heldPassword();
          if (pw == null) return;
          copySecret(pw);
          st.said = "Copied.";
          draw();
        }));
      const more = el(doc, "div", "eulock-acts");
      more.append(
        button("Save as a login", "keep", async () => {
          const a = await keepHeld(ctx.actor, ctx.url, h, "", null);
          if (!a.ok || a.locked) { st.error = failed(a); return draw(); }
          removeKeepBar(win, ctx.actor);
          panel.hidePopup();
        }));
      if (ctx.can) more.append(button("Make another", "another", () => make()));
      nodes.push(acts, more);
    } else {
      const b = el(doc, "button", "eulock-row", "Suggest a password");
      b.setAttribute("data-act", "suggest");
      b.onclick = () => make();
      nodes.push(b);
    }
    box.replaceChildren(...nodes);
  }
  draw();
  return box;
}

/** The person's yes: the held password becomes a login (or, with [into], updates that one), with the username as typed now. */
async function keepHeld(actor, url, held, user, into) {
  try { user = (await actor.sendQuery("EulockFill:User"))?.user || user; } catch (e) {}
  return Agent.ask({ op: "keep", url, id: held.id, user, into: into || "" });
}

const KEEP_BAR = "eubrowser-eulock-made";

function removeKeepBar(win, actor) {
  try {
    const browser = actor?.browsingContext?.top?.embedderElement;
    const box = browser && win.gBrowser.getNotificationBox(browser);
    const old = box?.getNotificationWithValue(KEEP_BAR);
    if (old) box.removeNotification(old);
  } catch (e) {}
}

/**
 * Right when a suggested password is filled or copied (the first one or an
 * adjusted one alike): eusafe already holds it, and the bar asks whether it is
 * to be a login. Nothing becomes a login without the person's yes here, or at
 * the sign-in's own "Save …?" bar, which knows this password again.
 */
async function offerKeep(win, actor, url, held, logins, user, status) {
  if (!status?.offerSave) return;
  const browser = actor?.browsingContext?.top?.embedderElement || win.gBrowser?.selectedBrowser;
  if (!browser || !win.gBrowser) return;
  const host = hostOf(url);
  const box = win.gBrowser.getNotificationBox(browser);
  const old = box.getNotificationWithValue(KEEP_BAR);
  if (old) box.removeNotification(old);
  // a login already saved for this site: its password may be what is being changed
  // (one that is shared with other people is never updated from a bar: the password would reach them. In eusafe, knowingly.)
  const list = (Array.isArray(logins) ? logins : []).filter(l => typeof l.shared !== "string");
  // (a username typed here that no saved login has is a new account, never an update)
  const into = user ? list.find(l => l.user === user) || null : list.length === 1 ? list[0] : null;
  const yes = intoId => () => {
    keepHeld(actor, url, held, user, intoId).then(a => { if (!a.ok || a.locked) notSaved(box, "The password stays in eusafe, but it is not a login yet", a); });
    return false;
  };
  const buttons = into
    ? [{ label: "Update \u201c" + into.title + "\u201d", callback: yes(into.id) }, { label: "Save as a new login", callback: yes(null) }]
    : [{ label: "Save as a login", callback: yes(null) }];
  buttons.push({ label: "Not now", callback: () => false });
  await ask(box, KEEP_BAR, "eusafe keeps the password made for " + host + ". Save it as a login?", buttons);
}

/**
 * A BAR THAT ASKS. Its buttons (all but "Not now") take no click for the first half second, like the list's rows:
 * a bar comes when a form is sent, which is when a person is clicking (docs/EUSAFE.md §14.13). It is kept through
 * the page changes that sending a form brings; a bar normally goes with the page it was shown on. [gone]: called
 * when the bar is no longer there, however it went.
 */
async function ask(box, id, label, buttons, gone) {
  const old = box.getNotificationWithValue(id);
  if (old) box.removeNotification(old);
  let at = Infinity;
  const armed = buttons.map(b => (b.label === "Not now" ? b : Object.assign({}, b, { callback: (...a) => (Date.now() < at ? true : b.callback(...a)) })));
  const bar = await box.appendNotification(id, { label, priority: box.PRIORITY_INFO_MEDIUM, eventCallback: what => { if (what === "disconnected" || what === "removed") gone?.(); } }, armed);
  at = Date.now() + ARM_MS;
  if (bar) bar.persistence = 3;
  return bar;
}

/** What the person said yes to did not happen: said, with the reason, never passed over. */
function notSaved(box, words, a) {
  const why = a?.locked ? "eusafe is locked" : a?.error === "unreachable" || a?.error === "timeout" ? "eusafe did not answer" : a?.error === "read-only" ? "this vault can only be read here" :
    a?.saved === "nothing" ? "the entry is no longer there as it was" : a?.error ? "eusafe said: " + a.error : "eusafe did not take it";
  ask(box, "eubrowser-eulock-not-saved", words + ": " + why + ".", [{ label: "OK", callback: () => false }]).catch(() => {});
}

/** An entry of a shared collection says so, and with whom (eusafe's words: the names this person gave them). "" for the person's own. */
function sharedWords(item) { return typeof item.shared === "string" ? "shared" + (item.shared ? " with " + item.shared.slice(0, 80) : "") : ""; }

function row(doc, item, onClick) {
  const b = el(doc, "button", "eulock-row");
  const shared = sharedWords(item);
  if (shared) b.setAttribute("data-shared", "1");
  b.append(el(doc, "span", "eulock-name", item.title), el(doc, "span", "eulock-user", [item.user || "", shared].filter(Boolean).join(" · ")));
  b.onclick = onClick;
  return b;
}

/**
 * The person picked [item] in the list made for [url]. A login saved for this site goes at once. One that is
 * NOT saved for it ([elsewhere]: picked from "Another login…", or saved for https where this page is http) is
 * asked about in EUSAFE'S OWN WINDOW, which names the entry and this site and which no page and no browser
 * can draw or answer (docs/EUSAFE.md §14.12): this module only says that eusafe is asking, and waits.
 */
async function fill(win, panel, actor, url, item, elsewhere) {
  const say = text => panel.firstChild.replaceChildren(el(win.document, "p", "eulock-note", text));
  // where it would go, before eusafe is asked for anything
  let t = await targetFor(win, actor, url);
  if (!t.actor) return say(t.refused);
  if (elsewhere) say("\u201c" + item.title + "\u201d is not saved for " + hostOf(url) + ". eusafe asks you in its own window whether to fill it here.");
  const s = await Agent.ask({ op: "secret", url, id: item.id, elsewhere }, elsewhere ? ASK_MS : 10000);
  if (!s.ok || s.locked) {
    return say(s.locked ? "eusafe is locked. Unlock it and try again." : s.error === "declined" ? "Not filled." :
      s.error === "busy" ? "eusafe is already asking you something in its window. Answer that first." :
      s.error === "confirm-in-eusafe" ? "eusafe did not ask in time. Nothing was filled." : "eusafe said: " + s.error);
  }
  // …and again now: eusafe's answer took time (its window may have asked), and the frame may have gone elsewhere since
  t = await targetFor(win, t.actor, url);
  if (!t.actor) return say(t.refused);
  try { await t.actor.sendQuery("EulockFill:Fill", { user: s.user, password: s.password, totp: s.totp }); } catch (e) { console.error("eusafe: fill failed", e); }
  listOf(win).quiet = win.gBrowser.selectedBrowser.innerWindowID;   // the focus going back to the box brings no new list: only a press does
  panel.hidePopup();
  return undefined;
}

/** How long eusafe's own window may take to be answered (ms): a little over the two minutes it gives the person. */
const ASK_MS = 130000;

/** scheme://host:port of an address, as the browser writes it; "" for one that has none. */
function originOf(url) { try { return Services.io.newURI(url).prePath; } catch (e) { return ""; } }

/** The origin of the document a frame shows NOW, by the browser's own word (its principal); "" when that frame's document has gone. */
function frameOrigin(actor) {
  try {
    const bc = actor.browsingContext, wg = actor.manager;
    if (!bc || !wg || bc.currentWindowGlobal !== wg) return "";
    return wg.documentPrincipal?.originNoSuffix || "";
  } catch (e) { return ""; }
}

/**
 * THE FRAME THAT GETS A LOGIN, DECIDED AT THE MOMENT OF SENDING (docs/EUSAFE.md §14.12). A list is made for one
 * address ([url]: the frame's whose box the person is in, or the tab's when the page had no login box). What
 * the person picks in it may go only into a document of THAT origin (scheme, host and port), read from the
 * frame's own principal right before it is sent: never into "whichever frame has a login box now". A frame that
 * went elsewhere since the list was made, a tab the person left, a login form another site put into a frame
 * meanwhile: nothing is filled, and the list says so.
 * Returns { actor } or { refused: the words }.
 */
export async function targetFor(win, actor, url) {
  const want = originOf(url), host = hostOf(url) || "this page";
  if (!want) return { refused: "Nothing to fill on this page." };
  const t = actor || (await findLoginFrame(win, want));
  if (!t) {
    // no login box of that site: is there one of another site, in a frame? Then say whose.
    const other = await findLoginFrame(win);
    const whose = other ? hostOf(frameOrigin(other)) : null;
    return { refused: whose && whose !== host
      ? "The login box on this page belongs to another site (" + whose + "), not to " + host + ". Nothing was filled."
      : "No login box of " + host + " on this page. Nothing was filled." };
  }
  const at = frameOrigin(t);
  if (at !== want) return { refused: "The page changed: the login box is no longer " + host + "\u2019s. Nothing was filled." };
  return { actor: t };
}

/** The frame in the selected tab that has login boxes (the focused one first). With [origin]: only a frame whose document is of that origin. */
async function findLoginFrame(win, origin) {
  const top = win.gBrowser.selectedBrowser.browsingContext;
  let best = null;
  for (const bc of top.getAllBrowsingContextsInSubtree()) {
    const actor = bc.currentWindowGlobal?.getActor?.("EulockFill");
    if (!actor) continue;
    if (origin && frameOrigin(actor) !== origin) continue;
    try {
      const r = await actor.sendQuery("EulockFill:Find");
      if (r?.fields && (!best || r.focused)) { best = actor; if (r.focused) break; }
    } catch (e) { console.error("eusafe: couldn't look into a frame", e); }
  }
  return best;
}

// ── Identities and cards (docs/EUSAFE.md §14.7) ────────────────────────────
//
// The rules, all kept on this side (the browser's own), never the page's:
//   - NOTHING of an identity or a card reaches a page until the person picks
//     the entry in this list, which is the browser's own window and not page
//     content. The list comes by itself only after the person's own click or
//     key in the page (the page side says so), and its rows take no click for
//     the first half second, so a list that appears under a moving pointer is
//     not picked by accident.
//   - It goes into ONE frame: the one the person is in. The list names that
//     frame's site, and the page's when they differ ("Fill a card into
//     pay.example on shop.example"): many payment forms sit in the
//     processor's frame, and the person sees whose it is before picking.
//   - A CARD only when that frame and every page it sits in are https; eusafe
//     checks the frame and the top page again. An identity on http too.
//   - eusafe is asked only for the fields the form has and the chosen "how
//     much" covers, and the page side fills only what a person can see.
//   - Both addresses are the browser's own (the actor's document and its
//     ancestors), read again at the pick: a frame that went elsewhere since
//     the list opened gets nothing.

const NAMES = { identity: IDENTITY, card: CARD };
const WORDS = [
  [/^(name|given-name|additional-name|family-name)$/, "name"], [/^organization$/, "company"], [/^(street-address|address-|postal-code|country)/, "address"],
  [/^tel/, "phone"], [/^email$/, "email"], [/^bday/, "birthday"], [/^cc-(name|given-name|additional-name|family-name)$/, "name on the card"],
  [/^cc-number$/, "card number"], [/^cc-exp/, "expiry"], [/^cc-csc$/, "security code"], [/^cc-type$/, "card type"],
];
const GROUPS = ["name", "contact", "address", "birthday", "card"];
/** How long a list's rows and a bar's buttons take no click after they show or change (ms). */
const ARM_MS = 500;

function listed(words) { return words.length < 2 ? words.join("") : words.slice(0, -1).join(", ") + " and " + words[words.length - 1]; }
function wordsFor(names) { return [...new Set(names.map(n => WORDS.find(([re]) => re.test(n))?.[1]).filter(Boolean))]; }

/** What the page side said of the field in focus, cut to what it may be: a kind, names of that kind, three lists of them. */
function cleanForm(f) {
  const kind = f?.kind === "card" ? "card" : f?.kind === "identity" ? "identity" : null;
  if (!kind) return null;
  const ok = list => (Array.isArray(list) ? [...new Set(list.filter(n => typeof n === "string" && NAMES[kind].includes(n)))].slice(0, 40) : []);
  const names = [0, 1, 2].map(i => ok(f.names?.[i]));
  const name = NAMES[kind].includes(f.name) ? f.name : null;
  if (!name || !names[0].length) return null;
  return { kind, name, group: GROUPS.includes(f.group) ? f.group : "", field: Number.isInteger(f.field) ? f.field : 0, names, present: ok(f.present), undo: f.undo === true };
}

/** What eusafe answered to "form", cut to the names asked for: name → { v, alt }. */
function cleanValues(values, names) {
  const out = {};
  if (!values || typeof values !== "object") return out;
  for (const n of names) {
    const x = values[n];
    if (!x || typeof x.v !== "string" || !x.v || x.v.length > 400) continue;
    out[n] = { v: x.v, alt: Array.isArray(x.alt) ? x.alt.filter(a => typeof a === "string" && a && a.length <= 400).slice(0, 60) : [] };
  }
  return out;
}

/** Whether the document in [wg] is, by its principal, of the site its address names (a sandboxed one is of no site). */
function speaksFor(wg) { try { return wg.documentPrincipal.originNoSuffix === originOf(wg.documentURI.spec); } catch (e) { return false; } }

/** Where a frame is, by the browser's own word: its address, the tab's, and whether it and every page it sits in are https. Null: the frame has gone. */
function whereOf(actor) {
  try {
    const bc = actor.browsingContext, wg = actor.manager;
    if (!bc || !wg || bc.currentWindowGlobal !== wg) return null;
    const url = wg.documentURI?.spec || "", top = bc.top.currentWindowGlobal?.documentURI?.spec || "";
    if (!/^https?:/.test(url) || !/^https?:/.test(top)) return null;
    // BY PRINCIPAL, not by address: a sandboxed frame shows an address whose site it does not speak for, and gets nothing
    if (!speaksFor(wg) || !speaksFor(bc.top.currentWindowGlobal)) return null;
    let secure = true;
    for (let b = bc; b; b = b.parent) if (b.currentWindowGlobal?.documentURI?.scheme !== "https") secure = false;
    return { url, top, secure, frameHost: hostOf(url) || "", topHost: hostOf(top) || "" };
  } catch (e) { return null; }
}

/**
 * HOW MUCH ONE PICK FILLS (docs/EUSAFE.md §14.13): the group the person is in (1), the rest of the form too (0)
 * once they said so in the list, or only this field (2). "The rest too" is remembered for that site and for what
 * the form asked for then, until eubrowser is closed: a form that asks for more asks again.
 */
const alsoFor = new Map();
function restOf(form) { return form.names[0].filter(n => !form.names[1].includes(n)); }
function scopeNow(where, form) {
  const also = alsoFor.get(where.url && originOf(where.url) + " " + form.kind);
  if (also && restOf(form).every(n => also.has(n) || form.names[1].includes(n))) return 0;
  return Services.prefs.getIntPref(PREF_SCOPE, 0) === 2 ? 2 : 1;
}

/** The frame of the selected tab that has the keyboard, when the field in it is an address or card field: for the menu opened by hand. */
async function findFormFrame(win) {
  try {
    const top = win.gBrowser.selectedBrowser.browsingContext;
    const focused = Services.focus.focusedContentBrowsingContext;
    const bc = focused && focused.top === top ? focused : top;
    const actor = bc.currentWindowGlobal?.getActor?.("EulockFill");
    const r = actor && (await actor.sendQuery("EulockFill:Find"));
    const form = cleanForm(r?.form);
    if (form && Number.isFinite(r.at?.x) && Number.isFinite(r.at?.y)) return { actor, form, screen: { x: r.at.x, y: r.at.y } };
  } catch (e) {}
  return null;
}

/**
 * The list under an address or card field: eusafe's identities or cards by
 * name. True when it showed something. [opts.byHand]: asked for with the
 * button or Ctrl+\ (then it says why there is nothing; by itself it stays away).
 */
async function openForms(win, opts) {
  const { actor, form } = opts;
  if (!formsOn() || !form) return false;
  const where = whereOf(actor);
  if (!where) return false;
  const quiet = !opts.byHand;
  const panel = panelFor(win), box = panel.firstChild, doc = win.document;
  const current = begin(win);
  if (opts.byHand) listOf(win).key = null;
  boxes.set(win, opts.screen);
  const render = (...nodes) => { box.replaceChildren(...nodes); arm(win); };
  const show = () => {
    if (panel.state === "open" || panel.state === "showing") return;
    arm(win);
    panel.openPopupAtScreen(opts.screen.x, opts.screen.y, false);
  };
  const what = form.kind === "card" ? "a card" : "an identity";

  const status = opts.status || (await Agent.ask({ op: "status" }, 3000));
  noteStatus(status);
  if (!current()) return true;
  // not running, not on, not paired: by itself nothing; by hand the ordinary menu says what to do
  if (!status.ok || !status.enabled || !status.paired) return false;
  if (status.forms !== true || (quiet && !status.inline)) return false;
  if (form.kind === "card" && !where.secure) {
    if (quiet) return false;
    render(el(doc, "p", "eulock-title", "eusafe · " + where.frameHost),
      el(doc, "p", "eulock-note", "eusafe fills a card only on a page whose address starts with https. This one does not" +
        (where.frameHost !== where.topHost ? ", or sits in a page that does not." : ".")));
    show();
    return true;
  }
  if (status.locked && !opts.force) {
    const go = el(doc, "button", "eulock-row", "eusafe is locked. Unlock to fill");
    go.onclick = () => openForms(win, Object.assign({}, opts, { force: true, status: null }));
    render(go);
    show();
    return true;
  }
  const r = await Agent.ask({ op: "forms", url: where.url, top: where.top, kinds: [form.kind] });
  if (!current()) return true;
  if (r.locked) {
    render(el(doc, "p", "eulock-note", "Unlock eusafe to fill " + what + "…"));
    show();
    goOnOnceOpen(win, opts, s => openForms(win, Object.assign({}, opts, { status: s })));
    return true;
  }
  const items = (Array.isArray(r.items) ? r.items : []).filter(i => i && i.kind === form.kind && typeof i.id === "string" && typeof i.title === "string").slice(0, 25);
  if (!r.ok || !items.length) {
    if (quiet) return false;
    render(el(doc, "p", "eulock-title", "eusafe · " + where.frameHost),
      el(doc, "p", "eulock-note", !r.ok ? "eusafe said: " + r.error : form.kind === "card" ? "No card saved in eusafe." : "No identity saved in eusafe."));
    show();
    return true;
  }

  // what the form asks for beyond the group the person is in; that group itself; and the choice between them
  const rest = restOf(form);
  const button = (words, act, onClick) => {
    const b = el(doc, "button", "eulock-row eulock-scope", words);
    b.setAttribute("data-act", act);
    b.onclick = onClick;
    return b;
  };
  const draw = own => {
    const scope = scopeNow(where, form), names = form.names[scope];
    const nodes = [el(doc, "p", "eulock-title", "eusafe · " + where.frameHost)];
    const into = el(doc, "p", "eulock-note", "Fill " + what + " into " + where.frameHost + (where.frameHost !== where.topHost ? " on " + where.topHost : ""));
    into.setAttribute("data-into", where.frameHost);
    nodes.push(into);
    for (const item of items) {
      const b = el(doc, "button", "eulock-row");
      b.setAttribute("data-form", item.kind);
      const shared = sharedWords(item);
      if (shared) b.setAttribute("data-shared", "1");
      b.append(el(doc, "span", "eulock-name", item.title), el(doc, "span", "eulock-user", [typeof item.line === "string" ? item.line : "", shared].filter(Boolean).join(" · ")));
      b.onclick = () => fillForm(win, panel, actor, where, form, item, scopeNow(where, form));
      nodes.push(b);
    }
    // WHAT A PICK FILLS, in words a person can check against what they see; what else the form asks for is named beside it
    const fills = el(doc, "p", "eulock-note eulock-fills", scope === 2 ? "Fills only this field: " + listed(wordsFor(names)) + "." : "Fills " + listed(wordsFor(names)) + ".");
    fills.setAttribute("data-fills", names.join(" "));
    nodes.push(fills);
    if (rest.length && scope !== 2) {
      const words = listed(wordsFor(rest));
      const key = originOf(where.url) + " " + form.kind;
      nodes.push(button((scope === 0 ? "☑ " : "☐ ") + "Also fill: " + words, "also", () => {
        if (scope === 0) alsoFor.delete(key); else alsoFor.set(key, new Set(form.names[0]));
        draw(true);
      }));
      if (scope === 1) {
        const asks = el(doc, "p", "eulock-note eulock-quiet", "This form asks for " + words + " too. That is filled only if you tick it.");
        asks.setAttribute("data-asks", rest.join(" "));
        nodes.push(asks);
      }
    }
    if (form.names[0].length > 1) nodes.push(button((scope === 2 ? "☑ " : "☐ ") + "Only this field", "only", () => {
      alsoFor.delete(originOf(where.url) + " " + form.kind);
      Services.prefs.setIntPref(PREF_SCOPE, scope === 2 ? 0 : 2);
      draw(true);
    }));
    if (form.undo) {
      const u = el(doc, "button", "eulock-row", "Undo last fill");
      u.setAttribute("data-act", "undo");
      u.onclick = async () => {
        try { await actor.sendQuery("EulockFill:FormUndo"); } catch (e) { console.error("eusafe: undo failed", e); }
        panel.hidePopup();
      };
      nodes.push(u);
    }
    // (redrawn by one of its own controls: the rows stay where they are, nothing to wait for)
    if (own) box.replaceChildren(...nodes); else render(...nodes);
  };
  draw(false);
  show();
  return true;
}

/** The person picked [item]: eusafe is asked for that entry's values for this form's fields, and the frame the person is in gets them. */
async function fillForm(win, panel, actor, where, form, item, scope) {
  const say = text => panel.firstChild.replaceChildren(el(win.document, "p", "eulock-note", text));
  // the frame as it is NOW: one that went elsewhere since the list opened gets nothing
  const now = whereOf(actor);
  if (!now || now.url !== where.url || now.top !== where.top || (form.kind === "card" && !now.secure)) return say("The page changed. Nothing was filled.");
  const names = form.names[scope];
  // a card's security code, or another card than the first: eusafe asks in its own window, and this list says so
  const wait = setTimeout(() => say("eusafe asks you in its own window whether to fill \u201c" + item.title + "\u201d here."), 700);
  const a = await Agent.ask({ op: "form", id: item.id, url: now.url, top: now.top, fields: names, present: form.present.filter(n => !names.includes(n)) }, ASK_MS);
  clearTimeout(wait);
  if (!a.ok || a.locked) return say(a.locked ? "eusafe is locked. Unlock it and try again." : a.error === "not-https" ? "eusafe fills a card only on an https page." : a.error === "declined" ? "Not filled." :
    a.error === "busy" ? "eusafe is already asking you something in its window. Answer that first." : "eusafe said: " + a.error);
  if (a.kind !== form.kind) return say("eusafe answered with something else. Nothing was filled.");
  const values = cleanValues(a.values, names);
  if (whereOf(actor)?.url !== where.url) return say("The page changed. Nothing was filled.");
  let done = null;
  try { done = await actor.sendQuery("EulockFill:FormFill", { kind: form.kind, values, scope, field: form.field }); } catch (e) { console.error("eusafe: fill failed", e); }
  if (done?.moved) return say("The page moved to another field. Nothing was filled.");
  // a house number that has a box of its own, where eusafe could not tell it from the street: said, not passed over
  if (names.includes("address-housenumber") && !values["address-housenumber"] && (values["address-line1"] || values["street-address"] || values["address-streetname"]))
    return say("Filled. The house number has a box of its own here, and eusafe could not tell it in this street line: check both.");
  panel.hidePopup();
  return undefined;
}

const FORM_BAR = "eubrowser-eulock-form-";
/** What was offered to be saved in the last minute, by a sign of it ([digest]) and never the thing itself: the same form sent twice brings one bar. */
const offered = new Map();
function offeredJustNow(text) {
  const now = Date.now();
  for (const [k, at] of offered) if (now - at >= 60000) offered.delete(k);
  const key = digest(text);
  if (offered.has(key)) return true;
  offered.set(key, now);
  return false;
}

/**
 * After a form with an address or a card the person typed was sent: the bar
 * "Save this address / card in eusafe?", or "Update …", naming what would
 * change from what to what, when eusafe holds that card or that person with
 * something different. Never saved unasked. An entry that is SHARED with
 * other people is never just "updated": the bar says with whom it is shared
 * and its first answer keeps what was typed the person's own. A card's
 * security code is kept only if the person ticks the box in the bar, which
 * starts unticked; until the bar is answered what was typed stays in this
 * window's memory and nowhere else, and it is dropped with the bar.
 */
export async function onFormSubmitted(actor, data) {
  if (!formsOn() || !data || typeof data !== "object") return;
  const url = actor.manager.documentURI?.spec || "";
  const browser = actor.browsingContext.top.embedderElement;
  const win = actor.browsingContext.topChromeWindow;
  const host = hostOf(url);
  if (!host || !browser || !win?.gBrowser || !speaksFor(actor.manager)) return;
  const found = {};
  for (const kind of ["identity", "card"]) {
    const o = data[kind];
    if (!o || typeof o !== "object") continue;
    const v = {};
    for (const n of NAMES[kind]) if (typeof o[n] === "string" && o[n].trim()) v[n] = o[n].trim().slice(0, 400);
    if (Object.keys(v).length) found[kind] = v;
  }
  if (!found.identity && !found.card) return;
  const status = await Agent.ask({ op: "status" }, 3000);
  if (!status.ok || !status.enabled || !status.paired || !status.offerSave || status.forms !== true) return;
  for (const kind of ["card", "identity"]) {
    const all = found[kind];
    if (!all) continue;
    const { "cc-csc": code, ...values } = all;
    if (offeredJustNow(host + "\n" + kind + "\n" + JSON.stringify(values))) continue;
    const left = Array.isArray(data.left?.[kind]) ? data.left[kind].filter(n => NAMES[kind].includes(n)) : [];
    await offerForm(win, browser, { url, kind, values, code: code || "", left }, false);
  }
}

/** [said]: the person already said "save" while eusafe was locked; what is simply new is then saved without asking a second time. */
async function offerForm(win, browser, typed, said) {
  const { url, kind, values, left } = typed;
  const box = win.gBrowser.getNotificationBox(browser);
  const digits = (values["cc-number"] || "").replace(/\D/g, "");
  const it = kind === "card" ? "this card (ending " + digits.slice(-4) + ")" : "this address";
  let tick = null;
  const drop = () => { typed.code = ""; };
  const send = extra => {
    const withCode = !!(typed.code && (tick ? tick.checked : typed.keepCode));
    const req = Object.assign({ op: "formSave", url, kind, values: withCode ? Object.assign({ "cc-csc": typed.code }, values) : values, code: withCode }, extra);
    Agent.ask(req).then(a => {
      if (!a.ok || a.locked || !["added", "updated", "known"].includes(a.saved)) notSaved(box, (kind === "card" ? "The card" : "The address") + " was not saved in eusafe", a);
    });
  };
  const save = extra => () => { send(extra); return false; };
  const no = { label: "Not now", callback: () => false };
  const addTick = bar => {
    if (kind !== "card" || !typed.code || !bar?.buttonContainer) return;
    // the one thing of a card that is kept only when asked for: a box to tick, unticked
    const l = el(win.document, "label", "eulock-bar-tick");
    tick = el(win.document, "input");
    tick.type = "checkbox";
    tick.checked = !!typed.keepCode;
    l.append(tick, el(win.document, "span", null, "Keep its security code too"));
    bar.buttonContainer.prepend(l);
  };

  const c = await Agent.ask({ op: "formCheck", url, kind, values });
  if (c.locked) {
    if (said) return notSaved(box, (kind === "card" ? "The card" : "The address") + " was not saved in eusafe", c);
    // Locked: what saving would change cannot be said yet, so nothing is kept for later behind the person's back.
    // Their yes opens eusafe, and once it is open this asks again with what eusafe holds in view.
    let waiting = false;
    addTick(await ask(box, FORM_BAR + kind, "Save " + it + " in eusafe? It is locked: unlock it first.", [{ label: "Unlock and save", callback: () => {
      waiting = true;
      typed.keepCode = !!tick?.checked;
      whenUnlocked({ op: "formSave", url, kind, values }).then(open => (open ? offerForm(win, browser, typed, true) : notSaved(box, (kind === "card" ? "The card" : "The address") + " was not saved in eusafe", { locked: true }))).catch(drop);
      return false;
    } }, no], () => { if (!waiting) drop(); }));
    return undefined;
  }
  if (!c.ok || c.known || c.nothing) return said && !c.ok ? notSaved(box, (kind === "card" ? "The card" : "The address") + " was not saved in eusafe", c) : undefined;

  const shared = typeof c.shared === "string" && typeof c.id === "string" ? c : null;
  const update = !shared && typeof c.update === "string" && typeof c.id === "string" ? c : null;
  if (said && !shared && !update) return send({});
  const cut = v => { const t = String(v ?? "").replace(/\s+/g, " ").trim(); return t.length > 40 ? t.slice(0, 39) + "\u2026" : t; };
  // every field that would change, from what to what; a field eusafe holds nothing in is "added"
  const changes = (Array.isArray(c.changes) ? c.changes : []).filter(n => typeof n === "string").map(n => {
    const was = cut(c.was?.[n]), now = cut(c.now?.[n]);
    return n + (was && now ? ": " + was + " \u2192 " + now : now ? ": " + now : "");
  });
  const changed = changes.length ? " " + changes.slice(0, 4).join("; ") + (changes.length > 4 ? "; and " + (changes.length - 4) + " more" : "") + "." : "";
  const kept = left.length ? " Not kept, because the page filled it in and not you: " + listed(wordsFor(left)) + "." : "";
  const withWhom = shared && typeof shared.with === "string" ? shared.with.slice(0, 80) : "";
  const label = shared
    ? "\u201c" + cut(shared.shared) + "\u201d in eusafe is shared" + (withWhom ? " with " + withWhom : "") + ": updating it gives " + (withWhom || "everyone it is shared with") + " what you typed here. Save " + it + " as your own?" + changed
    : update
      ? (kind === "card" ? "Update the card \u201c" : "Update the address of \u201c") + cut(update.update) + "\u201d in eusafe?" + changed
      : "Save " + it + " in eusafe?";
  const into = update && { label: "Update", callback: save({ into: update.id }) };
  const fresh = { label: "Save as new", callback: save({ fresh: true }) };
  // another street or postcode is as likely a second address as a change of this one: then "Save as new" comes first
  const buttons = shared ? [{ label: "Save as my own", callback: save({ fresh: true }) }, { label: "Update the shared one", callback: save({ shared: shared.id }) }]
    : !update ? [{ label: "Save", callback: save({}) }]
    : kind === "card" ? [into] : c.moved === true ? [fresh, into] : [into, fresh];
  addTick(await ask(box, FORM_BAR + kind, label + kept, [...buttons, no], drop));
  return undefined;
}

/** Bring eusafe forward with [request] (it answers "locked" and asks to be unlocked); true once it is open, false after two minutes. */
async function whenUnlocked(request) {
  // (it may be open by now: then nothing is sent, the caller asks what it holds first)
  const now = await Agent.ask({ op: "status" }, 3000);
  if (now.ok && !now.locked) return true;
  await Agent.ask(request);
  for (let i = 0; i < 120; i++) {
    await new Promise(res => setTimeout(res, 1000));
    const s = await Agent.ask({ op: "status" }, 3000);
    if (s.ok && !s.locked) return true;
  }
  return false;
}

// ── eubrowser's own saved addresses, brought into eusafe ───────────────────
//
// While eusafe fills identities here Firefox's own address filling stands
// down, and what it saved before would be out of reach at the box. This copies
// those addresses into eusafe when the person asks (the menu opened by hand).
// They are read through Firefox's own storage, never deleted and never
// changed; one eusafe already holds is skipped. Saved CARDS are not brought:
// their numbers are sealed with the system's key ring, and opening that from
// here would mean asking for the system password on eusafe's behalf.

async function savedAddresses() {
  try {
    const { formAutofillStorage } = ChromeUtils.importESModule("resource://autofill/FormAutofillStorage.sys.mjs");
    await formAutofillStorage.initialize();
    return await formAutofillStorage.addresses.getAll();
  } catch (e) {
    return [];
  }
}

export async function bringAddresses(win, url, say, confirm = (title, text) => Services.prompt.confirm(win, title, text)) {
  const records = await savedAddresses();
  if (!records.length) return say("eubrowser has no saved addresses.");
  const n = records.length;
  if (!confirm("Bring saved addresses into eusafe?",
    (n === 1 ? "The address saved in eubrowser is" : "The " + n + " addresses saved in eubrowser are") +
    " copied into eusafe as identities. " + (n === 1 ? "It stays" : "They stay") + " in eubrowser too; nothing is deleted.")) return undefined;
  // (a save that names no entry only ever adds: two addresses under one name stay two, docs/EUSAFE.md §14.13)
  let added = 0, known = 0, little = 0, failed = 0;
  for (const rec of records) {
    const values = {};
    for (const name of IDENTITY) if (typeof rec[name] === "string" && rec[name].trim()) values[name] = rec[name].trim().slice(0, 400);
    // (Firefox's computed parts say the same thing twice: the whole street and the whole number are what is brought)
    delete values["address-line1"]; delete values["address-line2"]; delete values["tel-national"]; delete values["tel-country-code"]; delete values["country-name"];
    const a = await Agent.ask({ op: "formSave", url, kind: "identity", values });
    if (a.ok && a.saved === "added") added++;
    else if (a.ok && a.saved === "known") known++;
    else if (a.error === "nothing-to-save") little++;
    else failed++;
    if (a.locked || a.queued) return say("eusafe is locked. Unlock it and ask again.");
  }
  const parts = [added + " brought into eusafe"];
  if (known) parts.push(known + " already there");
  if (little) parts.push(little + " left out (no name, or no street or postcode: too little to be an identity)");
  if (failed) parts.push(failed + " eusafe did not take");
  return say(parts.join(", ") + ". All of them are still in eubrowser.");
}

// ── From the page's side (EulockFillParent hands these on) ─────────────────

export async function onFocused(actor, data) {
  const win = actor.browsingContext.topChromeWindow;
  if (!win || actor.browsingContext.top !== win.gBrowser.selectedBrowser.browsingContext) return;
  if (!["password", "username", "otp", "form"].includes(data?.role)) return;
  const l = listOf(win), panel = win.document.getElementById("eubrowser-eulock-panel");
  const isOpen = panel?.state === "open" || panel?.state === "showing";
  const pressed = data.pressed === true;
  const key = [actor.browsingContext.id, actor.manager.innerWindowId, Number(data.field) || 0, data.role === "form" ? "form " + data.form?.kind : "login"].join(" ");
  const page = win.gBrowser.selectedBrowser.innerWindowID;
  if (pressed) l.quiet = null;
  else {
    // THE LIST NEVER CHANGES UNDER THE POINTER (docs/EUSAFE.md §14.13). A page moved the focus to another box while a
    // list was open: that list goes, and none comes by itself until the person presses or types somewhere again.
    if (isOpen && l.key !== null && l.key !== key) { l.quiet = page; l.turn++; panel.hidePopup(); return; }
    if (l.quiet === page || (isOpen && l.key === null)) return;
  }
  if (isOpen && l.key === key) return;      // the same box: its list is there
  if (isOpen) panel.hidePopup();
  l.key = key;
  const screen = { x: data.x, y: data.y };
  // a one-time code box: the phone's fresh code first (eusync's Nearby), whether or not eusafe fills here
  if (data.role === "otp" && (await offerPhoneCode(win, actor, screen))) return;
  if (!isOn()) {
    if (pressed && (data.role === "password" || data.role === "username") && noteOffer()) {
      offerAtBox(win, { screen, actor, field: data.role === "password" ? { role: "password", fresh: data.fresh === true, rules: cleanRules(data.rules) } : null });
    }
    return;
  }
  // an address or card field (what the page side says of it is untrusted and only draws the list)
  if (data.role === "form") { if (pressed) openForms(win, { screen, actor, form: cleanForm(data.form ? Object.assign({}, data.form, { field: data.field }) : null) }); return; }
  // what the page says of its box (untrusted): it only shapes a suggestion, never where anything goes
  const field = data.role === "password" ? { role: "password", fresh: data.fresh === true, rules: cleanRules(data.rules) } : null;
  openMenu(win, { screen, actor, field });
}

/** The focus left the box a list was made for, to something in that frame that takes nothing of eusafe's: the list goes. */
export function onLeft(actor) {
  const win = actor.browsingContext.topChromeWindow;
  if (!win) return;
  const l = listOf(win);
  if (!l.key?.startsWith(actor.browsingContext.id + " " + actor.manager.innerWindowId + " ")) return;
  l.turn++;
  l.key = "";
  const panel = win.document.getElementById("eubrowser-eulock-panel");
  if (panel && !panel.contains(win.document.activeElement)) panel.hidePopup();
}

export function onTyping(actor) {
  const win = actor.browsingContext.topChromeWindow;
  const panel = win?.document.getElementById("eubrowser-eulock-panel");
  if (panel && panel.state === "open" && !panel.contains(win.document.activeElement)) panel.hidePopup();
}

/** After a sign-in: offer to save it, unless eusafe already has exactly this. */
export async function onSubmitted(actor, data) {
  if (!isOn() || typeof data?.password !== "string" || !data.password) return;
  // The page process's own word for its address is not trusted. Both the
  // address and the tab are taken NOW: a sign-in moves on to the next page,
  // and this actor is gone once the requests below have been answered.
  const url = actor.manager.documentURI?.spec || "";
  const browser = actor.browsingContext.top.embedderElement;
  const win = actor.browsingContext.topChromeWindow;
  if (typeof data.user !== "string") data.user = "";
  const host = hostOf(url);
  if (!host || !speaksFor(actor.manager)) return;
  if (offeredJustNow(host + "\n" + data.user + "\n" + data.password)) return;
  const status = await Agent.ask({ op: "status" }, 3000);
  if (!status.ok || !status.enabled || !status.paired || !status.offerSave) return;
  const c = await Agent.ask({ op: "check", url, user: data.user, password: data.password });
  // A password eusafe made, already said yes to before the username was typed: it takes the username now, unasked.
  if (c.complete) { Agent.ask({ op: "save", url, user: data.user, password: data.password, title: host }); return; }
  // (an answer that is none, "slow-down" say, is no reason to ask the person anything)
  if (c.known || !c.ok || !browser || !win?.gBrowser) return;
  const box = win.gBrowser.getNotificationBox(browser);
  // This bar asks the same of the same password, now with the username: it takes the place of the one shown at the fill.
  const earlier = box.getNotificationWithValue(KEEP_BAR);
  if (earlier) box.removeNotification(earlier);
  // eusafe has this site and name only as an entry SHARED with other people (docs/EUSAFE.md §14.12): what is typed
  // here would reach them. So the bar says it is shared and with whom, and its first answer keeps the password the person's own.
  const shared = typeof c.shared === "string" && typeof c.id === "string" ? c : null;
  const withWhom = shared && typeof shared.with === "string" && shared.with ? shared.with.slice(0, 80) : "";
  const label = shared
    ? "\u201c" + shared.shared.slice(0, 80) + "\u201d in eusafe is shared" + (withWhom ? " with " + withWhom : "") + ": updating it gives " + (withWhom || "everyone it is shared with") +
      " this password. Save your login for " + host + " as your own?"
    : c.update ? "Update the password of \"" + c.update + "\" in eusafe?" : "Save your login for " + host + " to eusafe?";
  const save = extra => () => {
    Agent.ask(Object.assign({ op: "save", url, user: data.user, password: data.password, title: host }, extra))
      .then(a => { if (!a.ok || (!a.queued && !["added", "updated", "known"].includes(a.saved))) notSaved(box, "Your login for " + host + " was not saved in eusafe", a); });
    return false;
  };
  await ask(box, "eubrowser-eulock-save", label, shared
    ? [{ label: "Save as my own", callback: save({}) }, { label: "Update the shared one", callback: save({ shared: shared.id }) }, { label: "Not now", callback: () => false }]
    : [{ label: c.update ? "Update" : "Save", callback: save({}) }, { label: "Not now", callback: () => false }]);
}

/** For the passkey module (EulockPasskey.sys.mjs): the one panel, its parts and its rule, not a second copy of them. */
export const Parts = { panelFor, el, isOn, ARM_MS,
  /** The panel is taken for a question of its own: no list drawn for a box changes it, and one still on its way is dropped. */
  take(win) { begin(win); listOf(win).key = null; } };

export function hostOf(url) {
  try { return new URL(url).hostname.replace(/^www\./, ""); } catch (e) { return null; }
}

const STYLE = `
#eubrowser-eulock-panel .eulock-box { display: flex; flex-direction: column; gap: 2px; min-width: 260px; max-width: 360px; padding: 6px; }
#eubrowser-eulock-panel .eulock-title { margin: 2px 6px 6px; font-weight: 600; opacity: .8; }
#eubrowser-eulock-panel .eulock-note { margin: 4px 6px; }
#eubrowser-eulock-panel .eulock-row { display: flex; flex-direction: column; align-items: flex-start; text-align: start;
  border: 0; border-radius: 6px; padding: 6px 8px; background: transparent; color: inherit; font: inherit; }
#eubrowser-eulock-panel .eulock-row:hover, #eubrowser-eulock-panel .eulock-row:focus-visible { background: color-mix(in srgb, currentColor 12%, transparent); }
#eubrowser-eulock-panel .eulock-row { box-sizing: border-box; max-width: 100%; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
#eubrowser-eulock-panel .eulock-name, #eubrowser-eulock-panel .eulock-user { max-width: 100%; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
#eubrowser-eulock-panel .eulock-user { opacity: .7; font-size: .9em; }
#eubrowser-eulock-panel .eulock-search { margin: 6px 4px 2px; padding: 5px 7px; font: inherit; }
#eubrowser-eulock-panel .eulock-made { display: flex; flex-direction: column; gap: 4px; padding: 2px 0 4px; }
#eubrowser-eulock-panel .eulock-pw { margin: 2px 6px; padding: 6px 8px; border-radius: 6px; font-family: monospace; font-size: 1.05em;
  overflow-wrap: anywhere; user-select: text; -moz-user-select: text; cursor: text; background: color-mix(in srgb, currentColor 8%, transparent);
  max-height: 6em; overflow-y: auto; }
#eubrowser-eulock-panel .eulock-acts, #eubrowser-eulock-panel .eulock-len, #eubrowser-eulock-panel .eulock-sets {
  display: flex; flex-wrap: wrap; align-items: center; gap: 4px; margin: 0 4px; }
#eubrowser-eulock-panel .eulock-act { border: 0; border-radius: 6px; padding: 5px 9px; font: inherit; color: inherit;
  background: color-mix(in srgb, currentColor 10%, transparent); }
#eubrowser-eulock-panel .eulock-act:hover, #eubrowser-eulock-panel .eulock-act:focus-visible { background: color-mix(in srgb, currentColor 18%, transparent); }
#eubrowser-eulock-panel .eulock-act[disabled] { opacity: .4; }
#eubrowser-eulock-panel .eulock-range { flex: 1; min-width: 90px; }
#eubrowser-eulock-panel .eulock-len-label { opacity: .8; font-size: .9em; min-width: 6.5em; }
#eubrowser-eulock-panel .eulock-tick { display: inline-flex; align-items: center; gap: 4px; padding: 2px 6px; }
#eubrowser-eulock-panel .eulock-quiet { opacity: .7; font-size: .9em; }
#eubrowser-eulock-panel .eulock-note, #eubrowser-eulock-panel .eulock-title { user-select: text; -moz-user-select: text; }
#eubrowser-eulock-panel .eulock-scope { padding-block: 3px; opacity: .85; }
#eubrowser-eulock-panel .eulock-small { min-width: 200px; max-width: 320px; padding: 2px; gap: 0; font-size: .92em; }
#eubrowser-eulock-panel .eulock-small .eulock-title { margin: 1px 8px 0; font-weight: 400; font-size: .85em; opacity: .6; text-align: end; }
#eubrowser-eulock-panel .eulock-small .eulock-row { flex-direction: row; align-items: baseline; gap: 8px; padding: 4px 8px; border-radius: 4px; }
#eubrowser-eulock-panel .eulock-small .eulock-name { flex: 0 1 auto; }
#eubrowser-eulock-panel .eulock-small .eulock-user { flex: 1 1 0; min-width: 0; }
#eubrowser-eulock-panel .eulock-small .eulock-search { margin: 2px 4px 2px; padding: 2px 6px; font-size: .92em; border: 0; border-top: 1px solid color-mix(in srgb, currentColor 15%, transparent); background: transparent; color: inherit; outline: none; }
#eubrowser-eulock-panel .eulock-small .eulock-note { margin: 2px 8px; }
#eubrowser-eulock-button { list-style-image: image-set(url("resource://eubrowser-eulock/eusafe-locked-16.svg") 1x, url("resource://eubrowser-eulock/eusafe-locked-32.svg") 2x); }
#eubrowser-eulock-button[eusafe="unlocked"] { list-style-image: image-set(url("resource://eubrowser-eulock/eusafe-unlocked-16.svg") 1x, url("resource://eubrowser-eulock/eusafe-unlocked-32.svg") 2x); }
.eulock-bar-tick { display: inline-flex; align-items: center; gap: 4px; margin-inline-end: 8px; }
`;
