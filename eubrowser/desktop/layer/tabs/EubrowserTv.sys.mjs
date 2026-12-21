/* THE COMPUTER AS THE TV'S REMOTE (Jim, 2026-12-04: eutube's "cross-device remote control"; 2026-12-08: phone and TV
   "detect one another no set up needed"; eutube/docs/remote.md §5).

   On a YouTube video a small TV stands in the address bar; it opens this: the TVs on this network, or a code from the
   TV; then "Play this video" where it stands, the queue, play/pause, ten seconds either way, next, previous, volume,
   stop. Also: Tools and the app menu › "TV remote…", and a YouTube link's own menu › "Play on the TV". Works with eutube
   (SmartTube) and with YouTube's own app on a TV.

   NOTHING LEAVES BEFORE THE PERSON ASKS: the network is searched only while this panel is open with no TV linked, and
   YouTube's lounge (youtube.com) is spoken to only when a TV is chosen and while it is linked. No account and no cookie
   goes along: the TV's id, a random id for this browser and the name "eubrowser". A found TV is only ever asked at a
   plain address on this network (eu-tv-wire.mjs `local`). The link ends with "Unlink" or with eubrowser.

   Loaded like the other modules of this folder; inert in eumessages' instance (no EUBROWSER_LAUNCHER). */

import * as W from "resource://eubrowser-tabs/eu-tv-wire.mjs";
import { setTimeout, clearTimeout } from "resource://gre/modules/Timer.sys.mjs";

const HTML = "http://www.w3.org/1999/xhtml", ACTOR = "EubrowserTv";
const P_ID = "eubrowser.tv.id", P_KNOWN = "eubrowser.tv.known";
const NAME = "eubrowser", PANEL = "eubrowser-tv-panel", BUTTON = "eubrowser-tv-button";

/** Where things are asked; only the test (tests/tv_test.py) changes it, to a stand-in on this computer. */
export const where = {
  lounge: W.LOUNGE, group: W.GROUP, port: W.PORT, answer: W.answer, device: W.device, video: W.video,
  pages: ["https://www.youtube.com/*", "https://m.youtube.com/*", "https://music.youtube.com/*"],
  title: "https://www.youtube.com/oembed?format=json&url=",
};

// ── The network ─────────────────────────────────────────────────────────────

