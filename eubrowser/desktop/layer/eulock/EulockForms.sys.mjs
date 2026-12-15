/* eubrowser × eusafe — identities and cards in a page's forms, the page side
 * (docs/EUSAFE.md §14.7). Used by EulockFillChild; runs in the page's process.
 *
 * WHICH FIELD IS WHICH is Firefox's own answer: its form-autofill heuristics
 * (FormAutofillHeuristics.getFormInfo, the code that labels a box
 * "given-name", "postal-code", "cc-number", "cc-exp-month"…) are called here
 * as they stand in the engine, at run time; nothing of the engine is changed
 * and Firefox's own address and card filling need not be on. If an update
 * moves them, the page's own autocomplete attributes and the short list of
 * rules in RULES below are used instead, and that is said once in the console.
 *
 * WHAT IS FILLED, once the person has picked an entry in eubrowser's list:
 *   - only this frame, only the section of the form the person is in
 *     (shipping or billing, where the page says which);
 *   - only fields a person can see (seen(), below): an identity must not
 *     leak into boxes the page hides;
 *   - only empty fields, as eubrowser's own gentle filling does
 *     (layer/autofill): text the person typed and drop-downs they set are left
 *     alone, an earlier fill of the same group may be replaced, and the same
 *     choice of how much applies (everything empty · this group · this field);
 *   - each value in the shape the box takes (eusafe sends the shapes: 04/31,
 *     04/2031, April, DE, Germany…; the box's type, length, pattern,
 *     placeholder and options pick one). A value that does not fit is not cut
 *     to fit: the field is left empty.
 * A fill is remembered with what each field held before, for "Undo last fill".
 */

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  FormAutofillHeuristics: "resource://gre/modules/shared/FormAutofillHeuristics.sys.mjs",
  AutofillFormFactory: "resource://gre/modules/shared/AutofillFormFactory.sys.mjs",
});

// The names eusafe-core's Forms knows (Forms.IDENTITY_NAMES / CARD_NAMES): keep the two in step.
export const IDENTITY = ["name", "given-name", "additional-name", "family-name", "organization", "street-address", "address-line1", "address-line2",
  "address-level2", "address-level1", "postal-code", "country", "country-name", "tel", "tel-national", "tel-country-code", "email",
  "bday", "bday-day", "bday-month", "bday-year"];
export const CARD = ["cc-name", "cc-given-name", "cc-additional-name", "cc-family-name", "cc-number", "cc-exp", "cc-exp-month", "cc-exp-year", "cc-csc", "cc-type"];

export function kindOf(name) { return IDENTITY.includes(name) ? "identity" : CARD.includes(name) ? "card" : null; }

/** name · contact · address · card · cardname: the groups of eubrowser's gentle filling (layer/autofill, groupOf), and "birthday". */
export function groupOf(name) {
  if (/^(name|given-name|additional-name|family-name|honorific-)/.test(name)) return "name";
  if (/^(tel|email)/.test(name)) return "contact";
  if (/^bday/.test(name)) return "birthday";
  if (/^cc-(name|given-name|additional-name|family-name)/.test(name)) return "cardname";
  if (/^cc-/.test(name)) return "card";
  return "address";
}

// ── Which field is which ───────────────────────────────────────────────────

/** Used only where Firefox's own recognition cannot be reached, and for the few names it does not give (a birthday). */
const RULES = [
  ["cc-number", /card.?(number|no|num)|cc.?(num|no)\b|cardnumber/i],
  ["cc-csc", /cvc|cvv|csc|security.?code/i],
  ["cc-exp", /expir|exp.?date|cc.?exp/i],
  ["cc-name", /card.?holder|name.?on.?card|cc.?name/i],
  ["email", /e-?mail/i],
  ["tel", /phone|mobile|\btel\b/i],
  ["postal-code", /zip|post.?code|postal/i],
  ["given-name", /first.?name|given.?name|forename/i],
  ["family-name", /last.?name|surname|family.?name/i],
  ["address-line2", /address.?(line)?.?2|apartment|suite/i],
  ["address-line1", /address|street/i],
  ["address-level2", /city|town/i],
  ["address-level1", /\bstate\b|province|region/i],
  ["country", /country/i],
  ["name", /\bname\b/i],
];

let warned = false;
const cache = new WeakMap();   // form root → { at, fields }
const byElement = new WeakMap(); // element → its field, from the last look at its form

