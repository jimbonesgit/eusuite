// node eutube/desktop/tests/film_words_test.mjs: the words of films understood on the computer as on the phone and the TV.
import { readFileSync } from "node:fs";
import { TABLE, hear } from "../layer/EutubeFilmAsk.sys.mjs";
const at = p => readFileSync(new URL("../../android/layer/" + p, import.meta.url), "utf8");
const have = [{ id: "netflix", name: "Netflix" }, { id: "disney", name: "Disney+" }]; let bad = 0;
const check = (ok, what, ...more) => { if (!ok) { bad++; console.log("FAILED", what, ...more); } };
check(at("common/src/main/java/com/eumeter/eutube/films/FilmAsk.kt").includes('"""' + TABLE + '"""'), "the table is the phone's");
const say = a => Object.entries(a).filter(([k, v]) => v !== null && v !== "" && v !== false | k === "series" && !(Array.isArray(v) && !v.length) && !(k === "order" && v === "popular")).map(([k, v]) => `${k}=${v}`).sort().join(" ");
let n = 0;
for (const line of at("eutubephone/src/test/resources/films/film_words.txt").split("\n").filter(l => l.trim() && l[0] !== "#")) {
  const [words, means, left, sure] = line.split("|").map(x => x.trim()), h = hear(words, have); n++;
  check(say(h.ask) === means.split(" ").filter(Boolean).sort().join(" "), line, say(h.ask)); check(h.left.join(" ") === left, line, h.left); check(h.sure === (sure === "sure"), line, h.sure);
}
console.log(bad ? `${bad} FAILED` : `all ${n} passed`); process.exit(bad ? 1 : 0);
