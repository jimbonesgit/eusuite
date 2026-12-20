/* The strip "Films and series" over the foot of the screen: the titles for what was searched on YouTube's page, a search
   of its own, and its settings. Drawn in the window, outside YouTube's page, which knows nothing of it. Tab goes into it,
   the arrows along it, Escape closes it. */

import { KEY_PAGE, cleanKey, countries, countryName, line, search, services, set } from "./EutubeFilms.sys.mjs";
const HTML = "http://www.w3.org/1999/xhtml";
export const STYLE = `
#eutube-films { position: fixed; inset: auto 0 0 0; z-index: 2147483646; display: flex; flex-direction: column; gap: 12px; padding: 16px 28px 22px; max-height: 62vh; box-sizing: border-box;
  font: 15px system-ui; color: #E4DACD; background: #0D0A08; border-top: 1px solid #332C26; } #eutube-films[hidden] { display: none; }
#eutube-films header { display: flex; align-items: center; gap: 12px; } #eutube-films h2 { font-size: 17px; font-weight: 600; margin: 0; } #eutube-films .room { flex: 1; }
#eutube-films p { margin: 0; color: #9A8878; max-width: 80ch; line-height: 1.5; user-select: text; white-space: pre-line; }
#eutube-films button, #eutube-films input:not([type=checkbox]), #eutube-films select { font: inherit; color: inherit; background: #1C1815; border: 1px solid #332C26; border-radius: 16px; padding: 7px 14px; appearance: none; }
#eutube-films select { appearance: auto; } #eutube-films input:not([type=checkbox]) { width: 22em; } #eutube-films button:hover { background: #2E2820; }
#eutube-films :focus-visible { outline: 2px solid #D4860A; outline-offset: 1px; }
#eutube-films .cards { display: flex; gap: 14px; overflow-x: auto; padding: 3px; } #eutube-films .card { flex: none; width: 240px; display: flex; flex-direction: column; gap: 5px; }
#eutube-films .card > button { padding: 0; border-radius: 12px; overflow: hidden; display: flex; flex-direction: column; text-align: start; white-space: normal; }
#eutube-films .picture { width: 240px; height: 135px; object-fit: cover; background: #1C1815; display: block; } #eutube-films .name { padding: 8px 10px 0; font-weight: 600; }
#eutube-films .line { padding: 2px 10px 9px; color: #9A8878; font-size: 13px; } #eutube-films .where { display: flex; flex-wrap: wrap; gap: 5px; } #eutube-films .where[hidden] { display: none; }
#eutube-films .settings { display: flex; flex-direction: column; gap: 14px; overflow-y: auto; padding: 3px; } #eutube-films .row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 18px; }
#eutube-films label { display: flex; align-items: center; gap: 7px; } #eutube-films input[type=checkbox] { accent-color: #D4860A; width: 17px; height: 17px; }`;
const HOW = `What you search for is also looked up on the services you have, like Netflix and Disney+. A title opens on the service's own page on this screen, where you watch it with your own subscription.

The catalogue is kept by Movie of the Night (movieofthenight.com), which updates it every day. It needs a key of your own, free for 1,000 searches a month. Each search sends them the words you searched, your country and your key, and nothing about you or your YouTube account.`;

