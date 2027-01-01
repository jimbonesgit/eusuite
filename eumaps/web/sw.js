// Service worker: the app shell and knowledge files work offline; map tiles,
// Overpass and the proxy always go to the network. Bump VERSION when files change.
const VERSION = 'eumaps-v32';
// City timetables a person downloaded (src/transit/shelf.js) live in their own cache: never swept here.
const KEEP = new Set([VERSION, 'eumaps-timetables']);
const SHELL = [
  './', './index.html', './styles.css', './manifest.webmanifest',
  './src/first.js', './src/main.js', './src/knowledge.js', './src/hours.js', './src/overpass.js', './src/places.js',
  './src/search.js', './src/state.js', './src/google.js', './src/db.js', './src/eu-tide.js', './src/ui.js', './src/kinds.js', './src/foodlayer.js', './src/area.js', './src/markers.js', './src/keep.js', './src/route.js', './src/graph.js', './src/routeworker.js', './src/travel.js', './src/names.js', './src/region.js', './src/family.js', './src/record.js', './src/trail.js', './src/nav.js', './src/plain.js', './src/layers.js', './src/whereami.js', './src/suggest.js',
  './src/transit/timetable.js', './src/transit/raptor.js', './src/transit/engine.js', './src/transit/worker.js', './src/transit/live.js', './src/transit/view.js', './src/transit/shelf.js', './src/transit/gtfsrt.js', './src/transit/rtlive.js', './src/transit/realtime.js',
  './data/index.json', './data/timezones.json', './data/cuisines.json', './data/vibes.json', './data/name_lexicon.json',
  './data/kinds.json', './data/things.json', './data/inferences.json', './data/countries.json', './data/country_grid.bin', './data/country_points.json', './data/world_places.json',
  // Words: English always; every other language file (index.json `languages`) is kept the first time the app
  // reads it — the phone's languages, the map country's, the rest when a word finds nothing. (The Android app
  // carries them all in its assets.)
  './data/words/en.json',
  './data/dishes/east-asia.json', './data/dishes/southeast-asia.json', './data/dishes/south-asia.json',
  './data/dishes/middle-east-africa.json', './data/dishes/europe.json', './data/dishes/americas.json',
  './icons/mark.svg', './icons/icon-192.png', './icons/icon-512.png', './icons/maskable-512.png',
];

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(VERSION).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys().then((keys) => Promise.all(keys.filter((k) => !KEEP.has(k)).map((k) => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', (e) => {
  const url = new URL(e.request.url);
  if (e.request.method !== 'GET') return;
  const sameOrigin = url.origin === location.origin;
  const isMapLib = url.hostname === 'unpkg.com';
  if (!sameOrigin && !isMapLib) return; // tiles, Overpass, proxy: network only
  // Network first, so an updated app is never hidden behind an old copy; the cache is the offline fallback.
  e.respondWith(
    fetch(e.request)
      .then((res) => { if (res.ok) caches.open(VERSION).then((c) => c.put(e.request, res.clone())); return res; })
      .catch(async () => (await caches.match(e.request)) || new Response('offline', { status: 503 })),
  );
});
