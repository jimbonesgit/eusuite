// eumail: the phone translator's own scripts (Mozilla's bergamot-translator.js + our worker.js, joined as
// engine.js joins them) run with Mozilla's REAL translator binary and REAL German → English files, unpacked by
// the phone's own unpacker (RealFilesTest.kt). In node, so NOT Android's web view; nothing is asked of a server.
//   node real_worker_test.js <assets/eumail-translate> <folder of *.raw>
"use strict";
const fs = require("fs"), path = require("path"), vm = require("vm");
const [assets, raw] = process.argv.slice(2);
let bad = 0;
const check = (name, ok, got) => { console.log((ok ? "  ok    " : "  FAIL  ") + name + (ok ? "" : "   got: " + got)); if (!ok) bad++; };
const buf = n => { const b = fs.readFileSync(path.join(raw, n)); return b.buffer.slice(b.byteOffset, b.byteOffset + b.byteLength); };
const out = [], listeners = [];
const sandbox = { addEventListener: (t, fn) => { if (t == "message") listeners.push(fn); }, postMessage: m => out.push(m),
  WebAssembly, console, performance, TextDecoder, TextEncoder, URL, setTimeout, clearTimeout, crypto: globalThis.crypto,
  Uint8Array, Int8Array, Uint16Array, Int16Array, Uint32Array, Int32Array, Float32Array, Float64Array, BigInt64Array, BigUint64Array, ArrayBuffer, DataView, Promise, Error, Object, String, Array, Math, Date, JSON };
sandbox.self = sandbox; sandbox.globalThis = sandbox; sandbox.location = { href: "https://eumail-translate.invalid/worker" };
sandbox.importScripts = () => { throw new Error("importScripts asked"); };
vm.createContext(sandbox);
vm.runInContext(fs.readFileSync(path.join(assets, "bergamot-translator.js"), "utf8") + "\n;\n" + fs.readFileSync(path.join(assets, "worker.js"), "utf8"), sandbox);
const send = async data => { for (const fn of listeners) await fn({ data }); };
const until = async (fn, ms) => { const e = Date.now() + ms; while (Date.now() < e) { if (fn()) return true; await new Promise(r => setTimeout(r, 20)); } return false; };
(async () => {
  const info = n => fs.readFileSync(path.join(raw, n + ".info"), "utf8").split("\n");
  const files = { model: { buffer: buf("model.raw"), name: info("model")[2] }, vocab: { buffer: buf("vocab.raw"), name: info("vocab")[2] } };
  let t = Date.now();
  await send({ type: "initialize", wasm: buf("wasm.raw"), models: [{ sourceLanguage: "de", targetLanguage: "en", files }] });
  await until(() => out.length, 60000);
  check("the real translator starts with the real German → English files (" + (Date.now() - t) + " ms)", out[0] && out[0].type == "initialized", JSON.stringify(out[0]));
  if (!out[0] || out[0].type != "initialized") process.exit(1);
  const ask = async (text, html) => { const n = out.length; const t0 = Date.now(); await send({ type: "translate", id: n, text, html }); await until(() => out.length > n, 60000); return { ...out[n], ms: Date.now() - t0 }; };
  let r = await ask("Liebe Freunde, hier ist der Plan für den Garten in diesem Herbst.", false);
  console.log("        →", r.text, "(" + r.ms + " ms)");
  check("a German sentence comes out in English", r.type == "translated" && /garden/i.test(r.text) && /friends/i.test(r.text), JSON.stringify(r));
  r = await ask("Bitte schaut euch <a href=\"https://example.invalid/plan\">die Zeichnung</a> an und sagt mir, was ihr davon haltet.", true);
  console.log("        →", r.text, "(" + r.ms + " ms)");
  check("a piece of HTML keeps its link around the right words", r.type == "translated" && /<a href="https:\/\/example\.invalid\/plan">[^<]*drawing[^<]*<\/a>/i.test(r.text), JSON.stringify(r));
  r = await ask("  Wir wollen drei Apfelbäume pflanzen.\n", false);
  check("outer spaces and the line end are kept", r.type == "translated" && r.text.startsWith("  ") && r.text.endsWith("\n") && /apple/i.test(r.text), JSON.stringify(r));
  process.exit(bad ? 1 : 0);
})().catch(e => { console.log("  FAIL  threw: " + (e && e.stack || e)); process.exit(1); });
