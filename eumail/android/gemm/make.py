#!/usr/bin/env python3
"""eumail: the translator's arithmetic for Android's web view (docs/EUMAIL.md §28). Writes layer/assets/eumail-translate/gemm.js.

    python3 -I eumail/android/gemm/make.py        (needs wat2wasm, of the package "wabt")

Mozilla's translator does nearly all its work in one place, products of matrices of 8-bit numbers. Firefox has that
built in, in the processor's own instructions (WebAssembly.mozIntGemm); any other browser falls back to a part of the
translator that imitates an old PC's instructions step by step. This is the same seven functions written anew in
WebAssembly with the instruction phones have for it (relaxed SIMD's dot product: Chrome and Android's web view 114 and
later). What each does is said in Firefox's js/src/intgemm/IntegerGemmIntrinsic.h; how the prepared matrices lie in
memory is each implementation's own affair.

A prepared B is eight columns at a time; of each eight, 16 rows of the first, 16 of the second, … then the next 16 rows.
Processors differ in how they read the second factor: as signed (ARM) or unsigned (PC). That is asked once, at the
start ($shift): signed, A is kept as it is; unsigned, 127 is added to it and taken off again in the bias.
"""
import base64, os, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
C8 = range(8)
load16 = lambda p, o: f"(v128.load offset={o} (local.get ${p}))"


def each(name, by, top, body):
    """for ($name = 0; $name < $top; $name += by) body"""
    return f"(local.set ${name} (i32.const 0)) (block (loop (br_if 1 (i32.ge_u (local.get ${name}) (local.get ${top})))\n{body}\n(local.set ${name} (i32.add (local.get ${name}) (i32.const {by}))) (br 0)))"


def whole(p):
    """Four times four floats at $p, as 16 bytes: times $scale, to the nearest, within -127 and 127."""
    f = lambda o: f"(i32x4.trunc_sat_f32x4_s (f32x4.nearest (f32x4.mul {load16(p, o)} (local.get $s))))"
    return (f"(i8x16.max_s (i8x16.narrow_i16x8_s (i16x8.narrow_i32x4_s {f(0)} {f(16)}) (i16x8.narrow_i32x4_s {f(32)} {f(48)})) (i8x16.splat (i32.const -127)))")


def four(a, b, c, d):
    """Four vectors of four numbers each: the four sums."""
    lo, hi = "i8x16.shuffle 0 1 2 3 16 17 18 19 4 5 6 7 20 21 22 23", "i8x16.shuffle 8 9 10 11 24 25 26 27 12 13 14 15 28 29 30 31"
    two = lambda x, y: f"(i32x4.add ({lo} (local.get ${x}) (local.get ${y})) ({hi} (local.get ${x}) (local.get ${y})))"
    return (f"(local.set $p {two(a, b)}) (local.set $q {two(c, d)})\n(i32x4.add (i8x16.shuffle 0 1 2 3 4 5 6 7 16 17 18 19 20 21 22 23 (local.get $p) (local.get $q))"
            f" (i8x16.shuffle 8 9 10 11 12 13 14 15 24 25 26 27 28 29 30 31 (local.get $p) (local.get $q)))")


def four_to(out, offset, before, values):
    pre, expr = values.split("\n")
    return f"{pre} (v128.store offset={offset} (local.get ${out}) {before(expr)})"


