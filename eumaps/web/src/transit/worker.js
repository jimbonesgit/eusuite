// The transit planner off the page's thread: a city's timetable is unpacked once and kept.
//   → { id, type: 'index' | 'plan' | 'many', q }      ← { id, result } | { id, error }

import { TransitEngine } from './engine.js';

const engine = new TransitEngine();

self.onmessage = async (ev) => {
  const { id, type, q } = ev.data;
  try {
    const result = await engine[type](q);
    self.postMessage({ id, result }, result?.seconds instanceof Float32Array ? [result.seconds.buffer] : []);
  } catch (e) {
    self.postMessage({ id, error: String(e?.message || e) });
  }
};
