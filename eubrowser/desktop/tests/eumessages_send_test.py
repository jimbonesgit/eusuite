#!/usr/bin/env python3
"""End-to-end test of eubrowser's "Send from eumessages", in a real (headless) Firefox.

Lays the layer onto a COPY of the installed engine (your eubrowser install
and profile are never touched), serves a STAND-IN messenger page on
127.0.0.1 built in the shape the layer looks for (side list with search,
open conversation with heading, footer box that handles typing itself as a
rich editor does, a Send button), and plays eumessages with a fake on the socket.

  1. switch ON: a message to a listed conversation goes; one to a
     conversation only search finds goes; one to a name the page does not
     know is refused; one to a name listed twice is refused; nothing is
     ever written into the wrong conversation;
  2. switch OFF: eumessages is never even asked.

This proves the plumbing and the rules. It does NOT prove the real page has
this shape — that can only be seen with a signed-in account.

    python3 eubrowser/desktop/tests/eumessages_send_test.py [--engine DIR] [--keep]
"""
import argparse, http.server, json, os, shutil, socket, subprocess, sys, tempfile, threading
from own_home import own_home, copy_engine, no_way_out

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")

PAGE = b"""<!doctype html><title>log:</title>
<div id="side"><div contenteditable="true" id="q"></div>
<div id="pane-side"></div></div>
<div id="main"><header><span title="Ann" id="head">Ann</span></header><div id="msgs">
<div data-id="false_A1"><div class="copyable-text" data-pre-plain-text="[10:30, 17/12/2026] Ann: "><span class="selectable-text">lunch?</span></div><div aria-label="Reactions"><img alt="\xf0\x9f\x91\x8d"></div></div>
<div data-id="true_A2" class="message-out"><div class="copyable-text" data-pre-plain-text="[10:31, 17/12/2026] Me: "><span class="selectable-text">sent from my phone</span></div><span data-icon="msg-dblcheck" aria-label="Read"></span></div>
<div data-id="true_A3" class="message-out"><div class="copyable-text" data-pre-plain-text="[10:32, 17/12/2026] Me: "><span class="selectable-text">on my way</span></div><span data-icon="msg-check"></span></div>
</div>
<footer><div contenteditable="true" id="box"></div><button aria-label="Senden" id="go"><span data-icon="wds-ic-send-filled"></span></button></footer></div>
<script>
const chats = ["Ann", "Bob Stone", "Twin", "Twin"], hidden = ["Cara \\u200eLee"];
const pane = document.getElementById("pane-side"), q = document.getElementById("q"), box = document.getElementById("box"), head = document.getElementById("head");
function list() {
  const f = q.textContent.trim().toLowerCase();
  pane.replaceChildren(...chats.concat(f ? hidden : []).filter(n => !f || n.replace("\\u200e", "").toLowerCase().includes(f)).map(n => {
    const row = document.createElement("div"); row.setAttribute("role", "listitem");
    const s = document.createElement("span"); s.title = n; s.textContent = n; row.append(s);
    if (n === "Bob Stone") { const b = document.createElement("span"); b.setAttribute("aria-label", "2 unread messages"); b.innerHTML = "<span>2</span>"; row.append(b); }
    row.addEventListener("click", () => { head.title = n; head.textContent = n; box.textContent = ""; });
    return row; }));
}
list();
new MutationObserver(list).observe(q, { childList: true, characterData: true, subtree: true });
// like a rich editor: it refuses the browser's own editing and writes what was typed itself
box.addEventListener("beforeinput", e => {
  e.preventDefault();
  if (e.inputType === "insertText") box.textContent += e.data;
  else if (e.inputType === "insertLineBreak") box.textContent += "\\n";
  else if (e.inputType.startsWith("delete")) box.textContent = "";
});
document.getElementById("go").addEventListener("click", () => {
  if (!box.textContent) return;
  document.title += "[" + head.title.replace("\\u200e", "") + "<" + box.textContent.replace(/\\n/g, "/") + "]"; box.textContent = "";
});
</script>"""

