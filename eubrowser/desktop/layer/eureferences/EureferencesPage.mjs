/* THE PAGE READER of eureferences' catch (docs/EUREFERENCES_CONNECTOR.md §4.6). It COLLECTS and decides nothing: the
   page's address, its meta tags, its JSON-LD and microdata, its link elements, its COinS spans and the DOIs standing in
   its text, each cut to a size. Which work the page is about, and what the page says of it, is decided by eureferences'
   own rules (eureferences-core `Catch.kt`), once, for the computer and the phone alike.

   It reads the page that is already loaded. It asks nobody: no request is made here, to the site or to anyone.

   Plain JavaScript over a document, with nothing of Firefox's in it, so the phone's browser can run the same file. */

const VALUE = 2000, LONG = 20000, METAS = 400, WHOLE = 250000;
const LONG_NAMES = /abstract|description/;
const DOI = /10\.\d{4,9}\/[^\s"<>]+/g;

function today() {
  const d = new Date(), two = n => String(n).padStart(2, "0");
  return d.getFullYear() + "-" + two(d.getMonth() + 1) + "-" + two(d.getDate());
}
function absolute(doc, href) { try { return new URL(href, doc.baseURI).href; } catch (e) { return ""; } }

/** One thing marked up as microdata, as the object JSON-LD would have given: {"@type": …, name: …}. */
function micro(el, depth) {
  const out = { "@type": (el.getAttribute("itemtype") || "").trim().split(/\s+/)[0] };
  let n = 0;
  const walk = node => {
    for (const c of node.children) {
      if (n > 80) return;
      const prop = c.getAttribute("itemprop");
      if (prop) {
        let v;
        if (c.hasAttribute("itemscope")) v = depth < 3 ? micro(c, depth + 1) : null;
        else if (c.localName === "meta") v = c.getAttribute("content");
        else if (c.localName === "a" || c.localName === "link") v = c.href || c.getAttribute("href");
        else if (c.localName === "time") v = c.getAttribute("datetime") || c.textContent;
        else v = c.textContent;
        if (typeof v === "string") v = v.replace(/\s+/g, " ").trim().slice(0, VALUE);
        if (v) for (const p of prop.trim().split(/\s+/)) { n++; if (out[p] === undefined) out[p] = v; else if (Array.isArray(out[p])) out[p].push(v); else out[p] = [out[p], v]; }
      }
      if (!c.hasAttribute("itemscope")) walk(c);
    }
  };
  walk(el);
  return out;
}

/** What the page holds. [deep]: also the DOIs standing in its text and the selection, wanted only once the person presses. */
export function collect(doc, { deep = false } = {}) {
  const out = { url: doc.documentURI || "", title: (doc.title || "").slice(0, 500), lang: doc.documentElement?.getAttribute("lang") || "", contentType: doc.contentType || "", read: today(),
    meta: [], ld: [], micro: [], links: [], coins: [], dois: [], selection: "" };
  let size = 0;
  for (const m of doc.querySelectorAll("meta[name], meta[property]")) {
    if (out.meta.length >= METAS || size > WHOLE) break;
    const name = (m.getAttribute("name") || m.getAttribute("property") || "").trim().toLowerCase();
    let value = (m.getAttribute("content") || "").trim();
    if (!name || !value) continue;
    // an address the page gives of itself may be written from where the page stands
    if (/_url$|\.document_url$/.test(name)) value = absolute(doc, value);
    value = value.slice(0, LONG_NAMES.test(name) ? LONG : VALUE);
    size += name.length + value.length;
    out.meta.push([name, value]);
  }
  for (const s of doc.querySelectorAll('script[type="application/ld+json"]')) {
    const t = (s.textContent || "").trim();
    if (!t || out.ld.length >= 8 || size + t.length > WHOLE) continue;
    size += t.length; out.ld.push(t);
  }
  for (const el of doc.querySelectorAll("[itemscope][itemtype]")) {
    if (out.micro.length >= 6) break;
    if (el.parentElement?.closest("[itemscope]")) continue;
    out.micro.push(micro(el, 0));
  }
  for (const l of doc.querySelectorAll("link[rel][href]")) {
    if (out.links.length >= 60) break;
    const rel = (l.getAttribute("rel") || "").toLowerCase();
    if (!/canonical|cite-as|alternate|describedby|item/.test(rel)) continue;
    out.links.push({ rel, type: (l.getAttribute("type") || "").toLowerCase(), href: absolute(doc, l.getAttribute("href")), title: (l.getAttribute("title") || "").slice(0, 200) });
  }
  for (const s of doc.querySelectorAll("span.Z3988[title]")) { if (out.coins.length >= 30) break; out.coins.push(s.getAttribute("title").slice(0, VALUE)); }
  if (deep) {
    const seen = new Set();
    const add = d => { d = d.replace(/[.,;)\]]+$/, ""); const k = d.toLowerCase(); if (!seen.has(k) && seen.size < 60) { seen.add(k); out.dois.push(d); } };
    for (const a of doc.querySelectorAll('a[href*="doi.org/10."]')) { if (seen.size >= 60) break; let h = a.getAttribute("href"); try { h = decodeURIComponent(h); } catch (e) {} const m = h.match(DOI); if (m) add(m[0]); }
    const text = (doc.body?.textContent || "").slice(0, 400000);
    for (const m of text.matchAll(DOI)) { if (seen.size >= 60) break; add(m[0]); }
    try { out.selection = String(doc.defaultView?.getSelection() || "").slice(0, LONG); } catch (e) {}
  }
  return out;
}

/** Whether it is worth asking eureferences about this page at all: one of the conventions by which a page says "I am a work". Decides nothing more. */
export function hint(facts) {
  if (facts.meta.some(([n]) => /^(?:bepress_)?citation_|^eprints\.|^prism\.|^dc(?:terms)?\.identifier/.test(n))) return true;
  if (facts.coins.length === 1) return true;
  if (facts.ld.some(t => /"@type"\s*:\s*(?:\[\s*)?"(?:https?:\/\/schema\.org\/)?(?:ScholarlyArticle|MedicalScholarlyArticle|Thesis|Book|Chapter|Dataset|Report)"/.test(t))) return true;
  if (facts.micro.some(m => /ScholarlyArticle|Thesis|Book$|Chapter|Dataset|Report$/.test(m["@type"] || ""))) return true;
  if (facts.links.some(l => /cite-as/.test(l.rel))) return true;
  try {
    const u = new URL(facts.url), host = u.hostname.replace(/^www\./, "");
    if (host === "doi.org" || host === "dx.doi.org" || host === "arxiv.org" || host === "pubmed.ncbi.nlm.nih.gov" || host === "pmc.ncbi.nlm.nih.gov") return true;
    if (/\/10\.\d{4,9}\//.test(decodeURIComponent(u.pathname))) return true;
  } catch (e) {}
  return false;
}