function autocompleteName(e) {
  try {
    const n = e.getAutocompleteInfo?.()?.fieldName || "";
    return kindOf(n) ? n : null;
  } catch (e2) { return null; }
}

function controls(root) {
  return [...root.querySelectorAll("input, select, textarea")].filter(e =>
    e.localName !== "input" || ["text", "email", "tel", "number", "month", "date", "search", "password", ""].includes(e.type));
}

function byRules(root) {
  const out = [];
  for (const e of controls(root)) {
    if (e.type === "password" && !/cvc|cvv|csc|security/i.test(e.name + " " + e.id)) continue;
    let name = autocompleteName(e);
    if (!name) {
      const words = [e.name, e.id, e.placeholder, e.getAttribute("aria-label")].filter(Boolean).join(" ");
      if (e.type === "email") name = "email";
      else if (e.type === "tel") name = "tel";
      else name = RULES.find(([, re]) => re.test(words))?.[0] || null;
    }
    if (name) out.push({ element: e, name, sec: "|" });
  }
  return out;
}

/** The address and card fields of the form [el] is in (a page with no form: of the page), as Firefox labels them. */
export function fieldsOf(el) {
  let root = null;
  try { root = lazy.AutofillFormFactory.findRootForField(el); } catch (e) { root = el.form || el.ownerDocument.documentElement; }
  if (!root) return [];
  const had = cache.get(root);
  if (had && Date.now() - had.at < 1500) return had.fields;
  let fields = null;
  try {
    const form = lazy.AutofillFormFactory.createFromField(el);
    const details = lazy.FormAutofillHeuristics.getFormInfo(form, true) || [];
    // (the rules Firefox runs browser-side over the same list: an expiry split in two, a name in parts, a street in lines)
    try { lazy.FormAutofillHeuristics.parseAndUpdateFieldNamesParent(details); } catch (e) {}
    fields = [];
    for (const d of details) {
      const element = d.element;
      if (!element || !kindOf(d.fieldName)) continue;
      fields.push({ element, name: d.fieldName, sec: (d.section || "") + "|" + (d.addressType || "") });
    }
    // what the page names itself and Firefox does not fill (a birthday): by its autocomplete attribute alone
    const named = new Set(fields.map(f => f.element));
    for (const e of form.elements || []) {
      if (named.has(e)) continue;
      const n = autocompleteName(e);
      if (n) fields.push({ element: e, name: n, sec: "|" });
    }
  } catch (e) {
    if (!warned) { warned = true; console.warn("eusafe: Firefox's form recognition could not be reached (its code moved); using the page's own autocomplete names and a short list of rules", e); }
    fields = byRules(root.localName === "form" ? root : el.ownerDocument);
  }
  cache.set(root, { at: Date.now(), fields });
  for (const f of fields) byElement.set(f.element, f);
  return fields;
}

/** Cheap: the field [el] was at the last look at its form, or null. */
export function known(el) { return (el && byElement.get(el)) || null; }

function fieldAt(el) {
  if (!el || !["input", "select", "textarea"].includes(el.localName)) return null;
  const fields = fieldsOf(el);
  const mine = fields.find(f => f.element === el);
  if (!mine) return null;
  const kind = kindOf(mine.name);
  return { field: mine, kind, group: groupOf(mine.name), fields: fields.filter(f => kindOf(f.name) === kind && f.sec === mine.sec) };
}

/** The element that has the focus, through shadow roots. */
export function deepActive(doc) {
  let a = doc.activeElement;
  while (a?.shadowRoot?.activeElement) a = a.shadowRoot.activeElement;
  return a;
}

// ── What a person can see ──────────────────────────────────────────────────

function within(hit, e) {
  for (let n = e; n; n = n.parentNode || n.host) if (n === hit) return true;
  return false;
}

/**
 * Whether a person could see and reach [e]. Not seen: hidden or display:none
 * (itself or what it is in), visibility hidden, aria-hidden, smaller than 8 by
 * 8 pixels, faded below 30% (its own opacity times that of everything it is
 * in), clipped (clip, clip-path, or cut off by a box with overflow hidden),
 * placed outside what the page can scroll to, or, when in view, covered by
 * something else at its middle. A field further down a page that scrolls is
 * seen. What this cannot tell is listed in docs/EUSAFE.md §14.7.
 */
