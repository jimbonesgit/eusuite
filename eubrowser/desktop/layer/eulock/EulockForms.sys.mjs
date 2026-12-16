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
 *     leak into boxes the page hides. A page that tries can still win (it may
 *     show a box the moment it is looked at and hide it after), so a fill
 *     covers ONLY THE GROUP the person is in (the name; phone and email; the
 *     address; the card) unless they ask for the rest in the list, which
 *     names it (docs/EUSAFE.md §14.13);
 *   - what is filled is kept out of Firefox's own form history (keepOut);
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
  "address-line3", "address-streetname", "address-housenumber", "address-level2", "address-level1", "postal-code", "country", "country-name", "tel", "tel-national", "tel-country-code", "email",
  "bday", "bday-day", "bday-month", "bday-year"];
export const CARD = ["cc-name", "cc-given-name", "cc-additional-name", "cc-family-name", "cc-number", "cc-exp", "cc-exp-month", "cc-exp-year", "cc-csc", "cc-type"];

export function kindOf(name) { return IDENTITY.includes(name) ? "identity" : CARD.includes(name) ? "card" : null; }

/** name · contact · address · birthday · card: what one fill covers by itself (layer/autofill's groups, but a card's fields are one group here). */
export function groupOf(name) {
  if (/^(name|given-name|additional-name|family-name|honorific-)/.test(name)) return "name";
  if (/^(tel|email)/.test(name)) return "contact";
  if (/^bday/.test(name)) return "birthday";
  if (/^cc-/.test(name)) return "card";
  return "address";
}

/** Each form box has a number for as long as it lives, so that a list made for one box never fills another. */
const ids = new WeakMap();
let lastId = 0;
export function idOf(e) { if (!ids.has(e)) ids.set(e, ++lastId); return ids.get(e); }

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

/** Words that mean a card's security code and nothing else; and words that mean it only beside a card's number and expiry. */
const CODE = /(^|[^a-z]|card|credit|cc)(cvv2?|cvc2?|cvn|csc)([^a-z]|$)|card.?(verification|security)/i;
const CODE_BESIDE = /security.?(code|number)|verification.?(code|number|value)|pr(ü|ue?)f(nummer|ziffer)|kartenpr|cryptogram|セキュリティ/i;
const CARDISH = /card|cc|cv[cvn]|csc|security|verif|pr(ü|ue?)f|crypto|expir|exp|valid|gültig|month|year|セキュリティ|カード|mm|yy/i;
function wordsOf(e) { return [e.name, e.id, e.placeholder, e.getAttribute("aria-label"), e.title, e.labels?.[0]?.textContent?.slice(0, 80)].filter(Boolean).join(" "); }

/**
 * A CARD'S BOX IS NEVER A LOGIN'S (docs/EUSAFE.md §14.13): what the login side asks before it takes a box for a
 * username, a password or a one-time code. True when the page says cc-…, when the words mean a card's code and
 * nothing else, or when Firefox's recognition reads it as a card's in a form with at least two of a card's parts
 * (a library's "card number" beside its PIN stays a login).
 */
