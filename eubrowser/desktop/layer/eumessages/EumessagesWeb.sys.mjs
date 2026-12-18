/* eubrowser × eumessages — sending from eumessages through a messenger's
 * own page (Jim, 2026-11-16: sending from the computer must not need the
 * phone, nor another window to paste into).
 *
 * eumessages on this computer listens on a Unix socket only this user can
 * reach ($XDG_RUNTIME_DIR/eumessages/web.sock). This module asks it for
 * work; when the person pressed Enter in eumessages, the answer names a
 * conversation and their text, and the page actor puts that text into the
 * messenger page's own box and presses its Send — what the person would do
 * by hand, once per message they wrote. Asked to, it also reads one chat's
 * last messages for eumessages (the page side's `read`: what the phone's
 * eumessages reads too); nothing goes anywhere but that socket.
 *
 * Does NOTHING unless the person switched on "Send from eumessages"
 * (eubrowser options): no actor work, no socket, eubrowser stays Firefox.
 * The engine is untouched; this is the layer's privileged-config door, the
 * same one the eusafe filling uses.
 */

import { setTimeout } from "resource://gre/modules/Timer.sys.mjs";

const lazy = {};
ChromeUtils.defineESModuleGetters(lazy, {
  NetUtil: "resource://gre/modules/NetUtil.sys.mjs",
});

const PREF_ON = "eubrowser.eumessages.send";
/** The pages that can send, and the service each is (eumessages' source ids). */
const SITES = { "web.whatsapp.com": "com.whatsapp" };
const MATCHES = ["https://web.whatsapp.com/*"];

const sleep = ms => new Promise(r => setTimeout(r, ms));
const on = () => Services.prefs.getBoolPref(PREF_ON, false);

function socketPath() {
  const runtime = Services.env.get("XDG_RUNTIME_DIR");
  const base = runtime || PathUtils.join(Services.dirsvc.get("Home", Ci.nsIFile).path, ".cache");
  return PathUtils.join(base, "eumessages", "web.sock");
}

/** One request → one answer; null when eumessages is not there. Never throws. */
function ask(request, timeoutMs) {
  return new Promise(resolve => {
    let done = false;
    const finish = answer => { if (!done) { done = true; resolve(answer); } };
    try {
      const file = Cc["@mozilla.org/file/local;1"].createInstance(Ci.nsIFile);
      file.initWithPath(socketPath());
      if (!file.exists()) return finish(null);
      const sts = Cc["@mozilla.org/network/socket-transport-service;1"].getService(Ci.nsISocketTransportService);
      const transport = sts.createUnixDomainTransport(file);
      const body = Cc["@mozilla.org/io/string-input-stream;1"].createInstance(Ci.nsIStringInputStream);
      body.setUTF8Data(JSON.stringify(request) + "\n");
      const out = transport.openOutputStream(0, 0, 0);
      lazy.NetUtil.asyncCopy(body, out, () => {});
      const input = transport.openInputStream(0, 0, 0);
      const pump = Cc["@mozilla.org/network/input-stream-pump;1"].createInstance(Ci.nsIInputStreamPump);
      pump.init(input, 0, 0, true);
      const chunks = [];
      pump.asyncRead({
        onStartRequest() {},
        onDataAvailable(_req, stream, _offset, count) {
          chunks.push(lazy.NetUtil.readInputStreamToString(stream, count, { charset: "UTF-8" }));
        },
        onStopRequest() {
          try { finish(JSON.parse(chunks.join("").trim())); } catch (e) { finish(null); }
        },
      });
      setTimeout(() => { try { transport.close(Cr.NS_BINDING_ABORTED); } catch (e) {} finish(null); }, timeoutMs);
    } catch (e) {
      finish(null);
    }
  });
}

/** service → the page actor of a signed-in tab showing it. */
async function readyPages() {
  const found = {};
  for (const win of Services.wm.getEnumerator("navigator:browser")) {
    for (const browser of win.gBrowser?.browsers || []) {
      let service;
      try { service = SITES[browser.currentURI.host]; } catch (e) { continue; }
      if (!service || found[service]) continue;
      try {
        const actor = browser.browsingContext?.currentWindowGlobal?.getActor("EumessagesWeb");
        const state = actor && await actor.sendQuery("EumessagesWeb:State");
        if (state?.ready) found[service] = actor;
      } catch (e) {}
    }
  }
  return found;
}

async function work() {
  for (;;) {
    try {
      if (!on()) { await sleep(5000); continue; }
      const pages = await readyPages();
      const job = await ask({ op: "next", ready: Object.keys(pages) }, 40000);
      if (!job) { await sleep(5000); continue; }
      if (job.read) {
        // a chat's reading (the page side's `read`), handed back whole; nothing of it goes anywhere else
        let r;
        try {
          const actor = pages[job.pkg];
          r = actor ? await actor.sendQuery("EumessagesWeb:Read", { title: job.title, phone: job.phone, open: !!job.open }) : { why: "gone" };
        } catch (e) {
          r = { why: "gone" };
        }
        await ask({ op: "page", n: job.read, reading: r?.reading || null, why: String(r?.why || "") }, 15000);
        continue;
      }
      if (!job.send) continue;
      let result;
      try {
        const actor = pages[job.pkg];
        result = actor
          ? await actor.sendQuery("EumessagesWeb:Send", { title: job.title, phone: job.phone, text: job.text })
          : { ok: false, why: "gone" };
      } catch (e) {
        result = { ok: false, why: "gone" };
      }
      await ask({ op: "done", n: job.send, ok: !!result?.ok, why: String(result?.why || "") }, 5000);
    } catch (e) {
      console.error("eumessages: send loop", e);
      await sleep(5000);
    }
  }
}

let started = false;

/** Called once by eubrowser.cfg, which has already mapped resource://eubrowser-eumessages/ to this folder. */
export function init() {
  if (started) return;
  started = true;
  // A test (never an install) may stand a local page in for a messenger.
  const stand = Services.env.get("EUMESSAGES_SELFTEST_HOST");
  if (stand) SITES[stand] = "com.whatsapp";
  ChromeUtils.registerWindowActor("EumessagesWeb", {
    child: { esModuleURI: "resource://eubrowser-eumessages/EumessagesWebChild.sys.mjs" },
    matches: stand ? MATCHES.concat("http://" + stand + "/*") : MATCHES,
    // The page side is asked two things and answers them; what it says is
    // taken only as "ready or not" and "sent or not".
    safeForUntrustedWebProcess: true,
  });
  work();
}
