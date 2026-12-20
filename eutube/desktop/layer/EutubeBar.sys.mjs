/* The window's own two parts (docs/desktop.md): the bar over YouTube's page, and the start page. Drawn in the window,
   outside any page. The family's tones (eu-look EuPalette) and its bar: 48 high, icons, the gear last. */
import { clock, forget, putBack, resume, watched } from "./EutubeWatched.sys.mjs";
const HTML = "http://www.w3.org/1999/xhtml", SVG = "http://www.w3.org/2000/svg";
const MARK = "resource://eubrowser-eutube/eutube.png";          // the mark's tile, drawn from art/mark-T7.xml at install

// Material's outlined icons, the family's one per meaning (docs/FAMILY_UI.md §4)
const ICONS = {
  back: "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z",
  forward: "M12 4l-1.41 1.41L16.17 11H4v2h12.17l-5.58 5.59L12 20l8-8z",
  reload: "M17.65 6.35C16.2 4.9 14.21 4 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08c-.82 2.33-3.04 4-5.65 4-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z",
  search: "M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z",
  full: "M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z",
  films: "M4 6.47L5.76 10H20v8H4V6.47M22 4h-4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4z",
  close: "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z",
  gear: "M19.43 12.98c.04-.32.07-.64.07-.98 0-.34-.03-.66-.07-.98l2.11-1.65c.19-.15.24-.42.12-.64l-2-3.46c-.09-.16-.26-.25-.44-.25-.06 0-.12.01-.17.03l-2.49 1c-.52-.4-1.08-.73-1.69-.98l-.38-2.65C14.46 2.18 14.25 2 14 2h-4c-.25 0-.46.18-.49.42l-.38 2.65c-.61.25-1.17.59-1.69.98l-2.49-1c-.06-.02-.12-.03-.18-.03-.17 0-.34.09-.43.25l-2 3.46c-.13.22-.07.49.12.64l2.11 1.65c-.04.32-.07.65-.07.98s.03.66.07.98l-2.11 1.65c-.19.15-.24.42-.12.64l2 3.46c.09.16.26.25.44.25.06 0 .12-.01.17-.03l2.49-1c.52.4 1.08.73 1.69.98l.38 2.65c.03.24.24.42.49.42h4c.25 0 .46-.18.49-.42l.38-2.65c.61-.25 1.17-.59 1.69-.98l2.49 1c.06.02.12.03.18.03.17 0 .34-.09.43-.25l2-3.46c.12-.22.07-.49-.12-.64l-2.11-1.65zm-1.98-1.71c.04.31.05.52.05.73s-.02.43-.05.73l-.14 1.13.89.7 1.08.84-.7 1.21-1.27-.51-1.04-.42-.9.68c-.43.32-.84.56-1.25.73l-1.06.43-.16 1.13-.2 1.35h-1.4l-.19-1.35-.16-1.13-1.06-.43c-.43-.18-.83-.41-1.23-.71l-.91-.7-1.06.43-1.27.51-.7-1.21 1.08-.84.89-.7-.14-1.13c-.03-.31-.05-.54-.05-.74s.02-.43.05-.73l.14-1.13-.89-.7-1.08-.84.7-1.21 1.27.51 1.04.42.9-.68c.43-.32.84-.56 1.25-.73l1.06-.43.16-1.13.2-1.35h1.39l.19 1.35.16 1.13 1.06.43c.43.18.83.41 1.23.71l.91.7 1.06-.43 1.27-.51.7 1.21-1.07.85-.89.7.14 1.13zM12 8c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zm0 6c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z",
};

