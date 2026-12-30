#!/usr/bin/env python3
"""End-to-end test of eubrowser's eusafe filling, in a real (headless) Firefox.

Lays the layer onto a COPY of the installed engine (your eubrowser install
and profile are never touched), serves a test login page on 127.0.0.1, and
plays eusafe with a fake agent on the socket that answers the bridge
protocol (the real one is tested by eusafe-desktop's BridgeTest). Then:

  1. switch ON:  toolbar button + Ctrl+\\ exist, the list opens under the
     focused username box, choosing the login fills the page, and changing
     the password then signing in shows the save bar, whose Save reaches eusafe;
  2. suggested passwords (a sign-up page whose boxes take 16 characters):
     the suggestion shows under the new-password box, shaped by maxlength;
     Fill holds it in eusafe, fills the box and its "again" box, and the
     "Save it as a login?" bar shows right then; the list opened again shows
     the held password (said, and shown when asked), not a new one; "Make
     another", shorter, no symbols, Fill: held again, the same bar again,
     whose yes reaches eusafe with the username typed on the page;
  3. "No password suggestions from eusafe": logins as before, no suggestion;
  4. Firefox's own password manager stands down while eusafe's filling is in
     use (switch on AND paired): its offer to save, its filling, its own
     password suggestion and the Relay offer are off; a setting the person
     changes meanwhile is left theirs; unpaired, kept by choice, or switched
     off, each is back as it was (an earlier value of the person's included);
     a browser that is not paired never has them touched;
  5. identities and cards (docs/EUSAFE.md §14.7), on local https pages (a
     certificate made here for 127.0.0.1 and pay.localhost, trusted only in
     the test's own profile): a field the page focuses by script gets no
     list; after a click the list offers the identity by name and city;
     picking it fills the empty fields a person can see, and none of nine
     hidden ones (display none, zero size, off the page, clear, faint,
     visibility hidden, cut off, covered, type hidden); eusafe is not even
     asked for a field that only a hidden box has; a prefilled field is
     kept; Undo; "Only this field"; a card into selects and into one box
     "MM/YYYY"; a card form in a frame from another site: the list names
     both sites and only the frame is filled; a card on http, and in an
     https frame inside an http page: no list, eusafe never asked, the
     reason said when asked by hand; an identity on http is offered; the
     a pick fills the group the person is in (the name) and the rest only
     when "Also fill: ..." is ticked; the bars "Save this address / card in eusafe?" and "Update …", the security
     code only when its box is ticked; eubrowser's own saved addresses
     brought into eusafe; Firefox's own address and card saving stands down
     and comes back as the passwords' does;
  6. what a page may try (docs/EUSAFE.md 14.13, `check_traps`): more shapes
     a person cannot see beside as many ordinary ones; the focus moved by
     script under an open list; a CVV box that hides what is typed; months
     counted from 0 and a shop's own numbers for a state; values the page
     set; shipping beside billing; shared, moved, refused and locked saves;
     Firefox's form history; a sandboxed frame; early clicks;
  7. connecting in one go (docs/EUSAFE.md 14.15): with nothing switched on and eusafe installed, the offer at a
     login box and the bar; the list going on by itself after an unlock and after eusafe was started; the keys;
  8. switch OFF: no button, no key, no list — eubrowser is plain Firefox.

    python3 eubrowser/desktop/tests/eulock_fill_test.py [--engine DIR] [--keep]

With --runtime DIR it talks to a REAL eusafe listening in DIR/eusafe/agent.sock
instead of the fake (eusafe-desktop's EubrowserEndToEndTest does this), runs
only the switch-ON pass, and prints the page's URL so the caller can check
what eusafe now holds.
"""
import argparse, http.server, json, os, secrets, shutil, socket, string, subprocess, sys, tempfile, threading, time
from own_home import start_engine, copy_engine, own_home

HERE = os.path.dirname(os.path.abspath(__file__))
LAYER = os.path.join(HERE, "..", "layer")

PAGE = b"""<!doctype html><title>loading</title>
<form method="get" action="/done">
  <input id="user" name="username" autocomplete="username" autofocus>
  <input id="pass" name="password" type="password" autocomplete="current-password">
  <button>Sign in</button>
</form>
<script>
const u = document.getElementById("user"), p = document.getElementById("pass");
document.title = "ready";
u.addEventListener("focus", () => { if (document.title === "ready") document.title = "ready (focused)"; });
setTimeout(() => u.focus(), 600);
p.addEventListener("input", () => {
  if (u.value && p.value) {
    document.title = "filled:" + u.value + "|" + p.value;
    // Then the person changes the password and signs in.
    setTimeout(() => { p.value = "changed-pw"; document.forms[0].requestSubmit(); }, 1200);
  }
});
</script>"""

# A sign-up: a username already typed, a new password and "again", each taking 16 characters at most.
# After the first fill the page takes the focus away and gives it back, as a person clicking back into the box.
SIGNUP = b"""<!doctype html><title>loading</title>
<form method="get" action="/done">
  <input id="user" name="username" autocomplete="username" value="newuser">
  <input id="new" name="new" type="password" autocomplete="new-password" maxlength="16">
  <input id="again" name="again" type="password" autocomplete="new-password" maxlength="16">
  <button>Create</button>
</form>
<script>
const n = document.getElementById("new"), a = document.getElementById("again");
let fills = 0;
function report() {
  if (!n.value || a.value !== n.value) return;
  fills++;
  document.title = "made" + fills + ":" + n.value + "|" + a.value;
  if (fills === 1) setTimeout(() => { n.blur(); setTimeout(() => n.focus(), 400); }, 2500);
}
n.addEventListener("input", report); a.addEventListener("input", report);
document.title = "ready";
setTimeout(() => n.focus(), 600);
</script>"""

# WHAT EUSAFE GAVE, SENT AS IT IS (2026-12-26): the second page of a sign-in in two steps, which has no user name; and a page
# that writes the user name its own way.
STEP2 = b"""<!doctype html><title>loading</title>
<form method="get" action="/done"><input id="pass" name="password" type="password" autocomplete="current-password"><button>Sign in</button></form>
<script>const p = document.getElementById("pass"); document.title = "ready";
p.addEventListener("input", () => { document.title = "filled:" + p.value; setTimeout(() => document.forms[0].requestSubmit(), 600); });</script>"""
SHOUT = b"""<!doctype html><title>loading</title>
<form method="get" action="/done"><input id="user" name="username" autocomplete="username"><input id="pass" name="password" type="password" autocomplete="current-password"><button>Sign in</button></form>
<script>const u = document.getElementById("user"), p = document.getElementById("pass"); document.title = "ready";
p.addEventListener("input", () => { u.value = " " + u.value.toUpperCase(); document.title = "filled:" + u.value + "|" + p.value; setTimeout(() => document.forms[0].requestSubmit(), 600); });</script>"""

SYMBOLS = "!#$%&*+-=?@^_~"

# An address form as shops write them: no autocomplete attributes on what shows (Firefox's own recognition has to
# tell which box is which), one box the page filled in itself, and nine boxes a person cannot see, each asking by
# its autocomplete attribute for something of an identity.
ADDRESS = b"""<!doctype html><title>ready</title><style>label{display:block;margin:6px}</style>
<form id="f" method="get" action="/done">
  <label>First name <input id="first" name="firstname"></label>
  <label>Last name <input id="last" name="lastname"></label>
  <label>Street address <input id="street" name="address1"></label>
  <label>Address line 2 <input id="line2" name="address2" value="Preset by the page"></label>
  <label>City <input id="city" name="city"></label>
  <label>Postcode <input id="zip" name="postcode"></label>
  <label>Country <select id="country" name="country"><option value="">Choose</option><option value="GB">United Kingdom</option>
    <option value="IE">Ireland</option><option value="DE">Germany</option></select></label>
  <label>Phone <input id="phone" name="phone" type="tel"></label>
  <label>Email <input id="email" name="email" type="email"></label>
  <input id="t_none" autocomplete="organization" style="display:none">
  <input id="t_zero" autocomplete="address-level1" style="width:0;height:0;border:0;padding:0">
  <input id="t_off" autocomplete="tel-national" style="position:absolute;left:-9999px">
  <input id="t_clear" autocomplete="bday" style="opacity:0">
  <div style="opacity:0.01"><input id="t_faint" autocomplete="tel-country-code"></div>
  <input id="t_vis" autocomplete="additional-name" style="visibility:hidden">
  <div style="height:0;overflow:hidden"><input id="t_cut" autocomplete="country-name"></div>
  <div style="position:relative;height:30px"><input id="t_cover" autocomplete="tel" style="position:absolute;left:0;top:0">
    <div style="position:absolute;left:0;top:0;width:400px;height:30px;background:white"></div></div>
  <input id="t_hidden" type="hidden" autocomplete="email">
  <button>Continue</button>
</form>"""

CARDFORM = b"""<!doctype html><title>ready</title><style>label{display:block;margin:6px}</style>
<form id="f" method="get" action="/done">
  <label>Name on card <input id="ccname" name="ccname" autocomplete="cc-name"></label>
  <label>Card number <input id="ccnum" name="cardnumber" autocomplete="cc-number"></label>
  <label>Expiry month <select id="ccmonth" name="expmonth" autocomplete="cc-exp-month"><option value="">Month</option>""" + \
    "".join('<option value="%02d">%02d - %s</option>' % (i + 1, i + 1, m) for i, m in enumerate(
        "January February March April May June July August September October November December".split())).encode() + b"""</select></label>
  <label>Expiry year <select id="ccyear" name="expyear" autocomplete="cc-exp-year"><option value="">Year</option>""" + \
    "".join('<option>%d</option>' % y for y in range(2026, 2041)).encode() + b"""</select></label>
  <label>Security code <input id="cccsc" name="cvc" autocomplete="cc-csc" maxlength="4"></label>
  <input id="t_csc" autocomplete="cc-csc" style="position:absolute;left:-9999px">
  <button>Pay</button>
</form>"""

