/* What films and series are asked for when no title is named ("comedies", "animated films from the 90s"). The rules are those
   of android/layer/common/…/films/FilmAsk.kt, said again because the two share no language: TABLE is the same text, and
   eutubephone/src/test/…/films/film_words.txt tests both (desktop/tests/film_words_test.mjs). Pure: nothing of the browser here. */

export const GENRES = [["comedy", "Comedy"], ["drama", "Drama"], ["action", "Action"], ["thriller", "Thriller"], ["romance", "Romance"], ["animation", "Animation"], ["documentary", "Documentary"], ["crime", "Crime"],
  ["scifi", "Science fiction"], ["horror", "Horror"], ["family", "Family"], ["fantasy", "Fantasy"], ["adventure", "Adventure"], ["mystery", "Mystery"], ["history", "History"], ["war", "War"], ["western", "Western"], ["music", "Music"], ["reality", "Reality"], ["talk", "Talk shows"], ["news", "News"]];
export const ORDERS = { popular: "popularity_1month", new: "release_date", best: "popularity_alltime" };
export const NOTHING = { genres: [], any: false, series: null, from: null, to: null, language: null, rating: null, order: "popular", services: [], keyword: "" };
export const TABLE = `
!comedies, !sitcoms = g:comedy
comedy, funny, hilarious = g:comedy
!romcoms, !rom coms, !romantic comedies = g:comedy g:romance
romcom, rom com = g:comedy g:romance
!dramas = g:drama
drama, dramatic = g:drama
!action films, !action movies = g:action k:film
action = g:action
!thrillers = g:thriller
thriller, suspense, suspenseful, tense = g:thriller
!romances, !love stories = g:romance
romance, romantic = g:romance
!cartoons = g:animation
animation, animated, cartoon = g:animation
!anime = g:animation l:ja
!documentaries, !docs = g:documentary
documentary, docuseries = g:documentary
!true crime = g:documentary g:crime
crime, gangster, detective = g:crime
!whodunits, !mysteries = g:mystery
mystery, whodunit = g:mystery
!film noir = g:crime y:-1960
!sci fi, !science fiction = g:scifi
scifi, sf = g:scifi
horror, scary = g:horror
family, kids, childrens, children, for kids, for children = g:family
fantasy = g:fantasy
adventure, adventures = g:adventure
historical, history, period = g:history
war = g:war
!westerns = g:western
western = g:western
musical, musicals, music, concert = g:music
!reality tv, !reality shows = g:reality
reality = g:reality
!talk shows = g:talk
news = g:news
films, film, movies, movie = k:film
series, shows, show, tv shows, tv show, tv series, tv = k:series
!miniseries, !mini series = k:series
english = l:en
french = l:fr
spanish = l:es
german = l:de
italian = l:it
japanese = l:ja
korean = l:ko
!k dramas, !kdramas = l:ko g:drama k:series
indian, hindi, bollywood = l:hi
portuguese, brazilian = l:pt
danish = l:da
swedish = l:sv
norwegian = l:no
dutch = l:nl
polish = l:pl
turkish = l:tr
chinese = l:zh
arabic = l:ar
new, newest, latest, recent, just out = o:new
popular, trending, most watched = o:popular
best, greatest, top, top rated, highest rated = o:best r:80
good, great, well rated, highly rated = r:70
old, classic, classics = y:-1979
superhero, superheroes = w:superhero
zombie, zombies = w:zombie
vampire, vampires = w:vampire
spy, spies = w:spy
heist, heists = w:heist
christmas = w:christmas
space = w:space
dinosaur, dinosaurs = w:dinosaur
`;
const FILLER = new Set(["a", "an", "the", "some", "any", "in", "on", "from", "of", "to", "and", "or", "with", "that", "are", "is", "i", "me", "my", "we", "can", "watch", "find", "something", "things", "please", "made", "language", "ones", "era", "years"]);
const MEANINGS = new Map(TABLE.trim().split("\n").flatMap(l => { const [words, means] = l.split(" = "); return words.split(", ").map(w => [w.replace(/^!/, ""), { sure: w[0] === "!", parts: means.split(" ") }]); }));
export const plain = t => t.toLowerCase().normalize("NFD").replace(/\p{Mn}+/gu, "").replace(/['’]/g, "").replace(/[^\p{L}\p{Nd}]+/gu, " ").trim();
export const same = (a, b) => JSON.stringify({ ...NOTHING, ...a }) === JSON.stringify({ ...NOTHING, ...b });

/** { ask, left, sure, all }: what was understood, the words that were not, whether the words can hardly be a title, whether nothing was left. */
export function hear(text, services = []) {
  const words = plain(text).split(" ").filter(Boolean), named = services.map(s => [plain(s.name).split(" "), s.id]);
  let ask = { ...NOTHING }, sure = false, kind = false, nouns = 0, and = false; const left = [], to = (k, v) => { ask = { ...ask, [k]: v }; };
  const year = i => /^(19|20)\d\d$/.test(words[i] ?? "") ? +words[i] : null;
  for (let at = 0; at < words.length;) {
    const word = words[at];
    if (word === "about" && at + 1 < words.length) { let rest = words.slice(at + 1); while (rest.length && FILLER.has(rest[0])) rest = rest.slice(1); to("keyword", rest.join(" ")); sure ||= !!ask.keyword; break; }
    const decade = /^(19|20)?(\d)0s$/.exec(word);
    if (decade) { const ten = decade[2] * 10, start = (decade[1] ? decade[1] * 100 : ten < 30 ? 2000 : 1900) + ten; to("from", Math.min(ask.from ?? start, start)); to("to", Math.max(ask.to ?? 0, start + 9)); at++; continue; }
    if (["since", "after", "from"].includes(word) && year(at + 1)) {
      const until = ["to", "until", "till"].includes(words[at + 2]) ? year(at + 3) : null, first = year(at + 1) + (word === "after" ? 1 : 0);
      to("from", first); to("to", until ?? (word === "from" ? first : null)); at += until ? 4 : 2; continue;
    }
    if (["before", "until"].includes(word) && year(at + 1)) { to("to", year(at + 1) - (word === "before" ? 1 : 0)); at += 2; continue; }
    if (year(at)) { const until = words[at + 1] === "to" ? year(at + 2) : null; to("from", year(at)); to("to", until ?? year(at)); at += until ? 3 : 1; continue; }
    const service = named.filter(([n]) => n.every((x, i) => words[at + i] === x)).sort((a, b) => b[0].length - a[0].length)[0];
    if (service) { to("services", [...new Set([...ask.services, service[1]])]); at += service[0].length; continue; }
    if (word === "show" && words[at + 1] === "me") { at += 2; continue; }
    const long = [4, 3, 2, 1].find(n => at + n <= words.length && MEANINGS.has(words.slice(at, at + n).join(" ")));
    if (long) {
      const { sure: enough, parts } = MEANINGS.get(words.slice(at, at + long).join(" "));
      for (const part of parts) {
        const v = part.slice(2);
        if (part[0] === "g") to("genres", [...new Set([...ask.genres, v])]);
        else if (part[0] === "k") { to("series", ask.series !== null && ask.series !== (v === "series") ? null : v === "series"); kind ||= words[at + long - 1].endsWith("s"); }
        else if (part[0] === "l") to("language", v); else if (part[0] === "y") to("to", +v.slice(1)); else if (part[0] === "o") to("order", v);
        else if (part[0] === "r") to("rating", +v); else to("keyword", v);
      }
      if (enough) { sure = true; if (parts.some(p => p[0] === "g")) nouns++; }
      at += long; continue;
    }
    if (word === "or") to("any", true);
    if (word === "and") and = true;
    if (!FILLER.has(word)) left.push(word);
    at++;
  }
  if (and && nouns > 1) to("any", true);
  if (ask.genres.length < 2) to("any", false);
  return { ask, left, sure: sure || kind && !same(ask, { series: ask.series }), all: !left.length && !same(ask, {}) };
}