export function isCard(e) {
  try {
    if (!e || !["input", "select"].includes(e.localName)) return false;
    const said = autocompleteName(e);
    if (said) return kindOf(said) === "card";
    if (/(^|\s)(username|(current|new)-password|one-time-code)(\s|$)/i.test(e.getAttribute("autocomplete") || "")) return false;
    const words = wordsOf(e);
    if (CODE.test(words)) return true;
    if (!CARDISH.test(words)) return false;
    const fields = fieldsOf(e), mine = fields.find(f => f.element === e);
    if (!mine || kindOf(mine.name) !== "card") return false;
    const parts = new Set(fields.map(f => (f.name === "cc-number" ? "number" : /^cc-exp/.test(f.name) ? "expiry" : f.name === "cc-csc" ? "code" : null)).filter(Boolean));
    return parts.size >= 2;
  } catch (err) { return false; }
}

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
    if (e.type === "password" && !autocompleteName(e) && !CODE.test(wordsOf(e))) continue;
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
      // (a password box is said to be a card's only by a cc- name)
      if (n && (e.type !== "password" || kindOf(n) === "card")) fields.push({ element: e, name: n, sec: "|" });
    }
    // a card's code in a box that hides what is typed: Firefox looks at no password box, so it is told by its words
    if (!fields.some(f => f.name === "cc-csc")) {
      const number = fields.find(f => f.name === "cc-number"), expiry = fields.some(f => /^cc-exp/.test(f.name));
      const code = [...(form.elements || [])].find(e => e.type === "password" && !/(current|new)-password/i.test(e.getAttribute("autocomplete") || "") &&
        (CODE.test(wordsOf(e)) || (number && expiry && CODE_BESIDE.test(wordsOf(e)))));
      if (code) fields.push({ element: code, name: "cc-csc", sec: number ? number.sec : "|" });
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

function parentOf(n) { return n.flattenedTreeParentNode || n.parentNode || n.host || null; }
function elementOf(n) { while (n && n.nodeType !== 1) n = parentOf(n) || n.host; return n; }
function within(n, e) {
  for (; n; n = parentOf(n)) if (n === e) return true;
  return false;
}
function alphaOf(colour) {
  const m = /rgba?\(([^)]*)\)/.exec(colour || "");
  if (!m) {
    if (colour === "transparent") return 0;
    const other = /\/\s*([\d.]+)(%?)\s*\)$/.exec(colour || "");      // color(srgb 0 0 0 / 0), oklch(… / 0)
    return other ? parseFloat(other[1]) / (other[2] ? 100 : 1) : 1;
  }
  const p = m[1].split(/[,\/\s]+/).filter(Boolean);
  return p.length > 3 ? parseFloat(p[3]) : 1;
}
function rgbOf(colour) { const m = /rgba?\(([^)]*)\)/.exec(colour || ""); return m ? m[1].split(/[,\/\s]+/).filter(Boolean).slice(0, 3).map(Number) : null; }

/** What a filter does to what is in it: { opacity, light, bad }. Shadows and tints are harmless; anything that could wipe a box out is bad. */
function filterOf(cs) {
  const out = { opacity: 1, light: 1, bad: false };
  if (!cs.filter || cs.filter === "none") return out;
  for (const [, name, arg] of cs.filter.matchAll(/([a-z-]+)\(((?:[^()]|\([^()]*\))*)\)/g)) {
    const n = parseFloat(arg) / (/%\s*$/.test(arg) ? 100 : 1);
    if (name === "opacity") out.opacity *= n;
    else if (name === "brightness" || name === "contrast") out.light *= n;
    else if (name === "blur") { if (!(n <= 1)) out.bad = true; }
    else if (!["drop-shadow", "grayscale", "saturate", "hue-rotate", "sepia", "invert"].includes(name)) out.bad = true;
  }
  return out;
}

/**
 * Something drawn ABOVE a field at a point of it: does the field still show through? Yes for what draws nothing
 * there (no ground, no picture, no replaced content, no shadow of its own), for what is itself all but clear, and
 * for a short line of plain words (a label that floats in the box). Anything else covers it, whether or not it
 * takes the pointer.
 */
function clear(node, e, win) {
  const el = elementOf(node);
  if (!el) return false;
  let opacity = 1;
  for (let n = el; n && n.nodeType === 1 && !n.contains(e); n = elementOf(parentOf(n))) opacity *= parseFloat(win.getComputedStyle(n).opacity);
  if (opacity < 0.1) return true;
  if (!/^(a|abbr|b|bdi|div|em|fieldset|form|i|label|legend|li|main|nav|ol|p|section|article|small|span|strong|table|tbody|td|th|tr|ul|dl|dt|dd|header|footer|aside|button|body|html|slot)$/.test(el.localName) && !el.localName.includes("-")) return false;
  const bare = cs => alphaOf(cs.backgroundColor) < 0.1 && cs.backgroundImage === "none" && (cs.backdropFilter || "none") === "none" && !/inset/.test(cs.boxShadow) && cs.borderImageSource === "none";
  const cs = win.getComputedStyle(el);
  if (!bare(cs)) return false;
  for (const part of ["::before", "::after"]) {
    const p = win.getComputedStyle(el, part);
    if (p.content && !["none", "normal", '""'].includes(p.content)) { if (!/^"[\p{L}\p{N}\p{P}\s*]{1,40}"$/u.test(p.content)) return false; }
    if (p.content && !["none", "normal"].includes(p.content) && !bare(p)) return false;
  }
  if (node.nodeType !== 3) return true;
  const text = node.nodeValue.trim();
  return text.length <= 80 && /^[\p{L}\p{M}\p{N}\p{P}\s+*=]*$/u.test(text) && parseFloat(cs.fontSize) <= Math.max(24, e.getBoundingClientRect().height);
}

