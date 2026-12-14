/* eubrowser × eusafe — filling logins from eusafe (docs/EUSAFE.md).
 *
 * Part of eubrowser's LAYER: loaded by eubrowser.cfg, laid beside the engine
 * by the launcher, never a change to Firefox itself. It does NOTHING unless
 * the person switched on "Fill logins from eusafe" (eubrowser options), which
 * sets eubrowser.eulock.fill — so with it off eubrowser is exactly Firefox.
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
 * And what the person stops seeing: while eusafe's filling is truly in use
 * here (the switch on AND this browser paired with an eusafe that lets it
 * fill), Firefox's own password manager stands down, because two of them at
 * one box conflict (Jim, 2026-12-14). See "Firefox's own stands down".
 */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  NetUtil: "resource://gre/modules/NetUtil.sys.mjs",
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
const WIDGET = "eubrowser-eulock-button";
const HTML = "http://www.w3.org/1999/xhtml";

// ── Talking to eusafe ──────────────────────────────────────────────────────

export const Agent = {
  socketPath() {
    const runtime = Services.env.get("XDG_RUNTIME_DIR");
    const base = runtime || PathUtils.join(Services.dirsvc.get("Home", Ci.nsIFile).path, ".cache");
    return PathUtils.join(base, "eusafe", "agent.sock");
  },

  /** One request → one answer. Never throws: an unreachable eusafe is { ok:false, error:"unreachable" }. */
  ask(request, timeoutMs = 10000) {
    const token = Services.prefs.getStringPref(PREF_TOKEN, "");
    return askSocket(this.socketPath(), Object.assign({ token }, request), timeoutMs);
  },

  /** Pair once; the person answers in eusafe (up to two minutes). */
  async pair() {
    const r = await this.ask({ op: "pair", name: "eubrowser" }, 150000);
    if (r.ok && r.token) Services.prefs.setStringPref(PREF_TOKEN, r.token);
    return r;
  },

  /** Start eusafe if it isn't running (its installed launcher). */
  launch() {
    for (const path of ["/opt/eusafe/bin/eusafe", PathUtils.join(Services.dirsvc.get("Home", Ci.nsIFile).path, ".local", "bin", "eusafe")]) {
      try {
        const f = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
        f.initWithPath(path);
        if (!f.exists()) continue;
        const p = Cc["@mozilla.org/process/util;1"].createInstance(Ci.nsIProcess);
        p.init(f);
        p.run(false, [], 0);
        return true;
      } catch (e) {}
    }
    return false;
  },
};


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
  const r = await Nearby.code();
  if (!r) return false;
  const panel = panelFor(win);
  const doc = win.document;
  const b = el(doc, "button", "eulock-row");
  b.append(el(doc, "span", "eulock-name", "Code from your phone: " + r.code), el(doc, "span", "eulock-user", r.from || ""));
  b.onclick = async () => {
    try { await actor.sendQuery("EulockFill:Code", { code: r.code }); } catch (e) { console.error("eubrowser: code fill failed", e); }
    panel.hidePopup();
  };
  panel.firstChild.replaceChildren(b);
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
// a login box. Addresses and cards are not eusafe's and are left alone.
//
// Reversible and honest: what each setting was is written down first
// (eubrowser.eulock.stoodDown, ours), and exactly that is put back when the
// filling is switched off, the browser is no longer paired, or the person
// chooses "Keep eubrowser's own password saving too". A setting the person
// changes themselves meanwhile is theirs: it is not set again, and not
// "restored" over. Nothing is touched for a person who does not use eusafe.
// Passwords Firefox already saved are not touched at all (about:logins).

