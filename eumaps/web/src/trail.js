// A RECORDED DAY AS A LINE (Jim, 2026-12-30: "routes are ugly, blocky, miss things"). The record keeps every fix as
// the phone gave it; this reads them for the map only, and changes nothing that is kept:
//   dropped    a fix that says nothing (a wide circle around a finer one beside it) or cannot be (out and back
//              faster than anything around it)
//   stays      five minutes or more in one spot: one place, not a knot of points
//   lines      fixes close enough in time to be one way: smoothed by how finely each was measured
//   gaps       between two fixes too far apart to know the way: said as such, never drawn as if it were recorded
// A fix: [at, lat, lon, accuracy | null, provider] (LocationLog.kt day()).

const R = 6371000, RAD = Math.PI / 180;
const STAY_MS = 5 * 60000, STAY_M = 50, GAP_MS = 90000;

/** Fixes → { stays: [{ lat, lon, from, to }], lines: [[[lon, lat], …]], gaps: [[a, b]], points: [[lon, lat]], dropped }. */
export function readTrail(fixes) {
  const day = (fixes || []).filter((f) => Number.isFinite(f?.[0]) && Number.isFinite(f[1]) && Number.isFinite(f[2])).sort((a, b) => a[0] - b[0]);
  const out = { stays: [], lines: [], gaps: [], points: [], dropped: 0 };
  if (!day.length) return out;
  // Metres east and north of the day's first fix: everything below is plain geometry.
  const lat0 = day[0][1], lon0 = day[0][2], kx = R * RAD * Math.cos(lat0 * RAD), ky = R * RAD;
  const east = (lon) => ((lon - lon0 + 540) % 360) - 180; // across the date line too
  const back = (p) => [+(lon0 + p.x / kx).toFixed(7), +(lat0 + p.y / ky).toFixed(7)];
  let pts = day.map((f) => ({ t: f[0], x: east(f[2]) * kx, y: (f[1] - lat0) * ky, a: Math.max(3, Number.isFinite(f[3]) ? f[3] : 50) }));
  const all = pts.length;
  pts = dropImpossible(dropRough(pts));
  out.dropped = all - pts.length;

  const nodes = gatherStays(pts);
  let run = [];
  const end = () => {
    if (run.length > 1) out.lines.push(smooth(run).map(back));
    else if (run.length && !run[0].stay) out.points.push(back(run[0]));
    run = [];
  };
  for (const n of nodes) {
    const prev = run[run.length - 1];
    if (prev && isGap(n.t - (prev.to ?? prev.t), far(prev, n))) { end(); out.gaps.push([back(prev), back(n)]); }
    run.push(n);
    if (n.stay) { const [lon, lat] = back(n); out.stays.push({ lat, lon, from: n.t, to: n.to }); }
  }
  end();
  return out;
}

/** Nothing heard for a while, and too far on to say how: a few streets in two minutes is still a way, a kilometre is not. */
const isGap = (ms, m) => (ms > GAP_MS && m > 400) || (ms > 5 * 60000 && m > 150);

const far = (a, b) => Math.hypot(a.x - b.x, a.y - b.y);

/** A wide circle that holds a much finer fix taken within the hour beside it says nothing that one does not. */
function dropRough(pts) {
  return pts.filter((p, i) => {
    for (const q of [pts[i - 1], pts[i + 1]]) if (q && p.a > 40 && q.a * 2.5 < p.a && Math.abs(q.t - p.t) < 3600000 && far(p, q) < p.a * 1.5) return false;
    return true;
  });
}

/** Out and back again within a minute or two, faster than the way around it was going: the phone was never there. */
function dropImpossible(pts) {
  let list = pts;
  for (let pass = 0; pass < 3; pass++) {
    const v = list.map((p, i) => (i ? far(list[i - 1], p) / Math.max(1, (p.t - list[i - 1].t) / 1000) : 0));
    const keep = list.filter((p, i) => {
      const a = list[i - 1], b = list[i + 1];
      if (!a || !b || b.t - a.t > 2 * GAP_MS) return true;
      const near = [...v.slice(Math.max(1, i - 6), i), ...v.slice(i + 2, i + 8)].sort((m, n) => m - n), pace = near.length ? near[near.length >> 1] : 0;
      const out = far(a, p), home = far(p, b), direct = far(a, b);
      return !(out + home > 2.5 * direct + 20 && Math.min(out, home) > 25 && Math.min(v[i], v[i + 1]) > Math.max(3 * pace, 5));
    });
    if (keep.length === list.length) break;
    list = keep;
  }
  return list;
}

