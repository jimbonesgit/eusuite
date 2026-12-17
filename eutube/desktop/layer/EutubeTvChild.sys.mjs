/* eutube on the computer: the helper inside YouTube's television page: the advertising the page is told of
   is taken out of what it is told, and marked parts of a video are skipped (SponsorBlock; asked through the parent).
   It also hears what is searched for, so films and series can be looked up beside it. */

/* Runs as the page's own script, before any of the page's. The page learns of advertising only from the answers it
   reads, so what names it is dropped as they are read. Nothing else in an answer is touched. */
const IN_PAGE = `(() => {
  const JSON = window.JSON, Response = window.Response;      // the page's, not this script's own
  const gone = ["adPlacements", "adSlots", "playerAds", "adBreakHeartbeatParams"];
  const isAd = x => !!x && typeof x === "object" && ("adSlotRenderer" in x || "tvMastheadRenderer" in x || "adSlotMetadata" in x);
  const clean = (o, deep) => {
    if (!o || typeof o !== "object" || deep > 40) return o;
    if (Array.isArray(o)) { for (let i = o.length - 1; i >= 0; i--) if (isAd(o[i])) o.splice(i, 1); else clean(o[i], deep + 1); return o; }
    for (const k of gone) if (k in o) delete o[k];
    for (const k in o) { const v = o[k]; if (v && typeof v === "object") clean(v, deep + 1); }
    return o;
  };
  const about = s => typeof s === "string" && (s.includes("adPlacements") || s.includes("adSlot") || s.includes("playerAds") || s.includes("tvMasthead"));
  const parse = JSON.parse, json = Response.prototype.json, text = Response.prototype.text;
  JSON.parse = function (s, r) { const o = parse.call(this, s, r); return about(s) ? clean(o, 0) : o; };
  Response.prototype.json = function () { return text.call(this).then(s => JSON.parse(s)); };
  // a question to YouTube's search carries the words and the page's context; its next pages carry a continuation instead
  const write = JSON.stringify;
  JSON.stringify = function (o, r, s) {
    try { if (o && typeof o === "object" && typeof o.query === "string" && o.context && typeof o.context === "object" && !o.continuation) tell(o.query); } catch (e) {}
    return write.apply(this, arguments);
  };
  for (const f of [JSON.parse, JSON.stringify, Response.prototype.json]) f.toString = () => "function () { [native code] }";
})();`;

export class EutubeTvChild extends JSWindowActorChild {
  #video = null; #id = null; #parts = []; #let = new Set(); #mine = false;

  receiveMessage({ name }) { if (name === "pause") for (const v of this.document.querySelectorAll("video")) v.pause(); }

  handleEvent(e) {
    const w = this.contentWindow; if (!w || w !== w.top) return;
    if (e.type === "DOMWindowCreated") {
      try {
        const own = new Cu.Sandbox(w, { sandboxPrototype: w, sameZoneAs: w, wantXrays: false });
        Cu.exportFunction(words => { try { this.sendAsyncMessage("searched", String(words).trim()); } catch (x) {} }, own, { defineAs: "tell" });
        Cu.evalInSandbox(IN_PAGE, own);
      } catch (x) { console.error("eutube: advertising could not be taken out", x); }
      // media events do not bubble: caught on the way down
      for (const t of ["timeupdate", "seeking", "loadedmetadata", "play"]) w.addEventListener(t, this, { capture: true, mozSystemGroup: true });
      return;
    }
    if (e.target?.localName !== "video") return;
    this.#video = e.target;
    const id = new URLSearchParams(w.location.hash.split("?")[1] ?? "").get("v");
    if (id !== this.#id) {
      this.#id = id; this.#parts = []; this.#let.clear();
      if (id) this.sendQuery("marked", id).then(p => { if (this.#id === id) this.#parts = p ?? []; }, () => {});
    }
    if (e.type === "play") { if (id) this.sendAsyncMessage("watching"); return; }
    const t = this.#video.currentTime;
    if (e.type === "seeking") {
      // going back into a part is wanting to see it
      if (!this.#mine) for (const p of this.#parts) if (t >= p.from && t < p.to) this.#let.add(p);
      this.#mine = false; return;
    }
    if (e.type !== "timeupdate" || this.#video.paused) return;
    const part = this.#parts.find(p => t >= p.from && t < p.to - 0.4 && !this.#let.has(p));
    if (!part) return;
    this.#mine = true;
    this.#video.currentTime = Math.min(part.to, (this.#video.duration || part.to) - 0.1);
    this.sendAsyncMessage("skipped", part.kind);
  }
}
