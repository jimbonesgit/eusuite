/* eubrowser × eusafe — the page side (runs in the page's process).
 *
 * Finds the login boxes, fills them when the person picked a login in
 * eusafe's menu, and notices a sign-in so eubrowser can offer to save it.
 * The same for address and card fields (EulockForms.sys.mjs has the rules:
 * which field is which, what may be filled, what a person can see).
 * Reads nothing else on the page and sends nothing anywhere but to
 * eubrowser's own window (EulockFillParent). Silent unless the person
 * switched on "Fill logins from eusafe".
 */

import * as Forms from "resource://eubrowser-eulock/EulockForms.sys.mjs";

const PREF_ON = "eubrowser.eulock.fill";
const PREF_FORMS = "eubrowser.eulock.forms";
/** Identities and cards (docs/EUSAFE.md §14.7): with the filling on, unless "No cards or identities from eusafe". */
function formsOn() { return Services.prefs.getBoolPref(PREF_ON, false) && Services.prefs.getBoolPref(PREF_FORMS, true); }
const USERISH = /user|e-?mail|login|account|identifier|phone/i;
const OTPISH = /otp|totp|2fa|one.?time|verification.?code|auth.?code/i;

function usable(e) {
  return e && e.localName === "input" && !e.disabled && !e.readOnly &&
    e.getClientRects().length > 0 && e.ownerDocument.defaultView.getComputedStyle(e).visibility !== "hidden";
}
function textish(e) { return ["text", "email", "tel"].includes(e.type); }
function words(e) { return (e.name || "") + " " + (e.id || "") + " " + (e.placeholder || ""); }
function inputs(scope) { return [...scope.querySelectorAll("input")].filter(usable); }
function passwords(scope) { return inputs(scope).filter(e => e.type === "password"); }

function looksLikeUsername(e) {
  if (!textish(e)) return false;
  const ac = (e.autocomplete || "").toLowerCase();
  if (ac.includes("username") || ac === "email") return true;
  if (e.type === "email") return true;
  return USERISH.test(words(e)) && !/search|query/i.test(words(e));
}

function isOtp(e) {
  return textish(e) && ((e.autocomplete || "").includes("one-time-code") || OTPISH.test(words(e)));
}

/** The username box that goes with [pw]: the nearest text box before it, in its form or page. */
function usernameFor(pw) {
  const all = inputs(pw.form || pw.ownerDocument);
  for (let i = all.indexOf(pw) - 1; i >= 0; i--) if (textish(all[i]) && !isOtp(all[i])) return all[i];
  return null;
}

/**
 * A password box that asks for a NEW password (a sign-up, a change of
 * password): where eusafe may suggest one. Conservative, so a box that
 * takes the password the person already has is never read as new:
 *  - the page says so (autocomplete="new-password"), or
 *  - the box is in a form with two or more password boxes, is not the one
 *    for the current password (said by the page, by its name, or, of three,
 *    by coming first), and the form marks none of its boxes as new itself.
 */
function isFresh(e) {
  if (!usable(e) || e.type !== "password") return false;
  const ac = (e.autocomplete || "").toLowerCase();
  if (ac.includes("new-password")) return true;
  if (ac.includes("current-password") || !e.form) return false;
  const pws = passwords(e.form);
  if (pws.length < 2 || /current|old|existing/i.test(words(e))) return false;
  if (pws.some(p => (p.autocomplete || "").toLowerCase().includes("new-password"))) return false;
  if (pws.length >= 3 && pws[0] === e) return false;
  return true;
}

/** What the box itself says a password may be: read before a suggestion is made (eusafe makes it, not this page). */
function rulesOf(e) {
  const rules = e.getAttribute("passwordrules") || "";
  return { max: e.maxLength > 0 ? e.maxLength : -1, min: e.minLength > 0 ? e.minLength : -1, rules: rules.slice(0, 500) };
}

function roleOf(e) {
  if (!usable(e)) return null;
  if (e.type === "password") return "password";
  if (isOtp(e)) return "otp";
  if (looksLikeUsername(e)) return "username";
  if (passwords(e.form || e.ownerDocument).some(p => usernameFor(p) === e)) return "username";
  return null;
}

