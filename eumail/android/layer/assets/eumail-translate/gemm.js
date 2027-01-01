/* eumail: the translator's arithmetic for Android's web view. WRITTEN BY eumail/android/gemm/make.py: change it there.
 *
 * Mozilla's bergamot-translator.js asks for WebAssembly.mozIntGemm, which Firefox has and no other browser does, and
 * falls back to its own slow arithmetic without it. This gives it one, where the web view knows the instruction it
 * needs (114 and later) and where it is seen to compute rightly (the check below, a few milliseconds). It runs in the
 * worker, before the translator is loaded.
 */
"use strict";

(function () {
  const code = Uint8Array.from(atob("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"), c => c.charCodeAt(0));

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
