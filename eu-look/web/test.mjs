// node eu-look/web/test.mjs [--write | --lay]   The web tide against the same figures EuTideTest.kt checks the Kotlin one with.
import { readFileSync, writeFileSync } from "node:fs";
import { EU_GROUNDS, euTideAt, euTideGround, euTideShade, euTideVars, euContrast } from "./eu-tide.js";
const here = new URL(".", import.meta.url), file = new URL("tide-figures.txt", here);
const lines = [];
for (const [hour, day] of [[13, 172], [1, 355], [13, 355], [1, 172], [7.5, 80], [20.25, 266]])
  for (const [kind, hexes] of Object.entries(EU_GROUNDS)) for (const h of hexes)
    lines.push([hour, day, kind, h, euTideShade(h, euTideAt(hour, day), kind === "dark")].join(" "));
const text = lines.join("\n") + "\n";
if (process.argv[2] === "--write") writeFileSync(file, text);
const tide = readFileSync(new URL("eu-tide.js", here), "utf8"), office = new URL("../../euoffice/branding/branding.js", here);
const between = /(\/\/ ── eu-tide\.js ──\n)([\s\S]*?)(\/\/ ── end of eu-tide\.js ──)/;
if (process.argv[2] === "--lay") {           // the copies made again from the one file
  writeFileSync(new URL("../../eumaps/web/src/eu-tide.js", here), tide);
  writeFileSync(office, readFileSync(office, "utf8").replace(between, (_, a, b, c) => a + tide.replaceAll("export ", "") + c));
}
let bad = 0;
const ok = (what, yes) => { if (!yes) { bad++; console.log("FAIL", what); } else console.log("ok  ", what); };
ok("the figures are those EuTideTest.kt reads", readFileSync(file, "utf8") === text);
let readable = true;
for (const day of [1, 80, 172, 266, 355]) for (let h = 0; h < 24; h++) for (const [kind, hexes] of Object.entries(EU_GROUNDS)) for (const g of hexes)
  for (const t of kind === "dark" ? ["#E4DACD", "#9A8878"] : ["#1A130A", "#5E544A"])
    if (euContrast(t, euTideGround(g, euTideAt(h + 0.5, day), kind === "dark")) < Math.min(4.5, euContrast(t, g)) - 1e-9) readable = false;
ok("text stays readable on every ground at every hour", readable);
const noon = euTideVars(new Date(2026, 5, 21, 13)), night = euTideVars(new Date(2026, 11, 21, 1));
// (a ground whose quiet text is already at the floor stays: the overlay at midday)
ok("midday and night differ", Object.keys(noon).length === 13 && Object.keys(noon).filter(k => noon[k] !== night[k]).length >= 10 && noon["--eu-d1"] !== night["--eu-d1"] && noon["--eu-l1"] !== night["--eu-l1"]);
for (const copy of ["../../eumaps/web/src/eu-tide.js"]) {
  let same = false; try { same = readFileSync(new URL(copy, here), "utf8") === readFileSync(new URL("eu-tide.js", here), "utf8"); } catch {}
  ok(`${copy.slice(6)} is the same file`, same);
}
ok("euoffice/branding/branding.js holds the same file", readFileSync(office, "utf8").match(between)?.[2] === tide.replaceAll("export ", ""));
process.exit(bad ? 1 : 0);