const OWN = [
  ["signon.rememberSignons", false],
  ["signon.autofillForms", false],
  ["signon.generation.enabled", false],
  ["signon.firefoxRelay.feature", "disabled"],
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

/** Bring Firefox's own login settings in line with whether eusafe's filling is in use. Cheap; called on every change. */
export function standDown() {
  const p = Services.prefs;
  const want = isOn() && p.getBoolPref(PREF_PAIRED, false) && !!p.getStringPref(PREF_TOKEN, "") && !p.getBoolPref(PREF_KEEP_OWN, false);
  let stood = null;
  try { stood = JSON.parse(p.getStringPref(PREF_STOOD, "") || "null"); } catch (e) {}
  if (want && !stood) {
    const was = {};
    for (const [name, off] of OWN) {
      if (prefGet(name) === undefined) continue;          // an engine without it
      // had: the person's own value before (null: none, the default stood); set: what was put in its place
      was[name] = { had: p.prefHasUserValue(name) ? prefGet(name) : null, set: off };
      prefSet(name, off);
    }
    p.setStringPref(PREF_STOOD, JSON.stringify(was));
  } else if (!want && stood) {
    for (const [name, w] of Object.entries(stood)) {
      if (!OWN.some(o => o[0] === name) || !w || prefGet(name) !== w.set) continue;   // changed since by the person: theirs
      if (w.had === null || w.had === undefined) p.clearUserPref(name); else prefSet(name, w.had);
    }
    p.clearUserPref(PREF_STOOD);
  }
}

/** What eusafe says of this browser, kept (an eusafe that isn't running says nothing, and nothing changes). */
function noteStatus(status) {
  if (status && status.ok) {
    const paired = !!(status.enabled && status.paired);
    if (Services.prefs.getBoolPref(PREF_PAIRED, false) !== paired) Services.prefs.setBoolPref(PREF_PAIRED, paired);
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
        input: { createActor: false },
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

  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { console.error("eusafe: window setup failed", e); } }, "browser-delayed-startup-finished");
  Services.prefs.addObserver(PREF_ON, () => { applyOnOff(); refreshStatus(); });
  Services.prefs.addObserver(PREF_TOKEN, () => refreshStatus());
  Services.prefs.addObserver(PREF_KEEP_OWN, () => standDown());
  let asked = false;
  Services.obs.addObserver(() => { if (!asked) { asked = true; refreshStatus(); } }, "browser-delayed-startup-finished");
}

function isOn() { return Services.prefs.getBoolPref(PREF_ON, false); }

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
      onCommand: e => openMenu(e.target.documentGlobal || e.target.ownerGlobal, { anchor: e.target }),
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
    (doc.getElementById("mainPopupSet") || doc.documentElement).appendChild(panel);
  }
  return panel;
}