/** Everything drawn at a point, topmost first: also what lets the pointer through, and also outside the part of the page in view. */
function stackAt(win, x, y) {
  try { return [...win.windowUtils.nodesFromRect(x, y, 1, 1, 1, 1, true, true, true, 1)]; } catch (err) { return [...win.document.elementsFromPoint(x, y)]; }
}

/** At this point, is [e] (or what is inside it) the first thing that is not clear? What [e] is IN is drawn under it, so meeting that first means [e] is hidden there. */
function shows(win, e, x, y) {
  for (const n of stackAt(win, x, y)) {
    if (within(n, e)) return true;
    if (!clear(n, e, win)) return false;
  }
  return false;
}

/**
 * Whether a person could see and reach [e]. Not seen: hidden or display:none
 * (itself or what it is in), visibility hidden, aria-hidden, smaller than 8 by
 * 8 pixels, faded below 30% (opacity, and filters that fade, over everything
 * it is in), under a mask, a blur, a blend or a clip, its text clear or the
 * colour of its ground, cut off by ANY box that does not show what overflows
 * it (a box that scrolls counts as showing what it can be scrolled to only
 * when it is itself of a size to be seen and scrolled), outside what the page
 * can scroll to, or COVERED: at its middle, and at one point more, the first
 * thing drawn there that is not clear must be the field itself. Looked at also
 * for a field further down the page, and whether or not the cover takes the
 * pointer. What this cannot tell is listed in docs/EUSAFE.md §14.13.
 */