/** The way in: what YouTube has, by its own ordinary addresses. Yours first: it is what a person comes back for. */
export const DOORS = [
  ["Yours, once you are signed in on YouTube's page", [["Home", "/"], ["Subscriptions", "/feed/subscriptions"], ["Watch later", "/playlist?list=WL"], ["Playlists", "/feed/playlists"], ["History", "/feed/history"]]],
  ["Look around", [["Music", "/channel/UC-9-kyTW8ZkZNDHQJ6FgpwQ"], ["Live", "/channel/UC4R8DWoMoI7CAwX8_LjQHig"], ["News", "/channel/UCYfdidRxbB8Qhf0Nx7ioOYw"], ["Gaming", "/gaming"], ["Sports", "/channel/UCEgdi0XIXXZ-qJOFPf4JSKw"], ["Learning", "/channel/UCtFRv9O2AHqOZjjynzrv-xg"]]],
];

export const STYLE = `
#eutube-top { display: none; } :root[eutube-mode=window] #eutube-top { display: flex; }
#eutube-top { align-items: center; gap: 2px; height: 48px; box-sizing: border-box; padding: 0 6px; flex: none; position: relative; z-index: 2147483640; font: 14px system-ui; color: #E4DACD; background: #14110E; border-bottom: 1px solid #332C26; }
#eutube-top button, #eutube-start button, #eutube-menu button { font: inherit; color: inherit; background: transparent; border: 0; margin: 0; appearance: none; }
#eutube-top .icon { width: 36px; height: 36px; border-radius: 18px; padding: 0; display: inline-flex; align-items: center; justify-content: center; flex: none; }
#eutube-top svg, #eutube-start svg { width: 22px; height: 22px; fill: currentColor; } #eutube-top .icon:hover, #eutube-top .mark:hover, #eutube-menu button:hover { background: #2E2820; }
#eutube-top .icon:disabled { opacity: .32; background: transparent; } #eutube-top .icon[aria-expanded=true] { background: #2E2820; }
#eutube-top .mark { display: inline-flex; align-items: center; gap: 8px; height: 36px; padding: 0 12px 0 6px; border-radius: 18px; font-size: 16px; font-weight: 500; flex: none; } #eutube-top .mark img { width: 26px; height: 26px; }
#eutube-top .title { flex: 1 1 0; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #9A8878; padding: 0 10px; user-select: text; }
#eutube-top form[hidden], #eutube-top .title[hidden] { display: none; }
#eutube-top form { flex: 0 1 520px; min-width: 90px; margin: 0 auto; }
.eutube-field { display: flex; align-items: center; gap: 8px; box-sizing: border-box; height: 36px; border-radius: 18px; background: #262119; border: 1px solid #332C26; padding: 0 12px; color: #9A8878; margin: 0; }
.eutube-field:focus-within { border-color: #D4860A; } .eutube-field input { flex: 1; min-width: 0; font: inherit; color: #E4DACD; background: transparent; border: 0; outline: 0; appearance: none; padding: 0; } .eutube-field input::placeholder { color: #9A8878; opacity: 1; }
#eutube-top :focus-visible, #eutube-start :focus-visible, #eutube-menu :focus-visible { outline: 2px solid #D4860A; outline-offset: -1px; } .eutube-field input:focus-visible { outline: 0 !important; }
:root[inDOMFullscreen] #eutube-top { display: none !important; }
:root[eutube-mode=window][inFullscreen]:not([eutube-near]) #eutube-top { display: none; } :root[eutube-mode=window][inFullscreen][eutube-near] #eutube-top { position: fixed; inset: 0 0 auto 0; }

#eutube-menu { position: fixed; top: 46px; right: 8px; z-index: 2147483645; min-width: 300px; max-width: calc(100vw - 16px); max-height: calc(100vh - 60px); overflow-y: auto; box-sizing: border-box; padding: 6px 0; font: 14px system-ui; color: #E4DACD; background: #262119; border: 1px solid #332C26; border-radius: 12px; box-shadow: 0 8px 28px #0009; }
#eutube-menu[hidden] { display: none; } #eutube-menu button { display: flex; align-items: center; gap: 16px; width: 100%; min-height: 34px; padding: 0 16px; text-align: start; white-space: nowrap; border-radius: 0; }
#eutube-menu button span { flex: 1; } #eutube-menu hr { border: 0; border-top: 1px solid #332C26; margin: 6px 0; } #eutube-menu p { margin: 4px 16px 8px; color: #9A8878; font-size: 12.5px; line-height: 1.45; max-width: 300px; user-select: text; }
#eutube-menu i { flex: none; width: 34px; height: 20px; border-radius: 10px; box-sizing: border-box; border: 2px solid #9A8878; background: #2E2820; position: relative; } #eutube-menu i::after { content: ""; position: absolute; width: 10px; height: 10px; border-radius: 5px; background: #9A8878; top: 3px; left: 4px; }
#eutube-menu [aria-checked=true] i { background: #D4860A; border-color: #D4860A; } #eutube-menu [aria-checked=true] i::after { background: #14110E; left: 17px; }

#eutube-start { display: none; position: fixed; inset: 48px 0 0 0; z-index: 2147483630; overflow-y: auto; font: 14px/1.45 system-ui; color: #E4DACD; background: #14110E; } :root[eutube-mode=window][eutube-view=start] #eutube-start { display: block; }
:root[inFullscreen] #eutube-start { inset: 0; }
#eutube-start .page { box-sizing: border-box; max-width: 1080px; margin: 0 auto; padding: clamp(20px, 6vh, 64px) 24px 32px; display: flex; flex-direction: column; gap: 30px; }
#eutube-start .head { display: flex; flex-direction: column; align-items: center; gap: 22px; } #eutube-start .head img { width: 84px; height: 84px; }
#eutube-start .head form { width: min(620px, 100%); height: 46px; border-radius: 23px; font-size: 16px; padding: 0 6px 0 16px; } #eutube-start .head form button { height: 34px; padding: 0 16px; border-radius: 17px; background: #2E2820; color: #E4DACD; flex: none; } #eutube-start .head form button:hover { background: #3A332A; }
#eutube-start h2 { font-size: 16px; font-weight: 500; margin: 0; } #eutube-start .line { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; } #eutube-start .line h2 { flex: 1; } #eutube-start .quiet { color: #D4860A; padding: 5px 10px; border-radius: 14px; } #eutube-start .quiet:hover { background: #2E2820; }
#eutube-start .doors { display: flex; flex-wrap: wrap; gap: 8px; } #eutube-start .doors button { height: 36px; padding: 0 16px; border-radius: 18px; background: #262119; border: 1px solid #332C26; white-space: nowrap; } #eutube-start .doors button:hover { background: #2E2820; }
#eutube-start .kept { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 16px; } #eutube-start .one { position: relative; min-width: 0; }
#eutube-start .one > button:first-child { width: 100%; padding: 0; text-align: start; display: flex; flex-direction: column; gap: 3px; border-radius: 12px; }
#eutube-start .shot { position: relative; width: 100%; aspect-ratio: 16 / 9; border-radius: 12px; overflow: hidden; background: #262119; margin-bottom: 5px; } #eutube-start .shot img { width: 100%; height: 100%; object-fit: cover; display: block; } #eutube-start .one > button:first-child:hover .shot { outline: 2px solid #332C26; }
#eutube-start .shot .time { position: absolute; right: 6px; bottom: 8px; font-size: 12px; padding: 1px 5px; border-radius: 4px; background: #14110ED9; } #eutube-start .shot .far { position: absolute; left: 0; bottom: 0; height: 3px; background: #D4860A; }
#eutube-start .name { font-weight: 500; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; } #eutube-start .by { color: #9A8878; font-size: 13px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
#eutube-start .gone { position: absolute; top: 6px; right: 6px; width: 28px; height: 28px; border-radius: 14px; background: #14110ED9; display: inline-flex; align-items: center; justify-content: center; opacity: 0; } #eutube-start .gone svg { width: 16px; height: 16px; } #eutube-start .one:hover .gone, #eutube-start .gone:focus-visible { opacity: 1; }
#eutube-start .foot { color: #9A8878; font-size: 13px; margin: 0; user-select: text; text-align: center; } #eutube-start section[hidden] { display: none; }
@media (max-width: 560px) { #eutube-top .mark span, #eutube-top .reload { display: none; } #eutube-start .page { padding-inline: 14px; } }`;