function el(doc, tag, cls, text) {
  const e = doc.createElementNS(HTML, tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
}

/**
 * Open the menu for the selected tab. [opts.anchor] = toolbar button,
 * [opts.screen] = {x,y} under a login box, [opts.actor] = the frame whose box
 * it is (else the frame with login boxes is found).
 */
export async function openMenu(win, opts) {
  if (!isOn()) return;
  const panel = panelFor(win);
  const box = panel.firstChild;
  const doc = win.document;
  const render = (...nodes) => { box.replaceChildren(...nodes); };
  const show = () => {
    if (panel.state === "open" || panel.state === "showing") return;
    if (opts.screen) panel.openPopupAtScreen(opts.screen.x, opts.screen.y, false);
    else if (opts.anchor) panel.openPopup(opts.anchor, "bottomright topright");
    else panel.openPopup(win.gURLBar?.textbox || doc.documentElement, "bottomleft topleft");
  };

  const actor = opts.actor || (await findLoginFrame(win));
  const url = actor ? actor.manager.documentURI?.spec : win.gBrowser.currentURI.spec;
  if (!/^https?:/.test(url || "")) { if (!opts.screen) { render(el(doc, "p", "eulock-note", "Nothing to fill on this page.")); show(); } return; }
  const host = hostOf(url);

  const status = await Agent.ask({ op: "status" }, 3000);
  noteStatus(status);
  if (status.error === "unreachable" || status.error === "timeout") {
    if (opts.screen) return;                      // never pop up uninvited when eusafe isn't there
    const open = el(doc, "button", "eulock-row", "Open eusafe");
    open.onclick = () => { Agent.launch(); panel.hidePopup(); };
    render(el(doc, "p", "eulock-note", "eusafe isn't running on this computer."), open);
    return show();
  }
  if (!status.enabled) {
    if (opts.screen) return;
    render(el(doc, "p", "eulock-note", "eusafe isn't letting browsers fill. Switch it on in eusafe › Settings › Filling in eubrowser."));
    return show();
  }
  if (opts.screen && !status.inline) return;
  if (!status.paired) {
    if (opts.screen) return;
    const go = el(doc, "button", "eulock-row", "Connect to eusafe");
    go.onclick = async () => {
      render(el(doc, "p", "eulock-note", "Allow eubrowser in the eusafe window…"));
      const r = await Agent.pair();
      if (r.ok) openMenu(win, opts);
      else render(el(doc, "p", "eulock-note", r.error === "declined" ? "Not allowed in eusafe." : "eusafe didn't answer."));
    };
    render(el(doc, "p", "eulock-note", "Connect eubrowser to eusafe once — eusafe asks you to allow it."), go);
    return show();
  }

  // Under a login box while locked: one quiet line, not eusafe leaping forward.
  if (opts.screen && status.locked && !opts.force) {
    const go = el(doc, "button", "eulock-row", "eusafe is locked — unlock to fill");
    go.onclick = () => openMenu(win, Object.assign({}, opts, { force: true }));
    render(go);
    return show();
  }

  const r = await Agent.ask({ op: "logins", url });
  if (r.locked) {
    render(el(doc, "p", "eulock-note", "Unlock eusafe to fill " + (host || "this page") + "…"));
    show();
    // Carry on by itself once the person has unlocked (up to two minutes).
    for (let i = 0; i < 120 && panel.state === "open"; i++) {
      await new Promise(res => setTimeout(res, 1000));
      const s = await Agent.ask({ op: "status" }, 3000);
      if (s.ok && !s.locked) return openMenu(win, Object.assign({}, opts, { actor }));
    }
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

  const nodes = [el(doc, "p", "eulock-title", "eusafe · " + (host || ""))];
  if (made && field.fresh) nodes.push(made);
  if (!r.items.length && !(made && opts.screen)) nodes.push(el(doc, "p", "eulock-note", "No login saved for " + host + "."));
  for (const item of r.items) nodes.push(row(doc, item, () => fill(win, panel, actor, url, item, false, false)));
  if (made && !field.fresh) nodes.push(made);
  const search = el(doc, "input", "eulock-search");
  search.placeholder = "Another login…";
  const results = el(doc, "div");
  search.oninput = async () => {
    const q = search.value.trim();
    if (!q) return results.replaceChildren();
    const s = await Agent.ask({ op: "search", url, query: q });
    results.replaceChildren(...(s.items || []).map(it => row(doc, it, () => fill(win, panel, actor, url, it, !it.matches, true))));
  };
  // under a box, by itself: only with something to offer (a saved login, a held password, a suggestion)
  if (!opts.screen || r.items.length || (made && made.childNodes.length)) {
    nodes.push(search, results);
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

function copySecret(text) {
  const h = Cc["@mozilla.org/widget/clipboardhelper;1"].getService(Ci.nsIClipboardHelper);
  try { h.copyString(text, null, Ci.nsIClipboardHelper.Sensitive); } catch (e) { h.copyString(text); }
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
    const h = await Agent.ask({ op: "hold", url: ctx.url, id: c.id, copied: !!copy });
    if (!h.ok || h.locked || !h.held) { st.error = failed(h); return draw(); }
    const target = ctx.actor || (await findLoginFrame(win));
    let user = "";
    if (copy) copySecret(c.password);
    else if (target) {
      try { user = (await target.sendQuery("EulockFill:Made", { password: c.password }))?.user || ""; } catch (e) { console.error("eusafe: fill failed", e); }
    }
    panel.hidePopup();
    offerKeep(win, target, ctx.url, h.held, h.logins || ctx.logins, user, ctx.status);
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
      shownPw.addEventListener("copy", () => { Agent.ask({ op: "hold", url: ctx.url, id: c.id, copied: true }); });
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
          const target = ctx.actor || (await findLoginFrame(win));
          let user = "";
          if (target) {
            try { user = (await target.sendQuery("EulockFill:Made", { password: pw }))?.user || ""; } catch (e) { console.error("eusafe: fill failed", e); }
          }
          panel.hidePopup();
          offerKeep(win, target, ctx.url, h, ctx.logins, user, ctx.status);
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
  const list = Array.isArray(logins) ? logins : [];
  // (a username typed here that no saved login has is a new account, never an update)
  const into = user ? list.find(l => l.user === user) || null : list.length === 1 ? list[0] : null;
  const yes = intoId => () => { keepHeld(actor, url, held, user, intoId); return false; };
  const buttons = into
    ? [{ label: "Update \u201c" + into.title + "\u201d", callback: yes(into.id) }, { label: "Save as a new login", callback: yes(null) }]
    : [{ label: "Save as a login", callback: yes(null) }];
  buttons.push({ label: "Not now", callback: () => false });
  const bar = await box.appendNotification(KEEP_BAR,
    { label: "eusafe keeps the password made for " + host + ". Save it as a login?", priority: box.PRIORITY_INFO_MEDIUM }, buttons);
  if (bar) bar.persistence = 3;
}

function row(doc, item, onClick) {
  const b = el(doc, "button", "eulock-row");
  b.append(el(doc, "span", "eulock-name", item.title), el(doc, "span", "eulock-user", item.user || ""));
  b.onclick = onClick;
  return b;
}

async function fill(win, panel, actor, url, item, elsewhere, fromSearch) {
  let remember = false;
  if (elsewhere) {
    const host = hostOf(url);
    const check = { value: true };
    const ok = Services.prompt.confirmCheck(win, "Fill it here?",
      "\"" + item.title + "\" isn't saved for " + host + ". If you didn't expect to sign in to " + host +
      ", stop: a look-alike page is how passwords get stolen.", "Offer it for " + host + " from now on", check);
    if (!ok) return;
    remember = check.value;
  }
  const s = await Agent.ask({ op: "secret", url, id: item.id, elsewhere, remember });
  if (!s.ok) { panel.firstChild.replaceChildren(el(win.document, "p", "eulock-note", "eusafe said: " + s.error)); return; }
  const target = actor || (await findLoginFrame(win));
  if (target) {
    try { await target.sendQuery("EulockFill:Fill", { user: s.user, password: s.password, totp: s.totp }); } catch (e) { console.error("eusafe: fill failed", e); }
  }
  panel.hidePopup();
}

/** The frame in the selected tab that has login boxes (the focused one first). */
async function findLoginFrame(win) {
  const top = win.gBrowser.selectedBrowser.browsingContext;
  let best = null;
  for (const bc of top.getAllBrowsingContextsInSubtree()) {
    const actor = bc.currentWindowGlobal?.getActor?.("EulockFill");
    if (!actor) continue;
    try {
      const r = await actor.sendQuery("EulockFill:Find");
      if (r?.fields && (!best || r.focused)) { best = actor; if (r.focused) break; }
    } catch (e) { console.error("eusafe: couldn't look into a frame", e); }
  }
  return best;
}

// ── From the page's side (EulockFillParent hands these on) ─────────────────

export async function onFocused(actor, data) {
  const win = actor.browsingContext.topChromeWindow;
  if (!win || actor.browsingContext.top !== win.gBrowser.selectedBrowser.browsingContext) return;
  const screen = { x: data.x, y: data.y };
  // a one-time code box: the phone's fresh code first (eusync's Nearby), whether or not eusafe fills here
  if (data?.role === "otp" && (await offerPhoneCode(win, actor, screen))) return;
  if (!isOn()) return;
  // what the page says of its box (untrusted): it only shapes a suggestion, never where anything goes
  const field = data?.role === "password" ? { role: "password", fresh: data.fresh === true, rules: cleanRules(data.rules) } : null;
  openMenu(win, { screen, actor, field });
}

export function onTyping(actor) {
  const win = actor.browsingContext.topChromeWindow;
  const panel = win?.document.getElementById("eubrowser-eulock-panel");
  if (panel && panel.state === "open" && !panel.contains(win.document.activeElement)) panel.hidePopup();
}

const offered = new Map();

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
  if (!host) return;
  const key = host + "\n" + data.user + "\n" + data.password;
  if (Date.now() - (offered.get(key) || 0) < 60000) return;
  offered.set(key, Date.now());
  const status = await Agent.ask({ op: "status" }, 3000);
  if (!status.ok || !status.enabled || !status.paired || !status.offerSave) return;
  const c = await Agent.ask({ op: "check", url, user: data.user, password: data.password });
  // A password eusafe made, already said yes to before the username was typed: it takes the username now, unasked.
  if (c.complete) { Agent.ask({ op: "save", url, user: data.user, password: data.password, title: host }); return; }
  if (c.known || !browser || !win?.gBrowser) return;
  const box = win.gBrowser.getNotificationBox(browser);
  // This bar asks the same of the same password, now with the username: it takes the place of the one shown at the fill.
  const earlier = box.getNotificationWithValue(KEEP_BAR);
  if (earlier) box.removeNotification(earlier);
  const label = c.update ? "Update the password of \"" + c.update + "\" in eusafe?" : "Save your login for " + host + " to eusafe?";
  const bar = await box.appendNotification("eubrowser-eulock-save", { label, priority: box.PRIORITY_INFO_MEDIUM }, [
    {
      label: c.update ? "Update" : "Save",
      callback: () => {
        Agent.ask({ op: "save", url, user: data.user, password: data.password, title: host });
        return false;
      },
    },
    { label: "Not now", callback: () => false },
  ]);
  // Signing in moves to the next page, and a bar normally goes with the page
  // it was shown on: keep it through the sign-in's page changes.
  if (bar) bar.persistence = 3;
}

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
`;
