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
 *   - after signing in somewhere new, a bar: "Save … to eusafe?".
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
  Services.prefs.addObserver(PREF_ON, () => applyOnOff());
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

  const nodes = [el(doc, "p", "eulock-title", "eusafe · " + (host || ""))];
  if (!r.items.length) nodes.push(el(doc, "p", "eulock-note", "No login saved for " + host + "."));
  for (const item of r.items) nodes.push(row(doc, item, () => fill(win, panel, actor, url, item, false, false)));
  const search = el(doc, "input", "eulock-search");
  search.placeholder = "Another login…";
  const results = el(doc, "div");
  search.oninput = async () => {
    const q = search.value.trim();
    if (!q) return results.replaceChildren();
    const s = await Agent.ask({ op: "search", url, query: q });
    results.replaceChildren(...(s.items || []).map(it => row(doc, it, () => fill(win, panel, actor, url, it, !it.matches, true))));
  };
  if (!opts.screen || r.items.length) {
    nodes.push(search, results);
    render(...nodes);
    show();
  }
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
  openMenu(win, { screen, actor });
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
  if (c.known || !browser || !win?.gBrowser) return;
  const box = win.gBrowser.getNotificationBox(browser);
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
`;