export function seen(e) {
  try {
    const doc = e.ownerDocument, win = doc.defaultView;
    if (!e.isConnected || e.disabled || e.readOnly || e.type === "hidden") return false;
    if (e.closest("[aria-hidden='true'], [inert]")) return false;
    if (!e.checkVisibility({ checkOpacity: true, checkVisibilityCSS: true, contentVisibilityAuto: true })) return false;
    const r = e.getBoundingClientRect();
    if (r.width < 8 || r.height < 8) return false;
    const html = doc.documentElement, body = doc.body;
    const own = win.getComputedStyle(e);
    if (!isSelect(e)) {
      if (alphaOf(own.color) < 0.3 || alphaOf(own.webkitTextFillColor) < 0.3 || parseFloat(own.fontSize) < 6 || Math.abs(parseFloat(own.textIndent)) > r.width) return false;
    }
    const rootStyle = win.getComputedStyle(html);
    const handedUp = rootStyle.overflowX === "visible" && rootStyle.overflowY === "visible";   // then the body's overflow is the window's, not the body's
    const windowStyle = handedUp && body ? win.getComputedStyle(body) : rootStyle;
    let opacity = 1, light = 1, escapes = null, away = null, ground = null;
    let box = { left: r.left, top: r.top, right: r.right, bottom: r.bottom };
    const cut = c => ({ left: Math.max(box.left, c.left), top: Math.max(box.top, c.top), right: Math.min(box.right, c.right), bottom: Math.min(box.bottom, c.bottom) });
    const small = b => b.right - b.left < 8 || b.bottom - b.top < 8;
    for (let n = e; n && n.nodeType === 1; n = elementOf(parentOf(n))) {
      const cs = win.getComputedStyle(n), f = filterOf(cs);
      opacity *= parseFloat(cs.opacity) * f.opacity;
      light *= f.light;
      if (f.bad || (cs.maskImage && cs.maskImage !== "none") || (cs.mixBlendMode && cs.mixBlendMode !== "normal")) return false;
      if ((cs.clipPath && cs.clipPath !== "none") || (cs.clip && cs.clip !== "auto")) return false;
      if (!ground && (cs.backgroundImage !== "none" || alphaOf(cs.backgroundColor) >= 0.9)) ground = cs;
      const holdsFixed = cs.transform !== "none" || cs.perspective !== "none" || cs.filter !== "none" || /paint|layout|strict|content/.test(cs.contain || "");
      if (holdsFixed || (escapes === "absolute" && cs.position !== "static")) escapes = null;
      const isWindow = n === html || (n === body && handedUp);
      if (n !== e && !escapes && !isWindow && (cs.overflowX !== "visible" || cs.overflowY !== "visible")) {
        const c = n.getBoundingClientRect(), left = cut(c);
        if (!small(left)) box = left;
        else {
          // outside this box's view: only a box a person can scroll to it counts, and from here on that box stands for the field
          const scrolls = s => s === "auto" || s === "scroll";
          const x = r.left - c.left + n.scrollLeft, y = r.top - c.top + n.scrollTop;
          const there = x > -r.width && y > -r.height && x < n.scrollWidth && y < n.scrollHeight &&
            (scrolls(cs.overflowX) || (r.left < c.right && r.right > c.left)) && (scrolls(cs.overflowY) || (r.top < c.bottom && r.bottom > c.top));
          if (!there || c.width < 200 || c.height < 120) return false;
          away = n;
          box = { left: c.left, top: c.top, right: c.right, bottom: c.bottom };
        }
      }
      if (cs.position === "fixed") escapes = "fixed"; else if (cs.position === "absolute" && escapes !== "fixed") escapes = "absolute";
    }
    if (!(opacity >= 0.3) || !(light >= 0.5 && light <= 2)) return false;
    if (small(box)) return false;
    // text in the very colour of what it stands on
    if (!isSelect(e) && ground && ground.backgroundImage === "none") {
      const a = rgbOf(own.color), b = rgbOf(ground.backgroundColor);
      if (a && b && a.reduce((n, v, i) => n + Math.abs(v - b[i]), 0) < 24) return false;
    }
    const root = doc.scrollingElement || html;
    const x = r.left + win.scrollX, y = r.top + win.scrollY;
    if (x + r.width <= 0 || y + r.height <= 0 || x >= Math.max(root.scrollWidth, win.innerWidth) || y >= Math.max(root.scrollHeight, win.innerHeight)) return false;
    // a window that does not scroll shows only what is in it now
    const still = v => v === "hidden" || v === "clip";
    if ((still(windowStyle.overflowX) && (box.right <= 0 || box.left >= win.innerWidth)) || (still(windowStyle.overflowY) && (box.bottom <= 0 || box.top >= win.innerHeight))) return false;
    const at = away || e, cy = (box.top + box.bottom) / 2, cx = part => box.left + (box.right - box.left) * part;
    if (away) return shows(win, at, cx(0.5), cy);
    return shows(win, at, cx(0.5), cy) && (shows(win, at, cx(0.8), cy) || shows(win, at, cx(0.2), cy));
  } catch (err) {
    return false;
  }
}

// ── The person's own typing, and what a fill put where ─────────────────────

const touched = new WeakSet();
/** Typed-in boxes a person could see when they typed (a page may take its form away before it sends it). */
const seenThen = new WeakSet();
const typedIn = new WeakMap();   // document → Set of form roots (null: no form) the person typed in
const last = new WeakMap();      // document → Map(element → { before, after, name }): the last fill, for Undo
const filledBy = new WeakMap();  // element → what a fill of ours left in it, whichever fill that was
let filling = 0;

const isSelect = e => e?.localName === "select";
const valueOf = e => (isSelect(e) ? String(e.selectedIndex) : e.value);

/** A trusted input or change event: the person's hand (a fill of ours is not). */
export function noteInput(event) {
  if (filling || !event.isTrusted) return;
  const e = event.composedTarget || event.target;
  if (!["input", "select", "textarea"].includes(e?.localName)) return;
  touched.add(e);
  if (kindOf(byElement.get(e)?.name || autocompleteName(e) || "") ? seen(e) : !seenThen.has(e) && seen(e)) seenThen.add(e);
  const doc = e.ownerDocument;
  if (!typedIn.has(doc)) typedIn.set(doc, new Set());
  typedIn.get(doc).add(e.form || null);
}