const tools = d => {
  const el = (tag, o = {}, ...kids) => { const e = Object.assign(d.createElementNS(HTML, tag), o); e.append(...kids); return e; };
  const icon = name => { const s = d.createElementNS(SVG, "svg"), p = d.createElementNS(SVG, "path"); s.setAttribute("viewBox", "0 0 24 24"); s.setAttribute("aria-hidden", "true"); p.setAttribute("d", ICONS[name]); s.append(p); return s; };
  const iconButton = (name, label, act, cls = "icon") => { const b = el("button", { className: cls, title: label, type: "button" }, icon(name)); b.setAttribute("aria-label", label); b.addEventListener("click", act); return b; };
  const button = (label, act, cls = "") => { const b = el("button", { textContent: label, className: cls, type: "button" }); b.addEventListener("click", act); return b; };
  const field = (placeholder, go, ...more) => {
    const input = el("input", { type: "text", placeholder }), form = el("form", { className: "eutube-field" }, icon("search"), input, ...more);
    input.setAttribute("aria-label", placeholder);
    form.addEventListener("submit", e => { e.preventDefault(); if (input.value.trim()) go(input.value.trim()); });
    return { form, input };
  };
  return { el, icon, iconButton, button, field };
};

/** [acts]: start, back, forward, reload, search(words), films, full; [menu]: () => the gear's items, [label, act, on?] or null for a line. */
export function makeTop(w, acts, menu) {
  const d = w.document, { el, iconButton, field } = tools(d);
  const mark = el("button", { className: "mark", title: "Start page (Alt+Home)", type: "button" }, el("img", { src: MARK, alt: "" }), el("span", { textContent: "eutube" }));
  mark.addEventListener("click", acts.start);
  const back = iconButton("back", "Back (Alt+Left)", acts.back), forward = iconButton("forward", "Forward (Alt+Right)", acts.forward), reload = iconButton("reload", "Load again (F5)", acts.reload, "icon reload");
  const find = field("Search YouTube", acts.search), title = el("div", { className: "title" });
  const gear = iconButton("gear", "Settings", () => drop.hidden ? open() : shut());
  const bar = el("div", { id: "eutube-top" }, mark, back, forward, reload, title, find.form, iconButton("films", "Films and series from your services", acts.films), iconButton("full", "Full screen (F11)", acts.full), gear);
  const drop = el("div", { id: "eutube-menu", hidden: true }); drop.setAttribute("role", "menu");
  d.getElementById("browser").before(bar); d.body.append(drop);

  function fill() {
    drop.replaceChildren(...menu().map(item => {
      if (!item) return el("hr");
      if (typeof item === "string") return el("p", { textContent: item });
      const [label, act, on] = item, b = el("button", { type: "button" }, el("span", { textContent: label }), ...(on === undefined ? [] : [el("i")]));
      b.setAttribute("role", on === undefined ? "menuitem" : "menuitemcheckbox"); if (on !== undefined) b.setAttribute("aria-checked", on);
      b.addEventListener("click", () => { if (on === undefined) { shut(); act(); } else { act(); const n = [...drop.querySelectorAll("button")].indexOf(b); fill(); drop.querySelectorAll("button")[n]?.focus(); } });
      return b;
    }));
  }
  const open = () => { fill(); drop.hidden = false; gear.setAttribute("aria-expanded", "true"); drop.querySelector("button")?.focus(); };
  const shut = () => { if (drop.hidden) return false; drop.hidden = true; gear.removeAttribute("aria-expanded"); return true; };
  w.addEventListener("mousedown", e => { if (!drop.contains(e.target) && !gear.contains(e.target)) shut(); }, true);
  drop.addEventListener("keydown", e => {
    const step = { ArrowDown: 1, ArrowUp: -1 }[e.key]; if (!step) return;
    const all = [...drop.querySelectorAll("button")], at = all.indexOf(d.activeElement); e.preventDefault(); all[(at + step + all.length) % all.length].focus();
  });
  return {
    shut, open, field: find.input,
    /** [own]: our search field shows, since the page has none of its own. */
    say({ canBack, canForward, canReload, words, own }) { back.disabled = !canBack; forward.disabled = !canForward; reload.disabled = !canReload; title.textContent = words; title.title = words; find.form.hidden = !own; title.hidden = own; },
  };
}