async function ask(url, { body, type, ms = 15000, local = false } = {}) {
  const stop = new AbortController(), t = setTimeout(() => stop.abort(), ms);
  try {
    const r = await fetch(url, { method: body == null ? "GET" : "POST", body, headers: type ? { "Content-Type": type } : {}, credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer", redirect: local ? "error" : "follow", signal: stop.signal });
    return { status: r.status, ok: r.ok, text: (await r.text()).slice(0, 262144), apps: r.headers.get("application-url") };
  } finally { clearTimeout(t); }
}
async function lounge(path, fields) {
  const r = await ask(where.lounge + path, { body: W.form(fields), type: "application/x-www-form-urlencoded" });
  if (!r.ok) throw new Error("YouTube answered " + r.status);
  return r.text;
}

/** Looks for TVs for four seconds; [found] hears each one that has a YouTube app. Answers when it is over. */
async function look(found, going) {
  const seen = new Set(), asks = [];
  const socket = Cc["@mozilla.org/network/udp-socket;1"].createInstance(Ci.nsIUDPSocket);
  socket.init(-1, false, Services.scriptSecurityManager.getSystemPrincipal());
  try {
    socket.asyncListen({
      onPacketReceived(_, m) {
        const a = going() && where.answer(m.data);
        const at = a && new URL(a.location).host;
        if (!at || seen.has(at) || seen.size >= 32) return;      // a device is asked once, however often it answers
        seen.add(at);
        asks.push(describe(a).then(tv => { if (tv && going()) found(tv); }, () => {}));
      },
      onStopListening() {},
    });
    const question = new TextEncoder().encode(W.search());
    for (let i = 0; i < 2 && going(); i++) {                     // twice: such a packet is easily lost
      socket.send(where.group, where.port, question);
      await new Promise(r => setTimeout(r, 1000));
    }
    for (let i = 0; i < 4 && going(); i++) await new Promise(r => setTimeout(r, 500));
  } finally { socket.close(); }
  await Promise.all(asks);
}

async function describe(a) {
  const d = await ask(a.location, { ms: 4000, local: true });
  const tv = d.ok && where.device(d.text, d.apps);
  if (!tv) return null;
  const state = await ask(tv.app, { ms: 4000, local: true });
  const app = state.ok && W.app(state.text);
  return app ? { usn: a.usn, name: tv.name || new URL(tv.app).hostname, app: tv.app, sure: W.sure(d.text, app) } : null;
}

/** Which screen a found TV is: it says so itself, or it is started with a code made up here and YouTube is asked whose that is. */
async function screenOf(tv, going) {
  // One TV may have answered for more than one program (W.oneEach): they are asked one after the other, the sure one
  // first and briefly (an app that registers a code does it in two or three seconds), the last for the whole wait, each
  // with a code of its own. The TV's own receiver is not started at all when the app links: starting it would put
  // another app in front. What is said when none links is what got furthest.
  const apps = [tv.app, ...(tv.also || [])];
  let furthest = null;
  for (let i = 0; i < apps.length && going(); i++) {
    try { return await screenAt(tv, apps[i], i < apps.length - 1 ? 5 : 8, going); }
    catch (e) { if (!furthest || (e.far || 0) >= (furthest.far || 0)) furthest = e; }
  }
  throw furthest || new Error(tv.name + " could not be linked.");
}
const failed = (far, text) => Object.assign(new Error(text), { far });
async function screenAt(tv, appUrl, tries, going) {
  const named = async () => {
    const s = await ask(appUrl, { ms: 4000, local: true }), app = s.ok && W.app(s.text);
    if (!app) throw failed(0, tv.name + " does not answer any more.");
    return app.screen && W.token(await lounge(W.TOKEN, { screen_ids: app.screen }).catch(() => ""), app.screen) ? { id: app.screen, name: tv.name } : null;
  };
  const at = await named();
  if (at) return at;
  const code = Services.uuid.generateUUID().toString().slice(1, -1);
  const r = await ask(appUrl, { body: W.launchBody(code), type: "text/plain; charset=utf-8", ms: 8000, local: true });
  if (!r.ok) throw failed(1, tv.name + " did not start its YouTube app.");
  for (let i = 0; i < tries && going(); i++) {
    await new Promise(r2 => setTimeout(r2, i ? 1500 : 800));
    const s = W.screen(await lounge(W.PAIR, { pairing_code: code }).catch(() => "")) || (await named().catch(() => null));
    if (s) return { id: s.id, name: tv.name };
  }
  throw failed(2, tv.name + " could not be linked. Many Android TVs answer for the TV itself and not for its YouTube app: open the app on the TV and try again, or use a code from it.");
}

// ── The link ────────────────────────────────────────────────────────────────

/** What is known of the TV: { tv: {id, name}, link: "joining" | "on" | "lost", why, phase, at, long, heardAt, video, title, volume } or null. */
let state = null, session = null;
const watchers = new Set();
function set(more) { state = more && { ...state, ...more }; for (const w of [...watchers]) try { w(); } catch (e) { console.error("eubrowser tv:", e); } }
export const now = () => state;

function known() { try { const l = JSON.parse(Services.prefs.getStringPref(P_KNOWN, "[]")); return Array.isArray(l) ? l.filter(t => t?.id && t?.name) : []; } catch { return []; } }
const keep = l => Services.prefs.setStringPref(P_KNOWN, JSON.stringify(l.slice(0, 12)));
function myId() {
  let id = Services.prefs.getStringPref(P_ID, "");
  if (!id) Services.prefs.setStringPref(P_ID, id = Services.uuid.generateUUID().toString().slice(1, -1));
  return id;
}

class Session {
  #tv; #token; #sid; #gsession; #last = -1; #rid = 10000 + Math.floor(Math.random() * 80000); #ofs = 0; #stop = new AbortController(); #queue = Promise.resolve();
  over = false;
  constructor(tv) { this.#tv = tv; this.run(); }
  close() { this.over = true; this.#stop.abort(); }
  #url(o) { return where.lounge + W.BIND + "?" + W.bind({ id: myId(), name: NAME, token: this.#token, rid: this.#rid++, sid: this.#sid, gsession: this.#gsession, last: this.#last, ...o }); }
  #lost(e) { if (this.over) return; this.close(); set({ link: "lost", why: e?.message || "the link ended" }); }

  #hear(list) {
    for (const m of list) {
      this.#last = Math.max(this.#last, m.index);
      if (m.name === "c") this.#sid = m.args[0];
      if (m.name === "S") this.#gsession = m.args[0];
      const h = W.heard(m);
      if (!h || this.over) continue;
      if (h.gone) { this.#lost(new Error("The TV left.")); return; }
      const told = "phase" in h ? { ...h, heardAt: Date.now() } : h;
      if (told.video && told.video !== state?.video) { told.title = ""; titleOf(told.video); }
      set(told);
    }
  }

  async run() {
    try {
      this.#token = W.token(await lounge(W.TOKEN, { screen_ids: this.#tv.id }), this.#tv.id);
      if (!this.#token) throw new Error("YouTube does not know this TV any more. Link it again.");
      const r = await ask(this.#url({}), { body: "count=0", type: "application/x-www-form-urlencoded" });
      if (!r.ok) throw new Error("YouTube answered " + r.status);
      this.#hear(W.chunks()(r.text));
      if (!this.#sid || !this.#gsession) throw new Error("YouTube gave no session.");
      if (this.over) return;
      set({ link: "on", why: "" });
      for (let fails = 0; !this.over; ) {
        try { await this.#listen(); fails = 0; }
        catch (e) {
          if (this.over) return;
          if (e.ended || ++fails > 4) throw e;
          await new Promise(r2 => setTimeout(r2, 1500 * fails));
        }
      }
    } catch (e) { this.#lost(e); }
  }

  /** The long request the TV's reports arrive on; it ends now and then and is asked again. */
  async #listen() {
    const began = Date.now();
    const r = await fetch(this.#url({ listen: true }), { credentials: "omit", cache: "no-store", referrerPolicy: "no-referrer", signal: this.#stop.signal });
    if ([400, 404, 410].includes(r.status)) throw Object.assign(new Error("The link ended."), { ended: true });
    if (!r.ok) throw new Error("YouTube answered " + r.status);
    const feed = W.chunks(), words = new TextDecoder(), reader = r.body.getReader();
    for (;;) {
      const { done, value } = await reader.read();
      if (done || this.over) break;
      this.#hear(feed(words.decode(value, { stream: true })));
    }
    if (Date.now() - began < 1000) await new Promise(r2 => setTimeout(r2, 1000));   // one that ends at once is not asked in a storm
  }

  /** In the order asked: one command is answered before the next goes. */
  send(what) {
    this.#queue = this.#queue.then(async () => {
      if (this.over || !this.#sid) return;
      const r = await ask(this.#url({}), { body: W.form(W.command(what, this.#ofs++)), type: "application/x-www-form-urlencoded" });
      if (!r.ok) throw new Error("YouTube answered " + r.status);
    }).catch(e => this.#lost(e));
    return this.#queue;
  }
}

/** The TV says which video, not what it is called: YouTube is asked, once per video, as any page with a video in it does. */
async function titleOf(video) {
  try {
    const r = await ask(where.title + encodeURIComponent("https://www.youtube.com/watch?v=" + video), { ms: 8000 });
    if (r.ok && state?.video === video) set({ title: W.clean(JSON.parse(r.text).title) });
  } catch (e) {}
}

let waiting = null;   // what to do once the TV is there: a link's "Play on the TV" with none linked
export function link(tv) {
  session?.close();
  keep([{ id: tv.id, name: tv.name }, ...known().filter(t => t.id !== tv.id)]);
  state = null; set({ tv: { id: tv.id, name: tv.name }, link: "joining", why: "", phase: "idle", at: 0, long: 0, heardAt: 0, video: null, title: "", volume: null });
  session = new Session(tv);
}
export function unlink() { session?.close(); session = null; waiting = null; set(null); }
export function say(what) {
  if (!session || state?.link !== "on") return;
  // shown at once; the TV's own report follows and has the last word
  const at = W.stands(state, Date.now() - state.heardAt);
  if (what === "play" || what === "pause") set({ phase: what === "play" ? "playing" : "paused", at, heardAt: Date.now() });
  else if (what.seek != null) set({ at: what.seek, heardAt: Date.now() });
  else if (what.volume != null) set({ volume: Math.round(what.volume) });
  session.send(what);
}
watchers.add(() => { if (state?.link === "on" && waiting) { const w = waiting; waiting = null; w(); } });

// ── The panel ───────────────────────────────────────────────────────────────

function el(doc, tag, cls, text) { const e = doc.createElementNS(HTML, tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; }
function act(doc, label, go, quiet) { const b = el(doc, "button", "tv-act" + (quiet ? " quiet" : ""), label); b.onclick = go; return b; }
const round = (doc, icon, label, go, big) => { const b = el(doc, "button", "tv-round" + (big ? " big" : "")); b.title = label; b.setAttribute("aria-label", label); b.append(icon.includes("/") ? Object.assign(el(doc, "span", "tv-icon"), { style: `--icon: url("${icon}")` }) : doc.createTextNode(icon)); b.onclick = go; return b; };

const pageVideo = win => where.video(win.gBrowser.selectedBrowser.currentURI?.spec);
async function page(win, what) {
  try { return (await win.gBrowser.selectedBrowser.browsingContext.currentWindowGlobal.getActor(ACTOR).sendQuery(what))?.at || 0; } catch (e) { return 0; }
}
/** The video of the tab in front goes on at the TV where it stands here, and stops here. */
async function playHere(win) { const v = pageVideo(win); if (v) say({ play: v, at: await page(win, "pause") }); }

function panelOf(win) {
  const doc = win.document;
  let p = doc.getElementById(PANEL);
  if (p) return p;
  p = doc.createXULElement("panel");
  p.id = PANEL; p.setAttribute("type", "arrow");
  const box = el(doc, "div", "tv-box");
  p.append(box);
  let run = 0, tick = 0, found = [], looking = false, trouble = "", drawn = "";

  const search = async () => {
    if (looking || state) return;
    const mine = ++run; looking = true; found = []; draw();
    // One TV, one row: a TV that answers for two programs is listed once, under the one whose link is sure.
    let each = [];
    try { await look(tv => { each = [...each.filter(t => t.usn !== tv.usn || t.app !== tv.app), tv]; found = W.oneEach(each); draw(); }, () => mine === run); } catch (e) { console.error("eubrowser tv: search", e); }
    if (mine === run) { looking = false; draw(); }
  };
  const choose = async tv => {
    const mine = ++run; looking = false; trouble = ""; box.setAttribute("busy", "true");
    try { const s = await screenOf(tv, () => mine === run); if (mine === run) link(s); }
    catch (e) { if (mine === run) { trouble = e.message; draw(); } }
    finally { box.removeAttribute("busy"); }
  };
  const byCode = async typed => {
    const code = W.code(typed);
    if (!code) { trouble = "The code is twelve digits, shown on the TV."; draw(); return; }
    trouble = "";
    try { const s = W.screen(await lounge(W.PAIR, { pairing_code: code })); if (!s) throw 0; link(s); }
    catch (e) { trouble = "No TV answers to that code. A code is good for a few minutes: ask the TV for a new one."; draw(); }
  };

  function unlinked() {
    const out = [el(doc, "div", "tv-title", waiting ? "Play on which TV?" : "Your TV")];
    const list = el(doc, "div", "tv-list");
    const had = known();
    for (const t of had) {
      const row = el(doc, "div", "tv-row"), b = act(doc, t.name, () => link(t)), x = round(doc, "×", "Forget " + t.name, () => { keep(known().filter(k => k.id !== t.id)); draw(); });
      b.classList.add("tv-wide"); row.append(b, x); list.append(row);
    }
    for (const t of found.filter(f => !had.some(h => h.name === f.name))) { const b = act(doc, t.name, () => choose(t)); b.classList.add("tv-wide"); b.append(el(doc, "span", "tv-quiet", "  on this network")); list.append(b); }
    out.push(list);
    const line = el(doc, "div", "tv-row tv-quiet", looking ? "Looking on this network…" : found.length ? "" : "No TV found on this network.");
    if (!looking) line.append(act(doc, "Look again", search, true));
    out.push(line);
    const row = el(doc, "form", "tv-row"), i = el(doc, "input", "tv-code");
    i.placeholder = "Or a code from the TV"; i.setAttribute("aria-label", "Code from the TV"); i.inputMode = "numeric"; i.value = box.querySelector(".tv-code")?.value || "";
    row.append(i, act(doc, "Link", () => {}));
    row.onsubmit = e => { e.preventDefault(); byCode(i.value); };
    out.push(row, el(doc, "div", "tv-quiet", "eutube: Settings, Remote control. YouTube's own app: Settings, Link with TV code."));
    if (trouble) out.push(el(doc, "div", "tv-trouble", trouble));
    return out;
  }

  function linked() {
    const s = state, on = s.link === "on";
    const head = el(doc, "div", "tv-row");
    head.append(el(doc, "div", "tv-title tv-wide", s.tv.name), act(doc, "Unlink", () => { unlink(); search(); }, true));
    const out = [head];
    if (!on) {
      const row = el(doc, "div", "tv-row tv-quiet", s.link === "joining" ? "Linking…" : s.why + " ");
      if (s.link === "lost") row.append(act(doc, "Link again", () => link(s.tv)));
      out.push(row);
      return out;
    }
    const v = pageVideo(win);
    if (v && v !== s.video) {
      const row = el(doc, "div", "tv-row");
      row.append(act(doc, "Play this video", () => playHere(win)), act(doc, "Add to the queue", () => say({ add: v }), true));
      out.push(row);
    }
    if (s.phase === "idle" && !s.video) { out.push(el(doc, "div", "tv-quiet", v ? "Nothing plays on the TV." : "Nothing plays on the TV. Open a YouTube video here to send it.")); }
    else {
      out.push(el(doc, "div", "tv-name", s.title || "Playing on the TV"));
      const seek = el(doc, "input", "tv-range tv-seek"); seek.type = "range"; seek.min = 0; seek.max = Math.max(1, s.long); seek.step = 1; seek.setAttribute("aria-label", "Place in the video");
      seek.onchange = () => { say({ seek: +seek.value }); };
      const times = el(doc, "div", "tv-row tv-quiet"); times.append(el(doc, "span", "tv-at tv-wide"), el(doc, "span", "", s.long ? W.clock(s.long) : ""));
      const by = d => () => say({ seek: Math.max(0, W.stands(state, Date.now() - state.heardAt) + d) });
      const keys = el(doc, "div", "tv-row tv-keys");
      keys.append(round(doc, "⏮\uFE0E", "Previous", () => say("previous")), round(doc, "−10", "Back ten seconds", by(-10)),
        s.phase === "paused" ? round(doc, "chrome://global/skin/media/play-fill.svg", "Play", () => say("play"), true) : round(doc, "chrome://global/skin/media/pause-fill.svg", "Pause", () => say("pause"), true),
        round(doc, "+10", "On ten seconds", by(10)), round(doc, "⏭\uFE0E", "Next", () => say("next")), round(doc, "⏹\uFE0E", "Stop", () => say("stop")));
      out.push(seek, times, keys);
    }
    const loud = el(doc, "label", "tv-row"), r = el(doc, "input", "tv-range tv-volume"); r.type = "range"; r.min = 0; r.max = 100; r.value = s.volume ?? 50; r.setAttribute("aria-label", "Volume on the TV");
    let last = 0; r.oninput = () => { const t = Date.now(); if (t - last > 300) { last = t; say({ volume: +r.value }); } }; r.onchange = () => say({ volume: +r.value });
    loud.append(el(doc, "span", "tv-quiet", "Volume"), r, el(doc, "span", "tv-quiet tv-loud", s.volume == null ? "" : String(s.volume)));
    out.push(loud);
    return out;
  }

  function place() {
    const s = state, seek = box.querySelector(".tv-seek");
    if (!s || !seek) return;
    const at = W.stands(s, Date.now() - s.heardAt);
    if (!seek.matches(":active")) seek.value = at;
    box.querySelector(".tv-at").textContent = W.clock(seek.matches(":active") ? seek.value : at);
  }

  /** Made anew only when what it is made of changed: a slider being dragged and a code being typed stay as they are. */
  function draw() {
    if (p.state !== "open" && p.state !== "showing") return;
    const of = JSON.stringify(state ? [state.tv, state.link, state.why, state.phase === "paused", state.phase === "idle", state.video, state.title, state.long, pageVideo(win)] : [known(), found, looking, trouble, !!waiting]);
    if (of !== drawn) {
      drawn = of;
      const typed = doc.activeElement?.classList?.contains("tv-code");
      box.replaceChildren(...(state ? linked() : unlinked()));
      if (typed) box.querySelector(".tv-code")?.focus();
    }
    const r = box.querySelector(".tv-volume");
    if (r && state?.volume != null && !r.matches(":active")) { r.value = state.volume; box.querySelector(".tv-loud").textContent = state.volume; }
    place();
  }

  p.addEventListener("popupshowing", e => { if (e.target !== p) return; drawn = ""; trouble = ""; watchers.add(draw); tick = win.setInterval(place, 500); win.setTimeout(() => { draw(); search(); }, 0); });
  p.addEventListener("popuphidden", e => { if (e.target !== p) return; run++; looking = false; watchers.delete(draw); win.clearInterval(tick); if (state?.link !== "joining") waiting = null; });
  p.addEventListener("keydown", e => {
    if (e.target.localName === "input" || state?.link !== "on") return;
    if (e.key === " " && e.target.localName !== "button") { e.preventDefault(); say(state.phase === "paused" ? "play" : "pause"); }
  });
  (doc.getElementById("mainPopupSet") || doc.documentElement).append(p);
  return p;
}

export function open(win) {
  const b = win.document.getElementById(BUTTON), p = panelOf(win);
  if (p.state === "open") { p.hidePopup(); return; }
  if (b && !b.hidden) p.openPopup(b, "bottomright topright");
  else p.openPopup(win.gURLBar?.textbox || win.gURLBar || win.document.documentElement, "bottomright topright");
}

/** [video] on the TV that is linked; with none, the panel asks which, and it plays once that one is there. */
function playOn(win, video, at = 0) {
  if (state?.link === "on") { say({ play: video, at }); return; }
  waiting = () => say({ play: video, at });
  if (state?.link === "lost") link(state.tv);
  const p = panelOf(win);
  if (p.state !== "open") open(win);
}

// ── In each window ──────────────────────────────────────────────────────────

const STYLE = `
#${PANEL} .tv-box { display: flex; flex-direction: column; gap: 8px; width: 320px; padding: 10px 12px; font: menu; }
#${PANEL} .tv-box[busy] { opacity: .6; cursor: progress; }
#${PANEL} .tv-title { font-weight: 600; } #${PANEL} .tv-title, #${PANEL} .tv-name, #${PANEL} .tv-trouble { user-select: text; -moz-user-select: text; overflow-wrap: anywhere; }
#${PANEL} .tv-quiet { opacity: .75; font-size: .92em; } #${PANEL} .tv-list { display: flex; flex-direction: column; gap: 4px; max-height: 240px; overflow-y: auto; }
#${PANEL} .tv-list:empty { display: none; }
#${PANEL} .tv-row { display: flex; align-items: center; gap: 6px; margin: 0; } #${PANEL} .tv-keys { justify-content: center; }
#${PANEL} .tv-wide { flex: 1; min-width: 0; text-align: start; } #${PANEL} .tv-range { flex: 1; min-width: 0; margin: 0; accent-color: #D4860A; }
#${PANEL} .tv-loud { min-width: 2em; text-align: end; }
#${PANEL} .tv-act, #${PANEL} .tv-round { border: 0; border-radius: 8px; padding: 6px 10px; font: inherit; color: inherit; background: color-mix(in srgb, currentColor 10%, transparent); }
#${PANEL} .tv-act.quiet { background: transparent; opacity: .85; } #${PANEL} .tv-round { padding: 0; min-width: 34px; height: 34px; }
#${PANEL} .tv-round.big { min-width: 44px; height: 44px; border-radius: 22px; background: #D4860A; color: #14110E; }
#${PANEL} button:hover, #${PANEL} button:focus-visible { background: color-mix(in srgb, currentColor 18%, transparent); } #${PANEL} .tv-round.big:is(:hover, :focus-visible) { background: #E29A24; }
#${PANEL} .tv-icon { display: inline-block; width: 20px; height: 20px; vertical-align: middle; background: currentColor; mask: var(--icon) center / contain no-repeat; }
#${PANEL} .tv-code { flex: 1; min-width: 0; padding: 6px 8px; font: inherit; }
#${BUTTON}[linked] { color: #D4860A; }
`;

function onWindow(win) {
  const doc = win.document;
  if (!win.gBrowser || doc.getElementById(BUTTON)) return;
  const style = doc.createProcessingInstruction("xml-stylesheet", 'href="data:text/css,' + encodeURIComponent(STYLE) + '" type="text/css"');
  doc.insertBefore(style, doc.documentElement);
  // beside the star: only where there is something for it to do
  const spot = doc.getElementById("page-action-buttons");
  if (spot) {
    const b = doc.createXULElement("hbox"), i = doc.createXULElement("image");
    b.id = BUTTON; b.className = "urlbar-page-action"; b.setAttribute("role", "button"); b.hidden = true;
    b.setAttribute("tooltiptext", "Play on the TV"); b.setAttribute("aria-label", "Play on the TV");
    i.className = "urlbar-icon"; i.setAttribute("src", "chrome://browser/skin/device-tv.svg"); i.style.listStyleImage = 'url("chrome://browser/skin/device-tv.svg")';
    b.append(i); spot.append(b);
    b.addEventListener("click", e => { if (e.button === 0) open(win); });
    b.addEventListener("keypress", e => { if (e.key === "Enter" || e.key === " ") open(win); });
    const show = () => { b.hidden = !state && !pageVideo(win); b.toggleAttribute("linked", state?.link === "on"); };
    const progress = { onLocationChange: show };
    win.gBrowser.addProgressListener(progress); watchers.add(show); show();
    win.addEventListener("unload", () => { watchers.delete(show); }, { once: true });
  }
  // a YouTube link's menu
  const menu = doc.getElementById("contentAreaContextMenu");
  if (menu) {
    const m = doc.createXULElement("menuitem"); m.id = "eubrowser-tv-link"; m.setAttribute("label", "Play on the TV"); m.hidden = true;
    (doc.getElementById("context-openlinkprivate") || doc.getElementById("context-openlink"))?.after(m) ?? menu.append(m);
    let video = null;
    menu.addEventListener("popupshowing", e => { if (e.target === menu) { const c = win.gContextMenu; video = c?.onLink ? where.video(c.linkURL) : null; m.hidden = !video; } });
    m.addEventListener("command", () => { if (video) playOn(win, video); });
  }
}

let started = false;
export function init() {
  if (started || !Services.env.get("EUBROWSER_LAUNCHER")) return;
  started = true;
  ChromeUtils.registerWindowActor(ACTOR, {
    child: { esModuleURI: "resource://eubrowser-tabs/EubrowserTvChild.sys.mjs" },
    matches: where.pages,
    // web pages may hold it: it answers where the page's video stands, and nothing it says is acted on but that number
    safeForUntrustedWebProcess: true,
  });
  for (const win of Services.wm.getEnumerator("navigator:browser")) onWindow(win);
  Services.obs.addObserver(win => { try { onWindow(win); } catch (e) { console.error("eubrowser tv: window", e); } }, "browser-delayed-startup-finished");
}
