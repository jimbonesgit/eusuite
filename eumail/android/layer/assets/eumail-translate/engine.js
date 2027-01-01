/* eumail: the translator's page on the phone (the hidden WebView of EumailTranslateEngine.kt).
 *
 * The app tells it one job at a time: eumail.run({ id, key, wasm, models: [{ from, to, files: { model: { url,
 * name }, vocab: … } }], mail }). Every url is of this page's own made-up address; the app answers them from the
 * language files it has already fetched, checked and unpacked, and `mail` from the mail on screen. Nothing here
 * can reach a network: the app answers every request itself, "not there" for any it does not know.
 *
 * What it does with a job:
 *   - the translator (Mozilla's Bergamot, bergamot-translator.js + the .wasm, driven by worker.js) is started
 *     for the job's languages, or kept if it is already theirs;
 *   - the mail's HTML is read into a document that is never shown (DOMParser: no script of the mail runs, no
 *     picture is loaded), cut into pieces as the desktop cuts it (EumailTranslate.sys.mjs `pieces`: every
 *     element holding words of its own, outermost first; a plain-text mail paragraph by paragraph), each piece
 *     translated as HTML, put back; the mail's own words first, what it quotes of earlier mails last;
 *   - what is translated so far goes to the app now and then (eumailHost.part), so reading starts at once;
 *   - the document's HTML goes back to the app (eumailHost.done), which shows it in the mail's own view.
 * The mail goes nowhere else.
 *
 * It also tells which language a text is in (eumail.tell), by the same program Firefox uses for a page: CLD2
 * (cld-worker.js and its .mem, Mozilla's build of it, whole and unchanged).
 */
"use strict";

