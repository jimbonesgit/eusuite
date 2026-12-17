/* TONES FOLLOW THE DAY AND SEASONS, in eubrowser's own pages and in eumail (Jim, 2026-11-18: "day/night tones: each
   app deserves them, with a master key in eumeter"). The same file in both layers, laid by each install.sh from
   scripts/mozilla/ beside eu-look/web/eu-tide.js, which has the recipe (the other apps' own: eu-look's EuTide).

   The layers' style sheets name the family's grounds (var(--eu-d1, #14110E)); this lays those names, moved to the hour
   and the season, in one small sheet of the person's level on the program's own documents only, and looks again every
   minute. A page of the web never gets them, so no site can read the hour or that this is eubrowser from them.

   THE SWITCH is eu-desk's TonesPref's: ~/.config/eu/tones/<app>, "on" or "off" (no file: on), which eumeter's "Apply to
   all family apps" writes too; here it is also the pref eu.tones, so the program's own menus can show and turn it. A
   change of either is in the other at once (the file is looked at with each look at the clock). */

import { setInterval } from "resource://gre/modules/Timer.sys.mjs";
import { euTideVars } from "./eu-tide.mjs";

const PREF = "eu.tones";
let app = null, prefixes = [], laid = null, saidToFile = null;

const sss = () => Cc["@mozilla.org/content/style-sheet-service;1"].getService(Ci.nsIStyleSheetService);
export const on = () => Services.prefs.getBoolPref(PREF, true);
export const set = v => Services.prefs.setBoolPref(PREF, !!v);

function file() {
  const base = Services.env.get("XDG_CONFIG_HOME") || PathUtils.join(Services.env.get("HOME"), ".config");
  return PathUtils.join(base, "eu", "tones", app);
}

function lay() {
  const before = laid;
  laid = null;
  if (on()) {
    const vars = Object.entries(euTideVars()).map(([k, v]) => `${k}: ${v} !important;`).join(" ");
    const css = `@-moz-document ${prefixes.map(p => `url-prefix("${p}")`).join(", ")} { :root { ${vars} } }`;
    laid = Services.io.newURI("data:text/css;charset=utf-8," + encodeURIComponent(css));
    if (before && before.spec === laid.spec) return;
    sss().loadAndRegisterSheet(laid, Ci.nsIStyleSheetService.USER_SHEET);      // the new one first: nothing is ever drawn without
  }
  if (before && sss().sheetRegistered(before, Ci.nsIStyleSheetService.USER_SHEET)) sss().unregisterSheet(before, Ci.nsIStyleSheetService.USER_SHEET);
}

async function look() {
  try {
    const path = file();
    const said = (await IOUtils.exists(path)) ? (await IOUtils.readUTF8(path, { maxBytes: 16 })).trim().toLowerCase() : "";
    if ((said === "on" || said === "off") && said !== saidToFile) { saidToFile = said; if ((said === "on") !== on()) set(said === "on"); }
  } catch (e) { console.error("eu tones: the switch's file", e); }
  lay();
}

async function changed() {
  lay();
  const say = on() ? "on" : "off";
  if (say === saidToFile) return;
  saidToFile = say;
  try {
    await IOUtils.makeDirectory(PathUtils.parent(file()), { createAncestors: true, ignoreExisting: true });
    await IOUtils.writeUTF8(file(), say + "\n", { tmpPath: file() + ".tmp" });
  } catch (e) { console.error("eu tones: the switch's file", e); }
}

/** Called once as the program starts: `name` is the app's own, `of` the beginnings of its own documents' addresses. */
export function start(name, of = ["chrome:", "about:", "resource:", "moz-extension:"]) {
  if (app) return;
  app = name; prefixes = of;
  lay();                                                            // before the first window is drawn
  look();
  Services.prefs.addObserver(PREF, { observe: () => { changed(); } });
  setInterval(look, 60 * 1000);                                  // (one small file, and nothing more while nothing has moved)
}

/** eumeter's "Apply to all family apps", over the family door. */
export function answer(req) {
  const v = { on: true, true: true, 1: true, off: false, false: false, 0: false }[String(req.on).trim().toLowerCase()];
  if (v === undefined) return { ok: false, error: "bad value" };
  set(v);
  return { ok: true, app, on: v };
}
