// THE FIRST PICTURE SHOWS WHERE YOU ARE (Jim, 2026-12-30: "gmaps opens and shows where you are nicely right away and
// eumaps takes forever to find you"). The dot is a layer of the map, and the map needs its library, its style from
// the network and the page's own data first: seconds on a phone, for ever with no network. So this small script,
// read before all of that, puts the same dot where the map will have it: the phone's own word for where it is
// (MainActivity lastPlace), or the last place eumaps itself showed when the phone knows none. main.js opens the
// map on that same place, keeps this dot on it, and puts it away once the map draws its own. Nothing is sent.
(function () {
  const EARTH = 40075016.686;
  const usable = (p) => !!p && isFinite(p.lat) && isFinite(p.lon) && !(p.lat === 0 && p.lon === 0) && p.at > 0;
  let box = null;

  /** "12 min ago" for a place that is not of now; '' for one that is. */
  function age(at, now = Date.now()) {
    const min = Math.round((now - at) / 60000);
    if (min < 3) return '';
    if (min < 90) return `${min} min ago`;
    if (min < 36 * 60) return `${Math.round(min / 60)} h ago`;
    const d = Math.round(min / 1440);
    return `${d} day${d === 1 ? '' : 's'} ago`;
  }

  /** The dot, its circle (how finely the place is known) and its age, `dx`, `dy` px from the middle of the map. */
  function draw(p, zoom, dx = 0, dy = 0, words = age(p.at)) {
    const map = document.getElementById('map');
    if (!map || !usable(p)) return;
    if (!box?.isConnected) {
      box = document.createElement('div');
      box.className = 'me-first';
      box.append(document.createElement('i'), document.createElement('b'), document.createElement('span'));
      map.after(box); // beside the map, not in it: the map's library empties its own box
    }
    const r = Math.min(4000, ((+p.accuracy || 0) * 512 * 2 ** zoom) / (EARTH * Math.cos((p.lat * Math.PI) / 180)));
    box.style.transform = `translate(${dx}px, ${dy}px)`;
    box.children[0].style.width = box.children[0].style.height = `${Math.round(2 * r)}px`;
    box.children[1].classList.toggle('is-old', !!words);
    box.children[2].textContent = words;
  }
  function away() { box?.remove(); box = null; }

  window.eumapsFirst = { draw, away, age, place: null };
  let said = '';
  try { said = window.EumapsAndroid?.lastPlace?.() || ''; } catch { /* an older app */ }
  if (!said) return; // a browser, or location not allowed or switched off: no place is shown
  const read = (s) => { try { const p = JSON.parse(s); return usable(p) ? p : null; } catch { return null; } };
  let mine = null;
  try { mine = read(localStorage.getItem('eumaps.me')); } catch { /* no storage */ }
  const phone = read(said);
  const place = window.eumapsFirst.place = phone && !(mine && mine.at > phone.at + 60000) ? phone : mine;
  if (!place || !/(?:^|[#&])here=1(?:&|$)/.test(location.hash)) return; // opened on something else: the map's own dot, where it belongs
  const z = +(/[#&]v=[^,&]*,[^,&]*,([\d.]+)/.exec(location.hash)?.[1] || 0);
  draw(place, Math.max(z, 15));
})();