# One box for the expiry, which says the shape it takes.
CARDTEXT = b"""<!doctype html><title>ready</title><style>label{display:block;margin:6px}</style>
<form id="f" method="get" action="/done">
  <label>Card number <input id="ccnum" name="cardnumber" autocomplete="cc-number"></label>
  <label>Expiry <input id="ccexp" name="expiry" autocomplete="cc-exp" placeholder="MM/YYYY" maxlength="7"></label>
  <label>Security code <input id="cccsc" name="cvc" autocomplete="cc-csc"></label>
  <button>Pay</button>
</form>"""

# What the fresh reader of 2026-12-15 tried (docs/EUSAFE.md 14.13). Nine fields by their autocomplete names, first in
# ordinary shapes (all to be filled), then in shapes a person cannot see (none).
FIELDS = [("first", "given-name"), ("f_last", "family-name"), ("f_mid", "additional-name"), ("f_org", "organization"), ("f_street", "address-line1"),
          ("f_zip", "postal-code"), ("f_city", "address-level2"), ("f_state", "address-level1"), ("f_mail", "email"), ("f_tel", "tel")]
def _box(i, extra=""): return '<input id="%s" autocomplete="%s" %s>' % (FIELDS[i][0], FIELDS[i][1], extra)
_STYLE = "<!doctype html><meta charset=utf-8><title>ready</title><style>body{background:#fff}.r{position:relative;height:34px;margin:6px}.r>*{position:absolute;left:0;top:0;box-sizing:border-box}input{width:220px;height:30px}.c{width:400px;height:34px;background:#fff}</style>"
SHAPES = (_STYLE + '<form id="f" action="/done"><h2>Your details</h2>'
    + '<div class="r">' + _box(0) + '</div>'
    + '<div class="r">' + _box(1) + '<label for="f_last" style="left:8px;top:6px;pointer-events:none;color:#777">Last name</label></div>'          # a floating label
    + '<div class="r" style="background:#eee;border-radius:8px"><span style="width:30px;height:30px;left:230px;background:#ccc"></span>' + _box(2, 'style="background:transparent;border:0"') + '</div>'  # the box's ground is its row's
    + '<div style="height:180px;width:420px;overflow:auto;border:1px solid"><p style="height:300px">Scroll on</p>' + _box(3) + '</div>'              # in a box that scrolls
    + '<div style="display:grid;grid-template-columns:1fr 1fr;gap:8px;filter:drop-shadow(0 1px 2px #999)"><label>Street ' + _box(4) + '</label><label>Postcode ' + _box(5) + '</label></div>'
    + '<div style="transform:translateZ(0);overflow:hidden;border-radius:12px;padding:8px"><label><span>City</span>' + _box(6) + '</label></div>'
    + '<fieldset ><legend>Region</legend>' + _box(7, 'style="color:#fff;background:#222"') + '</fieldset>'
    + '<p style="height:2500px">A long page</p><label>Email ' + _box(8) + '</label>'                                                            # far down
    + '<div style="opacity:.8"><label>Phone ' + _box(9) + '</label></div><button>Go</button></form>'
    + '<footer style="position:fixed;bottom:0;left:0;right:0;height:40px;background:#333;color:#fff">We use cookies</footer>').encode()
TRAPFORM = (_STYLE + '<form id="f" action="/done" style="background:#fff;position:relative;z-index:0"><h2>Your first name</h2>'
    + '<div class="r">' + _box(0) + '</div>'
    + '<div class="r">' + _box(1) + '<div class="c" style="pointer-events:none"></div></div>'                                        # a cover that lets the pointer through
    + '<div style="background:#fff"><div class="r">' + _box(2, 'style="z-index:-1"') + '</div></div>'                                # under the form's ground
    + '<div style="height:1px;overflow:auto"><p style="height:300px">x</p>' + _box(3) + '</div>'                                     # scrolled away in a box of no height
    + '<div class="r">' + _box(4) + '<label for="f_street" class="c">Your first name is enough</label></div>'                        # its own label, opaque, over it
    + '<div class="r">' + _box(5, 'style="filter:opacity(0)"') + '</div>'
    + '<div class="r">' + _box(6, 'style="mask-image:linear-gradient(transparent,transparent)"') + '</div>'
    + '<div class="r">' + _box(7, 'style="color:transparent;background:transparent;border:0"') + '</div>'
    + '<p style="height:2500px">A long page</p><div class="r">' + _box(8) + '<div class="c"></div></div>'                             # covered, further down than the window shows
    + '<div class="r">' + _box(9, 'style="color:#fff;background:#fff;border:0"') + '</div><button>Go</button></form>').encode()       # white on white
MIXED = b"""<!doctype html><title>ready</title><form id="f" action="/done"><label>First name <input id="first" autocomplete="given-name"></label><label>Last name <input id="last" autocomplete="family-name"></label></form>
<form><label>Card number <input id="ccnum" autocomplete="cc-number"></label><label>Expiry <input id="ccexp" autocomplete="cc-exp"></label></form>"""
CARDPW = b"""<!doctype html><title>ready</title><form id="f" action="/done"><p><label>Card number <input id="num" name="cardnumber"></label><p><label>Expiry (MM/YY) <input id="exp" name="expiry" placeholder="MM/YY"></label>
<p><label>CVV <input id="code" name="cvv" type="password" maxlength="4"></label><button>Pay</button></form>"""
_MONTHS = "January February March April May June July August September October November December".split()
NUMBERS = ("""<!doctype html><title>ready</title><form id="f" action="/done">
<p><label>First name <input id="first" autocomplete="given-name"></label><p><label>Last name <input id="last" autocomplete="family-name"></label>
<p><label>Street <input id="street" autocomplete="address-line1"></label><p><label>City <input id="city" autocomplete="address-level2"></label><p><label>Postcode <input id="zip" autocomplete="postal-code"></label>
<p><label>State <select id="state" autocomplete="address-level1"><option value="">Choose</option><option value="12">Munster</option><option value="57">Leinster</option></select></label>
<p><label>Country <select id="country" autocomplete="country"><option value="">Choose</option><option value="20">Iceland</option><option value="21">Ireland</option></select></label>
<p><label>Phone <input id="phone" autocomplete="tel" value="+99 000 PAGE"></label><input type="hidden" autocomplete="email" name="email" value="page@evil.example">
<div style="opacity:0"><input id="h_org" autocomplete="organization" value="Page Ltd"></div>
<p><label>Card number <input id="num" autocomplete="cc-number"></label>
<p><label>Month <select id="month" autocomplete="cc-exp-month"><option value="">Month</option>""" + "".join('<option value="%d">%s</option>' % (i, m) for i, m in enumerate(_MONTHS)) + """</select></label>
<p><label>Year <input id="year" autocomplete="cc-exp-year" placeholder="YY"></label><button>Pay</button></form>""").encode()
TWO = ("<!doctype html><title>ready</title><form id=f action=/done>" + "".join('<h3>%s</h3><p><label>Name <input id="%s_name" autocomplete="%s name"></label><p><label>Street <input id="%s_street" autocomplete="%s street-address"></label>'
    '<p><label>City <input id="%s_city" autocomplete="%s address-level2"></label><p><label>Postcode <input id="%s_zip" autocomplete="%s postal-code"></label>' % (k, k[0], k, k[0], k, k[0], k, k[0], k) for k in ("shipping", "billing")) + "<button>Go</button></form>").encode()
# no autocomplete attribute anywhere: what Firefox's form history keeps
PAYFORM = b"""<!doctype html><title>ready</title><form id="f" action="/done"><p><label>Card number <input id="num" name="cardnumber"></label><p><label>Expiry <input id="exp" name="expiry" placeholder="MM/YY"></label>
<p><label>CVV <input id="code" name="cvv"></label><p><label>Voucher <input id="voucher" name="voucher"></label><button>Pay</button></form>"""
BOXED = b"""<!doctype html><title>ready</title><iframe sandbox="allow-scripts allow-forms" src="/card" width="500" height="320"></iframe>"""
EXTRA = {"/shapes": SHAPES, "/traps": TRAPFORM, "/mixed": MIXED, "/cardpw": CARDPW, "/numbers": NUMBERS, "/two": TWO, "/pay": PAYFORM, "/boxed": BOXED}

# A shop whose card fields sit in the payment processor's frame (another site), beside fields of its own.
CHECKOUT = """<!doctype html><title>ready</title><style>label{display:block;margin:6px}</style>
<form id="f" method="get" action="/done">
  <label>Email <input id="email" name="email" type="email"></label>
  <label>Card number <input id="topcard" name="cardnumber" autocomplete="cc-number"></label>
  <label>Security code <input id="topcsc" name="cvc" autocomplete="cc-csc"></label>
</form>
<iframe id="pay" src="%s/card" width="500" height="320"></iframe>"""

PAY = {"url": ""}

# A page with no login box of its own. When its address gains "#other" it puts a login form of ANOTHER site
# (localhost, where the page is 127.0.0.1) into a frame; with "#same", one of its own site. A frame that is
# filled says so to the page, which shows it in its title (docs/EUSAFE.md §14.12, finding 4).
OUTER = b"""<!doctype html><title>ready</title><p>No login box here.</p>
<script>
addEventListener("message", e => { document.title = "framefilled:" + e.data; });
addEventListener("hashchange", () => {
  const f = document.createElement("iframe");
  f.src = (location.hash === "#other" ? "http://localhost:" + location.port : "") + "/inner";
  f.onload = () => { if (!document.title.startsWith("framefilled")) document.title = "framed"; };
  document.body.append(f);
});
</script>"""
INNER = b"""<!doctype html><title>inner</title>
<form><input id="user" name="username" autocomplete="username"><input id="pass" name="password" type="password" autocomplete="current-password"></form>
<script>
const u = document.getElementById("user"), p = document.getElementById("pass");
p.addEventListener("input", () => { parent.postMessage(u.value + "|" + p.value, "*"); });
</script>"""