WAT = f"""(module
(import "" "memory" (memory 0))
(global $shift (mut i32) (i32.const 0))
(func $asked (if (i32.gt_s (i32x4.extract_lane 0 (i32x4.relaxed_dot_i8x16_i7x16_add_s (i8x16.splat (i32.const 1)) (i8x16.splat (i32.const 128)) (v128.const i32x4 0 0 0 0))) (i32.const 0)) (then (global.set $shift (i32.const 127)))))
(start $asked)

(func (export "int8_prepare_a") (param $in i32) (param $scale f32) (param $zero f32) (param $rows i32) (param $cols i32) (param $out i32)
(local $s v128) (local $add v128) (local $n i32) (local $i i32)
(local.set $s (f32x4.splat (local.get $scale))) (local.set $add (i8x16.splat (global.get $shift)))
(local.set $n (i32.mul (local.get $rows) (local.get $cols)))
{each("i", 16, "n", f'''(v128.store (i32.add (local.get $out) (local.get $i)) (i8x16.add {whole("in")} (local.get $add)))
(local.set $in (i32.add (local.get $in) (i32.const 64)))''')})

(func (export "int8_prepare_b") (param $in i32) (param $scale f32) (param $zero f32) (param $rows i32) (param $cols i32) (param $out i32)
(local $c8 i32) (local $r16 i32) (local $c i32) (local $r i32) (local $eight i32) (local $sixteen i32)
(local.set $eight (i32.const 8)) (local.set $sixteen (i32.const 16))
{each("c8", 8, "cols", each("r16", 16, "rows", each("c", 1, "eight", each("r", 1, "sixteen",
 '''(i32.store8 (local.get $out) (i32.trunc_sat_f32_s (f32.max (f32.const -127) (f32.min (f32.const 127) (f32.nearest (f32.mul (local.get $scale)
 (f32.load (i32.add (local.get $in) (i32.shl (i32.add (i32.mul (i32.add (local.get $r16) (local.get $r)) (local.get $cols)) (i32.add (local.get $c8) (local.get $c))) (i32.const 2))))))))))
(local.set $out (i32.add (local.get $out) (i32.const 1)))'''))))})

(func (export "int8_prepare_b_from_transposed") (param $in i32) (param $scale f32) (param $zero f32) (param $rows i32) (param $cols i32) (param $out i32)
(local $s v128) (local $c8 i32) (local $r16 i32) (local $c i32) (local $eight i32) (local $at i32)
(local.set $eight (i32.const 8)) (local.set $s (f32x4.splat (local.get $scale)))
{each("c8", 8, "cols", each("r16", 16, "rows", each("c", 1, "eight",
 f'''(local.set $at (i32.add (local.get $in) (i32.shl (i32.add (i32.mul (i32.add (local.get $c8) (local.get $c)) (local.get $rows)) (local.get $r16)) (i32.const 2))))
(v128.store (local.get $out) {whole("at")}) (local.set $out (i32.add (local.get $out) (i32.const 16)))''')))})

(func (export "int8_prepare_b_from_quantized_transposed") (param $in i32) (param $rows i32) (param $cols i32) (param $out i32)
(local $c8 i32) (local $r16 i32) (local $c i32) (local $eight i32)
(local.set $eight (i32.const 8))
{each("c8", 8, "cols", each("r16", 16, "rows", each("c", 1, "eight",
 '''(v128.store (local.get $out) (v128.load (i32.add (local.get $in) (i32.add (i32.mul (i32.add (local.get $c8) (local.get $c)) (local.get $rows)) (local.get $r16)))))
(local.set $out (i32.add (local.get $out) (i32.const 16)))''')))})

(func (export "int8_prepare_bias") (param $b i32) (param $sa f32) (param $za f32) (param $sb f32) (param $zb f32) (param $rows i32) (param $cols i32) (param $bias i32) (param $out i32)
(local $c8 i32) (local $r16 i32) (local $f v128) (local $p v128) (local $q v128) {" ".join(f"(local $v{c} v128)" for c in C8)}
(local.set $f (f32x4.splat (f32.neg (f32.div (f32.convert_i32_s (global.get $shift)) (f32.mul (local.get $sa) (local.get $sb))))))
{each("c8", 8, "cols", " ".join(f"(local.set $v{c} (v128.const i32x4 0 0 0 0))" for c in C8) + each("r16", 16, "rows",
 " ".join(f"(local.set $v{c} (i32x4.add (local.get $v{c}) (i32x4.extadd_pairwise_i16x8_s (i16x8.extadd_pairwise_i8x16_s {load16('b', 16 * c)}))))" for c in C8)
 + "(local.set $b (i32.add (local.get $b) (i32.const 128)))")
 + four_to("out", 0, lambda x: f"(f32x4.mul (local.get $f) (f32x4.convert_i32x4_s {x}))", four("v0", "v1", "v2", "v3"))
 + four_to("out", 16, lambda x: f"(f32x4.mul (local.get $f) (f32x4.convert_i32x4_s {x}))", four("v4", "v5", "v6", "v7"))
 + f'''(if (local.get $bias) (then (v128.store (local.get $out) (f32x4.add {load16("out", 0)} {load16("bias", 0)})) (v128.store offset=16 (local.get $out) (f32x4.add {load16("out", 16)} {load16("bias", 16)}))
 (local.set $bias (i32.add (local.get $bias) (i32.const 32)))))
(local.set $out (i32.add (local.get $out) (i32.const 32)))''')})

(func (export "int8_multiply_and_add_bias") (param $a i32) (param $sa f32) (param $za f32) (param $b i32) (param $sb f32) (param $zb f32) (param $bias i32) (param $un f32) (param $rows i32) (param $width i32) (param $cols i32) (param $out i32)
(local $row i32) (local $c8 i32) (local $w i32) (local $at i32) (local $to i32) (local $stride i32) (local $x8 i32) (local $x v128) (local $f v128) (local $p v128) (local $q v128) {" ".join(f"(local $v{c} v128)" for c in C8)}
(local.set $f (f32x4.splat (f32.div (local.get $un) (f32.mul (local.get $sa) (local.get $sb)))))
(local.set $stride (i32.shl (local.get $cols) (i32.const 2)))
{each("c8", 8, "cols", "(local.set $to (local.get $out)) (local.set $x8 (local.get $a))" + each("row", 1, "rows", "(local.set $at (local.get $b))" + " ".join(f"(local.set $v{c} (v128.const i32x4 0 0 0 0))" for c in C8) + each("w", 16, "width",
 "(local.set $x (v128.load (local.get $x8))) (local.set $x8 (i32.add (local.get $x8) (i32.const 16)))\n"
 + "\n".join(f"(local.set $v{c} (i32x4.relaxed_dot_i8x16_i7x16_add_s {load16('at', 16 * c)} (local.get $x) (local.get $v{c})))" for c in C8)
 + "(local.set $at (i32.add (local.get $at) (i32.const 128)))")
 + four_to("to", 0, lambda x: f"(f32x4.add (f32x4.mul (local.get $f) (f32x4.convert_i32x4_s {x})) {load16('bias', 0)})", four("v0", "v1", "v2", "v3"))
 + four_to("to", 16, lambda x: f"(f32x4.add (f32x4.mul (local.get $f) (f32x4.convert_i32x4_s {x})) {load16('bias', 16)})", four("v4", "v5", "v6", "v7"))
 + "(local.set $to (i32.add (local.get $to) (local.get $stride)))")
 + "(local.set $b (local.get $at)) (local.set $bias (i32.add (local.get $bias) (i32.const 32))) (local.set $out (i32.add (local.get $out) (i32.const 32)))")})

(func (export "int8_select_columns_of_b") (param $b i32) (param $rows i32) (param $cols i32) (param $list i32) (param $n i32) (param $out i32)
(local $i i32) (local $r16 i32) (local $c i32) (local $eight i32) (local $one i32)
(local.set $eight (i32.const 8))
{each("i", 8, "n", each("r16", 16, "rows", each("c", 1, "eight",
 '''(local.set $one (i32.load (i32.add (local.get $list) (i32.shl (i32.add (local.get $i) (local.get $c)) (i32.const 2)))))
(v128.store (local.get $out) (v128.load (i32.add (local.get $b) (i32.add (i32.mul (i32.and (local.get $one) (i32.const -8)) (local.get $rows)) (i32.add (i32.shl (local.get $r16) (i32.const 3)) (i32.shl (i32.and (local.get $one) (i32.const 7)) (i32.const 4)))))))
(local.set $out (i32.add (local.get $out) (i32.const 16)))''')))})
)"""

