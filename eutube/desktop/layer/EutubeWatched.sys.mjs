/* What was watched in this window and how far, so the start page can offer to go on. Kept in eutube's own profile on this
   computer and nowhere else. */
const file = () => PathUtils.join(PathUtils.profileDir, "eutube-watched.json");
const MOST = 60;
let list = null, saving = null;

export async function watched() {
  if (!list) { let was = []; try { was = await IOUtils.readJSON(file()); } catch (e) {} list ??= Array.isArray(was) ? was.filter(x => /^[\w-]{11}$/.test(x?.v)) : []; }
  return list;
}
const save = () => { saving ??= Promise.resolve().then(() => { saving = null; return IOUtils.writeJSON(file(), list, { tmpPath: file() + ".tmp" }); }).catch(e => console.error("eutube: what was watched could not be kept", e)); };

/** [at] and [length] in seconds. A few seconds are a look, not watching. */
export async function note({ v, title, by, at, length }) {
  if (!/^[\w-]{11}$/.test(v) || !(at >= 5)) return;
  const all = await watched(), was = all.find(x => x.v === v), say = s => typeof s === "string" ? s.trim().slice(0, 300) : "";
  const now = { v, title: say(title) || was?.title || "", by: say(by) || was?.by || "", at: Math.floor(at), length: Number.isFinite(length) ? Math.floor(length) : 0, when: Date.now() };
  list = [now, ...all.filter(x => x.v !== v)].slice(0, MOST); save();
}
/** Gives back what was there, for Undo. */
export async function forget(v) { const was = await watched(); list = v ? was.filter(x => x.v !== v) : []; save(); return was; }
export function putBack(was) { list = was; save(); }
/** Where to go on: nothing for a live video, and from the start for one seen to its end. Pure. */
export const resume = x => x.length && x.at < x.length - 15 && x.at >= 15 ? x.at : 0;
export const clock = s => { const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, p = n => String(n).padStart(2, "0"); return (h ? h + ":" + p(m) : m) + ":" + p(Math.floor(s) % 60); };