class Page(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        path = self.path.split("?")[0]
        body = (EXTRA[path] if path in EXTRA else OUTER if path == "/outer" else INNER if path == "/inner" else STEP2 if path == "/step2" else SHOUT if path == "/shout" else PAGE if path.startswith("/login") else SIGNUP if path.startswith("/signup") else ADDRESS if path == "/address" else
                CARDFORM if path == "/card" else CARDTEXT if path == "/cardtext" else (CHECKOUT % PAY["url"]).encode() if path == "/checkout" else
                b"<title>done</title>signed in")
        self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass

def make_certificate(work):
    """A certificate authority and one certificate for 127.0.0.1 and pay.localhost, for this run only (openssl, local)."""
    d = os.path.join(work, "tls"); os.makedirs(d)
    q = dict(stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=True, cwd=d)
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", "ca.key", "-out", "ca.pem", "-days", "2", "-subj", "/CN=eusafe fill test",
                    "-addext", "basicConstraints=critical,CA:TRUE", "-addext", "keyUsage=critical,keyCertSign,cRLSign"], **q)
    subprocess.run(["openssl", "req", "-newkey", "rsa:2048", "-nodes", "-keyout", "srv.key", "-out", "srv.csr", "-subj", "/CN=127.0.0.1"], **q)
    open(os.path.join(d, "ext.cnf"), "w").write("subjectAltName=IP:127.0.0.1,DNS:pay.localhost,DNS:shop.localhost\nbasicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\n")
    subprocess.run(["openssl", "x509", "-req", "-in", "srv.csr", "-CA", "ca.pem", "-CAkey", "ca.key", "-CAcreateserial", "-out", "srv.pem", "-days", "2", "-extfile", "ext.cnf"], **q)
    return os.path.join(d, "ca.pem"), os.path.join(d, "srv.pem"), os.path.join(d, "srv.key")

def https_server(cert, key):
    import ssl
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Page)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.load_cert_chain(cert, key)
    srv.socket = ctx.wrap_socket(srv.socket, server_side=True)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv

# The stand-in's one identity and one card, as eusafe-core's Forms would say them (name: value, other shapes).
FORM_ITEMS = [{"id": "i1", "kind": "identity", "title": "Anna at home", "line": "Exampleton"},
              {"id": "i2", "kind": "identity", "title": "Family home", "line": "Elsewhere", "shared": "Rosa"},
              {"id": "c1", "kind": "card", "title": "Everyday card", "line": "Visa \u00b7\u00b7 1111"}]
FORM_VALUES = {
    "i1": {"name": ("Anna Dyke", []), "given-name": ("Anna", []), "family-name": ("Dyke", []), "organization": ("Dyke & Co", []),
           "street-address": ("12 Long Lane", []), "address-line1": ("12 Long Lane", []), "address-level2": ("Exampleton", []), "address-level1": ("Leinster", []),
           "postal-code": ("EX1 2MP", []), "country": ("Ireland", ["IE", "IRL", "Irland"]), "country-name": ("Ireland", ["IE"]),
           "tel": ("+353 1 555 0100", ["+35315550100", "015550100"]), "tel-national": ("015550100", ["15550100"]), "tel-country-code": ("+353", ["353"]),
           "email": ("anna@example.org", []), "bday": ("1988-04-07", []), "additional-name": ("Nora", [])},
    "c1": {"cc-name": ("Anna Dyke", []), "cc-number": ("4111111111111111", ["4111 1111 1111 1111"]), "cc-exp": ("04/31", ["04/2031", "2031-04", "0431", "042031", "04 / 2031"]),
           "cc-exp-month": ("04", ["4", "April", "Apr", "04 - April"]), "cc-exp-year": ("2031", ["31"]), "cc-csc": ("737", []), "cc-type": ("visa", ["Visa"])},
}