JOBS = [
    {"pkg": "com.whatsapp", "title": "Bob Stone", "phone": "", "text": "first line\nsecond"},
    {"pkg": "com.whatsapp", "title": "Nobody Here", "phone": "", "text": "must not go"},
    {"pkg": "com.whatsapp", "title": "Cara Lee", "phone": "", "text": "found by search"},
    {"pkg": "com.whatsapp", "title": "Twin", "phone": "", "text": "must not go either"},
    {"pkg": "com.whatsapp", "title": "Ann", "phone": "", "text": "back to Ann"},
    # reading (2026-12-18): the open chat as the page draws it; a chat still unread there is only counted
    {"read": True, "pkg": "com.whatsapp", "title": "Ann", "phone": "", "open": False},
    {"read": True, "pkg": "com.whatsapp", "title": "Bob Stone", "phone": "", "open": False},
]

class Page(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.end_headers(); self.wfile.write(PAGE)
    def log_message(self, *a): pass

def fake_eumessages(path, seen, stop_file):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    s = socket.socket(socket.AF_UNIX); s.bind(path); s.listen(8)
    todo = list(enumerate(JOBS, 1))
    def serve():
        while True:
            try: c, _ = s.accept()
            except OSError: return
            data = b""
            while not data.endswith(b"\n"):
                chunk = c.recv(4096)
                if not chunk: break
                data += chunk
            req = json.loads(data or b"{}"); seen.append(req)
            a = {}
            if req.get("op") == "next" and "com.whatsapp" in req.get("ready", []) and todo:
                n, job = todo.pop(0)
                a = dict(job, read=n) if job.get("read") else dict(job, send=n)
            if req.get("op") in ("done", "page") and req.get("n") == len(JOBS): open(stop_file, "w").close()
            try: c.sendall((json.dumps(a) + "\n").encode())
            except OSError: pass
            c.close()
    threading.Thread(target=serve, daemon=True).start()
    return s

def run(engine, work, on):
    seen = []
    runtime = os.path.join(work, "run-%s" % on); os.makedirs(runtime)
    result = os.path.join(work, "result-%s.json" % on)
    agent = fake_eumessages(os.path.join(runtime, "eumessages", "web.sock"), seen, result + ".stop")
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Page)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    profile = os.path.join(work, "profile-%s" % on); os.makedirs(profile)
    with open(os.path.join(profile, "user.js"), "w") as f:
        f.write('user_pref("eubrowser.eumessages.send", %s);\n' % ("true" if on else "false"))
        for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                     ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                     ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                     ("browser.newtabpage.activity-stream.asrouter.providers.onboarding", '""'),
                     ("browser.newtabpage.activity-stream.asrouter.providers.message-groups", '""'),
                     ("messaging-system.rsexperimentloader.enabled", "false"),
                     ("devtools.console.stdout.chrome", "true"), ("devtools.console.stdout.content", "true"),
                     ("app.update.disabledForTesting", "true"), ("browser.shell.checkDefaultBrowser", "false")] + no_way_out():
            f.write('user_pref("%s", %s);\n' % (k, v))
    env = dict(os.environ, XDG_RUNTIME_DIR=runtime, EUMESSAGES_SELFTEST=result, EUMESSAGES_SELFTEST_HOST="127.0.0.1",
               EUMESSAGES_SELFTEST_URL="http://127.0.0.1:%d/" % srv.server_address[1],
               EUMESSAGES_SELFTEST_WAIT="90000" if on else "14000", MOZ_HEADLESS="1")
    own_home(env, work)
    env.pop("EUBROWSER_LAUNCHER", None)
    p = subprocess.run([os.path.join(engine, "firefox"), "--headless", "--no-remote", "--profile", profile],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=240)
    agent.close(); srv.shutdown()
    if os.environ.get("EUMESSAGES_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "eumessages" in l.lower() or "Error" in l)[-6000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
    return json.load(open(result)), seen

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    a = ap.parse_args()
    # copies left by earlier runs (each ~350 MB, in memory where /tmp is): those over two hours old go
    for _old in __import__("glob").glob(os.path.join(tempfile.gettempdir(), "eumessages-send-test-*")):
        if __import__("time").time() - os.path.getmtime(_old) > 7200: __import__("shutil").rmtree(_old, ignore_errors=True)
    work = tempfile.mkdtemp(prefix="eumessages-send-test-")
    try:
        engine = os.path.join(work, "firefox")
        copy_engine(a.engine, engine)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        for name in ("eulock", "eumessages"):
            mod = os.path.join(engine, "eubrowser-" + name); os.makedirs(mod, exist_ok=True)
            for n in os.listdir(os.path.join(LAYER, name)): shutil.copy(os.path.join(LAYER, name, n), mod)
        shutil.copy(os.path.join(HERE, "EumessagesSelfTest.sys.mjs"), os.path.join(engine, "eubrowser-eumessages"))
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (eumessages_send_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EUMESSAGES_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-eumessages/EumessagesSelfTest.sys.mjs").start(r, getenv("EUMESSAGES_SELFTEST_URL"), Number(getenv("EUMESSAGES_SELFTEST_WAIT")));
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)

        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)

        print("switch ON:")
        r, seen = run(engine, work, True)
        if "error" in r: print(r["error"]); raise SystemExit(1)
        done = {q["n"]: q for q in seen if q.get("op") == "done"}
        print("    page:", r.get("title")); print("    answers:", [(n, d.get("ok"), d.get("why")) for n, d in sorted(done.items())])
        check(not r.get("selected"), "the messenger tab stayed in the background")
        check(r.get("title") == "log:[Bob Stone<first line/second][Cara Lee<found by search][Ann<back to Ann]",
              "exactly the three right messages went, each to its own conversation, in order")
        check(done.get(1, {}).get("ok") is True, "a listed conversation: sent")
        check(done.get(2, {}).get("ok") is False and done[2].get("why") == "no-chat", "an unknown name: refused")
        check(done.get(3, {}).get("ok") is True, "a conversation only search finds: sent")
        check(done.get(4, {}).get("ok") is False and done[4].get("why") == "two-chats", "a name listed twice: refused")
        check(done.get(5, {}).get("ok") is True, "back to the first conversation: sent")
        pages = {q["n"]: q for q in seen if q.get("op") == "page"}
        ann = (pages.get(6) or {}).get("reading") or {}
        msgs = ann.get("msgs") or []
        print("    read Ann:", [(m.get("id"), m.get("text"), m.get("ticks"), m.get("reacts")) for m in msgs])
        check(ann.get("opened") is True and [m.get("id") for m in msgs] == ["false_A1", "true_A2", "true_A3"], "the open chat is read: every message, in order")
        check(len(msgs) == 3 and msgs[0].get("pre") == "[10:30, 17/12/2026] Ann: " and msgs[0].get("reacts") == [{"e": "\U0001F44D", "n": 1}], "a message's time, sender and reaction are read")
        check(len(msgs) == 3 and msgs[1].get("out") is True and msgs[1].get("ticks") == "read" and msgs[2].get("ticks") == "sent", "the person's own messages and their ticks are read")
        bob = (pages.get(7) or {}).get("reading") or {}
        check(bob.get("opened") is False and bob.get("unread") == 2 and not bob.get("msgs"), "a chat still unread there is only counted, not opened (%s)" % bob)

        print("switch OFF:")
        r, seen = run(engine, work, False)
        check(r.get("title") == "log:", "nothing is sent")
        check(not seen, "eumessages is never even asked (%s)" % [q.get("op") for q in seen])
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