/** [open] takes a place of a film; [browse] an address for the person's own browser; [back] gives YouTube's page the keys. */
export function makeStrip(w, { open, browse, back }) {
  const d = w.document, el = (tag, o = {}, ...kids) => { const e = Object.assign(d.createElementNS(HTML, tag), o); e.append(...kids); return e; };
  const button = (label, act) => { const b = el("button", { textContent: label }); b.addEventListener("click", act); return b; };
  const field = el("input", { type: "search", placeholder: "Search films and series" });
  const body = el("div"), title = el("h2", { textContent: "Films and series" });
  const gear = button("Settings", () => settings ? list() : choose()), close = button("Close", () => hide());
  const box = el("section", { id: "eutube-films", hidden: true }, el("header", {}, title, field, button("Search", () => look(field.value)), el("span", { className: "room" }), gear, close), body);
  box.setAttribute("aria-label", "Films and series"); d.body.append(box);
  let turn = 0, films = [], said = "", settings = false, told = new Set();

  const put = (...kids) => body.replaceChildren(...kids);
  const words = t => el("p", { textContent: t });
  function list() {
    settings = false; gear.textContent = "Settings"; body.className = "";
    if (!set.ready) return choose();
    if (said || !films.length) return put(words(said || "Type a title. Searching on YouTube's page looks here too."));
    const cards = el("div", { className: "cards" }, ...films.map(f => {
      const picture = el("img", { className: "picture", alt: "" });
      // decoded in a process of its own, never in this one
      if (f.picture) picture.src = "moz-remote-image://?" + new URLSearchParams({ url: f.picture, width: 480, height: 270, stretch: false });
      const one = f.places.length === 1, where = el("div", { className: "where", hidden: true }, ...f.places.map(p => button("Open in " + p.name, () => open(p))));
      const face = button("", () => one ? open(f.places[0]) : (where.hidden = false, where.firstChild.focus()));
      face.title = f.about; face.append(picture, el("span", { className: "name", textContent: f.title }), el("span", { className: "line", textContent: line(f) }));
      return el("div", { className: "card" }, face, where);
    }));
    put(cards);
  }
  async function choose() {
    settings = true; gear.textContent = set.ready ? "Done" : "Settings"; const mine = ++turn;
    const key = el("input", { type: "password", value: set.key, placeholder: "Your key" }), keep = button("Keep key", () => {
      const k = cleanKey(key.value); if (!k && key.value.trim()) { note.textContent = "That does not look like a key."; return; }
      set.key = k; told.clear(); choose();
    });
    key.addEventListener("keydown", e => { if (e.key === "Enter") keep.click(); });
    const note = words(""), ticks = el("div", { className: "row" });
    const country = el("select", {}, ...(set.country ? [] : [el("option", { value: "", textContent: "Choose your country", selected: true, disabled: true })]), ...countries().map(c => el("option", { value: c, textContent: countryName(c), selected: c === set.country })));
    country.addEventListener("change", () => { set.country = country.value; films = []; said = ""; choose(); });
    const show = all => { const have = new Set(set.ticked.map(s => s.id)); ticks.replaceChildren(...all.map(s => {
      const c = el("input", { type: "checkbox", checked: have.has(s.id) }); c.addEventListener("change", () => { set.tick(s, c.checked); films = []; said = ""; gear.textContent = set.ready ? "Done" : "Settings"; });
      return el("label", {}, c, s.name); })); };
    put(el("div", { className: "settings" }, el("div", { className: "row" }, key, keep, button("Get a free key", () => browse(KEY_PAGE)), el("label", {}, "Country", country)),
      ...(!set.country ? [words("Say which country you are in: what is shown differs from one to the next.")] : set.key ? [words("Services you have"), ticks] : []), note, words(HOW)));
    show(set.ticked);
    if (!set.key || !set.country) return;
    try { const all = await services(); if (mine === turn) show(all); } catch (e) { if (mine === turn) note.textContent = e.message; }
  }
  /** Looks for these words. [quiet]: asked by a search on YouTube's page, so it comes only when there is something to show. */
  async function look(asked, quiet = false) {
    asked = asked.trim(); if (!asked || quiet && (!set.ready || !box.hidden && box.contains(d.activeElement))) return;
    if (!set.ready) return choose();
    const mine = ++turn; field.value = asked; if (!quiet) { films = []; said = "Looking…"; list(); }
    let got = [], why = ""; try { got = await search(asked); } catch (e) { why = e.message; }
    if (mine !== turn) return;
    if (quiet && (why ? told.has(why) : !got.length)) return hide(false);       // a trouble is said once, not over every search
    if (why) told.add(why);
    films = got; said = why || (got.length ? "" : `Nothing called “${asked}” on the services you ticked.`); list(); box.hidden = false;
    if (quiet) title.textContent = "Films and series · Tab to choose"; else body.querySelector(".card button")?.focus();
  }
  function hide(focus = true) { turn++; title.textContent = "Films and series"; const had = box.contains(d.activeElement); box.hidden = true; if (focus || had) back(); }
  field.addEventListener("keydown", e => { if (e.key === "Enter") look(field.value); });
  box.addEventListener("keydown", e => {
    if (e.key === "Escape") { e.preventDefault(); hide(); }
    const step = { ArrowRight: 1, ArrowLeft: -1 }[e.key], card = e.target.closest?.(".card");
    if (step && card) { e.preventDefault(); (step > 0 ? card.nextElementSibling : card.previousElementSibling)?.querySelector("button").focus(); }
  });
  return { look, hide, get open() { return !box.hidden; },
    show() { box.hidden = false; list(); if (settings) body.querySelector("input")?.focus(); else field.focus(); },
    enter() { (body.querySelector(".card button") ?? field).focus(); } };
}