export function seen(e) {
  try {
    const doc = e.ownerDocument, win = doc.defaultView;
    if (!e.isConnected || e.disabled || e.readOnly || e.type === "hidden") return false;
    if (e.closest("[aria-hidden='true'], [inert]")) return false;
    if (!e.checkVisibility({ checkOpacity: true, checkVisibilityCSS: true, contentVisibilityAuto: true })) return false;
    let r = e.getBoundingClientRect();
    if (r.width < 8 || r.height < 8) return false;
    let opacity = 1;
    let box = { left: r.left, top: r.top, right: r.right, bottom: r.bottom };
    for (let n = e; n && n.nodeType === 1; n = n.parentElement || n.getRootNode()?.host) {
      const cs = win.getComputedStyle(n);
      opacity *= parseFloat(cs.opacity);
      if ((cs.clipPath && cs.clipPath !== "none") || (cs.clip && cs.clip !== "auto")) return false;
      if (n !== e && /hidden|clip/.test(cs.overflowX + " " + cs.overflowY)) {
        const c = n.getBoundingClientRect();
        box = { left: Math.max(box.left, c.left), top: Math.max(box.top, c.top), right: Math.min(box.right, c.right), bottom: Math.min(box.bottom, c.bottom) };
      }
    }
    if (!(opacity >= 0.3)) return false;
    if (box.right - box.left < 8 || box.bottom - box.top < 8) return false;
    const root = doc.scrollingElement || doc.documentElement;
    const x = r.left + win.scrollX, y = r.top + win.scrollY;
    if (x + r.width <= 0 || y + r.height <= 0 || x >= Math.max(root.scrollWidth, win.innerWidth) || y >= Math.max(root.scrollHeight, win.innerHeight)) return false;
    const cx = (box.left + box.right) / 2, cy = (box.top + box.bottom) / 2;
    if (cx >= 0 && cy >= 0 && cx < win.innerWidth && cy < win.innerHeight) {
      const hit = doc.elementFromPoint(cx, cy);
      const label = hit?.closest?.("label");
      if (hit && !within(hit, e) && !e.contains(hit) && !(label && (label.control === e || label.contains(e)))) return false;
    }
    return true;
  } catch (err) {
    return false;
  }
}

// ── The person's own typing, and what a fill put where ─────────────────────

const touched = new WeakSet();
const typedIn = new WeakMap();   // document → Set of form roots (null: no form) the person typed in
const last = new WeakMap();      // document → Map(element → { before, after, name })
let filling = 0;

const isSelect = e => e?.localName === "select";
const valueOf = e => (isSelect(e) ? String(e.selectedIndex) : e.value);

/** A trusted input or change event: the person's hand (a fill of ours is not). */
export function noteInput(event) {
  if (filling || !event.isTrusted) return;
  const e = event.composedTarget || event.target;
  if (!["input", "select", "textarea"].includes(e?.localName)) return;
  touched.add(e);
  const doc = e.ownerDocument;
  if (!typedIn.has(doc)) typedIn.set(doc, new Set());
  typedIn.get(doc).add(e.form || null);
}

/** The gentle rule (layer/autofill, may()): the field the person is in; otherwise only what is empty, or what an earlier fill of the same group put there. */
function may(f, focused, scope, group, doc) {
  const e = f.element;
  if (e === focused) return true;
  if (scope === 2) return false;
  const same = groupOf(f.name) === group;
  if (scope === 1 && !same) return false;
  if (touched.has(e)) return !isSelect(e) && !e.value;
  const mine = last.get(doc)?.get(e);
  const fromFill = !!mine && mine.after === valueOf(e);
  if (isSelect(e)) return !fromFill || same;
  if (!e.value) return true;
  return fromFill && same;
}

// ── The shape a box takes ──────────────────────────────────────────────────

function candidates(value) {
  const all = [value?.v, ...(Array.isArray(value?.alt) ? value.alt : [])];
  return all.filter(c => typeof c === "string" && c.length && c.length <= 400);
}

function plain(s) { return String(s).trim().toLowerCase().replace(/\s+/g, " "); }

/** The option of a drop-down that is one of [list]: by its value, then by its words. -1: none. */
function optionFor(select, list) {
  const options = [...select.options];
  for (const c of list) {
    const want = plain(c);
    let i = options.findIndex(o => plain(o.value) === want);
    if (i < 0) i = options.findIndex(o => plain(o.text) === want);
    if (i >= 0) return i;
  }
  return -1;
}

