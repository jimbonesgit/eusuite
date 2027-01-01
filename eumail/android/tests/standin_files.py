"""Made-up language lists and files, as Mozilla's servers give them, on 127.0.0.1 (TEST ONLY: for a build with the
stand-in translator, standin_translator.js). /asked: what was asked for; /deliver: whatever the walk's server does then."""
import hashlib, http.server, json, os, threading

FILES = {"wasm": os.urandom(400_000), "model": os.urandom(3_000_000), "vocab": os.urandom(200_000)}


def record(key, **more):
    d = FILES[key]
    return dict({"id": key, "attachment": {"location": "made-up/" + key, "size": len(d), "hash": hashlib.sha256(d).hexdigest()}}, **more)


LISTS = {"translations-wasm-v2": [record("wasm", name="bergamot-translator", version="4.0")],
         "translations-models-v2": [record("model", name="model.deen.intgemm.alphas.bin", fileType="model", version="3.0", sourceLanguage="de", targetLanguage="en"),
                                    record("vocab", name="vocab.deen.spm", fileType="vocab", version="3.0", sourceLanguage="de", targetLanguage="en")]}
ASKED = []


def serve(port, deliver=None):
    class Web(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            part = self.path.strip("/").split("/"); body = b""
            if part[0] == "asked": body = json.dumps(ASKED).encode()
            elif part[0] == "deliver" and deliver: deliver()
            else:
                ASKED.append(self.path)
                if part[0] == "lists" and part[1] in LISTS: body = json.dumps({"data": LISTS[part[1]]}).encode()
                elif part[0] == "files" and part[-1] in FILES: body = FILES[part[-1]]
                else: self.send_error(404); return
            self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        def log_message(self, *a): pass
    threading.Thread(target=http.server.ThreadingHTTPServer(("127.0.0.1", port), Web).serve_forever, daemon=True).start()
