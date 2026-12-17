/* eutube on the computer: BEING FOUND by the phone's eutube (and YouTube's own app) with nothing to set up, as a
   television is. DIAL, the receiver's half: SmartTube's DialServer said again in JavaScript; the sender's half is the
   phone's core/Dial.kt (eutube/docs/remote.md §17, §20).

   It listens only while eutube is open, and only on this network: an answer goes to a private address or to none, and
   a page open in some browser on this network cannot use it (it would carry an Origin). What a phone asks for is one
   thing: open the TV page with the pairing code it made up. */

const ST = "urn:dial-multiscreen-org:service:dial:1", GROUP = "239.255.255.250", PORT = 1900;
const enc = new TextEncoder(), dec = new TextDecoder();

export const isPrivate = ip => /^(10\.|192\.168\.|169\.254\.|172\.(1[6-9]|2\d|3[01])\.)\d{1,3}(\.\d{1,3}){1,2}$/.test(ip);
const bits = ip => ip.split(".").reduce((n, b) => n * 256 + Number(b), 0);
/** Of this computer's addresses, the one on the same network as `to`: the longest run of equal bits. */
export function nearest(mine, to) {
  let best = null, most = -1;
  for (const ip of mine) {
    const same = Math.clz32((bits(ip) ^ bits(to)) >>> 0);
    if (same > most) { most = same; best = ip; }
  }
  return best;
}
export const esc = s => String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
export const header = (text, name) => text.split("\r\n").slice(1).map(l => [l.slice(0, l.indexOf(":")).trim().toLowerCase(), l.slice(l.indexOf(":") + 1).trim()]).find(h => h[0] === name)?.[1] ?? null;

/** Is this packet a search we answer? */
export function searches(text) {
  if (!text.startsWith("M-SEARCH")) return false;
  const st = header(text, "st");
  return st === ST || st === "ssdp:all";
}
export const found = (ip, port, id) => ["HTTP/1.1 200 OK", "CACHE-CONTROL: max-age=1800", "EXT:", `LOCATION: http://${ip}:${port}/dd.xml`,
  "SERVER: Linux UPnP/1.0 eutube/1.0", "ST: " + ST, `USN: uuid:${id}::${ST}`, "BOOTID.UPNP.ORG: 1", "", ""].join("\r\n");

/** One request, answered: {code, headers, body, launch}. [launch]: what a phone asks the TV page to open with. */
export function answer(method, path, headers, body, { base, name, id }) {
  const xml = s => ({ code: "200 OK", headers: { "Content-Type": "text/xml; charset=utf-8" }, body: s });
  const none = { code: "404 Not Found" };
  const origin = headers("origin");
  if (origin && !/^package:/i.test(origin)) return { code: "403 Forbidden" };             // a web page, not a phone's app
  if (!/^\d+\.\d+\.\d+\.\d+(:\d+)?$/.test(headers("host") ?? "")) return { code: "403 Forbidden" }; // a name someone points here
  const at = path.split("?")[0].replace(/\/$/, "");
  if (method === "GET" && at === "/dd.xml") {
    const r = xml(`<?xml version="1.0"?>\n<root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion>` +
      `<device><deviceType>urn:dial-multiscreen-org:device:dial:1</deviceType><friendlyName>${esc(name)}</friendlyName><manufacturer>eutube</manufacturer>` +
      `<modelName>eutube</modelName><UDN>uuid:${esc(id)}</UDN></device></root>`);
    r.headers["Application-URL"] = base + "/apps/";
    return r;
  }
  if (at !== "/apps/YouTube") return none;
  if (method === "GET") return xml(`<?xml version="1.0" encoding="UTF-8"?>\n<service xmlns="urn:dial-multiscreen-org:schemas:dial" dialVer="1.7"><name>YouTube</name>` +
    `<options allowStop="false"/><state>running</state></service>`);
  if (method !== "POST") return none;
  const form = new URLSearchParams(body), launch = {};
  const code = form.get("pairingCode"), v = form.get("v"), t = form.get("t");
  if (code && /^[\w-]{1,80}$/.test(code)) launch.pairingCode = code;
  if (v && /^[\w-]{11}$/.test(v)) launch.v = v;
  if (t && /^\d{1,6}(\.\d+)?$/.test(t)) launch.t = t;
  return { code: "201 Created", headers: { Location: base + "/apps/YouTube/run" }, launch };
}

