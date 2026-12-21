/* The strip "Films and series" over the foot of the screen: the titles for what was searched on YouTube's page, a search
   of its own, what is on the services to look around in (by kind, year, language: the chips), and its settings. Drawn in the window, outside YouTube's page, which knows nothing of it. Tab goes into it,
   the arrows along it, Escape closes it. */

import { GENRES, NOTHING, same } from "./EutubeFilmAsk.sys.mjs";
import { KEY_PAGE, browse as pages, cleanKey, countries, countryName, line, search, services, set } from "./EutubeFilms.sys.mjs";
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
#eutube-films .chips { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; } #eutube-films .chips[hidden] { display: none; } #eutube-films .chips button, #eutube-films .chips select { padding: 4px 12px; font-size: 13px; }
#eutube-films .chips button[aria-pressed=true] { background: #D4860A; border-color: #D4860A; color: #0D0A08; } #eutube-films .chips select.on { border-color: #D4860A; color: #D4860A; }
#eutube-films .settings { display: flex; flex-direction: column; gap: 14px; overflow-y: auto; padding: 3px; } #eutube-films .row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 18px; }
#eutube-films label { display: flex; align-items: center; gap: 7px; } #eutube-films input[type=checkbox] { accent-color: #D4860A; width: 17px; height: 17px; }`;
const HOW = `What you search for is also looked up on the services you have, like Netflix and Disney+. You can also ask for a kind: “comedies”, “animated films from the 90s”, “french thrillers”. A title opens on the service's own page on this screen, where you watch it with your own subscription.

The catalogue is kept by Movie of the Night (movieofthenight.com), which updates it every day. It needs a key of your own, free for 1,000 searches a month. Each search sends them the words or the kind you searched, your country, the services you ticked and your key, and nothing about you or your YouTube account.`;