(function () {
  const host = window.eumailHost;
  let worker = null; // the running translator
  let key = null;    // …and the languages it was started for
  let waiting = new Map();
  let next = 1;
  let turn = 0;      // a newer job (or a cancel) makes every older step stop

  async function load(url, kind) {
    const answer = await fetch(url, { credentials: "omit", cache: "no-store" });
    if (!answer.ok) {
      throw new Error("a part of the translator is missing (" + url.split("/").pop() + ")");
    }
    return kind == "text" ? answer.text() : answer.arrayBuffer();
  }

  function stop() {
    if (worker) {
      try { worker.terminate(); } catch (e) {}
    }
    worker = null;
    key = null;
    for (const w of waiting.values()) {
      w.reject(new Error("the translator was stopped"));
    }
    waiting = new Map();
  }

  /** The translator for this job's languages: the running one if it is theirs, else a new one. */
  async function ensure(job) {
    if (worker && key === job.key) {
      return;
    }
    stop();
    let at = performance.now();
    const took = what => { const now = performance.now(); host.step(job.id, what, Math.round(now - at)); at = now; };
    if (typeof WebAssembly != "object") {
      throw new Error("this phone's web view cannot run the translator");
    }
    const moved = [];
    const bytes = async url => { const b = await load(url, "bytes"); moved.push(b); return b; };
    const [sums, glue, code, wasm, models] = await Promise.all([
      load("gemm.js", "text"), load("bergamot-translator.js", "text"), load("worker.js", "text"), bytes(job.wasm),
      Promise.all(job.models.map(async m => {
        const files = {};
        await Promise.all(Object.keys(m.files).map(async type => {
          files[type] = { buffer: await bytes(m.files[type].url), name: m.files[type].name };
        }));
        return { sourceLanguage: m.from, targetLanguage: m.to, files };
      })),
    ]);
    took("the files are in the page, " + Math.round(moved.reduce((n, b) => n + b.byteLength, 0) / 1048576) + " MB");
    const address = URL.createObjectURL(new Blob([sums, "\n;\n", glue, "\n;\n", code], { type: "text/javascript" }));
    const w = new Worker(address);
    try {
      await new Promise((resolve, reject) => {
        w.onmessage = event => {
          if (event.data.type == "initialized") {
            took("the translator is ready (program " + event.data.program + " ms, languages " + event.data.languages + " ms, " + event.data.sums + ")");
            resolve();
          } else if (event.data.type == "failed") {
            reject(new Error(event.data.error || "the translator could not start"));
          }
        };
        w.onerror = event => reject(new Error((event && event.message) || "the translator could not start"));
        w.postMessage({ type: "initialize", wasm, models }, moved);
      });
    } catch (e) {
      try { w.terminate(); } catch (e2) {}
      throw e;
    } finally {
      URL.revokeObjectURL(address);
    }
    w.onmessage = event => {
      const d = event.data;
      const asked = waiting.get(d.id);
      if (!asked) {
        return;
      }
      waiting.delete(d.id);
      if (d.type == "translated") {
        asked.resolve(d.texts || d.text);
      } else {
        asked.reject(new Error(d.error || "a piece could not be translated"));
      }
    };
    w.onerror = event => {
      const error = new Error((event && event.message) || "the translator stopped");
      for (const asked of waiting.values()) {
        asked.reject(error);
      }
      waiting = new Map();
      if (worker === w) {
        worker = null;
        key = null;
      }
    };
    worker = w;
    key = job.key;
  }

  /** Many texts in one call: the worker hands them to Bergamot together, which batches them (far faster than one by one). */
  function translateMany(texts, html) {
    const w = worker;
    if (!w) {
      return Promise.reject(new Error("the translator is not running"));
    }
    return new Promise((resolve, reject) => {
      const id = next++;
      waiting.set(id, { resolve, reject });
      w.postMessage({ type: "translateMany", id, texts, html });
    });
  }

  /** What goes in one call: enough for Bergamot to batch, small enough that the line's figure moves (a call of 24 long
   *  paragraphs could be silent for longer than the app waits, 2 minutes, and was then given up as unanswered). */
  const BATCH = 24, LETTERS = 2000, FIRST = 600, SHORT = 700; // (the first call is a short one: its words are on screen at once; so are all of a mail that only came in, which may have to make room)
  const PART_MS = 1500;

  const SKIP = new Set(["SCRIPT", "STYLE", "CODE", "TEXTAREA", "NOSCRIPT", "TITLE", "HEAD"]);
  const ownWords = node => Array.from(node.childNodes).some(n => n.nodeType == 3 && n.nodeValue.trim().length > 1);
  const unseen = el => el.hasAttribute("hidden") || /(^|;)\s*display\s*:\s*none/i.test(el.getAttribute("style") || "");

  const BLOCK = new Set("ADDRESS ARTICLE ASIDE BLOCKQUOTE CENTER DD DIV DL DT FIELDSET FIGURE FOOTER FORM H1 H2 H3 H4 H5 H6 HEADER HR LI MAIN NAV OL P PRE SECTION TABLE UL".split(" "));
  const isBlock = n => n.nodeType == 1 && (BLOCK.has(n.nodeName.toUpperCase()) || !!n.querySelector("div,p,table,blockquote,ul,ol,pre"));

  /** An element with words of its own AND paragraphs inside (a short answer typed above the mail it quotes): its own
   *  words become pieces, in a span each, and the paragraphs are walked; else the answer waited for the whole quote. */
  function apart(node, out, walk) {
    let run = [];
    const close = () => {
      if (run.some(n => n.textContent.trim().length > 1)) {
        const span = node.ownerDocument.createElement("span");
        run[0].before(span);
        span.append(...run);
        out.push(span);
      }
      run = [];
    };
    const blank = n => n.nodeType == 8 || (n.nodeType == 3 && !n.nodeValue.trim());
    for (const n of Array.from(node.childNodes)) {
      if (n.nodeType == 1 && (SKIP.has(n.nodeName.toUpperCase()) || unseen(n))) {
        close();
      } else if (isBlock(n)) {
        close();
        ownWords(n) ? out.push(...split(n, walk)) : walk(n);
      } else if (n.nodeName == "BR" && run.filter(x => !blank(x)).at(-1)?.nodeName == "BR") {
        close(); // an empty line
      } else {
        run.push(n);
      }
    }
    close();
  }

  function split(node, walk) {
    const nodes = Array.from(node.childNodes);
    const lines = nodes.filter(n => n.nodeName == "BR").length > 1 && node.textContent.length > FIRST && !node.closest("pre"); // (a long one in lines alone)
    if (!lines && !nodes.some(isBlock)) return [node];
    const out = [];
    apart(node, out, n => { const had = []; walk(n, had); out.push(...had); });
    return out;
  }

  /** What is quoted of earlier mails is translated last. */
  const quoted = piece => !!piece.closest("blockquote, .gmail_quote, .moz-cite-prefix, .yahoo_quoted");

  /** The pieces of a mail to translate (the desktop's rule; what the mail hides by its own markup is left). */
  function pieces(body) {
    const out = [];
    const walk = (node, into = out) => {
      for (const child of node.children) {
        if (SKIP.has(child.nodeName.toUpperCase()) || unseen(child)) {
          continue;
        }
        if (ownWords(child)) {
          into.push(...split(child, walk));
        } else {
          walk(child, into);
        }
      }
    };
    if (ownWords(body)) {
      out.push(...split(body, walk));
    } else {
      walk(body);
    }
    return out;
  }

  /** A plain-text mail's block: only words, line breaks and links inside (then its paragraphs go one by one).
   *  Thunderbird for Android lays the text in a <div> inside the <pre>, not in the <pre> itself (2026-12-29). */
  function plainBlock(piece) {
    if (!piece.closest("pre")) {
      return false;
    }
    return Array.from(piece.children).every(c => {
      const n = c.nodeName.toUpperCase();
      return n == "BR" || (n == "A" && !c.querySelector("br"));
    });
  }

  const BLANK_LINE = /((?:[ \t]*<br\s*\/?>[ \t]*\r?\n?){2,}|\r?\n[ \t]*\r?\n\s*)/i;
  const LINE_BREAK = /\s*(?:<br\s*\/?>|\r?\n)\s*/gi;

  async function run(job) {
    const mine = ++turn;
    try {
      await ensure(job);
      if (mine != turn) {
        return;
      }
      const html = await load(job.mail, "text");
      const doc = new DOMParser().parseFromString(html, "text/html");
      const all = doc.body ? pieces(doc.body) : [];
      const list = all.filter(p => !quoted(p)).concat(all.filter(quoted));
      // every text to translate, in order: a piece's HTML, or each paragraph of a plain-text mail
      const jobs = []; // { piece, parts, at } — at = index into parts, or -1 for the whole piece
      for (const piece of list) {
        if (!plainBlock(piece)) {
          jobs.push({ piece, parts: null, at: -1, text: piece.innerHTML });
          continue;
        }
        const parts = piece.innerHTML.split(BLANK_LINE);
        for (let i = 0; i < parts.length; i += 2) {
          if (parts[i].replace(/<[^>]*>/g, "").trim().length < 2) {
            continue;
          }
          jobs.push({ piece, parts, at: i, text: parts[i].replace(LINE_BREAK, " ") });
        }
      }
      let changed = 0;
      let told = 0;
      const touched = new Set();
      // plain-text pieces put back whole, their blank lines as they were
      const putBack = () => {
        for (const j of touched) j.piece.innerHTML = j.parts.join("");
      };
      host.progress(job.id, 0, jobs.length);
      for (let k = 0, some; k < jobs.length; k += some.length) {
        let n = 1;
        for (let letters = jobs[k].text.length; k + n < jobs.length && n < BATCH; n++) {
          letters += jobs[k + n].text.length;
          if (letters > (k ? (job.short ? SHORT : LETTERS) : FIRST)) break;
          if (!k && quoted(jobs[k + n].piece) && !quoted(jobs[0].piece)) break; // its own words alone, then the quote
        }
        some = jobs.slice(k, k + n);
        const began = performance.now();
        const out = await translateMany(some.map(j => j.text), true);
        host.step(job.id, "translated " + some.reduce((n, j) => n + j.text.replace(/<[^>]*>/g, "").length, 0) + " letters in " + n + " piece(s), " + (k + n) + " of " + jobs.length, Math.round(performance.now() - began));
        if (mine != turn) {
          return;
        }
        some.forEach((j, n) => {
          const t = out[n];
          if (typeof t != "string" || !t.trim()) {
            return;
          }
          if (j.at < 0) {
            j.piece.innerHTML = t;
          } else {
            j.parts[j.at] = t;
            touched.add(j);
          }
          changed++;
        });
        host.progress(job.id, k + some.length, jobs.length);
        if (changed && k + some.length < jobs.length && Date.now() - told > PART_MS) {
          putBack();
          host.part(job.id, doc.documentElement.outerHTML);
          told = Date.now();
        }
      }
      putBack();
      if (!changed) {
        throw new Error("the mail has no words to translate");
      }
      host.done(job.id, doc.documentElement.outerHTML);
    } catch (e) {
      if (mine == turn) {
        host.failed(job.id, String((e && e.message) || e).slice(0, 300));
      }
    }
  }

  let teller = null; // the program that tells languages, started at the first question
  function startTeller() {
    teller = (async () => {
      const [code, memory] = await Promise.all([load("cld-worker.js", "text"), load("cld-worker.js.mem", "bytes")]);
      // it waits for its tables where its own loader would fetch them; they are handed over as the first message
      const hand = "var Module = { memoryInitializerRequest: { status: 200, response: null, addEventListener(name, go) {" +
        " self.onmessage = event => { this.response = event.data; go(); }; } } };\n";
      const address = URL.createObjectURL(new Blob([hand, code], { type: "text/javascript" }));
      const w = new Worker(address);
      await new Promise((resolve, reject) => {
        w.onmessage = event => { if (event.data == "ready") resolve(); };
        w.onerror = event => reject(new Error((event && event.message) || "the language teller could not start"));
        w.postMessage(memory, [memory]);
      });
      URL.revokeObjectURL(address);
      const asked = [];
      w.onmessage = event => asked.shift()(event.data);
      return text => new Promise(resolve => { asked.push(resolve); w.postMessage({ text, isHTML: false }); });
    })();
    teller.catch(() => { teller = null; });
    return teller;
  }

  /** Which language [text] is in, and whether that is sure: told to the app as eumailHost.told(id, tag, sure). */
  async function tell(id, text) {
    let language = "", sure = false;
    try {
      const answer = await (await (teller || startTeller()))(text);
      sure = !!answer.confident;
      language = answer.language == "un" ? "" : answer.language == "no" ? "nb" : answer.language;
    } catch (e) {}
    host.told(id, language, sure);
  }

  window.eumail = {
    tell,
    run(job) { run(typeof job == "string" ? JSON.parse(job) : job); },
    /** Stop the job in hand; the translator stays for the next one. */
    cancel() { turn++; },
    /** Let the translator and its memory go. */
    stop() { turn++; stop(); },
    pieces, // for looking at from a test page
  };
  host.ready();
})();
