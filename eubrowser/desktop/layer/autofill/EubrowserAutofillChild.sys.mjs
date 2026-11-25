/* eubrowser — gentler form filling, the page side (see EubrowserAutofill.sys.mjs).
 *
 * The rules, for every field but the one the person picked the entry in:
 *   - text typed or chosen by the person is never replaced;
 *   - a field that holds anything is left alone, except one an earlier fill put there in the
 *     same group (picking another address replaces the address, and nothing else);
 *   - a drop-down the person set is left alone;
 *   - "only the name / address / contact" and "only this field" narrow it further.
 * A fill is remembered with what each field held before: "Undo last fill" puts that back,
 * except in fields edited since.
 */
import { FormAutofillHandler } from "resource://gre/modules/shared/FormAutofillHandler.sys.mjs";
import { FormAutofillChild } from "resource://autofill/FormAutofillChild.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  FormAutofillContent: "resource://autofill/FormAutofillContent.sys.mjs",
  setTimeout: "resource://gre/modules/Timer.sys.mjs",
});

const FILLED = "autofill"; // FIELD_STATES.AUTO_FILLED
const MARK = "-eu-fill";   // travels inside the entry's own profile: "scope|group|number"
const on = () => Services.prefs.getBoolPref("eubrowser.autofill.gentle", true);
const scopeNow = () => { const s = Services.prefs.getIntPref("eubrowser.autofill.scope", 0); return s === 1 || s === 2 ? s : 0; };

const touched = new WeakSet();   // fields the person typed in or set
let filling = 0;                 // >0 while Firefox (or our undo) writes: its events are not the person's
const last = new WeakMap();      // handler → { id, fields: Map(element → {detail, before, after}) }
let number = 0;

/** name · contact · address · card · cardname — what one "group" is. */
export function groupOf(name) {
  if (/^(name|given-name|additional-name|family-name|honorific-)/.test(name)) return "name";
  if (/^(tel|email)/.test(name)) return "contact";
  if (/^cc-(name|given-name|additional-name|family-name)/.test(name)) return "cardname";
  if (/^cc-/.test(name)) return "card";
  return "address";
}
const GROUP_WORDS = { name: "Only the name", contact: "Only phone and email", address: "Only the address", card: "Only the card", cardname: "Only the name" };

const isSelect = e => e?.localName == "select";
const valueOf = e => (isSelect(e) ? String(e.selectedIndex) : e.value);

function mark(profile, handler, focusedId) {
  const m = /^([012])\|([a-z]+)\|([\w.-]+)$/.exec((profile && profile[MARK]) || "");
  if (m) return { scope: +m[1], group: m[2], id: m[3] };
  const d = focusedId && handler.getFieldDetailByElementId(focusedId);
  return { scope: scopeNow(), group: d ? groupOf(d.fieldName) : "", id: "" };
}

/** May this fill touch this field? */
function may(detail, focusedId, m, form) {
  const e = detail.element;
  if (!e) return false;
  if (detail.elementId == focusedId) return true;
  if (m.scope == 2) return false;
  const same = groupOf(detail.fieldName) == m.group;
  if (m.scope == 1 && !same) return false;
  if (touched.has(e)) return !isSelect(e) && !e.value;   // emptied by the person again: empty
  const mine = last.get(form)?.fields.get(e);
  const fromFill = e.autofillState == FILLED || (mine && m.id && last.get(form).id == m.id);
  if (isSelect(e)) return !fromFill || same;
  if (!e.value) return true;
  return fromFill && same;
}

function narrow(handler, focusedId, ids, profile) {
  const m = mark(profile, handler, focusedId);
  const ok = new Set();
  for (const d of handler.fieldDetails) if (ids.includes(d.elementId) && may(d, focusedId, m, handler)) ok.add(d.elementId);
  return { m, ids: ids.filter(id => ok.has(id)) };
}

// ── the hooks: Firefox's own functions, called with fewer fields ─────────────────────────
const H = FormAutofillHandler?.prototype, C = FormAutofillChild?.prototype;
const missing = [];
for (const [o, where, names] of [
  [H, "FormAutofillHandler", ["fillFields", "previewFields", "getFieldDetailByElementId", "changeFieldState", "clearFilledFields"]],
  [FormAutofillHandler, "FormAutofillHandler", ["fillFieldValue"]],
  [C, "FormAutofillChild", ["searchResultToAutoCompleteResult"]],
]) for (const n of names) if (typeof o?.[n] != "function") missing.push(where + "." + n);