/** Listens until stop() is called. `udpPort`, `local`: a test's own. Throws when the network cannot be listened to. */
export function listen({ name, id, onLaunch, report, udpPort = PORT, local = false }) {
  const principal = Services.scriptSecurityManager.getSystemPrincipal();
  const allowed = ip => isPrivate(ip) || (local && ip === "127.0.0.1");
  let mine = local ? ["127.0.0.1"] : [];
  const web = Cc["@mozilla.org/network/server-socket;1"].createInstance(Ci.nsIServerSocket);
  web.init(-1, local, 16);
  web.asyncListen({ onSocketAccepted: (_, t) => { try { serve(t); } catch (e) { report("a visit", e); } }, onStopListening() {} });

  function serve(transport) {
    const from = transport.getScriptablePeerAddr().address.replace(/^::ffff:/, "");
    const input = transport.openInputStream(0, 0, 0).QueryInterface(Ci.nsIAsyncInputStream);
    const out = transport.openOutputStream(Ci.nsITransport.OPEN_BLOCKING, 0, 0);
    const close = () => { try { out.close(); } catch (e) {} try { input.close(); } catch (e) {} };
    if (!allowed(from)) { close(); return; }
    transport.setTimeout(Ci.nsISocketTransport.TIMEOUT_READ_WRITE, 10);
    const bin = Cc["@mozilla.org/binaryinputstream;1"].createInstance(Ci.nsIBinaryInputStream); bin.setInputStream(input);
    let got = "";                                   // one character a byte
    const wait = () => input.asyncWait({ onInputStreamReady: () => {
      try {
        const n = input.available(); if (!n) { wait(); return; }
        got += String.fromCharCode(...bin.readByteArray(Math.min(n, 16384)));
        const end = got.indexOf("\r\n\r\n");
        if (end < 0) { if (got.length > 16384) close(); else wait(); return; }
        const head = got.slice(0, end), length = Number(header(head, "content-length") ?? 0);
        if (!(length >= 0 && length <= 4096)) { close(); return; }
        if (got.length - end - 4 < length) { wait(); return; }
        const [method, path = "/"] = head.split("\r\n")[0].split(" ");
        const me = transport.getScriptableSelfAddr().address.replace(/^::ffff:/, "");
        const a = answer(method, path, h => header(head, h), got.slice(end + 4, end + 4 + length), { base: `http://${me}:${web.port}`, name, id });
        const body = enc.encode(a.body ?? "");
        const text = `HTTP/1.1 ${a.code}\r\n` + Object.entries(a.headers ?? {}).map(([k, v]) => `${k}: ${v}\r\n`).join("") + `Content-Length: ${body.length}\r\nConnection: close\r\n\r\n`;
        const b = Cc["@mozilla.org/binaryoutputstream;1"].createInstance(Ci.nsIBinaryOutputStream); b.setOutputStream(out);
        b.writeByteArray([...enc.encode(text), ...body]); close();
        if (a.launch) onLaunch(a.launch);
      } catch (e) { close(); }                      // a visitor who left
    } }, 0, 0, Services.tm.mainThread);
    wait();
  }

  const udp = Cc["@mozilla.org/network/udp-socket;1"].createInstance(Ci.nsIUDPSocket);
  try { udp.init(udpPort, local, principal, true); } catch (e) { web.close(); throw e; }
  udp.asyncListen({
    onPacketReceived(_, p) {
      try {
        const from = p.fromAddr.address;
        if (!allowed(from) || !searches(p.data)) return;
        const ip = nearest(mine, from);
        if (ip) udp.send(from, p.fromAddr.port, enc.encode(found(ip, web.port, id)));
      } catch (e) { report("a search", e); }
    },
    onStopListening() {},
  });
  // every network this computer is on now, and those it comes onto later
  const joined = new Set();
  const look = () => { try {
    Cc["@mozilla.org/network-info-service;1"].getService(Ci.nsINetworkInfoService).listNetworkAddresses({
      onListedNetworkAddresses(all) {
        mine = all.filter(isPrivate);
        for (const ip of mine) if (!joined.has(ip)) try { udp.joinMulticast(GROUP, ip); joined.add(ip); } catch (e) { report("joining " + ip, e); }
        for (const ip of joined) if (!mine.includes(ip)) joined.delete(ip);
      },
      onListNetworkAddressesFailed() {},
    });
  } catch (e) { report("this computer's addresses", e); } };
  if (!local) { look(); Services.obs.addObserver(look, "network:link-status-changed"); }
  return {
    port: web.port,
    stop() { if (!local) Services.obs.removeObserver(look, "network:link-status-changed"); try { udp.close(); } catch (e) {} try { web.close(); } catch (e) {} },
  };
}
