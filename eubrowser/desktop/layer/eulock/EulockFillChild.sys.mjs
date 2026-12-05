/* eubrowser × eusafe — the page side (runs in the page's process).
 *
 * Finds the login boxes, fills them when the person picked a login in
 * eusafe's menu, and notices a sign-in so eubrowser can offer to save it.
 * Reads nothing else on the page and sends nothing anywhere but to
 * eubrowser's own window (EulockFillParent). Silent unless the person
 * switched on "Fill logins from eusafe".
 */

const PREF_ON = "eubrowser.eulock.fill";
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

  handleEvent(event) {
    const on = Services.prefs.getBoolPref(PREF_ON, false);
    // with eusafe's filling off, only a one-time code box is said (the phone's code may fill it: eusync's Nearby)
    if (!on && event.type !== "focusin") return;
    switch (event.type) {
      case "focusin": {
        const role = roleOf(event.target);
        if (!role || (!on && role !== "otp")) return;
        const r = event.target.getBoundingClientRect();
        const w = this.contentWindow;
        this.sendAsyncMessage("EulockFill:Focused", { x: w.mozInnerScreenX + r.left, y: w.mozInnerScreenY + r.bottom, role });
        break;
      }
      case "input": {
        const e = event.target;
        if (e?.localName !== "input") return;
        if (e.type === "password" && e.value) { this.#typed = true; this.#sent = false; }
        if (roleOf(e)) this.sendAsyncMessage("EulockFill:Typing", {});
        break;
      }
      case "DOMFormBeforeSubmit":
        this.#offerSave(event.target);
        break;
      case "pagehide":
        if (this.#typed) this.#offerSave(null);
        break;
    }
  }

  receiveMessage(msg) {
    const doc = this.document;
    switch (msg.name) {
      case "EulockFill:Find": {
        const fields = inputs(doc).filter(e => roleOf(e)).length;
        return { fields, focused: !!roleOf(doc.activeElement) };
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

  /** A sign-in happening: hand the typed login to eubrowser's window (once). */
  #offerSave(form) {
    if (this.#sent) return;
    const doc = this.document;
    const pw = passwords(form || doc).find(p => p.value);
    if (!pw) return;
    const userBox = usernameFor(pw);
    const user = userBox ? userBox.value : "";
    const password = pw.value;
    if (this.#filled && this.#filled.user === user && this.#filled.password === password) return;
    this.#sent = true;
    this.sendAsyncMessage("EulockFill:Submitted", { user, password });
  }
}