/** The gentle rule (layer/autofill, may()): the field the person is in; otherwise only what is empty, or what an earlier fill of the same group put there. */
function may(f, focused, scope, group) {
  const e = f.element;
  if (e === focused) return true;
  if (scope === 2) return false;
  const same = groupOf(f.name) === group;
  if (scope === 1 && !same) return false;
  if (touched.has(e)) return !isSelect(e) && !e.value;
  const fromFill = filledBy.has(e) && filledBy.get(e) === valueOf(e);
  if (isSelect(e)) return !fromFill || same;
  if (!e.value) return true;
  return fromFill && same;
}

// ── Kept out of Firefox's form history ─────────────────────────────────────
//
// Firefox keeps what is typed in a form, in plain text, to offer it again (formhistory.sqlite). It leaves out a
// full card number and what a page marks autocomplete="off", but not an expiry, a security code, a phone number
// or a card number in parts. What eusafe puts into a box does not belong there. Firefox's own code asks, for each
// box, whether it is one of its password manager's (FormHistoryChild asks the LoginManager actor's
// isLoginManagerField) and then leaves it out; here that question, on this page's actor object only, also says yes
// for a box eusafe filled. The person's form history stays on for everything else, and the engine's files are not
// touched. If an update moves that question nothing breaks: the box is kept as any other, and the fill test says so.

const ours = new WeakSet();
let historyWarned = false;
const asked = new WeakSet();   // the LoginManager actors whose question is answered here already

/** eusafe filled [e]: its value stays out of the form history for as long as the box lives. */
export function keepOut(e) {
  ours.add(e);
  try {
    const actor = e.ownerDocument.defaultView.windowGlobalChild.getActor("LoginManager");
    if (!actor || asked.has(actor) || typeof actor.isLoginManagerField !== "function") return;
    const was = actor.isLoginManagerField;
    actor.isLoginManagerField = function (input) { return ours.has(input) || was.call(this, input); };
    asked.add(actor);
  } catch (err) { if (!historyWarned) { historyWarned = true; console.warn("eusafe: what is filled could not be kept out of the form history (Firefox's code moved)", err); } }
}

/** A short sign of [text], to know it again without keeping it: salted anew in every process, never written anywhere. */
const SALT = Math.random().toString(36) + Math.random().toString(36);
export function digest(text) {
  const h = Cc["@mozilla.org/security/hash;1"].createInstance(Ci.nsICryptoHash);
  h.init(h.SHA256);
  const bytes = new TextEncoder().encode(SALT + text);
  h.update(bytes, bytes.length);
  return h.finish(true);
}

// ── The shape a box takes ──────────────────────────────────────────────────

function candidates(value) {
  const all = [value?.v, ...(Array.isArray(value?.alt) ? value.alt : [])];
  return all.filter(c => typeof c === "string" && c.length && c.length <= 400);
}

function plain(s) { return String(s).trim().toLowerCase().replace(/\s+/g, " "); }

const MONTHS = new Map();
/** The month a text names, in most languages shops write: 4 for "April", "Apr.", "avril", "04 - April", "4月"; "04" alone too. Null: none. */
export function monthOf(text) {
  if (!MONTHS.size) {
    for (const l of ["en", "de", "fr", "es", "it", "nl", "pt", "da", "sv", "nb", "fi", "pl", "cs", "sk", "hu", "ro", "tr", "el", "ru", "uk", "bg", "hr", "sl", "et", "lv", "lt", "ga", "ca"]) {
      for (const month of ["long", "short"]) for (const how of [{ month }, { month, day: "numeric" }]) {
        const f = new Intl.DateTimeFormat(l, how);
        for (let m = 0; m < 12; m++) {
          const w = f.formatToParts(new Date(2031, m, 10)).find(p => p.type === "month")?.value.toLowerCase().replace(/\.$/, "");
          if (w && /\p{L}/u.test(w) && !MONTHS.has(w)) MONTHS.set(w, m + 1);
        }
      }
    }
  }
  const t = plain(text);
  for (const w of t.split(/[^\p{L}\p{M}]+/u)) if (w && MONTHS.has(w)) return MONTHS.get(w);
  const n = /^\D{0,3}(\d{1,2})(?!\d)/.exec(t);
  return n && +n[1] >= 1 && +n[1] <= 12 ? +n[1] : null;
}

