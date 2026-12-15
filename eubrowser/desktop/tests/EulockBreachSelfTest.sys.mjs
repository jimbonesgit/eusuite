/* eubrowser carrying eusafe's known-breach question (docs/EUSAFE.md §14.9), from inside a headless eubrowser, for
 * eulock_breach_test.py. The range server is the test's STAND-IN on 127.0.0.1; eusafe is the test's stand-in on a
 * socket in the test's own runtime folder. Never part of an install: the test lays it onto a COPY of the engine,
 * with a temporary profile whose every request but those to 127.0.0.1 goes to a proxy that is not there.
 * NOTHING HERE FETCHES FROM THE REAL SERVICE: what the real address would be is only compared as text. */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";
import { HOST, MAX_BODY, testOrigin, urlFor, isPrefix, fetchRange } from "resource://eubrowser-eulock/EulockBreach.sys.mjs";

const sleep = ms => new Promise(r => setTimeout(r, ms));

export function start(resultPath, origin, readyPath, donePath, mode) {
  Services.obs.addObserver(function once() {
    Services.obs.removeObserver(once, "browser-delayed-startup-finished");
    run(origin, readyPath, donePath, mode).then(r => finish(resultPath, r), e => finish(resultPath, { error: String(e) + "\n" + (e.stack || "") }));
  }, "browser-delayed-startup-finished");
}

async function finish(path, result) {
  await IOUtils.writeJSON(path, result);
  Services.startup.quit(Ci.nsIAppStartup.eForceQuit);
}

async function run(origin, readyPath, donePath, mode) {
  const out = { mode };
  // ── the production path, as text only: the one address, and nothing that is not five capital hex characters ──
  out.host = HOST;
  out.real = urlFor("5BAA6");
  const notPrefixes = ["", "5BAA", "5BAA61", "5baa6", "5BAAG", "5BAA6/", "/5BAA", "../..", "5BAA6?x", "5BAA6#x", "5BA%36", "5BAA6\n", " 5BAA6", "@evil", "A.B.C",
    "https://evil.example/range/5BAA6", "//evil.example/5BAA6", "5BAA6@evil.example", 12345, null, undefined, {}, ["5BAA6"]];
  out.refusedShapes = notPrefixes.filter(p => urlFor(p) === null && !isPrefix(p)).length === notPrefixes.length;
  // …and the stand-in may only ever be this computer itself
  const notStandIns = ["https://evil.example", "http://evil.example:8080", "http://127.0.0.1.evil.example:8080", "http://localhost:8080", "http://127.0.0.1",
    "http://127.0.0.1:8080/", "http://127.0.0.1:8080/x", "http://user@127.0.0.1:8080", "http://127.0.0.2:8080", "http://10.0.0.1:8080", "http://[::1]:8080",
    "https://127.0.0.1:8080", "http://127.0.0.1:0", "http://127.0.0.1:8080 ", "http://0x7f.0.0.1:8080", "", 8080, undefined, {}];
  let threw = 0;
  for (const o of notStandIns) { try { testOrigin(o); } catch (e) { threw++; } }
  out.refusedOrigins = threw === notStandIns.length;
  out.stillReal = urlFor("5BAA6");
  if (out.real !== "https://" + HOST + "/range/5BAA6" || out.stillReal !== out.real || !out.refusedShapes || !out.refusedOrigins) return out;   // never go on to fetch

  if (mode !== "carry" && mode !== "real") {
    // a browser eusafe did not allow, or with "No known-breach check for eusafe": it must never ask eusafe for work.
    // (the stand-in is still named, so that even a fault here could only reach this computer)
    testOrigin(origin);
    await sleep(9000);
    return out;
  }

  testOrigin(origin);
  out.standIn = urlFor("5BAA6");
  if (out.standIn !== origin + "/range/5BAA6") return out;
  // from here the test's stand-in eusafe may hand out work to the layer's own loop
  await IOUtils.writeUTF8(readyPath, "ready");
  if (mode === "real") {
    // a REAL eusafe is on the socket (eusafe-desktop's BreachFlowTest): the layer's loop carries its check; it says when it has what it asked for
    for (let i = 0; i < 600 && !(await IOUtils.exists(donePath)); i++) await sleep(200);
    out.loopDone = await IOUtils.exists(donePath);
    return out;
  }

  // ── one fetch at a time, by hand: what each kind of answer becomes ──
  const cut = r => r.ok ? { ok: true, size: r.body.length, head: r.body.slice(0, 40) } : r;
  out.good = cut(await fetchRange("00001"));
  out.redirect = cut(await fetchRange("AAAA1"));
  out.endless = cut(await fetchRange("AAAA2"));
  out.hugeSaid = cut(await fetchRange("AAAA3"));
  const t0 = Date.now();
  out.slow = cut(await fetchRange("AAAA4", 2000));
  out.slowMs = Date.now() - t0;
  out.status500 = cut(await fetchRange("AAAA5"));
  out.notText = cut(await fetchRange("AAAA6"));
  out.cookieSet = cut(await fetchRange("AAAA7"));
  out.cookieBack = cut(await fetchRange("AAAA8"));
  out.atBound = cut(await fetchRange("AAAA9"));
  out.maxBody = MAX_BODY;
  out.notFetched = [];
  for (const p of ["../../other", "5baa6", "AAAA1/../../other", "https://127.0.0.1/other"]) out.notFetched.push((await fetchRange(p)).error || "FETCHED");

  // ── the layer's own loop against the stand-in eusafe: wait until that says it has all its answers ──
  for (let i = 0; i < 300 && !(await IOUtils.exists(donePath)); i++) await sleep(200);
  out.loopDone = await IOUtils.exists(donePath);

  // nothing of it is kept in this browser
  const { PlacesUtils } = ChromeUtils.importESModule("resource://gre/modules/PlacesUtils.sys.mjs");
  out.inHistory = !!(await PlacesUtils.history.fetch(origin + "/range/00001"));
  out.cookies = Services.cookies.cookies.length;
  out.prefs = Services.prefs.getBranch("eubrowser.eulock.").getChildList("").sort();
  return out;
}
