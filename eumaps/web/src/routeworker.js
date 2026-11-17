// The street-network sweep, off the page's thread: the list keeps scrolling while a city's
// graph is unpacked and swept. One engine lives here for the life of the page (its bundles,
// its joined graph and its last sweeps are reused). route.js `Sweeper` talks to it:
//   → { id, type: 'times' | 'route', q }      ← { id, result } | { id, error }

import { GraphEngine } from './graph.js';

const engine = new GraphEngine();

self.onmessage = async (ev) => {
  const { id, type, q } = ev.data;
  try {
    const result = await engine[type](q);
    const move = result.seconds instanceof Float32Array ? [result.seconds.buffer, result.metres.buffer] : [];
    self.postMessage({ id, result }, move);
  } catch (e) {
    self.postMessage({ id, error: String(e?.message || e) });
  }
};
