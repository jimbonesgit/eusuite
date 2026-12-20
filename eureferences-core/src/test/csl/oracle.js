// What Zotero's own processor makes of the same works, for CslOracleTest: run from outside, nothing of it is in this
// repository. node oracle.js <citeproc.js> <folder of styles> <folder of locales> <question.json> <answer.json>
const fs = require("fs"), vm = require("vm"), path = require("path");
const [,, proc, styles, locales, ask, out] = process.argv;
console.log = () => {};
const CSL = vm.runInThisContext("(function(){" + fs.readFileSync(proc, "utf8") + "\n;return CSL})()");
const q = JSON.parse(fs.readFileSync(ask, "utf8")), held = {};
const locale = l => { for (const n of [l, (q.dialects || {})[l], "en-US"]) { if (!n) continue; const f = path.join(locales, "locales-" + n + ".xml"); if (fs.existsSync(f)) return held[f] || (held[f] = fs.readFileSync(f, "utf8")); } };
const answer = {};
for (const run of q.runs) {
  const xml = run.xml || fs.readFileSync(path.join(styles, run.style + ".csl"), "utf8");
  const works = Object.fromEntries(q.works.map(w => [w.id, w]));
  const one = (clusters, also) => {
    const e = new CSL.Engine({ retrieveLocale: locale, retrieveItem: id => JSON.parse(JSON.stringify(works[id])) }, xml, run.lang || undefined, !!run.lang);
    e.setOutputFormat("html");
    if (e.opt.development_extensions) e.opt.development_extensions.wrap_url_and_doi = false;
    const r = { citations: [], entries: [] };
    try {
      e.updateItems([...new Set(clusters.flatMap(c => c.cites.map(x => x.id)).concat(also || []))]);
      const before = []; const text = {};
      clusters.forEach((c, i) => {
        const id = "c" + i;
        const x = { citationID: id, citationItems: c.cites.map(y => ({ id: y.id, locator: y.locator || undefined, label: y.label || undefined, prefix: y.prefix || undefined, suffix: y.suffix || undefined, "suppress-author": y.withoutNames || undefined, "author-only": y.onlyNames || undefined })), properties: { noteIndex: c.note || (e.opt.xclass === "note" ? i + 1 : 0) } };
        for (const [n, s] of e.processCitationCluster(x, before.slice(), [])[1]) text[n] = s;
        before.push([id, x.properties.noteIndex]);
      });
      r.citations = clusters.map((c, i) => text[i]);
      const b = e.makeBibliography(); // an entry that came out empty is named apart, and is not among the texts
      if (b) { const bad = new Set((b[0].bibliography_errors || []).map(x => String(x.itemID))); const ids = b[0].entry_ids.map(x => x[0]).filter(x => b[0].entry_ids.length === b[1].length || !bad.has(String(x))); r.entries = ids.map((x, i) => [x, b[1][i]]); r.lost = [...bad]; }
    } catch (err) { r.failed = String(err && err.message || err); }
    return r;
  };
  answer[run.name] = run.each ? q.works.filter(w => !run.only || run.only.includes(w.id)).map(w => one([{ cites: [{ id: w.id }] }])) : one(run.clusters, run.also);
}
fs.writeFileSync(out, JSON.stringify(answer));
