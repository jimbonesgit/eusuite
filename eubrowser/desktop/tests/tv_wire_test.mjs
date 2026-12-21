// The TV remote's words (layer/tabs/eu-tv-wire.mjs), in any Node: node eubrowser/desktop/tests/tv_wire_test.mjs
import assert from "node:assert/strict";
import * as W from "../layer/tabs/eu-tv-wire.mjs";

// finding
assert.match(W.search(), /^M-SEARCH \* HTTP\/1\.1\r\n[\s\S]*\r\n\r\n$/);
const reply = (loc, st = "urn:dial-multiscreen-org:service:dial:1") => `HTTP/1.1 200 OK\r\nLOCATION: ${loc}\r\nST: ${st}\r\nUSN: uuid:tv-1::urn:x\r\n\r\n`;
assert.deepEqual(W.answer(reply("http://192.168.1.9:8008/d.xml")), { location: "http://192.168.1.9:8008/d.xml", usn: "uuid:tv-1" });
assert.equal(W.answer(reply("http://192.168.1.9/d.xml", "upnp:rootdevice")), null);
assert.equal(W.answer(reply("http://192.168.1.9/").replace("200", "404")), null);
for (const bad of ["https://192.168.1.9/", "http://127.0.0.1/", "http://8.8.8.8/", "http://tv.local/", "http://u@192.168.1.9/", "http://192.168.1.9:99999/", "http://192.168.1.300/", "http://172.32.0.1/", "http://192.168.1.9.evil.com/", "http://192.168.1.9 /", "", null])
  assert.equal(W.local(bad), null, String(bad));
for (const ok of ["http://10.0.0.2", "http://172.16.0.1:80/a?b", "http://169.254.1.1/x"]) assert.equal(W.local(ok), ok);
assert.deepEqual(W.device("<root><device><friendlyName>Living &amp; room\u0007</friendlyName></device></root>", "http://10.0.0.2:8060/dial/"), { name: "Living & room", app: "http://10.0.0.2:8060/dial/YouTube" });
assert.equal(W.device("<root/>", "http://evil.com/"), null);
assert.deepEqual(W.app('<service xmlns="urn:x"><name>YouTube</name><state>running</state><additionalData><screenId>ab-C_9</screenId></additionalData></service>'), { running: true, screen: "ab-C_9" });
assert.deepEqual(W.app("<service><name>YouTube</name><state>stopped</state></service>"), { running: false, screen: null });
assert.equal(W.app("<service><name>Netflix</name></service>"), null);
assert.equal(W.app("<service><name>YouTube</name><additionalData><screenId>a&amp;b</screenId></additionalData></service>").screen, null);

// one TV, one row (eutube's Dial.oneEach): a TV that answers for its app and for itself is one, the sure one first
assert.equal(W.maker("<root><device><manufacturer> SmartTube </manufacturer></device></root>"), "SmartTube");
assert.equal(W.sure("<root><device><manufacturer>smarttube</manufacturer></device></root>", { screen: null }), true);
assert.equal(W.sure("<root><device><manufacturer>Maker</manufacturer></device></root>", { screen: "abc" }), true);
assert.equal(W.sure("<root><device><manufacturer>Maker</manufacturer></device></root>", { screen: null }), false);
assert.equal(W.sure("<root/>", null), false);
const receiver = { usn: "uuid:cast", name: "Sitting room TV", app: "http://192.168.1.9:8008/apps/YouTube", sure: false };
const ours = { usn: "uuid:st", name: "eutube", app: "http://192.168.1.9:8090/apps/YouTube", sure: true };
const other = { usn: "uuid:other", name: "Bedroom", app: "http://192.168.1.12:8008/apps/YouTube", sure: false };
assert.deepEqual(W.oneEach([receiver, other, ours]), [{ ...ours, also: [receiver.app] }, { ...other, also: [] }]);
assert.deepEqual(W.oneEach([receiver]), [{ ...receiver, also: [] }], "the receiver alone is still a row");
assert.deepEqual(W.oneEach(W.oneEach([receiver, ours])), [{ ...ours, also: [receiver.app] }], "done twice it is the same");
assert.deepEqual(W.oneEach([{ ...receiver, app: "http://192.168.1.90:8008/apps/YouTube" }, ours]).length, 2, "192.168.1.9 and 192.168.1.90 are two TVs");
assert.deepEqual(W.oneEach([]), []);