/** For a drop-down of months: which month each option is, by its WORDS; by its value only where no words say so, and then counted from 0 where the values are. */
function monthsOf(select) {
  const options = [...select.options];
  const by = options.map(o => monthOf(o.text));
  if (new Set(by.filter(Boolean)).size >= 2) return by;
  const n = options.map(o => (/^\d{1,2}$/.test(o.value.trim()) ? +o.value : null));
  const from0 = n.includes(0) && !n.includes(12);
  return n.map(v => (v === null ? null : from0 ? v + 1 : v >= 1 && v <= 12 ? v : null));
}

/**
 * The option of a drop-down that is one of [list]: BY ITS WORDS FIRST, what the person reads. By its value only
 * when no option's words say it, and only where its words do not say something else (a value that is a figure
 * beside words with another figure). -1: none. (Until 2026-12-15 the value came first: with months whose values
 * count from 0, April's "4" picked May.)
 */
function optionFor(select, name, list) {
  const options = [...select.options];
  if (/-month$/.test(name)) {
    const want = monthOf(list[0]);
    return want ? monthsOf(select).indexOf(want) : -1;
  }
  for (const c of list) {
    const i = options.findIndex(o => plain(o.text) === plain(c));
    if (i >= 0) return i;
  }
  if (name === "tel-country-code") {
    const code = list.map(c => c.replace(/\D/g, "").replace(/^00/, "")).find(Boolean);
    const some = options.filter(o => new RegExp("\\+\\s?" + code + "(?!\\d)").test(o.text));
    if (code && some.length === 1) return options.indexOf(some[0]);
  }
  for (const c of list) {
    const want = plain(c);
    const i = options.findIndex(o => plain(o.value) === want && !(/^\d+$/.test(want) && /\d/.test(o.text) && !(o.text.match(/\d+/g) || []).some(d => +d === +want)));
    if (i >= 0) return i;
  }
  return -1;
}

