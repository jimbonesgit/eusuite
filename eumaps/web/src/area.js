// Where a search looks, and when it looks again.
//
// A search is made ONCE, on an explicit act (a query typed or submitted, "Search this
// area", the location button, the first view of a start), over an area fixed at that
// moment. Moving, zooming or resizing the map never changes that area, the results or
// their order: it can only raise the offer to search where the map now is.
//
// No DOM and no map library in here: main.js feeds it plain views, tests do the same.
//   view = { bounds: { south, west, north, east }, zoom }

/** "Around here" is ROUND (Jim, 2026-12-17: "rectangles arent a natural shape"): it reaches at least this far from the middle of the view… */
export const MIN_REACH_M = 2500;
/** …and this share beyond the corners of the picture, so nothing in the picture is left out. */
export const AREA_PAD = 0.15;
/** With fewer good answers than this, "around here" reaches further, once… */
export const ENOUGH = 3;
/** …by this much, and never beyond this far (a long ride, not another town's worth of searching). */
export const WIDEN = 1.8, MAX_REACH_M = 15000;
/** The map has "moved away" once its middle is this share of the view from where the search was made… */
export const MOVED_SHARE = 0.3;
/** …or it was zoomed this many levels in or out. */
export const MOVED_ZOOM = 0.75;
/** With a search on the list, "Search this area" is offered at once: any zoom or pan a person would notice. */
export const OFFER_SHARE = 0.08, OFFER_ZOOM = 0.1;

/** A name that is nowhere around here: how much further out is offered next, each on its own tap (m each way). */
export const NAME_REACH = [15000, 40000];

const M_PER_DEG = 111320;

function centre(b) { return { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 }; }

const lonScale = (lat) => Math.max(0.2, Math.cos((lat * Math.PI) / 180));
/** Metres between two points a town apart: flat is near enough. */
function metres(a, lat, lon) { return Math.hypot((lat - a.lat) * M_PER_DEG, (lon - a.lon) * M_PER_DEG * lonScale(a.lat)); }

/** A round area: the box around it (what is loaded), and `round`, which decides what is in it. */
export function roundArea(c, m) {
  const halfLat = m / M_PER_DEG, halfLon = m / (M_PER_DEG * lonScale(c.lat));
  return { south: Math.max(-85, c.lat - halfLat), north: Math.min(85, c.lat + halfLat), west: c.lon - halfLon, east: c.lon + halfLon, round: { lat: c.lat, lon: c.lon, m } };
}

/**
 * The generous area of an ordinary search: round, taking in the whole view and a margin
 * beyond it (the perfect place is often one street outside the picture), and never less
 * than a short ride each way — at street zoom the view is one block.
 */
export function aroundArea(bounds) {
  const c = centre(bounds);
  return roundArea(c, Math.max(MIN_REACH_M, metres(c, bounds.north, bounds.east) * (1 + AREA_PAD)));
}

/** The strict area of "Search this area": what the map shows, and nothing beyond it. */
export function rigidArea(bounds) {
  return { south: bounds.south, west: bounds.west, north: bounds.north, east: bounds.east };
}

export function inArea(b, lat, lon) {
  return lat >= b.south && lat <= b.north && lon >= b.west && lon <= b.east && (!b.round || metres(b.round, lat, lon) <= b.round.m);
}

/**
 * Has the map been taken somewhere else since the search was made? Judged by its middle
 * and its zoom only — a map that merely changed SIZE (the list raised or lowered, the
 * keyboard, a turned phone) keeps its middle and zoom, and so has not moved.
 */
export function movedAway(anchor, view, share = MOVED_SHARE, zoom = MOVED_ZOOM) {
  if (!anchor || !view) return false;
  if (Math.abs(view.zoom - anchor.zoom) >= zoom) return true;
  const c = centre(view.bounds);
  // The larger of the two pictures measures the move: a map resized smaller is not "further away".
  const spanLat = Math.max(anchor.spanLat, view.bounds.north - view.bounds.south, 1e-6);
  const spanLon = Math.max(anchor.spanLon, view.bounds.east - view.bounds.west, 1e-6);
  return Math.abs(c.lat - anchor.lat) > spanLat * share || Math.abs(c.lon - anchor.lon) > spanLon * share;
}

/**
 * One search's place on the map. `searchAt` is the only thing that sets the area;
 * `viewChanged` is told about every camera change and only ever answers whether to
 * offer "Search this area".
 */
export class SearchSession {
  constructor() {
    this.area = null;    // the bounds the results answer for
    this.anchor = null;  // where the map stood when they were asked for
    this.mode = null;    // 'around' (round, generous) | 'rigid' (the view exactly)
    this.offer = false;  // the map has moved away: somewhere else is being looked at
    this.offerNow = false; // it has moved at all: with a search on the list, "Search this area" is on show
    this.wide = false;   // 'around' reached further, for want of good answers
    this.searches = 0;   // how many times an area was set (tests count this)
  }

  /** An explicit search where the map is now. mode 'rigid' = "Search this area". */
  searchAt(view, mode = 'around') {
    const c = centre(view.bounds);
    this.area = mode === 'rigid' ? rigidArea(view.bounds) : aroundArea(view.bounds);
    this.anchor = { lat: c.lat, lon: c.lon, zoom: view.zoom, spanLat: view.bounds.north - view.bounds.south, spanLon: view.bounds.east - view.bounds.west };
    this.mode = mode === 'rigid' ? 'rigid' : 'around';
    this.offer = this.offerNow = this.wide = false;
    this.searches++;
    return this.area;
  }

  /**
   * Too few good answers around here: the same search, reaching further — once, and within
   * reason. Never for "Search this area", which is what the map shows and nothing else.
   * Returns whether the area grew.
   */
  widen() {
    const r = this.area?.round;
    if (!r || this.wide) return false;
    this.wide = true;
    const m = Math.min(MAX_REACH_M, r.m * WIDEN);
    if (m < r.m * 1.2) return false;
    this.near = this.area;
    this.area = roundArea(r, m);
    return true;
  }

  /** Other words over the same ground start from what is near again. */
  narrow() {
    if (this.wide && this.near) this.area = this.near;
    this.near = null; this.wide = false;
  }

  /** The camera changed (pan, zoom, resize, the app showing a place). The area stays. */
  viewChanged(view) {
    this.offer = !!this.area && movedAway(this.anchor, view);
    this.offerNow = this.offer || (!!this.area && movedAway(this.anchor, view, OFFER_SHARE, OFFER_ZOOM));
    return this.offer;
  }
}
