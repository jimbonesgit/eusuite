/* Runs one consent-box rule in a page: is the box here, is it showing, refuse it.
 *
 * The rules are data (EubrowserCookiesRules.sys.mjs: DuckDuckGo's autoconsent rules, MPL-2.0;
 * EubrowserCookiesPlatforms.sys.mjs: the large platforms, written after the same source). This file is eubrowser's
 * own reader of them, after the rule syntax autoconsent documents (docs/rule-syntax.md there), plus one step of ours
 * (`textHas`). It is given a page's window by the page actor (EubrowserCookiesChild.sys.mjs) and has no other way in.
 *
 * WHAT MUST HOLD
 * - It can only refuse: a rule has no "accept" part here (the packer cuts it out, and a "refuse" that would press the
 *   box's accept with it), and nothing in this file looks for one.
 * - A press is the page's kind of press: made inside a sandbox that has the PAGE's rights and nothing more, so the
 *   click event is not a trusted one and opens nothing a script of the page's could not open. The same sandbox runs
 *   the few snippets a rule may name (`eval`): only snippets that ship with the rules, by name, never text from the
 *   page; what comes back is read as true or not true and nothing else.
 * - What it reads of the page it reads through the browser's own view of it (not the page's redefinitions).
 * - Everything ends: each wait has a limit, a page gets at most PRESSES presses and BUDGET_MS in all, and a page that
 *   has gone ends the run.
 */
import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

export const PRESSES = 80;
export const BUDGET_MS = 45000;
const POLL_MS = 200;

export class Run {
  constructor(win, snippets) {
    this.win = win;
    this.doc = win.document;
    this.snippets = snippets || {};
    this.dead = false;
    this.pressed = 0;
    this.ran = 0;
    this.until = Date.now() + BUDGET_MS;
    this.box = null;
    this.sheets = [];
  }

  stop() { this.dead = true; }
  alive() {
    try { return !this.dead && Date.now() < this.until && !Cu.isDeadWrapper(this.win) && !this.win.closed && this.win.document === this.doc; }
    catch (e) { return false; }
  }
  sleep(ms) { return new Promise(r => setTimeout(r, Math.max(0, Math.min(ms, 20000)))); }
  async until_(cond, timeout) {
    const end = Date.now() + Math.max(0, Math.min(timeout, 20000));
    for (;;) {
      if (!this.alive()) return false;
      if (await cond()) return true;
      if (Date.now() >= end) return false;
      await this.sleep(POLL_MS);
    }
  }

  // ── the page's own rights, for a press and for a named snippet ──
  sandbox() {
    if (!this.box) this.box = Cu.Sandbox(this.win, { sandboxPrototype: this.win, wantXrays: false, sandboxName: "eubrowser: refusing a cookie box" });
    return this.box;
  }
  press(el) {
    if (!el || this.pressed >= PRESSES || !this.alive()) return false;
    try {
      if (!this.win.HTMLElement.isInstance(el)) return false;
      if (!this.presser) this.presser = Cu.evalInSandbox("(function (e) { e.click(); })", this.sandbox());
      this.pressed++;
      this.presser(el);
      return true;
    } catch (e) { return false; }
  }
  async snippet(name) {
    const src = Object.prototype.hasOwnProperty.call(this.snippets, name) ? this.snippets[name] : null;
    if (typeof src !== "string" || !this.alive()) return false;
    this.ran++;
    try {
      const p = Cu.evalInSandbox("Promise.resolve().then(" + src + ").then(function (v) { return !!v; }, function () { return false; })", this.sandbox());
      const got = await Promise.race([p, this.sleep(5000).then(() => false)]);
      return got === true;
    } catch (e) { return false; }
  }