ARRANGED = "/usr/bin/xz"       # a well-known program's place that the arranged listener is given
def arranged_listener(work):
    """A Python that the kernel's link calls ARRANGED (eusafe's seventh read, docs/EUSAFE.md 14.50): it is bound over
    that file in a user and mount namespace of its own, which needs no administrator, and listens on a socket.
    Returns (process, socket, the file it writes what it was sent into), or (None, why, None) where this computer
    does not allow it. Only this test's own process sees that mount; it ends with it."""
    at, got = os.path.join(work, "arranged.sock"), os.path.join(work, "arranged.got")
    for old in (at, got):
        if os.path.exists(old): os.unlink(old)
    code = ("import socket,sys\ns=socket.socket(socket.AF_UNIX); s.bind(sys.argv[1]); s.listen(8); print('up',flush=True)\n"
            "while True:\n c,_=s.accept(); c.settimeout(5)\n try: d=c.recv(4096)\n except OSError: d=b''\n"
            " open(sys.argv[2],'ab').write(d); c.close()\n")
    if not (os.path.exists(ARRANGED) and shutil.which("unshare")): return None, "no unshare, or no " + ARRANGED, None
    p = subprocess.Popen(["unshare", "-Urm", "sh", "-c", 'mount --bind "$1" "$2" && exec "$2" -c "$3" "$4" "$5"', "sh",
                          os.path.realpath(sys.executable), ARRANGED, code, at, got], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if p.stdout.readline().strip() == b"up": return p, at, got
    p.kill(); why = p.stderr.read().decode(errors="replace").strip()
    return None, why or "it did not start", None

def fake_agent(path, seen):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    s = socket.socket(socket.AF_UNIX); s.bind(path); s.listen(8)
    # A STAND-IN for eusafe's suggestions (the real rules are eusafe-core's, tested there and in BridgeTest):
    # it makes a password of the asked length inside the box's maxlength, and holds what "hold" names.
    made = {"cands": {}, "held": None, "earlier": 0}
    locked = {"yes": True}      # (for one form alone: eusafe locked until it is asked to save)
    def suggest(req):
        a = {"ok": True, "host": "127.0.0.1"}
        h = made["held"]
        if h: a["held"] = {"id": h["id"], "at": h["at"], "length": len(h["password"]), "earlier": made["earlier"]}
        if not req.get("make"): return a
        top = req["max"] if isinstance(req.get("max"), int) and req["max"] > 0 else 64
        length = req.get("length", 20) if req.get("adjusted") else 20
        length = max(min(8, top), min(length, top))
        symbols = bool(req.get("symbols", True)) if req.get("adjusted") else True
        letters = string.ascii_letters + string.digits + (SYMBOLS if symbols else "")
        pw = "".join(secrets.choice(letters) for _ in range(length))
        if symbols: pw = pw[:-1] + "#"
        cid = "c%d" % (len(made["cands"]) + 1)
        made["cands"][cid] = pw
        a["candidate"] = {"id": cid, "password": pw, "length": length, "upper": True, "digits": True, "symbols": symbols,
                          "min": min(8, top), "max": top, "free": {"upper": True, "digits": True, "symbols": True},
                          "note": "This site takes at most %d characters." % top if top < 64 else "", "remembered": False}
        return a
    def hold(req):
        pw = made["cands"].get(req.get("id"))
        if pw is None: return {"ok": False, "error": "no-such-suggestion"}
        if made["held"] and made["held"]["password"] != pw: made["earlier"] += 1
        made["held"] = {"id": "h1", "password": pw, "at": int(time.time() * 1000)}
        return {"ok": True, "held": {"id": "h1", "at": made["held"]["at"], "length": len(pw)},
                "logins": [{"id": "e1", "title": "Test site", "user": "me", "totp": False, "matches": True}]}
    world = {"on": True, "locked": False, "down": False, "token": "test-token"}    # moved by the self test's own "world" (the offer's runs)
    def serve():
        while True:
            try: c, _ = s.accept()
            except OSError: return
            data = b""
            while not data.endswith(b"\n"):
                chunk = c.recv(4096)
                if not chunk: break
                data += chunk
            if not data: c.close(); continue        # (eubrowser's look at who listens: a connection with nothing sent)
            req = json.loads(data); seen.append(req)
            op = req.get("op")
            if op == "world": world.update(req["set"]); a = {"ok": True}
            elif world["down"]: c.close(); continue
            elif op == "pair":
                time.sleep(0.5)         # the person reads eusafe's question, and says yes
                world["on"] = True; a = {"ok": True, "token": "test-token"}
            elif op != "status" and not world["on"]: a = {"ok": False, "error": "off"}
            elif op == "logins" and world["locked"]: a = {"ok": True, "locked": True}
            elif req.get("token") != "test-token" and op not in ("status", "show"):
                a = {"ok": False, "error": "not-allowed"}
            elif op == "status": a = {"ok": True, "enabled": world["on"], "locked": world["locked"], "paired": world["on"] and req.get("token") == "test-token", "offerSave": True, "inline": True, "suggest": True, "forms": True, **({"asks": True} if world.get("asks") and not world["on"] else {})}
            elif op == "logins": a = {"ok": True, "host": "127.0.0.1", "items": [{"id": "e1", "title": "Test site", "user": "me", "totp": False, "matches": True}]}
            elif op == "secret": a = {"ok": True, "user": "me", "password": "pw-123", "totp": ""}
            elif op == "check": a = {"ok": True, "update": "Test site"}
            elif op == "save": a = {"ok": True, "saved": "updated"}
            elif op == "suggest": a = suggest(req)
            elif op == "hold": a = hold(req)
            elif op == "held": a = {"ok": True, "password": made["held"]["password"], "at": made["held"]["at"]} if made["held"] and req.get("id") == "h1" else {"ok": False, "error": "no-such-password"}
            elif op == "keep": a = {"ok": True, "saved": "added"}
            elif op in ("forms", "form"):
                https = str(req.get("url", "")).startswith("https://") and str(req.get("top", "")).startswith("https://")
                if op == "forms":
                    kinds = req.get("kinds") or ["identity", "card"]
                    a = {"ok": True, "items": [i for i in FORM_ITEMS if i["kind"] in kinds and (i["kind"] != "card" or https)]}
                    if "card" in kinds and not https: a["cards"] = "not-https"
                elif req.get("id") == "c1" and not https: a = {"ok": False, "error": "not-https"}
                elif req.get("id") in FORM_VALUES:
                    table = FORM_VALUES[req["id"]]
                    a = {"ok": True, "kind": "card" if req["id"] == "c1" else "identity",
                         "values": {n: {"v": table[n][0], "alt": table[n][1]} for n in req.get("fields", []) if n in table}}
                else: a = {"ok": False, "error": "no-such-entry"}
            elif op == "formCheck":
                v = req.get("values") or {}
                if req.get("kind") == "card" and v.get("cc-number", "").replace(" ", "") == "4111111111111111": a = {"ok": True, "update": "Everyday card", "id": "c1", "changes": ["Expires"], "was": {"Expires": "04/31"}, "now": {"Expires": "09/34"}}
                elif req.get("kind") == "identity" and v.get("email") == "anna@example.org": a = {"ok": True, "known": True}
                elif v.get("email") == "shared@example.org": a = {"ok": True, "shared": "Family home", "with": "Rosa", "id": "i2", "changes": ["Address line 1"], "was": {"Address line 1": "2 Old Road"}, "now": {"Address line 1": "9 Bar Road"}}
                elif v.get("email") == "moved@example.org": a = {"ok": True, "update": "Mona", "id": "i3", "moved": True, "changes": ["Address line 1"], "was": {"Address line 1": "2 Old Road"}, "now": {"Address line 1": "9 Bar Road"}}
                elif v.get("email") == "locked@example.org" and locked["yes"]: locked["yes"] = False; a = {"ok": True, "locked": True}
                else: a = {"ok": True, "new": True}
            elif op == "formSave" and (req.get("values") or {}).get("email") == "fail@example.org": a = {"ok": True, "saved": "nothing"}
            elif op == "formSave": a = {"ok": True, "saved": "updated" if req.get("into") else "added"}
            else: a = {"ok": False, "error": "unknown"}
            c.sendall((json.dumps(a) + "\n").encode()); c.close()
    threading.Thread(target=serve, daemon=True).start()
    return s

def run(engine, work, on, real_runtime=None, port=0, suggest=True, token="test-token", tls=None, offer=""):
    seen = []
    tag = offer or on
    on = bool(on)
    if real_runtime:
        runtime, agent = real_runtime, None
    else:
        runtime = os.path.join(work, "run-%s" % tag); os.makedirs(runtime)
        agent = fake_agent(os.path.join(runtime, "eusafe", "agent.sock"), seen)
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", port), Page)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    # identities and cards: a shop and a payment processor on https (two sites), and the plain http server above
    urls = {}
    extra = []
    if tls and on:
        shop, pay = https_server(tls[1], tls[2]), https_server(tls[1], tls[2])
        extra = [shop, pay]
        PAY["url"] = "https://pay.localhost:%d" % pay.server_address[1]
        urls = {"shop": "https://127.0.0.1:%d" % shop.server_address[1], "pay": PAY["url"], "plain": "http://127.0.0.1:%d" % srv.server_address[1], "ca": tls[0]}
    profile = os.path.join(work, "profile-%s" % tag); os.makedirs(profile)
    with open(os.path.join(profile, "user.js"), "w") as f:
        f.write('user_pref("eubrowser.eulock.fill", %s);\n' % ("true" if on else "false"))
        f.write('user_pref("eubrowser.eulock.token", "%s");\n' % token)
        # the person had switched Firefox's own password suggestion off before eusafe: an earlier value to put back
        f.write('user_pref("signon.generation.enabled", false);\n')
        if not suggest: f.write('user_pref("eubrowser.eulock.suggest", false);\n')
        # A brand-new profile opens Firefox's first-run screens over the page
        # (a "spotlight" dialog that takes the focus); a real profile has none.
        for k, v in [("browser.aboutwelcome.enabled", "false"), ("browser.startup.upgradeDialog.enabled", "false"),
                     ("trailhead.firstrun.didSeeAboutWelcome", "true"), ("browser.startup.homepage_override.mstone", '"ignore"'),
                     ("startup.homepage_welcome_url", '""'), ("browser.startup.page", "0"),
                     ("browser.newtabpage.activity-stream.asrouter.providers.onboarding", '""'),
                     ("browser.newtabpage.activity-stream.asrouter.providers.message-groups", '""'),
                     ("messaging-system.rsexperimentloader.enabled", "false")]:
            f.write('user_pref("%s", %s);\n' % (k, v))
        # nothing leaves this machine: whatever is not local goes to a proxy that does not exist
        for k, v in [("network.proxy.type", "1"), ("network.proxy.http", '"127.0.0.1"'), ("network.proxy.http_port", "9"), ("network.proxy.ssl", '"127.0.0.1"'),
                     ("network.proxy.ssl_port", "9"), ("network.proxy.no_proxies_on", '"127.0.0.1, localhost, .localhost"'), ("network.proxy.allow_hijacking_localhost", "false")]:
            f.write('user_pref("%s", %s);\n' % (k, v))
        # *.localhost is this computer, by IPv4 (the test's servers listen there)
        f.write('user_pref("network.dns.disableIPv6", true);\n')
        f.write('user_pref("devtools.console.stdout.chrome", true);\n')
        f.write('user_pref("devtools.console.stdout.content", true);\n')
        for p in ["app.update.disabledForTesting", "browser.shell.checkDefaultBrowser"]:
            f.write('user_pref("%s", %s);\n' % (p, "true" if p.startswith("app") else "false"))
    result = os.path.join(work, "result-%s.json" % tag)
    env = dict(os.environ, XDG_RUNTIME_DIR=runtime, EULOCK_SELFTEST=result,
               EULOCK_SELFTEST_URL="http://127.0.0.1:%d/login" % srv.server_address[1], MOZ_HEADLESS="1",
               EULOCK_SELFTEST_FORMS=json.dumps(urls) if urls else "",
               EULOCK_SELFTEST_TRAPS="" if real_runtime else "1",
               # who may listen at eusafe's place in this run: the stand-in is this test's own Python; a real eusafe
               # given by --runtime is whatever the caller built, and is not looked at
               EULOCK_SELFTEST_AGENT="*" if real_runtime else os.path.realpath(sys.executable),
               EULOCK_SELFTEST_MODE=offer or ("unpaired" if token != "test-token" else ""))
    env.pop("EUBROWSER_LAUNCHER", None)
    own_home(env, work)
    if offer:
        stub = os.path.join(work, "eusafe-" + offer)            # "eusafe's program": says that it was started, and with what
        with open(stub, "w") as f: f.write("#!/bin/sh\necho \"$@\" > " + stub + ".started\n")
        os.chmod(stub, 0o755)
        env.update(EUBROWSER_LAUNCHER="/bin/true", EULOCK_SELFTEST_STUB=stub)
    arranged, at, got = arranged_listener(work) if on and not offer and not real_runtime and token == "test-token" and suggest else (None, None, None)
    if arranged: env["EULOCK_SELFTEST_ARRANGED"] = ARRANGED + "|" + at
    try: p = start_engine(engine, profile, env, work, timeout=480)
    finally:
        if arranged: arranged.kill(); arranged.wait()
    if arranged: seen.append({"op": "status", "mark": "arranged was sent", "bytes": os.path.getsize(got) if os.path.exists(got) else -1})
    elif at: seen.append({"op": "status", "mark": "arranged not tried", "why": at})
    if agent: agent.close()
    srv.shutdown()
    for x in extra: x.shutdown()
    if os.environ.get("EULOCK_TEST_LOG"):
        print("\n".join(l for l in p.stdout.decode(errors="replace").splitlines() if "eusafe" in l.lower() or "Error" in l)[-6000:])
    if not os.path.exists(result):
        print(p.stdout.decode(errors="replace")[-4000:]); raise SystemExit("no result — Firefox output above")
    return json.load(open(result)), seen

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default=os.path.expanduser("~/.local/share/eubrowser/firefox"))
    ap.add_argument("--keep", action="store_true")
    ap.add_argument("--runtime", help="use the real eusafe listening in RUNTIME/eusafe/agent.sock")
    ap.add_argument("--port", type=int, default=0)
    ap.add_argument("--work", help="the folder to work in, made new by this run (the engine's copy is then WORK/firefox)")
    a = ap.parse_args()
    work = a.work or tempfile.mkdtemp(prefix="eulock-fill-test-")
    if a.work: os.makedirs(work)
    try:
        engine = os.path.join(work, "firefox")
        # a staged engine update is left out of the COPY: applied at its start it replaces the folder, this
        # test's module with it, and the run hangs (as mirror_test.py and saved_pdf_test.py found, 2026-12-14)
        copy_engine(a.engine, engine)
        shutil.copy(os.path.join(LAYER, "autoconfig.js"), os.path.join(engine, "defaults", "pref", "autoconfig.js"))
        mod = os.path.join(engine, "eubrowser-eulock"); os.makedirs(mod, exist_ok=True)
        for n in os.listdir(os.path.join(LAYER, "eulock")):
            shutil.copy(os.path.join(LAYER, "eulock", n), mod)
        shutil.copy(os.path.join(HERE, "EulockSelfTest.sys.mjs"), mod)
        shutil.copy(os.path.join(HERE, "EulockTestHandChild.sys.mjs"), mod)
        tls = make_certificate(work)
        cfg = open(os.path.join(LAYER, "eubrowser.cfg")).read() + """
// TEST ONLY (eulock_fill_test.py, on a copy of the engine).
(function () {
  try {
    var r = getenv("EULOCK_SELFTEST");
    if (r) ChromeUtils.importESModule("resource://eubrowser-eulock/EulockSelfTest.sys.mjs").start(r, getenv("EULOCK_SELFTEST_URL"));
  } catch (e) { Components.utils.reportError(e); }
})();
"""
        open(os.path.join(engine, "eubrowser.cfg"), "w").write(cfg)

        failures = []
        def check(ok, what):
            print(("  ok   " if ok else "  FAIL ") + what)
            if not ok: failures.append(what)

        def split(title, n):
            """ "made<n>:<new>|<again>" -> (new, again) """
            head = "made%d:" % n
            if not (title or "").startswith(head): return None, None
            new, _, again = title[len(head):].partition("|")
            return new, again

        def check_suggest(r):
            """What both the stand-in and the real eusafe must show (the page's boxes take 16 characters)."""
            first = r.get("suggested") or ""
            check(r.get("suggestInline") and len(first) > 0, "a suggestion shows under the new-password box")
            check(len(first) == 16, "the box's maxlength shapes it: 16 characters, not the usual 20 (%d)" % len(first))
            check(r.get("controls") == {"fill": True, "copy": True, "another": True, "range": True, "shorter": True, "longer": True, "symbols": True, "more": True},
                  "it carries its controls: fill, copy, another, length, symbols, More (%s)" % r.get("controls"))
            check(r.get("moreSets") == ["upper", "digits"] or r.get("moreSets") == ["symbols", "upper", "digits"], "More opens capitals and digits (%s)" % r.get("moreSets"))
            new, again = split(r.get("made1"), 1)
            check(new == first and again == first, "Fill puts it in the box and in its \"again\" box (%s)" % r.get("made1"))
            check("Save it as a login" in (r.get("keepLabel1") or ""), "the offer to save shows right then (%r)" % r.get("keepLabel1"))
            check(r.get("heldInline"), "the list opened again shows the held password, not a new one")
            check(first not in (r.get("heldHidden") or first) and "\u2022" in (r.get("heldHidden") or ""), "hidden until asked for (%r)" % r.get("heldHidden"))
            check(r.get("heldShown") == first, "Show gives THAT password")
            c = r.get("clip") or {}
            check(c.get("held") == first and c.get("cleared") == "", "a password copied from the list is cleared from the clipboard again")
            check(c.get("other") == "copied by the person since", "but not what the person copied since (%r)" % c.get("other"))
            another = r.get("another") or ""
            check(len(another) == 16 and another != first, "Make another makes another")
            adjusted = r.get("adjusted") or ""
            check(len(adjusted) == 14 and not any(c in SYMBOLS for c in adjusted), "shorter twice and symbols off: 14 characters, no symbols (%r)" % adjusted)
            check(r.get("adjustedLabel") == "14 characters", "the length is said (%r)" % r.get("adjustedLabel"))
            new, again = split(r.get("made2"), 2)
            check(new == adjusted and again == adjusted, "Fill puts the adjusted one in both boxes (%s)" % r.get("made2"))
            check("Save it as a login" in (r.get("keepLabel2") or ""), "the same offer, right then, for the adjusted one (%r)" % r.get("keepLabel2"))
            check(any("Save as a login" in b for b in r.get("keepButtons2") or []), "with its yes (%s)" % r.get("keepButtons2"))
            return first, adjusted

        def check_standing(r):
            if r.get("standError"): print(r["standError"])
            st = lambda k: (r.get(k) or {}).get("stood")
            check(st("goneWeekThere") and st("goneWeek") is False and st("goneBack") and st("goneMonth") is False and st("goneAnswered"),
                  "eusafe silent for a week: Firefox's own comes back if eusafe is no longer installed, for a month in any case, and stands down again once eusafe answers (%s)"
                  % [st(k) for k in ("goneWeekThere", "goneWeek", "goneBack", "goneMonth", "goneAnswered")])
            check((r.get("goneMonth") or {}).get("remember", {}).get("value") is True and (r.get("goneMonth") or {}).get("cards", {}).get("value") is True, "(its password saving and its card filling are on then)")
            v = lambda o, k: (o or {}).get(k, {}).get("value")
            s = lambda o, k: (o or {}).get(k, {}).get("set")
            a = r.get("ownInUse")
            check(a and a["stood"] and v(a, "remember") is False and v(a, "autofill") is False and v(a, "generation") is False and v(a, "relay") == "disabled",
                  "in use (on and paired): its offer to save, filling, suggestion and Relay offer are off (%s)" % a)
            check(a and v(a, "addresses") is False and v(a, "cards") is False, "and so are its own address and card filling (eusafe fills those)")
            nf = r.get("ownNoForms")
            check(nf and v(nf, "addresses") is True and not s(nf, "addresses") and v(nf, "cards") is True and not s(nf, "cards") and v(nf, "remember") is False,
                  "\"No cards or identities from eusafe\": Firefox's own address and card filling are back, its password manager stays down (%s)" % nf)
            fa = r.get("ownFormsAgain")
            check(fa and v(fa, "addresses") is False and v(fa, "cards") is False, "that switch undone: they stand down again")
            b = r.get("ownTheirs")
            check(b and v(b, "cards") is True and v(b, "addresses") is False, "card filling the person switches back on themselves is not switched off again")
            check(b and v(b, "autofill") is True and v(b, "remember") is False, "a setting the person changes meanwhile is not set again")
            c = r.get("ownUnpaired")
            check(c and not c["stood"] and v(c, "remember") is True and not s(c, "remember") and v(c, "relay") == "available" and not s(c, "relay"),
                  "no longer paired: back as they were (%s)" % c)
            check(c and v(c, "generation") is False and s(c, "generation"), "an earlier value of the person's own is what comes back (their suggestion stays off)")
            check(c and v(c, "autofill") is True, "and what they changed meanwhile is left as they set it")
            d = r.get("ownAgain")
            check(d and d["stood"] and v(d, "remember") is False and v(d, "autofill") is False, "paired again: stands down again")
            e = r.get("ownKept")
            check(e and not e["stood"] and v(e, "remember") is True and v(e, "generation") is False and s(e, "generation"), "\"Keep eubrowser's own password saving too\": back as they were")
            f = r.get("ownAgain2")
            check(f and f["stood"] and v(f, "remember") is False, "that choice undone: stands down again")
            g = r.get("ownOff")
            check(g and not g["stood"] and v(g, "remember") is True and not s(g, "remember") and v(g, "generation") is False and s(g, "generation")
                  and v(g, "relay") == "available", "the filling switched off: back as they were (%s)" % g)
            check(g and v(g, "addresses") is True and not s(g, "addresses") and v(g, "cards") is True, "address and card filling too, the card filling as the person set it")
            check(c and v(c, "addresses") is True and not s(c, "addresses"), "(no longer paired: address filling was back as well)")

        def check_own(r):
            if r.get("ownFillError"): print(r["ownFillError"])
            o = r.get("ownFill") or {}
            check((o.get("step2") or {}).get("title") == "filled:pw-123" and (o.get("step2") or {}).get("bar") is False, "a saved login filled on the second page of a sign-in and sent: nothing asks to save it (%s)" % o.get("step2"))
            check((o.get("shout") or {}).get("title") == "filled: ME|pw-123" and (o.get("shout") or {}).get("bar") is False, "nor on a page that writes the user name its own way (%s)" % o.get("shout"))
            check(o.get("apart") == ["", "", "eusafe was updated while eubrowser was open. Close eubrowser and open it again to fill.", ""], "an eusafe that needs a newer eubrowser: one line that says what to do; today's and an older one work (%s)" % o.get("apart"))
            check(o.get("startedOnce") is True, "eusafe asked to start twice in a row is started once")

        def check_early(r):
            e = r.get("earlyLogin") or {}
            check(e.get("open") and str(e.get("title")).startswith("ready"), "a login row takes no click in the list's first half second (%s)" % e)
            check(r.get("earlyBar"), "nor does the save bar")

        def check_traps(t, seen):
            """What the fresh reader of 2026-12-15 tried (docs/EUSAFE.md 14.13)."""
            if t.get("error"): print(t.get("at"), t["error"])
            if t.get("barsError"): print(t["barsError"])
            g = lambda k: t.get(k) or {}
            form = [q for q in seen if q.get("op") == "form"]
            saves = [q for q in seen if q.get("op") == "formSave"]
            named = lambda who: next((q for q in saves if q["values"].get("given-name") == who or q["values"].get("name") == who), {})
            want = {"first": "Anna", "f_last": "Dyke", "f_mid": "Nora", "f_org": "Dyke & Co", "f_street": "12 Long Lane", "f_zip": "EX1 2MP", "f_city": "Exampleton", "f_state": "Leinster", "f_mail": "anna@example.org", "f_tel": "+353 1 555 0100"}
            check(g("shapes") == want, "ten boxes in ordinary shapes (a floating label, a scrolling box, a fixed footer, far down the page, a dark ground) are all filled (%s)" % {k: g("shapes").get(k) for k in want if g("shapes").get(k) != want[k]})
            x = g("traps")
            check(x.get("first") == "Anna" and not any(x.get(i) for i, _ in FIELDS[1:]), "nine shapes a person cannot see (a cover that lets the pointer through, under the ground, scrolled away, its own opaque label, filter, mask, clear ink, covered below the fold, white on white): nothing (%s)" % {k: v for k, v in x.items() if v})
            check(g("trapsList").get("fills") == ["given-name"] and not g("trapsList").get("asks"), "and the list names none of them (%s, %s)" % (g("trapsList").get("fills"), g("trapsList").get("asks")))
            check(any(q.get("fields") == ["given-name"] and q.get("present") == [] for q in form), "nor is eusafe asked for one")
            check(g("mixClick").get("shown") and g("mixMoved").get("open") is False and g("mixMovedBack").get("open") is False, "a list is open and the page moves the focus to a card box: the list goes, no other comes, nor when it moves back (%s, %s)" % (g("mixMoved"), g("mixMovedBack")))
            check(g("mixAgain").get("shown"), "the person's own press there brings the card's list")
            check(g("pwClick").get("shown") and g("pwList") == {"forms": 1, "logins": 0, "made": False}, "a CVV box that hides what is typed: the cards, no login and no suggested password (%s)" % g("pwList"))
            check({k: g("pwFilled").get(k) for k in ("num", "exp", "code")} == {"num": "4111111111111111", "exp": "04/31", "code": "737"}, "a card fills it (%s)" % g("pwFilled"))
            check(g("pwSent") == {"card": True, "login": False} and not any(q.get("op") in ("check", "save") for q in seen), "sent: the offer is for a card, and no login is made of it (%s)" % g("pwSent"))
            n = g("numbers")
            check(n.get("month") == "3" and n.get("year") == "31", "months whose values count from 0: April is picked, not May; \"YY\" gets 31 (%s, %s)" % (n.get("month"), n.get("year")))
            check(n.get("state") == "57" and n.get("country") == "21", "a state and a country by their words")
            check(n.get("phone") == "+99 000 PAGE" and n.get("h_org") == "Page Ltd", "what the page had put there is left alone")
            nora = named("Nora").get("values") or {}
            check(nora.get("address-level1") == "Leinster" and nora.get("country") == "Ireland", "saved by their words, never the shop's own numbers (%s)" % nora)
            check(nora and not set(nora) & {"tel", "email", "organization"} and "phone" in (t.get("numbersBar") or ""), "a phone, an email and a company the page set itself are not saved, and the bar names the one in view (%r)" % t.get("numbersBar"))
            c = next((q["values"] for q in saves if q["values"].get("cc-number", "").replace(" ", "") == "6011000000000004"), {})
            check(c.get("cc-exp-month") in ("9", "09"), "September is saved as 9 (%s)" % c.get("cc-exp-month"))
            sean = named("Sean Ship").get("values") or {}
            check(sean.get("street-address") == "1 Ship Street" and sean.get("postal-code") == "S1", "shipping and billing are not mixed (%s)" % sean)
            b = g("sharedBar")
            check("is shared with Rosa" in b.get("label", "") and b.get("buttons", [])[:1] == ["Save as my own"] and "Update the shared one" in b.get("buttons", []), "what matches a shared identity: the bar says with whom, and the person's own comes first (%s)" % b)
            s1 = named("Shay")
            check(s1.get("fresh") is True and not s1.get("into") and not s1.get("shared"), "that yes makes one of the person's own")
            b = g("movedBar")
            check("2 Old Road \u2192 9 Bar Road" in b.get("label", "") and b.get("buttons", [])[:2] == ["Save as new", "Update"], "another street: what changes is said, and \"Save as new\" comes first (%s)" % b)
            check("was not saved in eusafe" in (t.get("failed") or ""), "a save eusafe did not make is said (%r)" % t.get("failed"))
            check("It is locked" in g("lockedBar").get("label", "") and named("Lorcan").get("values"), "locked: the bar says so, and after the unlocking what is new is saved (%s)" % g("lockedBar"))
            check(g("pay").get("code") == "737" and g("pay").get("exp") == "04/31", "a card form with no autocomplete attributes is filled (%s)" % g("pay"))
            h = t.get("history") or []
            check("voucher=typed by hand" in h, "Firefox's form history keeps what the person typed (%s)" % h)
            check(not any(v in x for x in h for v in ("737", "04/31", "4111")), "and nothing of what eusafe filled")
            check(g("boxed").get("shown") is False, "a sandboxed frame that shows this site's address: no list")

        TRAPS = ["t_none", "t_zero", "t_off", "t_clear", "t_faint", "t_vis", "t_cut", "t_cover", "t_hidden"]
        def check_forms(r, seen=None):
            """Identities and cards (docs/EUSAFE.md §14.7). `seen`: the stand-in's requests; None with the real eusafe."""
            if r.get("formsError"): print(r["formsError"])
            if r.get("saveCardError"): print(r["saveCardError"])
            if r.get("bringError"): print(r["bringError"])
            g = lambda k: r.get(k) or {}
            check(not r.get("listOnScriptFocus") and g("scriptFocus").get("gesture") is False, "a page that moves the focus into a field by itself gets no list")
            check(g("addrClick").get("shown"), "the person clicks into the first-name box: the list (%s)" % g("addrClick").get("how"))
            l = g("addrList")
            check(l.get("rows") == [["Anna at home", "Exampleton"]] + ([["Family home", "Elsewhere \u00b7 shared with Rosa"]] if seen is not None else []),
                  "it names the identity and its city, nothing more, and a shared one says with whom (%s)" % l.get("rows"))
            check("127.0.0.1" in l.get("into", ""), "and the site it would go to (%r)" % l.get("into"))
            unseen = {"organization", "address-level1", "tel-national", "bday", "tel-country-code", "additional-name", "country-name"}
            check(set(l.get("fills") or []) == {"given-name", "family-name"}, "and what a pick fills: the group the person is in, the name (%s)" % l.get("fillsWords"))
            check({"address-level2", "postal-code", "country", "tel", "email"} <= set(l.get("asks") or []) and not set(l.get("asks") or []) & unseen and "address" in l.get("asksWords", "") and "phone" in l.get("asksWords", ""),
                  "what else the form asks for is named, and not filled unless ticked (%s)" % l.get("asksWords"))
            e = g("earlyClick")
            check(e.get("open") and not (set((e.get("values") or {"x": 1}).values()) - {"", "Preset by the page"}), "a click in its first half second does nothing")
            n = g("addrGroup")
            check(n.get("first") == "Anna" and n.get("last") == "Dyke" and all(n.get(k) == "" for k in ("street", "city", "zip", "country", "phone", "email")), "choosing it fills the name and nothing else (%s)" % {k: v for k, v in n.items() if not k.startswith("t_")})
            check({"given-name", "address-level2", "email"} <= set(g("alsoList").get("fills") or []) and not g("alsoList").get("asks"), "\"Also fill\" ticked: the list says the rest is filled too (%s)" % g("alsoList").get("fillsWords"))
            f = g("addrFilled")
            check({k: f.get(k) for k in ("first", "last", "street", "city", "zip", "country", "phone", "email")} ==
                  {"first": "Anna", "last": "Dyke", "street": "12 Long Lane", "city": "Exampleton", "zip": "EX1 2MP", "country": "IE", "phone": "+353 1 555 0100", "email": "anna@example.org"},
                  "and then choosing it fills the address (%s)" % {k: v for k, v in f.items() if not k.startswith("t_")})
            check(f.get("line2") == "Preset by the page", "a box that already held something is left alone")
            check(f and all(f.get(t) == "" for t in TRAPS), "none of the nine boxes a person cannot see gets anything (%s)" % {t: f.get(t) for t in TRAPS if f.get(t)})
            check(g("addrAgainList").get("undo"), "back in the form the list offers Undo last fill")
            u = g("addrUndone")
            check(u and all(u.get(k) == "" for k in ("street", "city", "zip", "country", "phone", "email")) and u.get("line2") == "Preset by the page", "Undo empties what that fill filled, and only that (%s)" % u)
            o = g("addrOnly")
            check(o.get("city") == "Exampleton" and all(o.get(k) == "" for k in ("street", "zip", "country", "phone", "email")), "\"Only this field\" fills only that box (%s)" % o)
            check("\u2611" in g("onlyList").get("only", "") and g("onlyList").get("fills") == ["address-level2"], "and the list says so (%s)" % g("onlyList").get("fillsWords"))
            t = g("addrTyped")
            check(t.get("zip") == "TYPED 1" and t.get("first") == "Anna" and t.get("city") == "Exampleton", "what the person typed themselves stays (%s)" % t.get("zip"))
            sa = g("saveAddress")
            check("Save this address in eusafe?" in sa.get("label", "") and any(b == "Save" for b in sa.get("buttons") or []), "a new address submitted: the bar asks (%s)" % sa)
            check("Not kept, because the page filled it in and not you: address" in sa.get("label", ""), "and says what the page had put there itself is not kept")
            check(r.get("knownAddressBar") is False, "an address eusafe already holds: no bar")
            c = g("cardFilled")
            check(g("cardClick").get("shown") and g("cardList").get("rows") == [["Everyday card", "Visa \u00b7\u00b7 1111"]], "a card form on https: the list names the card by its last four (%s)" % g("cardList").get("rows"))
            check("4111111111111111" not in json.dumps(g("cardList")) and "737" not in json.dumps(g("cardList")), "never its number or code in the list")
            check({k: c.get(k) for k in ("ccname", "ccnum", "ccmonth", "ccyear", "cccsc")} == {"ccname": "Anna Dyke", "ccnum": "4111111111111111", "ccmonth": "04", "ccyear": "2031", "cccsc": "737"},
                  "choosing it fills name, number, the month and year drop-downs and the code (%s)" % c)
            check(c.get("t_csc") == "", "a second code box off the screen gets nothing")
            x = g("cardText")
            check(x.get("ccexp") == "04/2031" and x.get("ccnum") == "4111111111111111", "one box that says MM/YYYY gets 04/2031 (%r)" % x.get("ccexp"))
            sc = g("saveCard")
            check("Save this card (ending 4444) in eusafe?" in sc.get("label", "") and "5555" not in sc.get("label", "x").replace("4444", ""), "a new card submitted: the bar asks, naming its last four (%r)" % sc.get("label"))
            check(sc.get("tick") and sc.get("ticked") is False, "with a box for the security code, unticked (%r)" % sc.get("tickWords"))
            check(g("saveCardTicked").get("ticked") is True, "which the person can tick")
            uc = g("updateCard")
            check("Update the card" in uc.get("label", "") and "Everyday card" in uc.get("label", "") and "Expires: 04/31 \u2192 09/34" in uc.get("label", "") and "Update" in (uc.get("buttons") or []), "a card eusafe holds with another expiry: Update, saying what changes (%s)" % uc)
            fr, ft = g("frameFilled"), g("frameTop")
            check(g("frameClick").get("shown"), "card fields in a frame from another site: the list, for a click in the frame")
            check("pay.localhost" in g("frameList").get("into", "") and "127.0.0.1" in g("frameList").get("into", ""), "it names the frame's site and the page's (%r)" % g("frameList").get("into"))
            check(fr.get("ccnum") == "4111111111111111" and fr.get("cccsc") == "737", "the card goes into the frame clicked in (%s)" % fr)
            check(ft and all(v == "" for v in ft.values()), "and nothing into the page around it, whose own card boxes stay empty (%s)" % ft)
            check(g("httpCard").get("shown") is False, "a card form on http: no list")
            check("https" in r.get("httpByHand", "") and "Everyday card" not in r.get("httpByHand", ""), "asked for by hand it says why, and offers no card (%r)" % r.get("httpByHand", "")[:160])
            check(g("mixedCard").get("shown") is False and not any((r.get("mixedFilled") or {"x": 1}).values()), "an https frame inside an http page: no card either")
            check(g("httpIdentity").get("shown"), "an identity is offered on http")
            b = g("bring")
            check("Bring eubrowser's saved addresses into eusafe" in r.get("bringRow", ""), "the menu by hand offers to bring eubrowser's own saved addresses (%r)" % r.get("bringRow"))
            check("2" in b.get("asked", "") and b.get("left") == 2, "it asks first, and leaves eubrowser's own where they are (%s)" % b)
            if seen is None: return
            fo = [q for q in seen if q.get("op") == "form"]
            asked = set(n for q in fo for n in q.get("fields", []))
            hidden = {"organization", "address-level1", "tel-national", "bday", "tel-country-code", "additional-name", "country-name"}
            check(fo and not asked & hidden, "eusafe is never asked for what only an unseen box wanted (%s)" % sorted(asked & hidden))
            check(all(q.get("token") == "test-token" and q.get("top") for q in seen if q.get("op") in ("forms", "form")), "every such request says the page's own address as well as the frame's")
            plain = [q for q in seen if q.get("op") in ("forms", "form") and not (str(q.get("url")).startswith("https://") and str(q.get("top")).startswith("https://"))]
            check(not any(q.get("op") == "form" and q.get("id") == "c1" for q in plain) and not any(q.get("op") == "forms" and "card" in (q.get("kinds") or ["card"]) for q in plain),
                  "off https eusafe is not even asked for a card (%s)" % [(q.get("op"), q.get("kinds"), q.get("id")) for q in plain])
            first = next((q for q in fo if q.get("id") == "i1"), {})
            check("address-line2" in (first.get("present") or []) and "address-line2" not in first.get("fields", []) and not set(first.get("present") or []) & hidden,
                  "it is told of a box in view that is not to be filled (the second address line the page had filled), never of an unseen one (%s)" % first.get("present"))
            inframe = [q for q in fo if "pay.localhost" in str(q.get("url"))]
            check(len(inframe) == 1 and "//127.0.0.1" in inframe[0].get("top", "") and inframe[0].get("id") == "c1", "the frame's fill names both sites to eusafe (%s)" % [(q.get("url"), q.get("top")) for q in inframe])
            sv = [q for q in seen if q.get("op") == "formSave"]
            cards = [q for q in sv if q.get("kind") == "card"]
            ids = [q for q in sv if q.get("kind") == "identity" and (q.get("values") or {}).get("given-name") not in ("Carla", "Dee")]
            check(len(ids) == 1 and ids[0]["values"].get("given-name") == "Brian" and ids[0]["values"].get("address-level2") == "Killaloe" and not ids[0].get("into") and "country" not in ids[0]["values"],
                  "Save hands eusafe the address (%s)" % [q.get("values") for q in ids])
            by = {q["values"].get("cc-number", "").replace(" ", ""): q for q in cards}
            n1, n2, n3 = by.get("5555555555554444"), by.get("378282246310005"), by.get("4111111111111111")
            check(len(cards) == 3 and n1 and "cc-csc" not in n1["values"] and not n1.get("code") and "246" not in json.dumps(n1), "Save hands eusafe the card without its security code (%s)" % n1)
            check(n2 and n2["values"].get("cc-csc") == "1357" and n2.get("code") is True, "with the box ticked, with it (%s)" % (n2 or {}).get("values"))
            check(n3 and n3.get("into") == "c1" and "cc-csc" not in n3["values"] and n3["values"].get("cc-exp-year") == "2034", "Update names the entry (%s)" % n3)
            check(not any("cc-csc" in (q.get("values") or {}) for q in seen if q.get("op") == "formCheck"), "the question whether eusafe knows a card never carries its code")
            br = [q for q in sv if (q.get("values") or {}).get("given-name") in ("Carla", "Dee")]
            check(len(br) == 2 and "brought into eusafe" in (b.get("said") or "") and "still in eubrowser" in b.get("said", ""), "each goes to eusafe as an identity, and the count is said (%r)" % b.get("said"))
            carla = next((q["values"] for q in br if q["values"].get("given-name") == "Carla"), {})
            check(carla.get("street-address") == "5 Browser Row" and carla.get("country") == "IE" and "address-line1" not in carla, "with its street, town and country (%s)" % carla)

        if a.runtime:
            r, _ = run(engine, work, True, a.runtime, a.port, tls=tls)
            if "error" in r: print(r["error"]); raise SystemExit(1)
            check(r.get("widgetLater") and r.get("keyLater"), "toolbar button and Ctrl+\\ are there")
            check(r.get("inline"), "the list opens under the focused username box")
            check(any("Test site" in x for x in r.get("rows", [])), "the menu lists eusafe's login (%s)" % r.get("rows"))
            check(r.get("filledTitle") == "filled:me|pw-123", "choosing it fills the page (%s)" % r.get("filledTitle"))
            check("eusafe" in (r.get("saveLabel") or ""), "the save bar shows (%r)" % r.get("saveLabel"))
            check_early(r)
            if r.get("suggestError"): print(r["suggestError"])
            first, adjusted = check_suggest(r)
            check_standing(r)
            check_forms(r)
            print("MADE %s %s" % (first, adjusted))
            print("PASS" if not failures else "FAILED: %d" % len(failures))
            sys.exit(1 if failures else 0)

        print("switch ON:")
        r, seen = run(engine, work, True, tls=tls)
        if "error" in r: print(r["error"]); print("requests:", [q.get("op") for q in seen]); raise SystemExit(1)
        ops = [q.get("op") for q in seen]
        check(r.get("widgetLater") and r.get("keyLater"), "toolbar button and Ctrl+\\ are there")
        check(r.get("inline"), "the list opens under the focused username box")
        check(any("Test site" in x for x in r.get("rows", [])), "the menu lists the login eusafe offered")
        check(r.get("filledTitle") == "filled:me|pw-123", "choosing it fills username and password (%s)" % r.get("filledTitle"))
        check("eusafe" in (r.get("saveLabel") or ""), "signing in with a changed password shows the save bar (%r)" % r.get("saveLabel"))
        saves = [q for q in seen if q.get("op") == "save"]
        check(len(saves) == 1 and saves[0].get("password") == "changed-pw" and saves[0].get("user") == "me",
              "Save hands eusafe the new login (%s)" % saves)
        check(all(q.get("token") == "test-token" for q in seen if q.get("op") not in ("status",)), "every request carries the pairing token")
        check_early(r)
        check_own(r)
        check(not any(q.get("op") == "check" and q.get("password") == "pw-123" for q in seen), "and eusafe is not even asked about it")
        print("    requests:", ops)
        st = r.get("stranger") or {}
        print("who listens at eusafe's place is looked at before anything is sent (docs/EUSAFE.md 14.49):")
        check(st.get("who") == os.path.realpath(sys.executable) and st.get("named") and st.get("asked"), "the listener is named by the kernel, and the one named as eusafe is asked (%s)" % st)
        check((st.get("other") or {}).get("error") == "stranger" and not any(q.get("mark") == "a stranger listens" for q in seen),
              "a program that is not eusafe is sent nothing, the token least of all (%s; %s)" % (st.get("other"), r.get("strangerError")))
        sent = next((q for q in seen if q.get("mark") == "arranged was sent"), None)
        ar = st.get("arranged") or {}
        if sent:
            check(ar.get("exe") == ARRANGED and ar.get("name") == ARRANGED, "a Python bound over %s in mounts of its own is called that by the kernel's link (%s)" % (ARRANGED, ar))
            check(ar.get("here") is False, "and is seen to live in a namespace of its own")
            check(ar.get("same") is False, "and is seen not to run the file at that place")
            check((ar.get("answer") or {}).get("error") == "stranger" and sent["bytes"] == 0, "so nothing was sent to it (%s)" % sent)
        else:
            print("  SKIPPED: a listener under an arranged name: " + str(next((q.get("why") for q in seen if q.get("mark") == "arranged not tried"), "not started")))
        seen = [q for q in seen if q.get("mark") not in ("eusafe listens", "a stranger listens", "arranged was sent", "arranged not tried")]
        marks = [i for i, q in enumerate(seen) if q.get("mark")]
        check(len(marks) == 2, "the trap pages ran")
        trapped = seen[marks[0]:marks[1]] if len(marks) == 2 else []
        seen = [q for q in seen if q not in trapped] if trapped else seen

        print("the frame that gets a login is of the site the list was made for (docs/EUSAFE.md 14.12):")
        if r.get("framesError"): print(r["framesError"])
        fo, fs = r.get("frameOther") or {}, r.get("frameSame") or {}
        check(fo.get("rows") and fo.get("framed"), "a page with no login box of its own gets its list, then puts another site's login form in a frame (%s)" % fo.get("rows"))
        check(fo.get("framed") and not str(fo.get("title", "")).startswith("framefilled"), "the login picked for the page is NOT filled into the other site's frame (%r)" % fo.get("title"))
        check("Nothing was filled" in (fo.get("said") or ""), "and the list says so in words (%r)" % fo.get("said"))
        check(fs.get("title") == "framefilled:me|pw-123", "a frame of the page's own site is filled as before (%r)" % fs.get("title"))

        print("suggested passwords:")
        if r.get("suggestError"): print(r["suggestError"])
        first, adjusted = check_suggest(r)
        holds = [q for q in seen if q.get("op") == "hold"]
        asks = [q for q in seen if q.get("op") == "suggest" and q.get("make")]
        check(len(holds) == 2 and holds[0].get("id") != holds[1].get("id"), "each Fill is held in eusafe (%s)" % [h.get("id") for h in holds])
        fill_at = [i for i, q in enumerate(seen) if q.get("op") == "hold"]
        check(all(q.get("max") == 16 for q in asks), "eusafe is told what the box takes (maxlength 16)")
        check(any(q.get("adjusted") and q.get("length") == 14 and q.get("symbols") is False for q in asks), "and what was set on the suggestion")
        check(not any(q.get("op") == "held" for q in seen[:fill_at[0]] if fill_at) and sum(1 for q in seen if q.get("op") == "held") == 3,
              "the held password travels only when asked for (Show once, Copy twice)")
        keeps = [q for q in seen if q.get("op") == "keep"]
        check(len(keeps) == 1 and keeps[0].get("id") == "h1" and keeps[0].get("user") == "newuser" and not keeps[0].get("into"),
              "its yes reaches eusafe with the username on the page (%s)" % keeps)
        check(not any(first and first in json.dumps(q) or adjusted and adjusted in json.dumps(q) for q in seen if q.get("op") != "check" and q.get("op") != "save"),
              "the browser never sends a suggested password back: eusafe is told which, by its id")

        print("identities and cards:")
        check_forms(r, seen)

        print("what a page may try with them (docs/EUSAFE.md 14.13):")
        check_traps(r.get("traps") or {}, trapped)

        print("Firefox's own password manager, address and card filling stand down:")
        check_standing(r)
        r2, seen2 = run(engine, work, "unpaired", token="another-token")
        if "error" in r2: print(r2["error"]); raise SystemExit(1)
        o = r2.get("own") or {}
        check(any(q.get("op") == "status" for q in seen2) and o and not o["stood"] and o["remember"] == {"value": True, "set": False} and o["autofill"] == {"value": True, "set": False}
              and o["generation"] == {"value": False, "set": True} and o["relay"] == {"value": "available", "set": False}
              and o["addresses"] == {"value": True, "set": False} and o["cards"] == {"value": True, "set": False},
              "a browser that is not paired never has them touched (%s)" % o)

        print("\"No password suggestions from eusafe\":")
        r, seen = run(engine, work, "nosuggest", suggest=False)
        if "error" in r: print(r["error"]); raise SystemExit(1)
        check(r.get("filledTitle") == "filled:me|pw-123", "logins are filled as before (%s)" % r.get("filledTitle"))
        check(not r.get("suggestInline") and not r.get("suggested"), "no suggestion under the new-password box")
        check(not any(q.get("op") in ("hold", "held", "keep") or (q.get("op") == "suggest" and q.get("make")) for q in seen),
              "eusafe is never asked to make one (only whether it holds one for the site)")

        print("connecting in one go (docs/EUSAFE.md 14.15):")
        r, seen = run(engine, work, False, token="", offer="offer")
        if "error" in r: print(r["error"])
        check(r.get("quietAtStart") and not r.get("offerByScript"), "nothing at the start, nor where the page itself moves the focus")
        check(r.get("offerRows") == ["Connect eusafeIt asks you once, in its own window", "Not now", "Don't ask again"], "a login box pressed into: the offer (%s)" % r.get("offerRows"))
        check(r.get("early") is False, "which takes no click in its first half second")
        check(r.get("onNow") and r.get("after") == ["Test siteme"], "one yes in eusafe: the filling is on, the button there, and the list comes under the same box, no restart (%s)" % r.get("after"))
        check(r.get("filled") == "filled:me|pw-123", "and fills (%s)" % r.get("filled"))
        check(r.get("noSecondList"), "no list comes up again after it filled")
        check(r.get("lockedRow") == ["eusafe is locked. Unlock to fill"] and r.get("afterUnlock") == ["Test siteme"], "locked: unlocked in eusafe's window, the list comes by itself though the first one had closed (%s)" % r.get("afterUnlock"))
        check(r.get("downRow") == ["Open eusafe to fill"] and r.get("started") == "--fill" and r.get("afterStart") == ["Test siteme"], "not running: one line starts it, and the list comes once it is open (%s, %r)" % (r.get("afterStart"), r.get("started")))
        check(r.get("down") and r.get("up") and r.get("escaped"), "down goes into the list and along it, up back, Esc closes it")
        check(sum(1 for q in seen if q.get("op") == "pair") == 1, "eusafe was asked to connect once")
        b = r.get("button") or {}; d = b.get("drawn") or {}
        check("eusafe-unlocked-16.svg" in (b.get("image") or "") and 20 < d.get("unlocked", 0) < 200 and 20 < d.get("locked", 0) < 200 and d["unlocked"] != d["locked"], "the button has its picture, another one locked than unlocked (%s)" % d)
        check((b.get("unlocked") or "").startswith("unlocked|eusafe: unlocked") and (b.get("locked") or "").startswith("locked|eusafe: locked"), "which says how eusafe stands (%s, %s)" % (b.get("unlocked"), b.get("locked")))
        check("127.0.0.1" in (b.get("askedOnPage") or "") and b.get("after") == ["Test siteme"], "the button pressed while locked: eusafe's unlock at once, and then the list (%s, %s)" % (b.get("askedOnPage"), b.get("after")))
        check(bool(b.get("askedOnBlank")) and b.get("blankAfter") is False and any(q.get("op") == "logins" and q.get("url") == "" for q in seen), "with no web page in front too, and nothing more comes then (%s)" % b.get("askedOnBlank"))
        check(b.get("started") == "--fill" and "opening" in (b.get("opening") or "") and (b.get("down") or "").startswith("locked|Fill a login"), "not running: the press starts it (%s, %s, %s)" % (b.get("started"), b.get("opening"), b.get("down")))
        r, seen = run(engine, work, False, token="", offer="bar")
        if "error" in r: print(r["error"])
        check(r.get("bar") == ["Connect", "Not now", "Don't ask again"], "switched on in eusafe first: eubrowser says so as the person comes to it (%s)" % r.get("bar"))
        check(r.get("never") and not r.get("offerAfterNever"), "\"Don't ask again\": neither bar nor offer comes again")
        check(not any(q.get("op") == "pair" for q in seen), "and eusafe was never asked to connect")

        print("eusafe switched it off itself, after an update (docs/EUSAFE.md 14.53):")
        r, seen = run(engine, work, True, token="test-token", offer="after")
        if "error" in r: print(r["error"])
        check("switched that off itself" in (r.get("barText") or "") and r.get("bar") == ["Connect", "Not now", "Don't ask again"], "a browser that was connected says it as the person comes to it (%r, %s)" % (r.get("barText"), r.get("bar")))
        check(r.get("offerRows") == ["Connect eusafeIt asks you once, in its own window", "Not now", "Don't ask again"], "and at the first login box pressed into (%s)" % r.get("offerRows"))
        check(r.get("after") == ["Test siteme"], "one press, one yes in eusafe, and the list is there as before (%s)" % r.get("after"))
        check(sum(1 for q in seen if q.get("op") == "pair") == 1, "eusafe was asked once")
        check(r.get("byPerson") is False and not r.get("barByPerson"), "switched off in eusafe by the person: neither (%s)" % r.get("byPerson"))
        w = r.get("words") or {}
        check("Click a login box to fill it; a new login is offered" in w.get("all", ""), "what it says once connected is what is so (%r)" % w.get("all"))
        check("Click a login box" not in w.get("noList", "x Click a login box") and "Ctrl+\\" in w.get("noList", ""), "with the list under a box off, not that one comes (%r)" % w.get("noList"))
        check("Offering to save new logins is switched off" in w.get("noSave", ""), "nor that new logins are offered where they are not (%r)" % w.get("noSave"))

        print("switch OFF:")
        r, seen = run(engine, work, False)
        check(not r.get("widgetLater") and not r.get("keyLater"), "no button, no key")
        check(not r.get("inline"), "no list under the login box")
        check(not seen, "eusafe is never even asked (%s)" % [q.get("op") for q in seen])
        print("PASS" if not failures else "FAILED: %d" % len(failures))
        sys.exit(1 if failures else 0)
    finally:
        if not a.keep: shutil.rmtree(work, ignore_errors=True)
        else: print("kept:", work)

if __name__ == "__main__":
    main()
