#!/usr/bin/env python3
"""Tiny stdlib Chrome DevTools client: evaluate JS in a page and print the result.
usage: CDP_PORT=9222 [CDP_MATCH=substring-of-url] cdp.py 'js expression'   (promises are awaited)
Works against headless Chrome (--remote-debugging-port) and the phone's WebView
(adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>)."""
import base64, json, os, socket, struct, sys, urllib.request
PORT = int(os.environ.get('CDP_PORT', '9222')); MATCH = os.environ.get('CDP_MATCH', '')
def connect(url):
    hp, path = url[len('ws://'):].split('/', 1); host, port = hp.split(':')
    s = socket.create_connection((host, int(port)), timeout=float(os.environ.get('CDP_TIMEOUT', '120')))
    key = base64.b64encode(os.urandom(16)).decode()
    s.sendall((f"GET /{path} HTTP/1.1\r\nHost: {hp}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n").encode())
    buf = b''
    while b'\r\n\r\n' not in buf: buf += s.recv(4096)
    return s
def send(s, text):
    d = text.encode(); h = bytearray([0x81]); n = len(d)
    if n < 126: h.append(0x80 | n)
    elif n < 65536: h.append(0x80 | 126); h += struct.pack('>H', n)
    else: h.append(0x80 | 127); h += struct.pack('>Q', n)
    m = os.urandom(4); h += m
    s.sendall(bytes(h) + bytes(b ^ m[i % 4] for i, b in enumerate(d)))
def exact(s, n):
    out = b''
    while len(out) < n:
        c = s.recv(n - len(out))
        if not c: raise EOFError
        out += c
    return out
def recv(s):
    data = b''
    while True:
        b0, b1 = exact(s, 2); n = b1 & 0x7f
        if n == 126: n = struct.unpack('>H', exact(s, 2))[0]
        elif n == 127: n = struct.unpack('>Q', exact(s, 8))[0]
        if b1 & 0x80: exact(s, 4)
        p = exact(s, n); op = b0 & 0x0f
        if op in (0, 1): data += p
        if op == 8: raise EOFError('closed')
        if b0 & 0x80 and op in (0, 1): return data.decode()
pages = json.load(urllib.request.urlopen(f'http://127.0.0.1:{PORT}/json'))
page = next((p for p in pages if p.get('type') == 'page' and MATCH in p.get('url', '')), None) or pages[0]
s = connect(page['webSocketDebuggerUrl'])
if sys.argv[1] == '--shot':  # cdp.py --shot out.png : a screenshot of the page
    send(s, json.dumps({'id': 1, 'method': 'Page.captureScreenshot', 'params': {'format': 'png'}}))
    while True:
        msg = json.loads(recv(s))
        if msg.get('id') == 1:
            open(sys.argv[2], 'wb').write(base64.b64decode(msg['result']['data'])); print('saved', sys.argv[2]); sys.exit(0)
send(s, json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': sys.argv[1], 'awaitPromise': True, 'returnByValue': True}}))
while True:
    msg = json.loads(recv(s))
    if msg.get('id') == 1:
        r = msg.get('result', {})
        if 'exceptionDetails' in r: print('EXCEPTION', r['exceptionDetails'].get('exception', {}).get('description', r['exceptionDetails'])); sys.exit(1)
        v = r.get('result', {}).get('value')
        print(v if isinstance(v, str) else json.dumps(v, indent=1, ensure_ascii=False)); break