/** [open] takes a place of a film; [browse] an address for the person's own browser; [back] gives YouTube's page the keys. */
export function makeStrip(w, { open: play, browse, back }) {
  const d = w.document, el = (tag, o = {}, ...kids) => { const e = Object.assign(d.createElementNS(HTML, tag), o); e.append(...kids); return e; };
  const button = (label, act) => { const b = el("button", { textContent: label }); b.addEventListener("click", act); return b; };
  const field = el("input", { type: "search", placeholder: "A title, or: animated films from the 90s" });
  const chips = el("div", { className: "chips", hidden: true }), body = el("div"), title = el("h2", { textContent: "Films and series" });
  const gear = button("Settings", () => settings ? open() : choose()), close = button("Close", () => hide());
  const box = el("section", { id: "eutube-films", hidden: true }, el("header", {}, title, field, button("Search", () => look(field.value)), el("span", { className: "room" }), gear, close), chips, body);
  box.setAttribute("aria-label", "Films and series"); d.body.append(box);
  let turn = 0, films = [], said = "", settings = false, told = new Set(), ask = { ...NOTHING }, next = null, name = "";   // name: the title looked up, while that is what is shown

  const put = (...kids) => body.replaceChildren(...kids);
  const words = t => el("p", { textContent: t });
  const LANGUAGES = ["en", "fr", "es", "de", "it", "ja", "ko", "hi", "pt", "da", "sv", "no", "nl", "pl", "tr", "zh", "ar"], languageName = new Intl.DisplayNames(undefined, { type: "language" });
  /** What is asked, as chips: words typed become these, so what was understood is seen and changed. */
  function drawChips() {
    chips.hidden = settings || !set.ready; if (chips.hidden) return;
    const chip = (label, on, to) => { const b = button(label, () => { ask = { ...ask, ...to }; name = ""; field.value = ""; around(); }); b.setAttribute("aria-pressed", on); return b; };
    const pick = (label, options, value, to) => {
      const s = el("select", {}, ...options.map(([v, l]) => el("option", { value: v, textContent: l, selected: v === value }))); s.setAttribute("aria-label", label); s.classList.toggle("on", value !== "");
      s.addEventListener("change", () => { ask = { ...ask, ...to(s.value) }; name = ""; field.value = ""; around(); }); return s; };
    const years = [["", "Years"], [`${new Date().getFullYear() - 1}-`, "Last year and this"], ...Array.from({ length: (Math.floor(new Date().getFullYear() / 10) * 10 - 1950) / 10 + 1 }, (x, i) => { const y = Math.floor(new Date().getFullYear() / 10) * 10 - i * 10; return [`${y}-${y + 9}`, `${y}s`]; }), ["-1949", "Before 1950"]];
    const span = ask.from || ask.to ? `${ask.from ?? ""}-${ask.to ?? ""}` : ""; if (!years.some(([v]) => v === span)) years.push([span, ask.from === ask.to ? `${ask.from}` : !ask.from ? `Before ${ask.to + 1}` : !ask.to ? `Since ${ask.from}` : `${ask.from} to ${ask.to}`]);
    const spoken = LANGUAGES.map(l => [l, languageName.of(l)]), had = chips.contains(d.activeElement) ? [...chips.children].indexOf(d.activeElement) : -1;
    chips.replaceChildren(...(!same(ask, {}) || name ? [chip("Clear", false, NOTHING)] : []),
      ...[["popular", "Popular"], ["new", "New"], ["best", "Best"]].map(([o, l]) => chip(l, !name && ask.order === o, { order: o, rating: o === "best" ? 80 : null })),
      ...[[false, "Films"], [true, "Series"]].map(([s, l]) => chip(l, ask.series === s, { series: ask.series === s ? null : s })),
      pick("Years", years, span, v => { const [a, b] = v.split("-"); return { from: +a || null, to: +b || null }; }),
      pick("Language", [["", "Language"], ...spoken], ask.language ?? "", v => ({ language: v || null })),
      ...(set.ticked.length > 1 ? [pick("Service", [["", "Service"], ...set.ticked.map(s => [s.id, s.name])], ask.services[0] ?? "", v => ({ services: v ? [v] : [] }))] : []),
      ...(ask.keyword ? [chip(`About “${ask.keyword}”`, true, { keyword: "" })] : []),
      ...GENRES.map(([g, l]) => chip(l, ask.genres.includes(g), { genres: ask.genres.includes(g) ? ask.genres.filter(x => x !== g) : [...ask.genres, g], any: false })));
    if (had >= 0) (chips.children[had] ?? field).focus();
  }
  /** What the chips describe, from its first page; [more]: the next one, put after. */
  async function around(more = false) {
    if (!set.ready) return choose();
    const mine = ++turn, from = more === true ? next : null; next = null;
    if (!from) { films = []; said = "Looking…"; list(); }
    let got = { films: [], next: null }, why = ""; try { got = await pages(ask, from); } catch (e) { why = e.message; }
    if (mine !== turn) return;
    const ids = new Set(films.map(f => f.id)), at = body.querySelector(".cards")?.scrollLeft ?? 0; films = [...films, ...got.films.filter(f => !ids.has(f.id))]; next = got.next;
    said = films.length ? "" : why || "Nothing like that on the services you ticked."; list(); const row = body.querySelector(".cards"); if (from && row) row.scrollLeft = at;
  }
  function list() {
    settings = false; gear.textContent = "Settings"; body.className = "";
    if (!set.ready) return choose();
    drawChips();
    if (said || !films.length) return put(words(said || "Type a title. Searching on YouTube's page looks here too."));
    const cards = el("div", { className: "cards" }, ...films.map(f => {
      const picture = el("img", { className: "picture", alt: "" });
      // decoded in a process of its own, never in this one
      if (f.picture) picture.src = "moz-remote-image://?" + new URLSearchParams({ url: f.picture, width: 480, height: 270, stretch: false });
      const one = f.places.length === 1, where = el("div", { className: "where", hidden: true }, ...f.places.map(p => button("Open in " + p.name, () => play(p))));
      const face = button("", () => one ? play(f.places[0]) : (where.hidden = false, where.firstChild.focus()));
      face.title = f.about; face.append(picture, el("span", { className: "name", textContent: f.title }), el("span", { className: "line", textContent: line(f) }));
      return el("div", { className: "card" }, face, where);
    }));
    const further = () => { if (next && cards.scrollLeft + cards.clientWidth > cards.scrollWidth - 600) around(true); };
    cards.addEventListener("scroll", further, { passive: true }); put(cards);
  }
  async function choose() {
    settings = true; drawChips(); gear.textContent = set.ready ? "Done" : "Settings"; const mine = ++turn;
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
    let page = { films: [], next: null, ask: null }, why = ""; try { page = await search(asked); } catch (e) { why = e.message; }
    const got = page.films; if (mine !== turn) return;
    if (quiet && (why ? told.has(why) : !got.length)) return hide(false);       // a trouble is said once, not over every search
    if (why) told.add(why);
    ask = page.ask ?? { ...NOTHING }; name = page.ask ? "" : asked; next = page.next;
    films = got; said = why || (got.length ? "" : `Nothing called “${asked}” on the services you ticked.`); list(); box.hidden = false;
    if (quiet) title.textContent = "Films and series · Tab to choose"; else body.querySelector(".card button")?.focus();
  }
  /** The strip as it opens: what was there, else what is popular on the services. */
  const open = () => set.ready && !films.length && !name ? around() : list();
  function hide(focus = true) { turn++; title.textContent = "Films and series"; const had = box.contains(d.activeElement); box.hidden = true; if (focus || had) back(); }
  field.addEventListener("keydown", e => { if (e.key === "Enter") look(field.value); });
  box.addEventListener("keydown", e => {
    if (e.key === "Escape") { e.preventDefault(); hide(); }
    const step = { ArrowRight: 1, ArrowLeft: -1 }[e.key], card = e.target.closest?.(".card");
    if (step && card) { e.preventDefault(); (step > 0 ? card.nextElementSibling : card.previousElementSibling)?.querySelector("button").focus(); }
  });
  return { look, hide, get open() { return !box.hidden; },
    show() { box.hidden = false; open(); if (settings) body.querySelector("input")?.focus(); else field.focus(); },
    enter() { (body.querySelector(".card button") ?? field).focus(); } };
}