/** [go] takes an address's path or a whole address, [search] words, [films] opens the strip; [foot]: () => the line about the phone. */
export function makeStart(w, { go, search, films, foot }) {
  const d = w.document, { el, icon, iconButton, button, field } = tools(d);
  const find = field("Search YouTube, or paste a video's address", search, el("button", { textContent: "Search" }));
  const kept = el("div", { className: "kept" }), shelf = el("section", { hidden: true }), line = el("p", { className: "foot" });
  const doors = DOORS.map(([name, all], i) => el("section", {}, el("div", { className: "line" }, el("h2", { textContent: name })),
    el("div", { className: "doors" }, ...all.map(([label, at]) => button(label, () => go(at))), ...(i ? [button("Films and series", films)] : []))));
  const box = el("div", { id: "eutube-start" }, el("div", { className: "page" }, el("div", { className: "head" }, el("img", { src: MARK, alt: "eutube" }), find.form), shelf, ...doors, line));
  d.body.append(box);
  let all = false;

  async function draw(undo = null) {
    line.textContent = foot();
    const list = await watched(), room = all ? list : list.slice(0, 8);
    shelf.hidden = !list.length && !undo;
    const cut = async v => { const was = await forget(v); draw(was); };
    shelf.replaceChildren(el("div", { className: "line" }, el("h2", { textContent: list.length ? "Go on watching" : "Nothing kept here now" }),
      ...(undo ? [button("Undo", () => { putBack(undo); draw(); }, "quiet")] : []),
      ...(list.length > 8 ? [button(all ? "Fewer" : `All ${list.length}`, () => { all = !all; draw(); }, "quiet")] : []),
      ...(list.length ? [button("Clear", () => cut(null), "quiet")] : [])), kept);
    kept.replaceChildren(...room.map(x => {
      const from = resume(x), shot = el("div", { className: "shot" }), pic = el("img", { alt: "", loading: "lazy" });
      // decoded in a process of its own, never in this one
      pic.src = "moz-remote-image://?" + new URLSearchParams({ url: (Services.env.get("EUTUBE_TV_SHOTS") || "https://i.ytimg.com") + `/vi/${x.v}/mqdefault.jpg`, width: 320, height: 180, stretch: false });
      pic.addEventListener("error", () => pic.remove());
      shot.append(pic);
      if (x.length) shot.append(el("span", { className: "time", textContent: from ? `${clock(from)} of ${clock(x.length)}` : clock(x.length) }));
      if (from) { const far = el("span", { className: "far" }); far.style.width = 100 * x.at / x.length + "%"; shot.append(far); }
      const open = el("button", { type: "button", title: x.title }, shot, el("span", { className: "name", textContent: x.title || "A video" }), el("span", { className: "by", textContent: x.by }));
      open.addEventListener("click", () => go(`/watch?v=${x.v}` + (from ? `&t=${from}s` : "")));
      return el("div", { className: "one" }, open, iconButton("close", "Take off this list", () => cut(x.v), "gone"));
    }));
  }
  return { draw, box, field: find.input, focus() { find.input.focus(); find.input.select(); } };
}
