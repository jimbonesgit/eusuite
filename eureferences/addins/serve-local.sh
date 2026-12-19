#!/usr/bin/env bash
# eureferences/addins/serve-local.sh — the Word add-in served from this computer, to sideload it in Word on the web
# without publishing anything (docs/DEVELOPER_STEPS.md step 14, "Word, from this computer").
#
#   eureferences/addins/serve-local.sh          builds for https://localhost:3000/ and serves out/word-site there,
#                                               in the foreground, until Ctrl+C. Nothing is left running after it.
#
# Word loads an add-in's pages only over https, so the first run makes a certificate of its own with openssl, in
# eureferences/addins/.local-cert/ (never in git): a small authority (eureferences-local-ca.crt, the one file to
# trust in the browser, once) and the server's certificate for localhost, signed by it. Nothing is installed or
# trusted by this script: the trusting is yours (the step says how), and deleting the folder undoes it all here.
# Only this computer can reach the server (it listens on 127.0.0.1).
#
# EU_PORT (default 3000) and EU_CERT_DIR are for the add-ons' tests; a test runs this through scripts/eu-run.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
PORT="${EU_PORT:-3000}"
CERT="${EU_CERT_DIR:-$HERE/.local-cert}"
BASE="https://localhost:$PORT/"

"$HERE/build.sh" "$BASE"

mkdir -p "$CERT"; chmod 700 "$CERT"
if [ ! -f "$CERT/eureferences-local-ca.crt" ] || [ ! -f "$CERT/localhost.crt" ]; then
  echo "making a certificate for localhost in $CERT"
  openssl req -x509 -newkey rsa:2048 -nodes -sha256 -days 825 -subj "/CN=eureferences local authority" \
    -addext "basicConstraints=critical,CA:TRUE,pathlen:0" -addext "keyUsage=critical,keyCertSign,cRLSign" \
    -keyout "$CERT/eureferences-local-ca.key" -out "$CERT/eureferences-local-ca.crt" 2>/dev/null
  openssl req -newkey rsa:2048 -nodes -sha256 -subj "/CN=localhost" -keyout "$CERT/localhost.key" -out "$CERT/localhost.csr" 2>/dev/null
  printf 'basicConstraints=CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\nsubjectAltName=DNS:localhost,IP:127.0.0.1\n' > "$CERT/localhost.ext"
  openssl x509 -req -in "$CERT/localhost.csr" -CA "$CERT/eureferences-local-ca.crt" -CAkey "$CERT/eureferences-local-ca.key" -CAcreateserial \
    -days 825 -sha256 -extfile "$CERT/localhost.ext" -out "$CERT/localhost.crt" 2>/dev/null
  rm -f "$CERT/localhost.csr" "$CERT/localhost.ext" "$CERT/eureferences-local-ca.srl"
  chmod 600 "$CERT"/*.key
fi

echo
echo "serving $HERE/out/word-site at $BASE (Ctrl+C ends it)"
echo "  the manifest to upload in Word:  $HERE/out/manifest.xml"
echo "  the authority to trust, once:    $CERT/eureferences-local-ca.crt"
exec python3 -I - "$HERE/out/word-site" "$PORT" "$CERT/localhost.crt" "$CERT/localhost.key" <<'PY'
import functools, http.server, ssl, sys
root, port, crt, key = sys.argv[1], int(sys.argv[2]), sys.argv[3], sys.argv[4]
class Quiet(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        self.send_header("Cache-Control", "no-store")   # a rebuilt pane is the one Word loads
        super().end_headers()
    def log_message(self, fmt, *args):
        sys.stderr.write("  " + (fmt % args) + "\n")
server = http.server.ThreadingHTTPServer(("127.0.0.1", port), functools.partial(Quiet, directory=root))
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain(crt, key)
server.socket = ctx.wrap_socket(server.socket, server_side=True)
try:
    server.serve_forever()
except KeyboardInterrupt:
    pass
finally:
    server.server_close()
PY
