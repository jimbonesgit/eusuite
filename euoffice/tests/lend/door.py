#!/usr/bin/env python3
"""The rules of lending a document's tab (desktop/layer/euoffice-family.py, Lender), with a stand-in editor and hosts.
Run: python3 euoffice/tests/lend/door.py"""
import importlib.util, json, os, sys, tempfile

sys.dont_write_bytecode = True
here = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("door", os.path.join(here, "../../desktop/layer/euoffice-family.py"))
door = importlib.util.module_from_spec(spec); spec.loader.exec_module(door)


class World:
    def __init__(self, pins=None, glued=True):
        self.clock, self.tabs, self.did, self.told, self.glued, self.accept = 100.0, [
            {"tab": "doc-1-1", "title": "Report.docx", "path": "/tmp/Report.docx", "lent": False},
            {"tab": "doc-1-2", "title": "", "path": "", "lent": False}], [], [], glued, True
        self.l = door.Lender(self.host, self.editor, lambda: self.clock, pins)

    def editor(self, word, *a):
        if word == "euTabs":
            return json.dumps(self.tabs)
        self.did.append((word, *a[:1]))
        if word == "euLend":
            return "glued" if self.glued else ""
        if word == "euClose":
            self.tabs = [t for t in self.tabs if t["tab"] != a[0]]
        return True

    def host(self, app, say, timeout=3.0):
        self.told.append((app, say["act"]))
        if say["act"] == "offer":
            if not self.accept:
                return {"ok": False}
            self.lease = self.l.answer({"op": "tab", "v": 1, "act": "take", "ticket": json.loads(say["drag"])["ticket"], "host": app, "how": ["glued", "link"]})
            return {"ok": self.lease["ok"]}
        return {"ok": True}

    def say(self, act, **more):
        return self.l.answer({"op": "tab", "v": 1, "act": act, **more})


n = 0
def check(what, yes):
    global n
    n += 1
    print(("ok    " if yes else "WRONG ") + what)
    if not yes:
        sys.exitcode = 1
        raise SystemExit(1)


w = World()
tabs = w.say("list")["tabs"]
check("both tabs are listed, the start screen by name", [t["title"] for t in tabs] == ["Report.docx", "euoffice"] and not tabs[0]["host"])
check("a document's link leads back to it", door.path_of(tabs[0]["link"]) == "/tmp/Report.docx" and door.path_of(tabs[1]["link"]) == "")
check("given to a host, it is laid over it", w.say("give", tab="doc-1-1", host="eumeter")["ok"] and w.lease["how"] == "glued" and ("euLend", "doc-1-1") in w.did)
check("it is in one place only", not w.say("give", tab="doc-1-1", host="euhome")["ok"] and w.say("list")["tabs"][0]["host"] == "eumeter")
lease = w.lease["lease"]
check("a word with another lease is refused", w.say("back", tab="doc-1-1", lease="x" * 32, close=True)["error"] == "no lease" and ("euClose", "doc-1-1") not in w.did)
w.tabs[0]["title"] = "Plan.docx"; w.l.changed()
check("the host hears its new title", w.told[-1] == ("eumeter", "said"))
for _ in range(4):
    w.clock += 10; w.say("here", tab="doc-1-1", lease=lease); w.l.tick()
check("said to be there, it stays", "doc-1-1" in w.l.lent)
w.clock += 16; w.l.tick()
check("a host gone without a word gives it back", "doc-1-1" not in w.l.lent and w.did[-1] == ("euHome", "doc-1-1"))
w.say("give", tab="doc-1-1", host="eumeter"); first = w.lease["lease"]
moved = w.say("take", ticket=first, host="euhome", how=["glued"])
check("dragged on to a third app, the first lets go", moved["ok"] and moved["lease"] != first and ("eumeter", "recall") in w.told and w.say("here", tab="doc-1-1", lease=first)["error"] == "no lease")
check("dropped on euoffice again, it comes home", w.say("offer", drag=json.dumps({"v": 1, "owner": "euoffice", "tab": "doc-1-1", "ticket": moved["lease"]}))["ok"] and "doc-1-1" not in w.l.lent)
check("another app's tab is refused: euoffice hosts none yet", not w.say("offer", drag=json.dumps({"v": 1, "owner": "eumeter", "tab": "a", "ticket": "y" * 32}))["ok"])
w.say("give", tab="doc-1-1", host="eumeter"); w.say("back", tab="doc-1-1", lease=w.lease["lease"], close=True)
check("closed there, it is closed here", w.did[-1] == ("euClose", "doc-1-1") and not any(t["tab"] == "doc-1-1" for t in w.say("list")["tabs"]))
w.say("give", tab="doc-1-2", host="eumeter"); w.tabs = []; w.l.changed()
check("closed from inside its page, the host's tab goes", w.told[-1] == ("eumeter", "closed") and not w.l.lent)

w = World(); w.accept = False
check("a host that does not take it: the ticket is dead", not w.say("give", tab="doc-1-1", host="eumeter")["ok"] and not w.l.tickets)
key = w.l.ticket("doc-1-1"); w.clock += 61
check("a ticket lapses in a minute", w.say("take", ticket=key, host="eumeter")["error"] == "no ticket")
key = w.l.ticket("doc-1-1"); w.say("take", ticket=key, host="eumeter")
check("a ticket works once", w.say("take", ticket=key, host="euhome")["error"] == "no ticket")
check("an unknown host is refused", w.say("take", ticket=key, host="evil")["error"] == "bad host")
check("only a word of the editor's own process is the editor's", (setattr(door, "EDITOR", 42), door.answer({"op": "eu-move"}, 43))[1]["error"] == "unknown")

w = World(glued=False); w.say("give", tab="doc-1-1", host="eumeter")
w.say("place", tab="doc-1-1", lease=w.lease["lease"], shown=True)
check("without eushell it is a link: its own window comes forward", w.lease["how"] == "link" and w.did[-1] == ("euShow", "doc-1-1"))

with tempfile.TemporaryDirectory() as d:
    doc, pins = os.path.join(d, "Kept.docx"), os.path.join(d, "euoffice/lent-pins.json"); open(doc, "w").close()
    w = World(pins); w.tabs[0]["path"] = doc; w.say("give", tab="doc-1-1", host="eumeter")
    pin = w.say("pinned", tab="doc-1-1", lease=w.lease["lease"], on=True)["pin"]
    again = World(pins); again.tabs[0].update(tab="doc-2-7", path=doc)
    check("a pinned document is found after a restart, by its file", again.say("wake", pin=pin, host="eumeter", how=["glued"])["tab"] == "doc-2-7")
    check("by the host it was pinned in, no other", again.say("wake", pin=pin, host="euhome")["error"] == "no pin")
    check("the pins are the person's alone", os.stat(pins).st_mode & 0o77 == 0)
print(f"{n} checks, all ok")
