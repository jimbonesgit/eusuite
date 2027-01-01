/* eumail, TEST ONLY: a stand-in for Mozilla's translator for phone_walk.sh (laid over bergamot-translator.js in a build
 * made for the walk alone). It answers as Bergamot does, slowly (a fixed time for each piece), each German word of the
 * walk's mails written as "EN-<word>". It shows the way a translation takes through the app, not the engine's speed. */
function loadBergamot(module) {
  class Bytes { constructor(size) { this.b = new Uint8Array(size); } getByteArrayView() { return this.b; } }
  class List { constructor() { this.items = []; } push_back(x) { this.items.push(x); } size() { return this.items.length; } get(i) { return this.items[i]; } delete() {} }
  const english = html => html.split(/(<[^>]*>|&[a-z#0-9]+;)/i).map((t, i) => i % 2 ? t : t.replace(/\p{L}{3,}/gu, w => w == "zehn" ? (WebAssembly.mozIntGemm ? "EN-ten-quickly" : "EN-ten-slowly") : "EN-" + w)).join("");
  class BlockingService {
    translate(model, texts) {
      const out = new List();
      for (const t of texts.items) {
        const end = Date.now() + 1500; while (Date.now() < end) { /* as busy as the real one */ }
        out.push_back({ getTranslatedText: () => english(t) });
      }
      return out;
    }
    translateViaPivoting(a, b, texts) { return this.translate(a, texts); }
  }
  setTimeout(() => module.onRuntimeInitialized(), 0);
  return { AlignedMemory: Bytes, AlignedMemoryList: List, VectorString: List, VectorResponseOptions: List, TranslationModel: class {}, BlockingService };
}