# for tests/gemm_test.js alone: the same with the old PC's instructions imitated, as the translator does without this
if "--imitated" in sys.argv:
    import re
    WAT = re.sub(r"\(i32x4\.relaxed_dot_i8x16_i7x16_add_s (\(v128\.load offset=\d+ \(local\.get \$at\)\)) \(local\.get \$x\) \(local\.get \$v(\d)\)\)", lambda m: f"""(i32x4.add (local.get $v{m.group(2)}) (i32x4.dot_i16x8_s (v128.const i16x8 1 1 1 1 1 1 1 1)
 (i16x8.add_sat_s (i16x8.mul (v128.and (local.get $x) (v128.const i16x8 255 255 255 255 255 255 255 255)) (i16x8.shr_s (i16x8.shl (local.tee $p {m.group(1)}) (i32.const 8)) (i32.const 8)))
  (i16x8.mul (i16x8.shr_u (local.get $x) (i32.const 8)) (i16x8.shr_s (local.get $p) (i32.const 8))))))""", WAT)
    WAT = WAT.replace("(start $asked)", "(start $asked2) (func $asked2 (global.set $shift (i32.const 127)))")

# for the same test: the instruction as a phone's processor does it, both factors signed (the four sums in another order,
# which are added up in the end anyway)
if "--signed" in sys.argv:
    WAT = WAT.replace("i32x4.relaxed_dot_i8x16_i7x16_add_s", "call $dot").replace("(start $asked)", """(start $asked)
(func $dot (param $a v128) (param $b v128) (param $c v128) (result v128) (i32x4.add (local.get $c) (i32x4.add
 (i32x4.extadd_pairwise_i16x8_s (i16x8.extmul_low_i8x16_s (local.get $a) (local.get $b))) (i32x4.extadd_pairwise_i16x8_s (i16x8.extmul_high_i8x16_s (local.get $a) (local.get $b))))))""")

with tempfile.TemporaryDirectory() as t:
    with open(t + "/g.wat", "w") as f: f.write(WAT)
    subprocess.run(["wat2wasm", "--enable-relaxed-simd", t + "/g.wat", "-o", t + "/g.wasm"], check=True)
    if sys.argv[1:]:
        with open(sys.argv[-1], "wb") as f: f.write(open(t + "/g.wasm", "rb").read())
        sys.exit()
    code = base64.b64encode(open(t + "/g.wasm", "rb").read()).decode()
with open(os.path.join(HERE, "gemm_after.js")) as f: after = f.read()
with open(os.path.join(HERE, "../layer/assets/eumail-translate/gemm.js"), "w") as f: f.write(after.replace("@CODE@", code))
print("gemm.js:", len(code), "letters of code")