/** What the box says of the shape it wants: its placeholder, title and label, in small letters. */
function hint(e) {
  const label = e.labels?.[0]?.textContent || "";
  return [e.placeholder, e.title, e.getAttribute("aria-label"), label].filter(Boolean).join(" ").toLowerCase();
}

/** The one of [list] this text box takes, or null when none fits (nothing is cut to fit). */
function textFor(e, name, list) {
  let fit = list;
  if (e.localName !== "textarea") {
    // one line only: a street's lines come joined in another shape; if none is, they are joined here
    const single = fit.filter(c => !c.includes("\n"));
    fit = single.length ? single : fit.map(c => c.replace(/\s*\n\s*/g, ", "));
  }
  if (e.type === "month") fit = fit.filter(c => /^\d{4}-\d{2}$/.test(c));
  else if (e.type === "date") fit = fit.filter(c => /^\d{4}-\d{2}-\d{2}$/.test(c));
  else if (e.type === "number") fit = fit.filter(c => /^\d+$/.test(c));
  if (e.maxLength > 0) fit = fit.filter(c => c.length <= e.maxLength);
  if (!fit.length) return null;
  if (e.pattern) {
    try {
      const re = new RegExp("^(?:" + e.pattern + ")$", "v");
      const ok = fit.filter(c => re.test(c));
      if (ok.length) fit = ok;
    } catch (err) {}
  }
  if (name === "cc-exp" && e.type !== "month") {
    // "MM/YY", "MM / YYYY", "MM-JJJJ", "AAAA-MM": the year's length, the separator and which comes first, as far as the box says
    const h = hint(e);
    const Y = "(yyyy|yy|jjjj|jj|aaaa|aa)";
    const m = new RegExp("\\bmm\\s*([\\/\\-. ]?)\\s*" + Y + "\\b|\\b" + Y + "\\s*([\\/\\-. ]?)\\s*mm\\b").exec(h);
    if (m) {
      const yearFirst = !!m[3], year = (m[2] || m[3]).length, sep = m[1] ?? m[4] ?? "";
      const spaced = /mm\s+[\/\-.]\s+[yja]|[yja]\s+[\/\-.]\s+mm/.test(h);
      const score = c => {
        const p = /^(\d+)(\D*)(\d+)$/.exec(c);
        if (!p) return -1;
        const cYearFirst = p[1].length === 4, cYear = (cYearFirst ? p[1] : p[3]).length;
        return (cYearFirst === yearFirst ? 4 : 0) + (cYear === year ? 4 : 0) + (p[2].trim() === sep.trim() ? 2 : 0) + ((/\s/.test(p[2]) === spaced) ? 1 : 0);
      };
      fit = [...fit].sort((a, b) => score(b) - score(a));
    }
  }
  return fit[0];
}

/** Put [value] into [e]; true when the field now holds it. */
function put(e, name, value) {
  const list = candidates(value);
  if (!list.length) return false;
  if (isSelect(e)) {
    const i = optionFor(e, list);
    if (i < 0) return false;
    if (e.selectedIndex !== i) {
      e.selectedIndex = i;
      e.dispatchEvent(new e.ownerDocument.defaultView.Event("input", { bubbles: true }));
      e.dispatchEvent(new e.ownerDocument.defaultView.Event("change", { bubbles: true }));
    }
    return true;
  }
  const text = textFor(e, name, list);
  if (text == null) return false;
  e.setUserInput(text);
  return e.value === text || (e.type === "tel" && !!e.value);
}

/** A card number over several short boxes (four of four figures): each box its part. Returns the boxes it used. */
function splitNumber(targets, value, record) {
  const boxes = targets.filter(f => f.name === "cc-number" && !isSelect(f.element));
  const number = candidates(value).find(c => /^\d+$/.test(c));
  if (boxes.length < 2 || !number || !boxes.every(f => f.element.maxLength > 0 && f.element.maxLength < 8)) return [];
  if (boxes.reduce((n, f) => n + f.element.maxLength, 0) < number.length) return [];
  let at = 0;
  for (const f of boxes) {
    const e = f.element, before = valueOf(e);
    e.setUserInput(number.slice(at, at + e.maxLength));
    at += e.maxLength;
    record.set(e, { before, after: valueOf(e), name: f.name });
  }
  return boxes;
}

// ── What the child asks ────────────────────────────────────────────────────

/**
 * What the list is told of the field that has the focus (all of it is the
 * page process's word, used only to draw the list and to name the fields
 * eusafe is asked for): its kind, its name, its group, and the names of the
 * fields a fill could reach here.
 */