if (missing.length) {
  console.warn("eubrowser: form filling is Firefox's own (its code moved: " + missing.join(", ") + ")");
} else if (!H.fillFields.eubrowser) {
  const fillFields = H.fillFields, previewFields = H.previewFields, clearFilled = H.clearFilledFields, setValue = FormAutofillHandler.fillFieldValue;
  const toResult = C.searchResultToAutoCompleteResult;

  FormAutofillHandler.fillFieldValue = function (...args) {
    filling++;
    try { return setValue.apply(this, args); } finally { filling--; }
  };

  H.fillFields = function (focusedId, ids, profile, isFormChange, ...rest) {
    if (!on()) return fillFields.call(this, focusedId, ids, profile, isFormChange, ...rest);
    let m = null, before = null, use = ids;
    try {
      ({ m, ids: use } = narrow(this, focusedId, ids, profile));
      before = new Map();
      for (const d of this.fieldDetails) if (use.includes(d.elementId)) before.set(d.element, { detail: d, value: valueOf(d.element), state: d.element.autofillState });
    } catch (e) { console.error("eubrowser autofill:", e); before = null; use = ids; }
    filling++;
    let out;
    try { out = fillFields.call(this, focusedId, use, profile, isFormChange, ...rest); } finally { filling--; }
    try {
      if (before) {
        const keep = isFormChange && last.get(this)?.id == m.id ? last.get(this) : { id: m.id, fields: new Map() };
        for (const [e, b] of before) {
          if (valueOf(e) == b.value && e.autofillState == b.state) continue;
          const old = keep.fields.get(e);
          keep.fields.set(e, { detail: b.detail, before: old ? old.before : b.value, state: old ? old.state : b.state, after: valueOf(e) });
        }
        if (keep.fields.size) last.set(this, keep);
      }
    } catch (e) { console.error("eubrowser autofill:", e); }
    return out;
  };
  H.fillFields.eubrowser = true;

  H.previewFields = function (ids, profile, ...rest) {
    let use = ids;
    try { if (on() && profile) use = narrow(this, focusedOf(this), ids, profile).ids; } catch (e) { use = ids; }
    return previewFields.call(this, use, profile, ...rest);
  };

  H.clearFilledFields = function (...args) {
    filling++;
    try { return clearFilled.apply(this, args); } finally { filling--; }
  };

  C.searchResultToAutoCompleteResult = function (search, input, records, ...rest) {
    const result = toResult.call(this, search, input, records, ...rest);
    try { if (on()) rows(this, result, input, records); } catch (e) { console.error("eubrowser autofill:", e); }
    return result;
  };
}

function focusedOf(handler) {
  const e = lazy.FormAutofillContent.controlledElement;
  return handler.fieldDetails.find(d => d.element == e)?.elementId;
}

/** Our rows in Firefox's list, and the mark on each of its entries. */
function rows(child, result, input, records) {
  if (!result || !Array.isArray(result._popupLabels) || result._isSecure === false) return;
  const handler = child._fieldDetailsManager.getFormHandler(input);
  const detail = handler?.getFieldDetailByElement(input);
  if (!detail) return;
  const row = (primary, message, data) => ({
    primary, secondary: "", ariaLabel: primary, style: "generic",
    comment: JSON.stringify({ secondary: "", ariaLabel: primary, fillMessageName: message, fillMessageData: data }),
  });
  if (result._isInputAutofilled) {
    const l = last.get(handler);
    if (l?.id && result._popupLabels.length) result._popupLabels.push(row("Undo last fill", "FormAutofill:EubrowserUndo", { focusElementId: detail.elementId, id: l.id }));
    return;
  }
  const entries = result._popupLabels.filter(l => l.profile);
  if (!entries.length) return;
  const group = groupOf(detail.fieldName), names = records.allFieldNames || [];
  const others = names.filter(n => n != detail.fieldName);
  const inGroup = others.some(n => groupOf(n) == group), beyond = others.some(n => groupOf(n) != group);
  let scope = scopeNow();
  if (scope == 1 && !inGroup) scope = 2;
  for (const l of entries) l.profile = { ...l.profile, [MARK]: `${scope}|${group}|${Services.appinfo.uniqueProcessID}.${Date.now()}.${++number}` };
  if (!others.length) return;
  const pick = [[0, "Everything empty"]];
  if (inGroup && beyond) pick.push([1, GROUP_WORDS[group]]);
  pick.push([2, "Only this field"]);
  const at = pick.some(([s]) => s == scope) ? scope : scope == 1 ? 0 : scope;
  for (const [s, words] of pick) result._popupLabels.push(row((s == at ? "● " : "○ ") + words, "FormAutofill:EubrowserScope", { focusElementId: detail.elementId, scope: s }));
}

function undo(handler, id) {
  const l = last.get(handler);
  if (!l || !id || l.id != id) return false;
  last.delete(handler);
  handler.cancelRefillOnSiteClearingFieldsAction?.();
  filling++;
  try {
    // drop-downs first: Firefox resets those itself once every text field is the person's again
    const all = [...l.fields].sort(([a], [b]) => isSelect(b) - isSelect(a));
    for (const [e, f] of all) {
      if (!e.isConnected || valueOf(e) != f.after) continue;
      const value = isSelect(e) ? e.options[+f.before]?.value : f.before;
      if (value === undefined) continue;
      if (valueOf(e) != f.before) FormAutofillHandler.fillFieldValue(e, value, { ignoreFocus: true });
      handler.changeFieldState(f.detail, f.state === FILLED ? FILLED : "");
    }
  } finally { filling--; }
  return true;
}

export class EubrowserAutofillChild extends JSWindowActorChild {
  handleEvent(event) {
    if (event.type == "focusin" || filling || !event.isTrusted) return;
    const e = event.composedTarget || event.target;
    if (e?.localName == "input" || e?.localName == "select" || e?.localName == "textarea") touched.add(e);
  }
  receiveMessage(msg) {
    if (msg.name == "EubrowserAutofill:Reopen") {
      lazy.setTimeout(() => { try { lazy.FormAutofillContent.repopulatePopup(); } catch (e) {} }, 50);
    } else if (msg.name == "EubrowserAutofill:Undo") {
      let fa = null;
      try { fa = this.manager.getActor("FormAutofill"); } catch (e) { return; }
      for (const h of handlersOf(fa, this.document)) undo(h, msg.data.id);
    }
  }
}

function handlersOf(fa, doc) {
  const out = new Set();
  for (const e of doc.querySelectorAll("input, select, textarea")) {
    const h = fa._fieldDetailsManager?.getFormHandler(e);
    if (h) out.add(h);
  }
  // fields inside shadow roots: the one that has the focus
  const c = lazy.FormAutofillContent.controlledElement;
  const h = c && c.ownerDocument == doc && fa._fieldDetailsManager?.getFormHandler(c);
  if (h) out.add(h);
  return out;
}
