// eumail: the translator's page (layer/assets/eumail-translate) in headless Chrome, its engine a stand-in
// (standin_translator.js) and the app's side played here. Everything is served on 127.0.0.1; every other name is refused.
//   scripts/eu-run --light --mem 3G eumail_page -- node eumail/android/tests/translate_page_test.js
const http = require("http"), fs = require("fs"), path = require("path"), os = require("os"), { spawn } = require("child_process");
const L = path.join(__dirname, "../layer/assets/eumail-translate/");
const paras = Array.from({ length: 6 }, (_, i) => `${i + 1}. Liebe Freunde, hier ist der Plan`);
const MAILS = [ // as MessageContainerView shows them: what the mail is, its HTML, how many pieces
  ["a plain-text mail, as Thunderbird for Android lays it: a <div> in a <pre>", `<pre class="k9mail"><div dir="auto">${paras.join("<br><br>")}</div></pre>`, 6],
  ["the same with its line ends kept", `<pre class="k9mail"><div dir="auto">${paras.join("\n\n")}</div></pre>`, 6],
  ["a plain-text answer: its quoted part is cut too", `<pre><div dir="auto">${paras[0]}\n\n${paras[1]}</div><blockquote><div dir="auto">${paras[2]}\n\n${paras[3]}</div></blockquote></pre>`, 4],
  ["an HTML mail: each paragraph", paras.map(p => `<p>${p}</p>`).join(""), 6],
];
const app = `<script>
const tell = (...a) => fetch("/tell", { method: "POST", body: JSON.stringify(a) });
window.onerror = m => tell("error", m);
window.eumailHost = { ready: () => tell("ready").then(() => go(0)), progress: (i, d, t) => tell("progress", i, d, t), done: (i, h) => tell("done", i, h).then(() => go(i + 1)), failed: (i, m) => tell("failed", i, m).then(() => go(i + 1)) };
const go = i => i < ${MAILS.length} ? eumail.run({ id: i, key: "k", wasm: "file/w", models: [{ from: "de", to: "en", files: { model: { url: "file/m", name: "m" }, vocab: { url: "file/v", name: "v" } } }], mail: "mail/" + i }) : tell("end");
</script>`;
const seen = MAILS.map(() => ({ progress: [], end: null })); let bad = 0, chrome;
const check = (what, ok, more) => { console.log((ok ? "  ok   " : "  FAIL ") + what + (ok ? "" : " " + JSON.stringify(more))); if (!ok) bad++; };
const home = fs.mkdtempSync(path.join(os.tmpdir(), "eumail-page-"));
const finish = why => {
  if (why) check(why, false);
  MAILS.forEach(([what, , n], i) => {
    const s = seen[i], p = s.progress;
    check(what + `: ${n} pieces, the figure starts at 0 and ends at ${n}`, p.length && p.every(x => x[1] == n) && p[0][0] == 0 && p[p.length - 1][0] == n, p);
    check("   translated, every paragraph", s.end && s.end[0] == "done" && (s.end[2].match(/EN-Liebe/g) || []).length == n && !/ Liebe/.test(s.end[2]), s.end);
  });
  console.log(bad ? bad + " FAILED" : "PASSED"); chrome.kill(); setTimeout(() => { fs.rmSync(home, { recursive: true, force: true }); process.exit(bad ? 1 : 0); }, 1500);
};
http.createServer((q, r) => {
  const send = (type, body) => { r.setHeader("content-type", type); r.end(body); };
  if (q.url == "/tell") { let b = ""; q.on("data", d => b += d); q.on("end", () => {
    const a = JSON.parse(b); r.end();
    if (a[0] == "progress") seen[a[1]].progress.push([a[2], a[3]]);
    else if (a[0] == "done" || a[0] == "failed") seen[a[1]].end = a;
    else if (a[0] == "error") check("no error on the page", false, a);
    else if (a[0] == "end") finish(); }); return; }
  if (q.url == "/engine.html") return send("text/html", fs.readFileSync(L + "engine.html", "utf8").replace("script-src 'self'", "script-src 'self' 'unsafe-inline'").replace("<script src", app + "<script src"));
  if (q.url == "/bergamot-translator.js") return send("text/javascript", fs.readFileSync(path.join(__dirname, "standin_translator.js"), "utf8").replace("1500", "50"));
  if (q.url == "/engine.js" || q.url == "/worker.js") return send("text/javascript", fs.readFileSync(L + q.url));
  if (q.url.startsWith("/file/")) return r.end(Buffer.alloc(70000));
  if (q.url.startsWith("/mail/")) return send("text/html; charset=utf-8", "<html><body>" + MAILS[+q.url.slice(6)][1] + "</body></html>");
  r.statusCode = 404; r.end();
}).listen(0, "127.0.0.1", function () {
  chrome = spawn("google-chrome", ["--headless=new", "--no-first-run", "--disable-background-networking", "--disable-component-update", "--disable-sync", "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1",
    "--user-data-dir=" + home, `http://127.0.0.1:${this.address().port}/engine.html`], { stdio: "ignore", env: { ...process.env, HOME: home } });
  setTimeout(() => finish("the page came to its end within a minute"), 60000).unref();
});
