// How a result is drawn on the map — ONE set of numbers, read by the map layers
// (main.js) and by the legend that explains them (legendLines), so the explanation can
// never drift from the drawing.

import { SHOP_KINDS } from './kinds.js';
import { AREA_PAD, MIN_HALF_SPAN_M } from './area.js';

/** With a search, this many results from the head of the list stand out on the map. */
export const TOP_N = 10;
/** This many results from the head of the list are named on the map at any zoom… */
export const LABEL_TOP_N = 12;
/** …and from this zoom every result is, wherever there is room for its name. */
export const LABEL_ALL_ZOOM = 15;

/** Radius in px, colour and opacity per rank. */
export const DOT = {
  active: { radius: 8, color: '#E8B84B', opacity: 1 },   // the place whose card is up
  top: { radius: 7, color: '#FD5F3A', opacity: 1 },      // the first TOP_N results of a search (with a glow)
  plain: { radius: 5, color: '#D4860A', opacity: 1 },    // no search: a place to eat or drink
  shop: { radius: 4, color: '#8A5500', opacity: 1 },     // no search: a food shop
  dim: { radius: 5, color: '#8A5500', opacity: 0.6 },    // a search: every result after the first TOP_N
};
export const GOOGLE_ONLY_COLOR = '#C39BE0';

/** The rank of the i-th result (0 = first in the list). */
export function rankOf(i, place, { hasQuery, openKey }) {
  if (place.key === openKey) return 'active';
  if (!hasQuery) return SHOP_KINDS.has(place.kind) ? 'shop' : 'plain';
  return i < TOP_N ? 'top' : 'dim';
}

const SORT_RULE = {
  evidence: 'Best match: the strongest evidence first, eased by distance — a place 2.5 km away gives up a quarter of its score.',
  nearest: 'Nearest: by distance, closest first.',
  google: 'Google rank: in the order Google returned them; the rest by evidence.',
};

/**
 * The legend, as [title, sentence] pairs — exactly what the code above and the sort do.
 * state: { hasQuery, sort, mode: 'around' | 'rigid' | null, fromMe }
 */
export function legendLines({ hasQuery, sort, mode, fromMe }) {
  const pct = Math.round(DOT.dim.opacity * 100);
  const lines = [];
  lines.push(['Size', hasQuery
    ? `The ${TOP_N} results at the head of the list are the large dots (${DOT.top.radius} px, with a glow). Every other result is ${DOT.dim.radius} px. Size says where a place stands in the list, nothing about the place itself.`
    : `Places to eat and drink are ${DOT.plain.radius} px; food shops are smaller (${DOT.shop.radius} px). With a search, the ${TOP_N} results at the head of the list become the large dots.`]);
  lines.push(['Opacity', hasQuery
    ? `Results after the first ${TOP_N} are faded to ${pct}%. Nothing else changes opacity.`
    : `Nothing is faded now. With a search, results after the first ${TOP_N} fade to ${pct}%.`]);
  lines.push(['Colour', 'Gold is the place whose card is open. Violet is a place known only from Google. The rest are amber or orange.']);
  lines.push(['Names', `The first ${LABEL_TOP_N} in the list are named at any zoom; from zoom ${LABEL_ALL_ZOOM} every result is, where its name has room.`]);
  lines.push(['Order', hasQuery
    ? `Places that say what you searched come first, then “could be”, then related. Within each: ${SORT_RULE[sort] || SORT_RULE.evidence}`
    : `Without a search the list is by distance from ${fromMe ? 'you' : 'the middle of the searched area'}, closest first.`]);
  if (mode) lines.push(['Area', mode === 'rigid'
    ? 'Searched: exactly what the map showed when you tapped “Search this area”.'
    : `Searched: the map as it stood, plus ${Math.round(AREA_PAD * 100)}% beyond each edge and at least ${(MIN_HALF_SPAN_M / 1000).toFixed(1)} km each way. Moving the map does not change the results.`]);
  return lines;
}