// linking
assert.equal(W.code("123 456 789 012"), "123456789012"); assert.equal(W.code("12 34"), null); assert.equal(W.code("12345678x"), null);
assert.deepEqual(W.screen('{"screen":{"screenId":"s1","loungeToken":"t1","name":"TV"}}'), { id: "s1", name: "TV", token: "t1" });
assert.equal(W.screen('{"screen":{"screenId":"s1"}}'), null); assert.equal(W.screen("<html>"), null);
assert.equal(W.token('{"screens":[{"screenId":"x","loungeToken":"no"},{"screenId":"s1","loungeToken":"yes"}]}', "s1"), "yes");
assert.equal(W.token('{"screens":[{"screenId":"x","loungeToken":"no"},{"screenId":"y","loungeToken":"no"}]}', "s1"), null);
const q = o => Object.fromEntries(new URLSearchParams(W.bind({ id: "me", name: "eubrowser & co", token: "t", rid: 7, ...o })));
assert.equal(q({}).RID, "7"); assert.equal(q({}).SID, undefined); assert.equal(q({}).name, "eubrowser & co"); assert.equal(q({}).device, "REMOTE_CONTROL");
assert.deepEqual([q({ sid: "S", gsession: "G", listen: true, last: 4 })].map(x => [x.RID, x.AID, x.SID, x.gsessionid, x.TYPE])[0], ["rpc", "4", "S", "G", "xmlhttp"]);

// commands
assert.deepEqual(W.command({ play: "dQw4w9WgXcQ", at: 12.9 }, 0), { count: "1", ofs: "0", req0__sc: "setPlaylist", req0_videoId: "dQw4w9WgXcQ", req0_currentTime: "12", req0_currentIndex: "0", req0_videoIds: "dQw4w9WgXcQ" });
assert.deepEqual(W.command({ seek: 0 }, 3), { count: "1", ofs: "3", req0__sc: "seekTo", req0_newTime: "0" });
assert.equal(W.command({ volume: 140 }, 0).req0_volume, "100"); assert.equal(W.command({ volume: 0 }, 0).req0_volume, "0");
assert.equal(W.command("pause", 0).req0__sc, "pause"); assert.equal(W.command("stop", 0).req0__sc, "stopVideo"); assert.equal(W.command({ add: "a" }, 0).req0__sc, "addVideo");

// what the TV says, in pieces of any size
const stream = '52\n[[0,["c","SID]1","",8]],[1,["S","G1"]]]\n99\n[[2,["nowPlaying",{"videoId":"dQw4w9WgXcQ","currentTime":"12.5","duration":"200","state":"1","note":"a \\"[ b"}]]]\n[[3,["noop"]],[4,["onVolumeChanged",{"volume":"30","muted":"false"}]]]';
for (const size of [1, 7, 1000]) {
  const feed = W.chunks(), got = [];
  for (let i = 0; i < stream.length; i += size) got.push(...feed(stream.slice(i, i + size)));
  assert.deepEqual(got.map(m => [m.index, m.name]), [[0, "c"], [1, "S"], [2, "nowPlaying"], [3, "noop"], [4, "onVolumeChanged"]]);
  assert.equal(got[0].args[0], "SID]1");
  assert.deepEqual(W.heard(got[2]), { phase: "playing", at: 12.5, long: 200, video: "dQw4w9WgXcQ" });
  assert.equal(W.heard(got[3]), null); assert.deepEqual(W.heard(got[4]), { volume: 30 });
}
assert.deepEqual(W.heard({ name: "nowPlaying", args: [] }), { phase: "idle", at: 0, long: 0, video: null });
assert.deepEqual(W.heard({ name: "loungeScreenDisconnected", args: [] }), { gone: true });

// this computer's side
const V = "dQw4w9WgXcQ";
for (const a of [`https://www.youtube.com/watch?v=${V}&t=3`, `https://youtu.be/${V}?si=x`, `https://m.youtube.com/shorts/${V}`, `https://www.youtube.com/live/${V}`, `https://music.youtube.com/watch?v=${V}`]) assert.equal(W.video(a), V, a);
for (const a of ["https://www.youtube.com/", "https://www.youtube.com/watch?v=short", `https://youtube.com.evil.org/watch?v=${V}`, `file:///watch?v=${V}`, "", null]) assert.equal(W.video(a), null, String(a));
assert.equal(W.clock(75), "1:15"); assert.equal(W.clock(3675), "1:01:15"); assert.equal(W.clock(0), "0:00");
assert.equal(W.stands({ phase: "playing", at: 10, long: 12 }, 5000), 12); assert.equal(W.stands({ phase: "paused", at: 10, long: 0 }, 5000), 10);
console.log("tv wire: all ok");