/** What a drop-down says, for keeping: its WORDS, which are what the person chose. A form's own number for an option is nobody's state or country. */
function chosen(select, name) {
  const o = select.selectedOptions[0];
  if (!o || !o.value.trim()) return "";
  const text = o.text.trim();
  if (/-month$/.test(name)) { const m = monthsOf(select)[select.selectedIndex]; return m ? String(m) : ""; }
  if (name === "country" || name === "country-name") return /^[A-Za-z]{2,3}$/.test(o.value.trim()) ? o.value.trim() : text;
  if (name === "tel-country-code") return /\+\s?\d{1,3}/.exec(text)?.[0] || /^\+?\d{1,4}$/.exec(o.value.trim())?.[0] || "";
  return text;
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
  if (name === "cc-exp-year" && e.type !== "month") {
    // "YY" or "YYYY", where the box says so
    const y = /(?:^|[^a-z])(yyyy|jjjj|aaaa|yy|jj|aa)(?:[^a-z]|$)/.exec(hint(e));
    if (y) fit = [...fit].sort((a, b) => (b.length === y[1].length) - (a.length === y[1].length));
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
    const i = optionFor(e, name, list);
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
  keepOut(e);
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
    keepOut(e);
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
  const names = scope => [...new Set(reach.filter(f => may(f, el, scope, at.group)).map(f => f.name))];
  const mine = last.get(doc);
  return {
    kind: at.kind, name: at.field.name, group: at.group, field: idOf(el),
    names: [names(0), names(1), names(2)],
    // every box in view, to be filled or not: a second address line that already holds something still means the first gets one line
    present: [...new Set(reach.map(f => f.name))],
    undo: !!mine && mine.size > 0,
  };
}

/** The person picked an entry: fill from the field that has the focus. [values]: name → { v, alt } from eusafe. */
export function fill(doc, { kind, values, scope, field }) {
  const focused = deepActive(doc);
  // the list was made for one box: if the page moved the focus to another since, nothing is filled
  if (!focused || idOf(focused) !== field) return { filled: [], moved: true };
  const at = fieldAt(focused);
  if (!at || at.kind !== kind || !values || typeof values !== "object" || !seen(focused)) return { filled: [] };
  scope = scope === 0 || scope === 2 ? scope : 1;
  const record = new Map();
  const filled = [];
  filling++;
  try {
    const targets = at.fields.filter(f => values[f.name] && (f.element === focused || seen(f.element)) && may(f, focused, scope, at.group));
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
  for (const [e, f] of record) filledBy.set(e, f.after);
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

/** One group of fields as values by name, and the names left out because the page set them and not the person ([left]). */
function valuesOf(fields) {
  const out = {}, left = new Set();
  for (const f of fields) {
    const e = f.element;
    const v = String((isSelect(e) ? chosen(e, f.name) : e.value) || "").trim();
    if (!v) continue;
    // ONLY WHAT THE PERSON COULD SEE AND PUT THERE, by hand or with a fill of ours: a value the page supplied,
    // in a box shown or hidden, is not the person's word and must not change what eusafe holds
    const visible = seen(e);
    const theirs = (touched.has(e) && (visible || seenThen.has(e))) || (visible && filledBy.has(e) && filledBy.get(e) === valueOf(e));
    if (!theirs) { if (visible) left.add(f.name); continue; }
    // a card number in several boxes is one number; anything else: the first box of that name
    if (f.name === "cc-number" && out[f.name] && e.maxLength > 0 && e.maxLength < 8) out[f.name] += v;
    else if (!(f.name in out)) out[f.name] = v.slice(0, 400);
  }
  return { values: out, left: [...left].filter(n => !(n in out)) };
}

/**
 * A form is being sent ([form]) or the page is going ([form] null: the forms
 * the person typed in): the address and the card it holds, for the offer to
 * save. Only what the person could see and put there themselves (valuesOf),
 * only ONE part of the form (where it asks for a shipping and a billing
 * address, the one they typed most in: the two are never mixed), and only
 * enough to be one: a card number of 12 figures or more; a name with a street
 * or a postcode. Null when there is nothing to offer.
 */
export function submitted(doc, form) {
  const roots = form ? [form] : [...(typedIn.get(doc) || [])];
  const out = { left: {} };
  for (const root of roots) {
    const any = root ? controls(root)[0] : controls(doc).find(e => !e.form);
    if (!any) continue;
    const fields = fieldsOf(any);
    if (!fields.some(f => touched.has(f.element))) continue;
    for (const kind of ["identity", "card"]) {
      if (out[kind]) continue;
      const parts = new Map();
      for (const f of fields) if (kindOf(f.name) === kind) { if (!parts.has(f.sec)) parts.set(f.sec, []); parts.get(f.sec).push(f); }
      const typed = list => list.filter(f => touched.has(f.element)).length;
      const street = list => list.some(f => /^(street-address|address-line1|address-streetname|postal-code)$/.test(f.name));
      const ordered = [...parts.values()].sort((a, b) => typed(b) - typed(a));
      // a name or an email with no word of which part it belongs to goes with the one address there is
      const loose = kind === "identity" ? ordered.filter(l => !street(l)) : [];
      const whole = ordered.filter(l => !loose.includes(l));
      for (const list of whole.length ? whole : ordered) {
        const mine = whole.length === 1 ? [...list, ...loose.flat()] : list;
        if (!typed(mine)) continue;
        const { values: v, left } = valuesOf(mine);
        const enough = kind === "card"
          ? (v["cc-number"] || "").replace(/\D/g, "").length >= 12
          : (v.name || v["given-name"] || v["family-name"]) && (v["street-address"] || v["address-line1"] || v["address-streetname"] || v["postal-code"]);
        if (enough) { out[kind] = v; out.left[kind] = left; break; }
      }
    }
  }
  return out.identity || out.card ? out : null;
}