/** Five minutes or more within one spot become that spot, where its finest fixes say it is. */
function gatherStays(pts) {
  const nodes = [];
  for (let i = 0; i < pts.length;) {
    let j = i, sx = 0, sy = 0, sw = 0, strays = 0;
    for (let k = i; k < pts.length; k++) {
      const p = pts[k];
      if (sw && Math.hypot(p.x - sx / sw, p.y - sy / sw) > STAY_M + Math.min(p.a, 100) / 2) { if (++strays > 2) break; continue; } // two strays in a row are noise; three are leaving
      strays = 0; j = k;
      const w = 1 / (p.a * p.a); sx += p.x * w; sy += p.y * w; sw += w;
    }
    if (pts[j].t - pts[i].t >= STAY_MS) {
      const s = { stay: true, t: pts[i].t, to: pts[j].t, x: sx / sw, y: sy / sw, a: 8 }, last = nodes[nodes.length - 1];
      if (last?.stay && far(last, s) < STAY_M) last.to = s.to; else nodes.push(s);
      i = j + 1;
    } else nodes.push(pts[i++]);
  }
  return nodes;
}

/**
 * One way, smoothed: each fix pulls by how finely it was measured, and the line may turn and change speed as a person
 * can (a Kalman filter forwards, then backwards, each axis by itself). It never leaves what was measured by more than
 * the measuring may have been wrong. (A poor fix is wrong the same way as the ones beside it, the echo of one wall: many of
 * them together say less than they seem to, so they pull less.)
 */
function smooth(run) {
  if (run.length < 3) return run;
  const secs = (i) => Math.max(0.5, (run[i].t - (run[i - 1].to ?? run[i - 1].t)) / 1000);
  let length = 0, time = 0;
  for (let i = 1; i < run.length; i++) { length += far(run[i - 1], run[i]); time += secs(i); }
  const push = 0.35 + 0.16 * Math.min(20, length / time); // how hard it may turn or brake, m/s²: a walker little, a car more
  const axis = (key) => {
    const n = run.length, f = [];
    let s = { m: run[0][key], v: 0, a: run[0].a ** 2, b: 0, c: 900 };
    f.push({ ...s, pm: s.m, pv: 0, pa: s.a, pb: 0, pc: s.c });
    for (let i = 1; i < n; i++) {
      const d = secs(i), q = push * push;
      const pm = s.m + d * s.v, pa = s.a + 2 * d * s.b + d * d * s.c + (q * d ** 4) / 4, pb = s.b + d * s.c + (q * d ** 3) / 2, pc = s.c + q * d * d;
      const r = (run[i].a / 1.5) ** 2 * Math.min(16, Math.max(1, (run[i].a / 6) ** 2)), k = pa / (pa + r), kv = pb / (pa + r), e = run[i][key] - pm;
      s = { m: pm + k * e, v: s.v + kv * e, a: (1 - k) * pa, b: (1 - k) * pb, c: pc - kv * pb };
      f.push({ ...s, pm, pv: f[i - 1].v, pa, pb, pc });
    }
    const out = new Array(n); let m = f[n - 1].m, v = f[n - 1].v; out[n - 1] = m;
    for (let i = n - 2; i >= 0; i--) {
      const g = f[i + 1], d = secs(i + 1), o = f[i], det = g.pa * g.pc - g.pb * g.pb || 1e-9;
      const c11 = o.a + d * o.b, c12 = o.b, c21 = o.b + d * o.c, c22 = o.c; // P·Fᵀ
      const k11 = (c11 * g.pc - c12 * g.pb) / det, k12 = (c12 * g.pa - c11 * g.pb) / det, k21 = (c21 * g.pc - c22 * g.pb) / det, k22 = (c22 * g.pa - c21 * g.pb) / det;
      const dm = m - g.pm, dv = v - g.pv;
      m = o.m + k11 * dm + k12 * dv; v = o.v + k21 * dm + k22 * dv; out[i] = m;
    }
    return out;
  };
  const xs = axis('x'), ys = axis('y');
  return run.map((p, i) => (p.stay ? p : { ...p, x: xs[i], y: ys[i] }));
}
