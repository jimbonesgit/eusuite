/* eumail: the translator's arithmetic for Android's web view. WRITTEN BY eumail/android/gemm/make.py: change it there.
 *
 * Mozilla's bergamot-translator.js asks for WebAssembly.mozIntGemm, which Firefox has and no other browser does, and
 * falls back to its own slow arithmetic without it. This gives it one, where the web view knows the instruction it
 * needs (114 and later) and where it is seen to compute rightly (the check below, a few milliseconds). It runs in the
 * worker, before the translator is loaded.
 */
"use strict";

(function () {
  const code = Uint8Array.from(atob("@CODE@"), c => c.charCodeAt(0));

  /** A small product done here and, number by number, in plain arithmetic: they must agree. */
  function right(module) {
    const memory = new WebAssembly.Memory({ initial: 4 });
    const g = new WebAssembly.Instance(module, { "": { memory } }).exports;
    const f = new Float32Array(memory.buffer), list = new Int32Array(memory.buffer);
    const ROWS = 3, WIDTH = 64, COLS = 16, A = 1024, B = 4096, T = 16384, BIAS = 32768, PA = 36864, PB = 40960, PC = 49152, PBIAS = 57344, OUT = 61440, SEL = 65536, LIST = 73728;
    let seed = 7;
    const some = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x3fffffff - 1; };
    for (let i = 0; i < ROWS * WIDTH; i++) f[A / 4 + i] = some() * (i % 9 ? 0.5 : 2.2); // (some are over the top)
    for (let r = 0; r < WIDTH; r++) for (let c = 0; c < COLS; c++) f[B / 4 + r * COLS + c] = f[T / 4 + c * WIDTH + r] = some() * 0.5;
    for (let c = 0; c < COLS; c++) { f[BIAS / 4 + c] = some(); list[LIST / 4 + c] = (c * 5 + 3) % COLS; }
    const sa = 80, sb = 100, un = 0.5;
    const near = x => { const n = Math.round(x); return Math.max(-127, Math.min(127, Math.abs(x % 1) == 0.5 && n % 2 ? n - 1 : n)); };
    const sum = (r, c) => { let s = 0; for (let w = 0; w < WIDTH; w++) s += near(f[A / 4 + r * WIDTH + w] * sa) * near(f[B / 4 + w * COLS + c] * sb); return s; };
    g.int8_prepare_a(A, sa, 0, ROWS, WIDTH, PA);
    g.int8_prepare_b(B, sb, 0, WIDTH, COLS, PB);
    g.int8_prepare_b_from_transposed(T, sb, 0, WIDTH, COLS, PC);
    const b = new Uint8Array(memory.buffer, PB, WIDTH * COLS), b2 = new Uint8Array(memory.buffer, PC, WIDTH * COLS);
    if (b.some((x, i) => x != b2[i])) return false;
    for (const [prepared, column] of [[PB, c => c], [SEL, c => (c * 5 + 3) % COLS]]) {
      if (prepared == SEL) g.int8_select_columns_of_b(PB, WIDTH, COLS, LIST, COLS, SEL);
      for (const bias of [0, BIAS]) {
        g.int8_prepare_bias(prepared, sa, 0, sb, 0, WIDTH, COLS, bias, PBIAS);
        g.int8_multiply_and_add_bias(PA, sa, 0, prepared, sb, 0, PBIAS, 1, ROWS, WIDTH, COLS, OUT);
        for (let r = 0; r < ROWS; r++) for (let c = 0; c < COLS; c++) {
          const want = sum(r, column(c)) / (sa * sb) + (bias ? f[BIAS / 4 + c] : 0);
          if (Math.abs(f[OUT / 4 + r * COLS + c] - want) > 1e-3) return false;
        }
      }
    }
    return true;
  }

  try {
    if (WebAssembly.mozIntGemm || !WebAssembly.validate(code)) return;
    const module = new WebAssembly.Module(code);
    if (right(module)) WebAssembly.mozIntGemm = () => module;
  } catch (e) {
    // the translator's own arithmetic does it, slower
  }
})();