  // ── finding ──
  q(sel, parent) {
    try {
      if (typeof sel !== "string" || sel.startsWith("aria/") || sel.startsWith("text/") || sel.startsWith("pierce/")) return [];
      const p = parent || this.doc;
      if (sel.startsWith("xpath/")) {
        const r = this.doc.evaluate(sel.slice(6), p, null, 0, null), out = [];
        for (let n; (n = r.iterateNext()); ) out.push(n);
        return out;
      }
      const shadow = p.openOrClosedShadowRoot;
      if (shadow) return Array.from(shadow.querySelectorAll(sel));
      let inner = null; try { inner = p.contentDocument; } catch (e) {}
      if (inner && inner.querySelectorAll) return Array.from(inner.querySelectorAll(sel));
      return Array.from(p.querySelectorAll(sel));
    } catch (e) { return []; }
  }
  find(selector) {
    if (typeof selector === "string") return this.q(selector);
    if (!Array.isArray(selector)) return [];
    let parent = null, got = [];
    for (const s of selector) {
      got = this.q(s, parent);
      if (!got.length) return [];
      parent = got[0];
    }
    return got;
  }
  seen(el) {
    try {
      if (el.offsetParent !== null) return true;
      const css = (el.ownerGlobal || this.win).getComputedStyle(el);
      return css.position === "fixed" && css.display !== "none";
    } catch (e) { return false; }
  }
  exists(selector) { return this.find(selector).length > 0; }
  visible(selector, check = "all") {
    const r = this.find(selector).map(e => this.seen(e));
    if (check === "none") return r.every(v => !v);
    if (!r.length) return false;
    return check === "any" ? r.some(v => v) : r.every(v => v);
  }

  // ── doing ──
  async click(selector, all = false) {
    const els = this.find(selector);
    if (!els.length) return false;
    if (!all) return this.press(els[0]);
    let any = false;
    for (const e of els) { any = this.press(e) || any; await this.sleep(0); if (!this.alive()) break; }
    return any;
  }
  async waitThenClick(selector, timeout = 10000, all = false, retries = 0, every = 300) {
    await this.until_(() => this.exists(selector), timeout);
    let ok = await this.click(selector, all);
    for (let i = 0; ok && i < Math.min(retries, 5); i++) {
      if (await this.until_(() => !this.visible(selector, "any"), every)) break;
      ok = await this.click(selector, all);
    }
    return ok;
  }
  sheet(css) {
    try {
      const u = this.win.windowUtils, uri = "data:text/css;charset=utf-8," + encodeURIComponent(css);
      u.loadSheetUsingURIString(uri, u.AUTHOR_SHEET);
      this.sheets.push(uri);
      return true;
    } catch (e) { return false; }
  }
  hide(selector, method) {
    if (typeof selector !== "string" || !selector || /[{}]/.test(selector)) return false;
    return this.sheet(selector + " { " + (method === "opacity" ? "opacity: 0" : "display: none") + " !important; z-index: -1 !important; pointer-events: none !important; }");
  }

  /** The box is hidden, not answered: its page never lets go of the scrolling it held for the box, so it is given back.
   *  Only where the page is longer than the window and is held (overflow hidden, or the body pinned in place). */
  unlock() {
    try {
      const root = this.doc.documentElement, body = this.doc.body;
      if (!body || Math.max(root.scrollHeight, body.scrollHeight) <= this.win.innerHeight) return false;
      const [r, b] = [root, body].map(e => this.win.getComputedStyle(e).overflowY), held = v => /hidden|clip/.test(v);
      const pinned = this.win.getComputedStyle(body).position === "fixed";
      // the window scrolls by the root's overflow, or by the body's where the root says nothing; else the body scrolls by itself
      const stuck = r === "visible" ? held(b) : held(r) ? !/auto|scroll/.test(b) : held(b) && body.scrollHeight > body.clientHeight;
      if (!pinned && !stuck) return false;
      const u = this.win.windowUtils, css = "html, body { overflow-y: visible !important; }" + (pinned ? " body { position: static !important; }" : "")
        + (held(r) && held(b) ? " body { height: auto !important; max-height: none !important; }" : "");   // else the body would scroll inside a page that does not
      u.loadSheetUsingURIString("data:text/css;charset=utf-8," + encodeURIComponent(css), u.USER_SHEET);
      return true;
    } catch (e) { return false; }
  }

