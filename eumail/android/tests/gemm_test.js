// eumail: the translator's arithmetic for Android's web view (gemm/make.py; docs/EUMAIL.md §28), on this computer.
//   node eumail/android/tests/gemm_test.js
// Where wat2wasm is there, two others of make.py's beside it: the instruction as a phone's processor does it, and the old
// PC's instructions imitated, as the translator does without this.
// It is taken into use only where its own check passes; here that, and how long the products of a sentence take.
const fs = require("fs"), path = require("path");
const was = WebAssembly.mozIntGemm;
(0, eval)(fs.readFileSync(path.join(__dirname, "../layer/assets/eumail-translate/gemm.js"), "utf8"));
let bad = 0;
const check = (name, ok) => { console.log((ok ? "  ok    " : "  FAIL  ") + name); if (!ok) bad++; };
check("the web view's arithmetic passes its own check and is there under Firefox's name", !was && typeof WebAssembly.mozIntGemm == "function");
const NAMES = ["int8_prepare_a", "int8_prepare_b", "int8_prepare_b_from_transposed", "int8_prepare_b_from_quantized_transposed", "int8_prepare_bias", "int8_multiply_and_add_bias", "int8_select_columns_of_b"];
const glue = fs.readFileSync(path.join(__dirname, "../layer/assets/eumail-translate/bergamot-translator.js"), "utf8");

function run(module, times) {
  const memory = new WebAssembly.Memory({ initial: 200 });
  const g = new WebAssembly.Instance(module, { "": { memory } }).exports;
  check("all seven functions Mozilla's file asks for", NAMES.every(n => typeof g[n] == "function" && glue.includes(n + ":")));
  const f = new Float32Array(memory.buffer), q = new Int8Array(memory.buffer);
  const ROWS = 24, WIDTH = 256, COLS = 1536, A = 1024, Q = 1 << 20, B = 2 << 20, BIAS = 3 << 20, PA = (3 << 20) + 65536, PB = (3 << 20) + 131072, OUT = 4 << 20;
  let seed = 3; const some = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x3fffffff - 1; };
  for (let i = 0; i < ROWS * WIDTH; i++) f[A / 4 + i] = some();
  for (let i = 0; i < WIDTH * COLS; i++) q[Q + i] = Math.round(some() * 60);
  for (let i = 0; i < COLS; i++) f[BIAS / 4 + i] = some();
  const sa = 60, sb = 100;
  g.int8_prepare_b_from_quantized_transposed(Q, WIDTH, COLS, B);
  g.int8_prepare_bias(B, sa, 0, sb, 0, WIDTH, COLS, BIAS, PB);
  const once = () => { g.int8_prepare_a(A, sa, 0, ROWS, WIDTH, PA); g.int8_multiply_and_add_bias(PA, sa, 0, B, sb, 0, PB, 1, ROWS, WIDTH, COLS, OUT); };
  for (let i = 0; i < 200; i++) once();
  let worst = 0;
  for (const r of [0, 11, 23]) for (let c = 0; c < COLS; c += 7) {
    let s = 0; for (let w = 0; w < WIDTH; w++) s += Math.round(f[A / 4 + r * WIDTH + w] * sa) * q[Q + c * WIDTH + w];
    worst = Math.max(worst, Math.abs(f[OUT / 4 + r * COLS + c] - s / (sa * sb) - f[BIAS / 4 + c]));
  }
  check("a product the size of the translator's own is right to a thousandth", worst < 1e-3);
  const t = process.hrtime.bigint(); for (let i = 0; i < times; i++) once();
  return Number(process.hrtime.bigint() - t) / 1e6 / times;
}
const mine = run(WebAssembly.mozIntGemm(), 400);
const made = what => { const f = path.join(require("os").tmpdir(), `eumail-gemm-${process.pid}.wasm`);
  const r = require("child_process").spawnSync("python3", ["-I", path.join(__dirname, "../gemm/make.py"), what, f]);
  try { return r.status == 0 ? fs.readFileSync(f) : null; } finally { fs.rmSync(f, { force: true }); } };
const signed = made("--signed"), imitated = made("--imitated");
if (signed) {
  const js = fs.readFileSync(path.join(__dirname, "../layer/assets/eumail-translate/gemm.js"), "utf8");
  delete WebAssembly.mozIntGemm; (0, eval)(js.replace(/atob\("[^"]*"\)/, `atob("${signed.toString("base64")}")`));
  check("with both factors signed, as on a phone, it passes its own check", typeof WebAssembly.mozIntGemm == "function"); run(new WebAssembly.Module(signed), 1);
}
if (imitated) { const old = run(new WebAssembly.Module(imitated), 200); console.log(`  one product of 24 x 256 x 1536: ${mine.toFixed(2)} ms, imitated ${old.toFixed(2)} ms: ${(old / mine).toFixed(1)} times as quick`); }
else console.log("  (no wat2wasm here: the two others were not made)");
console.log(bad ? "FAILED: " + bad : "PASSED"); process.exit(bad ? 1 : 0);
