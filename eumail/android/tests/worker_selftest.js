// eumail: worker.js (the phone translator's worker) against a stand-in for Mozilla's Bergamot: the messages it
// takes and gives, one model and two (through English), the settings it hands the translator, text cleaning.
// No real translator, no language file, no network. Run by translate_test.sh:  node worker_selftest.js <worker.js>
"use strict";
const fs = require("fs");
const vm = require("vm");
let passed = 0, failed = 0;
const check = (name, ok, detail) => { if (ok) { passed++; console.log("  ok    " + name); } else { failed++; console.log("  FAIL  " + name + " " + (detail || "")); } };

function world() {
  const made = { models: [], memory: [], calls: [] };
  const out = [];
  const listeners = [];
  class AlignedMemory { constructor(size, alignment) { this.bytes = new Uint8Array(size); this.alignment = alignment; made.memory.push(this); } getByteArrayView() { return this.bytes; } }
  class AlignedMemoryList { constructor() { this.items = []; } push_back(m) { this.items.push(m); } }
  class TranslationModel { constructor(from, to, config, model, lex, vocabs, quality) { Object.assign(this, { from, to, config, model, lex, vocabs, quality }); made.models.push(this); } }
  class Vector { constructor() { this.items = []; this.deleted = false; } push_back(x) { this.items.push(x); } size() { return this.items.length; } get(i) { return this.items[i]; } delete() { this.deleted = true; } }
  const answer = (texts, options, how) => { const v = new Vector(); for (const t of texts.items) v.push_back({ getTranslatedText: () => how + (options.items[0].html ? "H" : "T") + ":" + t.toUpperCase() }); made.calls.push({ how, vectors: [texts, options, v] }); return v; };
  class BlockingService { constructor(o) { made.service = o; } translate(m, texts, options) { return answer(texts, options, "1"); } translateViaPivoting(a, b, texts, options) { return answer(texts, options, "2"); } }
  const sandbox = { performance, WebAssembly,
    addEventListener: (type, fn) => listeners.push(fn),
    postMessage: m => out.push(m),
    loadBergamot: module => {
      made.module = module;
      const b = { AlignedMemory, AlignedMemoryList, TranslationModel, BlockingService, VectorString: Vector, VectorResponseOptions: Vector };
      if (module.wasmBinary && module.wasmBinary.byteLength == 0) { Promise.resolve().then(() => module.onAbort()); } else { Promise.resolve().then(() => module.onRuntimeInitialized()); }
      return b;
    },
    Uint8Array, Promise, String, Object, Error, console,
  };
  vm.createContext(sandbox);
  vm.runInContext(fs.readFileSync(process.argv[2], "utf8"), sandbox);
  const send = async data => { for (const fn of listeners) await fn({ data }); await new Promise(r => setImmediate(r)); };
  return { made, out, send };
}
const file = (n, name) => ({ buffer: new Uint8Array(n).fill(7).buffer, name });

(async () => {
  let w = world();
  await w.send({ type: "translate", id: 1, text: "Hallo", html: false });
  check("asked before it is ready: says so, does not crash", w.out.length == 1 && w.out[0].type == "untranslated" && w.out[0].id == 1);
  await w.send({ type: "initialize", wasm: new ArrayBuffer(8), models: [{ sourceLanguage: "de", targetLanguage: "en", files: { model: file(300, "model.deen.intgemm.alphas.bin"), vocab: file(40, "vocab.deen.spm") } }] });
  check("one model starts", w.out[1] && w.out[1].type == "initialized" && w.made.models.length == 1, JSON.stringify(w.out[1]));
  const m = w.made.models[0];
  check("the model's files go into aligned memory (model 256, vocabulary 64), the bytes copied", m.model.alignment == 256 && m.model.bytes.length == 300 && m.model.bytes[299] == 7 && m.vocabs.items.length == 1 && m.vocabs.items[0].alignment == 64 && m.lex === null);
  check("Mozilla's settings for the translator", m.from == "de" && m.to == "en" && /gemm-precision: int8shiftAlphaAll\n/.test(m.config) && /beam-size: 1\n/.test(m.config) && /cpu-threads: 0\n/.test(m.config) && w.made.service.cacheSize === 0 && w.made.module.INITIAL_MEMORY == 41943040);
  await w.send({ type: "translate", id: 2, text: "  Guten­Tag <b>Welt</b>\n", html: true });
  const r = w.out[2];
  check("a piece: translated as HTML, its outer spaces kept, soft hyphens gone", r.type == "translated" && r.id == 2 && r.text == "  1H:GUTENTAG <B>WELT</B>\n", JSON.stringify(r));
  check("…and what was allocated for it is freed", w.made.calls[0].vectors.every(v => v.deleted));
  await w.send({ type: "translate", id: 3, text: "   ", html: true });
  check("only spaces: given back as it is, the translator not asked", w.out[3].text == "   " && w.made.calls.length == 1);
  await w.send({ type: "initialize", wasm: new ArrayBuffer(8), models: [] });
  check("started twice: refused", w.out[4].type == "failed");
  await w.send({ type: "translateMany", id: 5, texts: ["Hallo", "  ", "<i>Welt</i>"], html: true });
  const many = w.out[5];
  check("many pieces in ONE call, the empty one answered empty and not sent", many.type == "translated" && many.id == 5 && many.texts.length == 3 && many.texts[1] == "  " && many.texts[2] == "1H:<I>WELT</I>" && w.made.calls.length == 2, JSON.stringify(many));

  w = world();
  await w.send({ type: "initialize", wasm: new ArrayBuffer(8), models: [
    { sourceLanguage: "ja", targetLanguage: "en", files: { model: file(10, "model.jaen.intgemm8.bin"), srcvocab: file(4, "s"), trgvocab: file(5, "t") } },
    { sourceLanguage: "en", targetLanguage: "fr", files: { model: file(10, "model.enfr.intgemm.alphas.bin"), vocab: file(4, "v") } } ] });
  check("two models start; two vocabularies in their order; the 8-bit model's own setting", w.out[0].type == "initialized" && w.made.models.length == 2 && w.made.models[0].vocabs.items.map(x => x.bytes.length).join() == "4,5" && /gemm-precision: int8shiftAll\n/.test(w.made.models[0].config));
  await w.send({ type: "translate", id: 9, text: "これは。“引用”", html: false });
  check("two models: through English in one call; the Japanese quotation fix", w.out[1].text == "2T:これは。 “引用”", JSON.stringify(w.out[1]));

  w = world();
  await w.send({ type: "initialize", wasm: new ArrayBuffer(8), models: [{ sourceLanguage: "de", targetLanguage: "en", files: { model: file(10, "m") } }] });
  check("no vocabulary: fails with a reason", w.out[0].type == "failed" && /Vocabulary/.test(w.out[0].error));
  w = world();
  await w.send({ type: "initialize", wasm: new ArrayBuffer(0), models: [] });
  check("the binary does not load: fails with a reason", w.out[0].type == "failed" && /wasm/.test(w.out[0].error));

  console.log("\n" + passed + " passed, " + failed + " failed (worker.js)");
  process.exit(failed ? 1 : 0);
})();
