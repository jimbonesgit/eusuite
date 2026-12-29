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
 *     translated as HTML, put back;
 *   - the document's HTML goes back to the app (eumailHost.done), which shows it in the mail's own view.
 * The mail goes nowhere else.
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
    if (typeof WebAssembly != "object") {
      throw new Error("this phone's web view cannot run the translator");
    }
    const [glue, code] = await Promise.all([load("bergamot-translator.js", "text"), load("worker.js", "text")]);
    const wasm = await load(job.wasm, "bytes");
    const models = [];
    const moved = [wasm];
    for (const m of job.models) {
      const files = {};
      for (const type of Object.keys(m.files)) {
        const buffer = await load(m.files[type].url, "bytes");
        files[type] = { buffer, name: m.files[type].name };
        moved.push(buffer);
      }
      models.push({ sourceLanguage: m.from, targetLanguage: m.to, files });
    }
    const address = URL.createObjectURL(new Blob([glue, "\n;\n", code], { type: "text/javascript" }));
    const w = new Worker(address);
    try {
      await new Promise((resolve, reject) => {
        w.onmessage = event => {
          if (event.data.type == "initialized") {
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

  function translate(text, html) {
    const w = worker;
    if (!w) {
      return Promise.reject(new Error("the translator is not running"));
    }
    return new Promise((resolve, reject) => {
      const id = next++;
      waiting.set(id, { resolve, reject });
      w.postMessage({ type: "translate", id, text, html });
    });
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
  const BATCH = 24, LETTERS = 2000;

  const SKIP = new Set(["SCRIPT", "STYLE", "CODE", "TEXTAREA", "NOSCRIPT", "TITLE", "HEAD"]);
  const ownWords = node => Array.from(node.childNodes).some(n => n.nodeType == 3 && n.nodeValue.trim().length > 1);
  const unseen = el => el.hasAttribute("hidden") || /(^|;)\s*display\s*:\s*none/i.test(el.getAttribute("style") || "");

  /** The pieces of a mail to translate (the desktop's rule; what the mail hides by its own markup is left). */
  function pieces(body) {
    const out = [];
    const walk = node => {
      for (const child of node.children) {
        if (SKIP.has(child.nodeName.toUpperCase()) || unseen(child)) {
          continue;
        }
        if (ownWords(child)) {
          out.push(child);
        } else {
          walk(child);
        }
      }
    };
    if (ownWords(body)) {
      out.push(body);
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
      const list = doc.body ? pieces(doc.body) : [];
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
      const touched = new Set();
      host.progress(job.id, 0, jobs.length);
      for (let k = 0, some; k < jobs.length; k += some.length) {
        let n = 1;
        for (let letters = jobs[k].text.length; k + n < jobs.length && n < BATCH; n++) {
          letters += jobs[k + n].text.length;
          if (letters > LETTERS) break;
        }
        some = jobs.slice(k, k + n);
        const out = await translateMany(some.map(j => j.text), true);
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
      }
      // plain-text pieces put back whole, their blank lines as they were
      for (const j of touched) {
        j.piece.innerHTML = j.parts.join("");
      }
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

  window.eumail = {
    run(job) { run(typeof job == "string" ? JSON.parse(job) : job); },
    /** Stop the job in hand; the translator stays for the next one. */
    cancel() { turn++; },
    /** Let the translator and its memory go. */
    stop() { turn++; stop(); },
    pieces, // for looking at from a test page
  };
  host.ready();
})();