export class EulockFillChild extends JSWindowActorChild {
  #typed = false;
  #sent = false;
  #filled = null;
  /** The suggested password eusafe made and this page was given (held in eusafe already). */
  #made = null;

  handleEvent(event) {
    const on = Services.prefs.getBoolPref(PREF_ON, false);
    // with eusafe's filling off, only a one-time code box is said (the phone's code may fill it: eusync's Nearby)
    if (!on && event.type !== "focusin") return;
    switch (event.type) {
      case "focusin": {
        const role = roleOf(event.target);
        const r = event.target.getBoundingClientRect?.();
        const w = this.contentWindow;
        if (!role) {
          // An address or card field. The list comes by itself only after the person's own click or key in this
          // page: a page that moves the focus by script does not get a list of the person's cards put under it.
          if (!on || !formsOn() || !r || !this.document.hasValidTransientUserGestureActivation) return;
          const form = Forms.describe(event.composedTarget || event.target);
          if (form) this.sendAsyncMessage("EulockFill:Focused", { x: w.mozInnerScreenX + r.left, y: w.mozInnerScreenY + r.bottom, role: "form", form });
          return;
        }
        if (!on && role !== "otp") return;
        // An email or phone box in an address form with no password box is an identity's, not a login's.
        if (role === "username" && formsOn() && r && !passwords(event.target.form || this.document).length && this.document.hasValidTransientUserGestureActivation) {
          const form = Forms.describe(event.composedTarget || event.target);
          if (form && form.names[0].length > 1) {
            this.sendAsyncMessage("EulockFill:Focused", { x: w.mozInnerScreenX + r.left, y: w.mozInnerScreenY + r.bottom, role: "form", form });
            return;
          }
        }
        const data = { x: w.mozInnerScreenX + r.left, y: w.mozInnerScreenY + r.bottom, role };
        if (role === "password") { data.fresh = isFresh(event.target); data.rules = rulesOf(event.target); }
        this.sendAsyncMessage("EulockFill:Focused", data);
        break;
      }
      case "input": {
        Forms.noteInput(event);
        const e = event.target;
        if (e?.localName !== "input") return;
        if (e.type === "password" && e.value) { this.#typed = true; this.#sent = false; }
        if (roleOf(e) || (event.isTrusted && Forms.known(e))) this.sendAsyncMessage("EulockFill:Typing", {});
        break;
      }
      case "change":
        Forms.noteInput(event);
        break;
      case "DOMFormBeforeSubmit":
        this.#offerSave(event.target);
        this.#offerForm(event.target);
        break;
      case "pagehide":
        if (this.#typed) this.#offerSave(null);
        this.#offerForm(null);
        break;
    }
  }

  receiveMessage(msg) {
    const doc = this.document;
    switch (msg.name) {
      case "EulockFill:Find": {
        const fields = inputs(doc).filter(e => roleOf(e)).length;
        // for the menu opened by hand: is there a password box to suggest into, and what does it take
        const a = doc.activeElement;
        const pw = roleOf(a) === "password" ? a : passwords(doc).find(isFresh) || passwords(doc)[0];
        // the menu opened by hand while an address or card field has the focus (the person's own act: no gesture asked)
        let form = null, at = null;
        if (formsOn() && !roleOf(a)) {
          const deep = Forms.deepActive(doc);
          form = Forms.describe(deep);
          if (form) { const r = deep.getBoundingClientRect(), w = this.contentWindow; at = { x: w.mozInnerScreenX + r.left, y: w.mozInnerScreenY + r.bottom }; }
        }
        return { fields, focused: !!roleOf(a), password: !!pw, fresh: !!pw && isFresh(pw), rules: pw ? rulesOf(pw) : null, form, at };
      }
      case "EulockFill:FormFill":
        return formsOn() ? Forms.fill(doc, msg.data || {}) : { filled: [] };
      case "EulockFill:FormUndo":
        return Forms.undo(doc);
      case "EulockFill:Made":
        return this.#fillMade(msg.data);
      case "EulockFill:User": {
        // the username beside the box the suggestion went into, as it is typed NOW (for "Save as a login")
        const pw = this.#made ? passwords(doc).find(p => p.value === this.#made) : null;
        const box = pw ? usernameFor(pw) : inputs(doc).find(looksLikeUsername);
        return { user: box ? box.value : "" };
      }
      case "EulockFill:Fill":
        return { filled: this.#fill(msg.data) };
      case "EulockFill:Code": {
        // the phone's one-time code, into the code box that has focus (else the page's first)
        const focused = doc.activeElement;
        const box = roleOf(focused) === "otp" ? focused : inputs(doc).find(isOtp);
        if (!box || typeof msg.data?.code !== "string") return { filled: 0 };
        box.setUserInput(msg.data.code);
        return { filled: 1 };
      }
    }
    return null;
  }

  #fill({ user, password, totp }) {
    const doc = this.document;
    const focused = doc.activeElement;
    const focusedRole = roleOf(focused);
    let filled = 0;
    const pws = passwords(focused?.form || doc);
    const pw = focusedRole === "password" ? focused : pws.find(p => (p.autocomplete || "") !== "new-password") || pws[0];
    const userBox = focusedRole === "username" ? focused : pw ? usernameFor(pw) : inputs(doc).find(looksLikeUsername);
    if (userBox && user) { userBox.setUserInput(user); filled++; }
    if (pw && password) { pw.setUserInput(password); filled++; }
    const otp = focusedRole === "otp" ? focused : inputs(doc).find(isOtp);
    if (otp && totp && !pw) { otp.setUserInput(totp); filled++; }
    if (filled) this.#filled = { user, password };
    return filled;
  }

  /**
   * A suggested password into the box that has focus (else the page's first
   * new-password box), and into the other new-password boxes of the same form
   * (the "type it again" box) while they are empty or still hold the
   * suggestion before this one.
   */
  #fillMade({ password }) {
    if (typeof password !== "string" || !password) return { filled: 0, user: "" };
    const doc = this.document;
    const focused = doc.activeElement;
    const target = roleOf(focused) === "password" ? focused : passwords(doc).find(isFresh) || passwords(doc)[0];
    if (!target) return { filled: 0, user: "" };
    const before = this.#made;
    const boxes = [target];
    if (target.form) for (const p of passwords(target.form)) {
      if (p !== target && isFresh(p) && (!p.value || p.value === before)) boxes.push(p);
    }
    for (const b of boxes) b.setUserInput(password);
    this.#made = password;
    const userBox = usernameFor(target);
    return { filled: boxes.length, user: userBox ? userBox.value : "" };
  }

  #formsSent = new Set();

  /** A form with an address or a card the person typed is being sent: hand it to eubrowser's window for the offer to save (once each). */
  #offerForm(form) {
    if (!formsOn()) return;
    let found = null;
    try { found = Forms.submitted(this.document, form); } catch (e) { console.error("eusafe: couldn't read the form", e); }
    if (!found) return;
    for (const kind of ["identity", "card"]) {
      const key = found[kind] && kind + "\n" + JSON.stringify(found[kind]);
      if (!key || this.#formsSent.has(key)) delete found[kind]; else this.#formsSent.add(key);
    }
    if (found.identity || found.card) this.sendAsyncMessage("EulockFill:FormSubmitted", found);
  }

  /** A sign-in happening: hand the typed login to eubrowser's window (once). */
  #offerSave(form) {
    if (this.#sent) return;
    const doc = this.document;
    // The password being SET, where the form sets one: the suggestion this page was given, else the box the page
    // marks as new (a change-password form's first box is the old password). Otherwise the first, as before.
    const typed = passwords(form || doc).filter(p => p.value);
    const pw = (this.#made && typed.find(p => p.value === this.#made)) ||
      typed.find(p => (p.autocomplete || "").toLowerCase().includes("new-password")) || typed[0];
    if (!pw) return;
    const userBox = usernameFor(pw);
    const user = userBox ? userBox.value : "";
    const password = pw.value;
    if (this.#filled && this.#filled.user === user && this.#filled.password === password) return;
    this.#sent = true;
    this.sendAsyncMessage("EulockFill:Submitted", { user, password });
  }
}
