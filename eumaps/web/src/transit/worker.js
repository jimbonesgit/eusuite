// The transit planner off the page's thread: a city's timetable is read from the device's shelf
// (Cache Storage), unpacked once and kept while the city is.
//   → { id, type: 'plan' | 'many' | 'departures', q }      ← { id, result } | { id, error }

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