export function describe(el) {
  const at = fieldAt(el);
  if (!at || !seen(el)) return null;
  const doc = el.ownerDocument;
  const reach = at.fields.filter(f => f.element === el || seen(f.element));
  const names = scope => [...new Set(reach.filter(f => may(f, el, scope, at.group, doc)).map(f => f.name))];
  const mine = last.get(doc);
  return {
    kind: at.kind, name: at.field.name, group: at.group,
    names: [names(0), names(1), names(2)],
    // every box in view, to be filled or not: a second address line that already holds something still means the first gets one line
    present: [...new Set(reach.map(f => f.name))],
    undo: !!mine && mine.size > 0,
  };
}

/** The person picked an entry: fill from the field that has the focus. [values]: name → { v, alt } from eusafe. */
export function fill(doc, { kind, values, scope }) {
  const focused = deepActive(doc);
  const at = fieldAt(focused);
  if (!at || at.kind !== kind || !values || typeof values !== "object" || !seen(focused)) return { filled: [] };
  scope = scope === 1 || scope === 2 ? scope : 0;
  const record = new Map();
  const filled = [];
  filling++;
  try {
    const targets = at.fields.filter(f => values[f.name] && (f.element === focused || seen(f.element)) && may(f, focused, scope, at.group, doc));
    const split = values["cc-number"] ? splitNumber(targets, values["cc-number"], record) : [];
    if (split.length) filled.push("cc-number");
    for (const f of targets) {
      if (split.includes(f)) continue;
      const e = f.element, before = valueOf(e);
      if (!put(e, f.name, values[f.name])) continue;
      if (valueOf(e) !== before) record.set(e, { before, after: valueOf(e), name: f.name });
      filled.push(f.name);
    }
  } finally { filling--; }
  if (record.size) last.set(doc, record);
  return { filled: [...new Set(filled)] };
}

/** "Undo last fill": every field the last fill changed gets what it held before, unless it was edited since. */
export function undo(doc) {
  const l = last.get(doc);
  if (!l) return { undone: 0 };
  last.delete(doc);
  let undone = 0;
  filling++;
  try {
    for (const [e, f] of l) {
      if (!e.isConnected || valueOf(e) !== f.after) continue;
      if (isSelect(e)) {
        e.selectedIndex = Number(f.before);
        e.dispatchEvent(new e.ownerDocument.defaultView.Event("input", { bubbles: true }));
        e.dispatchEvent(new e.ownerDocument.defaultView.Event("change", { bubbles: true }));
      } else e.setUserInput(f.before);
      undone++;
    }
  } finally { filling--; }
  return { undone };
}

function valuesOf(fields) {
  const out = {};
  for (const f of fields) {
    const e = f.element;
    // (a drop-down's value is its option's text where the option names none; an option with an empty value is "Choose…")
    let v = e.value;
    v = String(v || "").trim();
    if (!v) continue;
    // a card number in several boxes is one number; anything else: the first box of that name
    if (f.name === "cc-number" && out[f.name] && e.maxLength > 0 && e.maxLength < 8) out[f.name] += v;
    else if (!(f.name in out)) out[f.name] = v.slice(0, 400);
  }
  return out;
}

/**
 * A form is being sent ([form]) or the page is going ([form] null: the forms
 * the person typed in): the address and the card it holds, for the offer to
 * save. Only something the person typed into, and only enough to be one: a
 * card number of 12 figures or more; a name with a street or a postcode.
 * Null when there is nothing to offer.
 */
export function submitted(doc, form) {
  const roots = form ? [form] : [...(typedIn.get(doc) || [])];
  const out = {};
  for (const root of roots) {
    const any = root ? controls(root)[0] : controls(doc).find(e => !e.form);
    if (!any) continue;
    const fields = fieldsOf(any);
    if (!fields.some(f => touched.has(f.element))) continue;
    for (const kind of ["identity", "card"]) {
      const mine = fields.filter(f => kindOf(f.name) === kind);
      if (out[kind] || !mine.some(f => touched.has(f.element))) continue;
      const v = valuesOf(mine);
      const enough = kind === "card"
        ? (v["cc-number"] || "").replace(/\D/g, "").length >= 12
        : (v.name || v["given-name"] || v["family-name"]) && (v["street-address"] || v["address-line1"] || v["postal-code"]);
      if (enough) out[kind] = v;
    }
  }
  return out.identity || out.card ? out : null;
}
