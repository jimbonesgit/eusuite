/* THE WORDS A TV UNDERSTANDS, for eubrowser's TV remote (EubrowserTv.sys.mjs): pure text in, pure text out, no network
   and nothing of the browser's, so the rules run in any Node (tests/tv_wire_test.mjs).

   The same words as eutube's phone remote, from the same sources (eutube/…/core/Dial.kt and LoungeWire.kt;
   eutube/docs/remote.md): DIAL finds a TV on this network and asks its YouTube app which screen it is; YouTube's
   "lounge" carries the commands and what the TV reports. SmartTube (eutube on the TV) and YouTube's own TV app listen
   to both. Change one side, change the other. */

// ── Finding a TV (DIAL) ─────────────────────────────────────────────────────

export const GROUP = "239.255.255.250", PORT = 1900;
const ST = "urn:dial-multiscreen-org:service:dial:1";

export const search = () => `M-SEARCH * HTTP/1.1\r\nHOST: ${GROUP}:${PORT}\r\nMAN: "ssdp:discover"\r\nMX: 2\r\nST: ${ST}\r\n\r\n`;

/** [url] when it is plain http at a literal private IPv4 address; null for a name, loopback, the internet, a user part. */
export function local(url) {
  const text = String(url ?? "").trim();
  const m = /^http:\/\/(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?::(\d{1,5}))?(\/[^\s#]*)?$/i.exec(text);
  if (!m || text.length > 400) return null;
  const [a, b, c, d] = m.slice(1, 5).map(Number);
  if ([a, b, c, d].some(n => n > 255) || (m[5] && (+m[5] < 1 || +m[5] > 65535))) return null;
  return a === 10 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || (a === 169 && b === 254) ? text : null;
}

/** One answer to the search: where the device describes itself, and the id it announces. */
export function answer(text) {
  const lines = String(text).split(/\r?\n/);
  if (!/^HTTP\/1\.\d 200\b/.test((lines[0] || "").trim())) return null;
  const h = {};
  for (const l of lines.slice(1)) { const i = l.indexOf(":"); if (i > 0) h[l.slice(0, i).trim().toLowerCase()] ??= l.slice(i + 1).trim(); }
  const location = h.st === ST ? local(h.location) : null;
  return location ? { location, usn: clean((h.usn || "").split("::")[0]) || location } : null;
}

export const clean = s => String(s ?? "").replace(/[\u0000-\u001f\u007f-\u009f]/g, "").trim().slice(0, 80);

const unxml = s => s.replace(/<!\[CDATA\[(.*?)\]\]>/gs, "$1").replace(/&(lt|gt|quot|apos|amp);/g, (_, n) => ({ lt: "<", gt: ">", quot: '"', apos: "'", amp: "&" })[n]);
const tag = (xml, name) => { const m = new RegExp(`<(?:[\\w.-]+:)?${name}(?:\\s[^>]*)?>([^<]*(?:<!\\[CDATA\\[.*?\\]\\]>[^<]*)*)</(?:[\\w.-]+:)?${name}\\s*>`, "is").exec(xml); return m ? unxml(m[1]).trim() : ""; };

/** The device's description with its Application-URL header: the name to show, and where its YouTube app answers. */
export function device(xml, applicationUrl) {
  const apps = local(applicationUrl);
  return apps ? { name: clean(tag(xml, "friendlyName")), app: apps.replace(/\/+$/, "") + "/YouTube" } : null;
}

/** The YouTube app's state at a TV; null when it is not that app. */
export function app(xml) {
  if (!/<(?:[\w.-]+:)?service[\s>]/i.test(xml) || tag(xml, "name").toLowerCase() !== "youtube") return null;
  const id = tag(xml, "screenId");
  return { running: tag(xml, "state").toLowerCase() === "running", screen: /^[\w-]{1,128}$/.test(id) ? id : null };
}

/** What SmartTube's DIAL server, and so eutube's on a TV, writes as its maker; and who made the device that answered. */
export const OURS = "SmartTube";
export const maker = xml => clean(tag(xml, "manufacturer"));

/** What answered is SmartTube or eutube, or names its screen already: its link is the quick and sure one. */
export const sure = (description, state) => !!state?.screen || maker(description).toLowerCase() === OURS.toLowerCase();

const host = url => /^http:\/\/([^/:]+)/i.exec(String(url))?.[1] ?? String(url);

/**
 * ONE TV, ONE ROW (eutube's Dial.oneEach; eutube/docs/remote.md §23). An Android TV with SmartTube or eutube on it
 * answers the search twice: once for the app, once for the TV itself (its built-in cast receiver), and the second takes
 * a launch without ever saying which screen it is. What answers at one address is one television: the one whose link
 * is sure goes first and gives the row its name and id, the others are kept in [also] to be asked after it.
 */
export function oneEach(found) {
  const by = new Map();
  for (const tv of found) { const h = host(tv.app); by.set(h, [...(by.get(h) || []), tv]); }
  return [...by.values()].map(same => {
    const first = same.find(t => t.sure) || same[0];
    const also = [...new Set([...same.filter(t => t !== first).flatMap(t => [t.app, ...(t.also || [])]), ...(first.also || [])])].filter(a => a !== first.app);
    return { ...first, also };
  });
}

export const launchBody = code => "pairingCode=" + encodeURIComponent(code) + "&theme=cl";

// ── Talking to it (YouTube's lounge) ────────────────────────────────────────

export const LOUNGE = "https://www.youtube.com/api/lounge/";
export const PAIR = "pairing/get_screen", TOKEN = "pairing/get_lounge_token_batch", BIND = "bc/bind";

export const form = fields => Object.entries(fields).map(([k, v]) => encodeURIComponent(k) + "=" + encodeURIComponent(v)).join("&");
const json = s => { try { return JSON.parse(s); } catch { return null; } };
const str = v => (typeof v === "string" || typeof v === "number") && String(v) !== "" ? String(v) : null;

/** A code as the person types it from the TV: its digits; null while it cannot be one. */
export function code(typed) { const d = String(typed).replace(/[\s-]/g, ""); return /^\d{9,14}$/.test(d) ? d : null; }

/** The answer to a code: which screen it is. */
export function screen(text) {
  const s = json(text)?.screen, id = str(s?.screenId);
  return id && str(s.loungeToken) ? { id, name: clean(s.name) || id, token: s.loungeToken } : null;
}

/** The answer to a screen's id: the token the lounge is spoken to with. */
export function token(text, id) {
  const all = json(text)?.screens;
  if (!Array.isArray(all)) return null;
  return str((all.find(s => s?.screenId === id) || (all.length === 1 ? all[0] : null))?.loungeToken);
}

/** The query of every request on the session: opening it (no [sid]), listening on it, or saying a command. */
export function bind({ id, name, token, rid, sid, gsession, listen, last = -1 }) {
  const q = { device: "REMOTE_CONTROL", id, name, app: "youtube-desktop", mdxVersion: "3", loungeIdToken: token, VER: "8", v: "2", CVER: "1" };
  if (sid) q.SID = sid;
  if (gsession) q.gsessionid = gsession;
  if (listen) Object.assign(q, { RID: "rpc", CI: "0", TYPE: "xmlhttp", AID: String(Math.max(0, last)) });
  else { q.RID = String(rid); if (sid && last >= 0) q.AID = String(last); }
  return form(q);
}

/** A command as the fields a TV reads back. [what]: { play: videoId, at } · { add: videoId } · { seek: seconds } · { volume } · a word. */
export function command(what, ofs) {
  const f = { count: "1", ofs: String(ofs) };
  const put = (sc, more = {}) => { f.req0__sc = sc; for (const [k, v] of Object.entries(more)) f["req0_" + k] = String(v); return f; };
  const whole = s => Math.max(0, Math.floor(s || 0));
  if (what === "stop") return put("stopVideo");
  if (typeof what === "string") return put(what);       // play, pause, next, previous
  if (what.play) return put("setPlaylist", { videoId: what.play, currentTime: whole(what.at), currentIndex: 0, videoIds: what.play });
  if (what.add) return put("addVideo", { videoId: what.add });
  if ("seek" in what) return put("seekTo", { newTime: whole(what.seek) });
  return put("setVolume", { volume: Math.min(100, Math.max(0, Math.round(what.volume))) });
}

/**
 * The session's stream cut into messages: a count, a line end, then a JSON list of [number, [name, …]], over and over, in
 * pieces of any size. Lists are found by their brackets, so the count is never trusted.
 */
export function chunks() {
  let held = "";
  return text => {
    held += text;
    const out = [];
    for (;;) {
      const from = held.indexOf("[");
      if (from < 0) { held = ""; return out; }
      const to = end(held, from);
      if (to < 0) { held = held.slice(from); return out; }
      const list = json(held.slice(from, to + 1));
      held = held.slice(to + 1);
      for (const m of Array.isArray(list) ? list : []) if (Array.isArray(m) && Number.isInteger(m[0]) && Array.isArray(m[1]) && typeof m[1][0] === "string") out.push({ index: m[0], name: m[1][0], args: m[1].slice(1) });
    }
  };
}
function end(t, from) {
  for (let i = from, depth = 0, inside = false; i < t.length; i++) {
    const c = t[i];
    if (inside) { if (c === "\\") i++; else if (c === '"') inside = false; }
    else if (c === '"') inside = true;
    else if (c === "[") depth++;
    else if (c === "]" && --depth === 0) return i;
  }
  return -1;
}

const num = v => { const n = Number(v); return v != null && v !== "" && Number.isFinite(n) ? n : null; };
const phase = s => ({ 1: "playing", 2: "paused", 3: "waiting" })[num(s)] || "idle";

/** What a message changes in what is known of the TV; null for one that means nothing here. Times in seconds. */
export function heard(m) {
  const p = m.args[0] && typeof m.args[0] === "object" ? m.args[0] : {};
  const times = { phase: phase(p.state), at: Math.max(0, num(p.currentTime) ?? 0), long: Math.max(0, num(p.duration) ?? 0) };
  if (m.name === "nowPlaying") return { ...times, video: videoId(p.videoId) };
  if (m.name === "onStateChange") return times;
  if (m.name === "onVolumeChanged") return num(p.volume) == null ? null : { volume: Math.min(100, Math.max(0, num(p.volume))) };
  if (m.name === "loungeScreenDisconnected") return { gone: true };
  return null;
}

// ── What is on this computer ────────────────────────────────────────────────

const videoId = v => (/^[\w-]{11}$/.test(String(v ?? "")) ? String(v) : null);

/** The video an address is of: a watch page, a short link, a short, a live, an embed; null for any other address. */
export function video(address) {
  let u; try { u = new URL(address); } catch { return null; }
  if (u.protocol !== "https:" && u.protocol !== "http:") return null;
  const host = u.hostname.replace(/^(www|m|music)\./, ""), path = u.pathname.split("/").filter(Boolean);
  if (host === "youtu.be") return videoId(path[0]);
  if (host !== "youtube.com" && host !== "youtube-nocookie.com") return null;
  if (path[0] === "watch") return videoId(u.searchParams.get("v"));
  return ["shorts", "live", "embed", "v"].includes(path[0]) ? videoId(path[1]) : null;
}

/** 75 → "1:15", 3675 → "1:01:15". */
export function clock(s) {
  s = Math.max(0, Math.floor(s || 0));
  const two = n => String(n).padStart(2, "0"), h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60;
  return (h ? h + ":" + two(m) : m) + ":" + two(s % 60);
}

/** Where the video stands now, from what the TV said last ([since] milliseconds ago). */
export const stands = (s, since) => { const t = s.at + (s.phase === "playing" ? Math.max(0, since) / 1000 : 0); return s.long ? Math.min(t, s.long) : t; };
