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
        asked.resolve(d.text);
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

  /** A plain-text mail's block: only words, line breaks and links inside (then its paragraphs go one by one). */
  function plainBlock(piece) {
    if (piece.nodeName.toUpperCase() != "PRE") {
      return false;
    }
    return Array.from(piece.children).every(c => {
      const n = c.nodeName.toUpperCase();
      return n == "BR" || (n == "A" && !c.querySelector("br"));
    });
  }

  const BLANK_LINE = /((?:[ \t]*<br\s*\/?>[ \t]*\r?\n?){2,}|\r?\n[ \t]*\r?\n\s*)/i;
  const LINE_BREAK = /\s*(?:<br\s*\/?>|\r?\n)\s*/gi;

  async function translatePiece(piece) {
    if (!plainBlock(piece)) {
      return translate(piece.innerHTML, true);
    }
    // a plain-text mail: paragraph by paragraph, the blank lines between them kept as they were
    const parts = piece.innerHTML.split(BLANK_LINE);
    for (let i = 0; i < parts.length; i += 2) {
      if (parts[i].replace(/<[^>]*>/g, "").trim().length < 2) {
        continue;
      }
      parts[i] = await translate(parts[i].replace(LINE_BREAK, " "), true);
    }
    return parts.join("");
  }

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
      let done = 0;
      let changed = 0;
      for (const piece of list) {
        const translated = await translatePiece(piece);
        if (mine != turn) {
          return;
        }
        if (typeof translated == "string" && translated.trim()) {
          piece.innerHTML = translated;
          changed++;
        }
        host.progress(job.id, ++done, list.length);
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
