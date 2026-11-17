// Where a search looks, and when it looks again.
//
// A search is made ONCE, on an explicit act (a query typed or submitted, "Search this
// area", the location button, the first view of a start), over an area fixed at that
// moment. Moving, zooming or resizing the map never changes that area, the results or
// their order: it can only raise the offer to search where the map now is.
//
// No DOM and no map library in here: main.js feeds it plain views, tests do the same.
//   view = { bounds: { south, west, north, east }, zoom }

/** "Around here" reaches at least this far each way from the middle of the view. */
export const MIN_HALF_SPAN_M = 2500;
/** …and this share of the view's own width and height beyond each of its edges. */
export const AREA_PAD = 0.35;
/** The map has "moved away" once its middle is this share of the view from where the search was made… */
export const MOVED_SHARE = 0.3;
/** …or it was zoomed this many levels in or out. */
export const MOVED_ZOOM = 0.75;

const M_PER_DEG = 111320;

function centre(b) { return { lat: (b.north + b.south) / 2, lon: (b.east + b.west) / 2 }; }

/**
 * The generous area of an ordinary search: the view, plus a margin beyond every edge
 * (the perfect place is often one street outside the picture), and never less than a
 * short ride each way — at street zoom the view is one block.
 */
export function paddedArea(bounds, { pad = AREA_PAD, minHalfSpanM = MIN_HALF_SPAN_M } = {}) {
  const c = centre(bounds);
  const halfLat = Math.max(((bounds.north - bounds.south) / 2) * (1 + 2 * pad), minHalfSpanM / M_PER_DEG);
  const halfLon = Math.max(((bounds.east - bounds.west) / 2) * (1 + 2 * pad), minHalfSpanM / (M_PER_DEG * Math.max(0.2, Math.cos((c.lat * Math.PI) / 180))));
  return { south: Math.max(-85, c.lat - halfLat), north: Math.min(85, c.lat + halfLat), west: c.lon - halfLon, east: c.lon + halfLon };
}

/** The strict area of "Search this area": what the map shows, and nothing beyond it. */
export function rigidArea(bounds) {
  return { south: bounds.south, west: bounds.west, north: bounds.north, east: bounds.east };
}

export function inArea(b, lat, lon) {
  return lat >= b.south && lat <= b.north && lon >= b.west && lon <= b.east;
}

/**
 * Has the map been taken somewhere else since the search was made? Judged by its middle
 * and its zoom only — a map that merely changed SIZE (the list raised or lowered, the
 * keyboard, a turned phone) keeps its middle and zoom, and so has not moved.
 */
export function movedAway(anchor, view) {
  if (!anchor || !view) return false;
  if (Math.abs(view.zoom - anchor.zoom) >= MOVED_ZOOM) return true;
  const c = centre(view.bounds);
  // The larger of the two pictures measures the move: a map resized smaller is not "further away".
  const spanLat = Math.max(anchor.spanLat, view.bounds.north - view.bounds.south, 1e-6);
  const spanLon = Math.max(anchor.spanLon, view.bounds.east - view.bounds.west, 1e-6);
  return Math.abs(c.lat - anchor.lat) > spanLat * MOVED_SHARE || Math.abs(c.lon - anchor.lon) > spanLon * MOVED_SHARE;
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
    this.mode = null;    // 'around' (padded) | 'rigid' (the view exactly)
    this.offer = false;  // the map has moved away: "Search this area" is on show
    this.searches = 0;   // how many times an area was set (tests count this)
  }

  /** An explicit search where the map is now. mode 'rigid' = "Search this area". */
  searchAt(view, mode = 'around') {
    const c = centre(view.bounds);
    this.area = mode === 'rigid' ? rigidArea(view.bounds) : paddedArea(view.bounds);
    this.anchor = { lat: c.lat, lon: c.lon, zoom: view.zoom, spanLat: view.bounds.north - view.bounds.south, spanLon: view.bounds.east - view.bounds.west };
    this.mode = mode === 'rigid' ? 'rigid' : 'around';
    this.offer = false;
    this.searches++;
    return this.area;
  }

  /** The camera changed (pan, zoom, resize, the app showing a place). The area stays. */
  viewChanged(view) {
    this.offer = !!this.area && movedAway(this.anchor, view);
    return this.offer;
  }
}