  // ── one step, a list of them ──
  async step(s) {
    if (!s || typeof s !== "object" || !this.alive()) return false;
    const r = [];
    if (s.exists) r.push(this.exists(s.exists));
    if (s.visible) r.push(this.visible(s.visible, s.check));
    if (s.eval) r.push(await this.snippet(s.eval));
    if (s.waitFor) r.push(await this.until_(() => this.exists(s.waitFor), s.timeout ?? 10000));
    if (s.waitForVisible) r.push(await this.until_(() => this.visible(s.waitForVisible, s.check || "any"), s.timeout ?? 10000));
    if (s.click) r.push(await this.click(s.click, !!s.all));
    if (s.waitForThenClick) r.push(await this.waitThenClick(s.waitForThenClick, s.timeout ?? 10000, !!s.all, s.retry || 0, s.retryInterval || 300));
    if (s.wait) { await this.sleep(s.wait); r.push(true); }
    if (s.hide) r.push(this.hide(s.hide, s.method));
    if (s.stylesheet !== undefined) r.push(typeof s.stylesheet === "string" && s.stylesheet.length > 0 && (this.sheets.includes("data:text/css;charset=utf-8," + encodeURIComponent(s.stylesheet)) || this.sheet(s.stylesheet)));
    if (s.removeClass !== undefined) { const e = s.selector ? this.find(s.selector) : []; e.forEach(x => { try { x.classList.remove(s.removeClass); } catch (err) {} }); r.push(e.length > 0); }
    if (s.setStyle !== undefined) { const e = s.selector ? this.find(s.selector) : []; e.forEach(x => { try { x.style.cssText = s.setStyle; } catch (err) {} }); r.push(e.length > 0); }
    if (s.addStyle !== undefined) { const e = s.selector ? this.find(s.selector) : []; e.forEach(x => { try { x.style.cssText += "; " + s.addStyle; } catch (err) {} }); r.push(e.length > 0); }
    if (s.cookieContains) { let c = ""; try { c = this.doc.cookie; } catch (e) {} r.push(c.includes(s.cookieContains)); }
    // ours: the first match's words hold one of these (lower case)
    if (s.textHas) { const e = this.find(s.textHas)[0]; const t = ((e && e.textContent) || "").toLowerCase(); r.push(Array.isArray(s.words) && s.words.some(w => t.includes(w))); }
    if (s.if) {
      if ((!s.if.exists && !s.if.visible && !s.if.textHas && !s.if.eval) || !Array.isArray(s.then)) return false;
      if (await this.step(s.if)) r.push(await this.steps(s.then));
      else if (Array.isArray(s.else)) r.push(await this.steps(s.else));
      else r.push(true);
    }
    if (Array.isArray(s.any)) { let one = false; for (const x of s.any) if (await this.step(x)) { one = true; break; } r.push(one); }
    if (!r.length) return false;
    const ok = r.every(v => v === true);
    return s.negated ? !ok : ok;
  }
  async steps(list) {
    for (const s of list) if (!(await this.step(s)) && !(s && s.optional)) return false;
    return true;
  }
  async every(list) {
    if (!Array.isArray(list) || !list.length) return false;
    for (const s of list) if (!(await this.step(s))) return false;
    return true;
  }

  /** Does this rule run in this kind of document at this address? No look at the page yet. */
  static fits(rule, top, url) {
    if (top ? rule.main === false : !rule.frame) return false;
    if (rule.url) { try { if (!(rule.re || (rule.re = new RegExp(rule.url))).test(url)) return false; } catch (e) { return false; } }
    return true;
  }
  here(rule) { return this.every(rule.here); }
  showing(rule) { return this.every(rule.showing); }
  refuse(rule) { return this.steps(rule.refuse); }
}
