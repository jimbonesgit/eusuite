#!/usr/bin/env python3
"""Pictures of eumail for the store's page (store/README.md): made-up people and mails, a throwaway HOME and
profile, a COPY of the engine, headless (as conversation_test.py; never your install, nothing fetched).

    python3 eumail/desktop/tests/store_shots.py <thunderbird folder> <folder for the pictures>
"""
import json, os, shutil, signal, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import family_door_test as D
from conversation_test import mail

ME = "Robin Hale <robin@harbour.invalid>"; MIA = "Mia Laurent <mia@harbour.invalid>"; TOM = "Tom Okafor <tom@orchard.invalid>"
YUKI = "Yuki Sato <yuki@lantern.invalid>"; CLUB = "Harbour Choir <choir@harbour.invalid>"; SHOP = "Paper & Ink <orders@paperink.invalid>"; ANA = "Ana Ruiz <ana@tram.invalid>"

def main():
    if len(sys.argv) < 3 or not os.path.isfile(os.path.join(sys.argv[1], "thunderbird")): print(__doc__); sys.exit(2)
    engine, to = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]); os.makedirs(to, exist_ok=True)
    root = tempfile.mkdtemp(prefix="eumail-shots-"); run = tempfile.mkdtemp(prefix="eu-", dir="/tmp")
    try:
        home = os.path.join(root, "home"); app = os.path.join(home, ".local/share/eumail"); os.makedirs(app); D.copy_engine(engine, os.path.join(app, "thunderbird"))
        env = dict(os.environ, HOME=home, XDG_RUNTIME_DIR=run, EUMAIL_HOME=app, XDG_DATA_HOME=home + "/.local/share", XDG_CONFIG_HOME=home + "/.config", XDG_CACHE_HOME=home + "/.cache", MOZ_CRASHREPORTER_DISABLE="1")
        for k in ("DBUS_SESSION_BUS_ADDRESS", "DISPLAY", "WAYLAND_DISPLAY"): env.pop(k, None)
        subprocess.run([os.path.join(D.DESKTOP, "install.sh")], env=env, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(app, "layer", "eumail.cfg"), "a") as f: f.write(open(os.path.join(HERE, "store_shots.js")).read())
        profile = os.path.join(app, "profile"); box = os.path.join(profile, "Mail", "pop.example.invalid"); os.makedirs(box); os.makedirs(os.path.join(profile, "Mail", "Local Folders"))
        def m(i, frm, to_, subj, day, time, body, refs=(), read=True): return mail(i, frm, to_, subj, f"{['Mon','Tue','Wed','Thu','Fri','Sat','Sun'][(day + 0) % 7]}, {day} Dec 2026 {time}:00 +0000", body, refs, read=read)
        inbox = [
            m("c1", CLUB, ME, "Summer concert: parts and dates", 11, "18:20", "Dear all,\n\nthe parts for the summer concert are ready. Rehearsals begin on 7 January.\n\nKlara"),
            m("s1", SHOP, ME, "Your notebook is on its way", 12, "09:05", "Two dotted notebooks, sent today."),
            m("t1", TOM, ME, "Apples, again", 13, "16:40", "There are three more crates. Bring the bike trailer?\n\nTom"),
            m("w1", MIA, ME, "Weekend on the island", 14, "10:02", "Hi Robin,\n\nthe cabin is free from the 9th to the 11th. It sleeps four and has a wood stove.\n\nShall I hold it?\nMia"),
            m("w3", TOM, ME, "Re: Weekend on the island", 14, "11:30", "I am in. I can bring the big pot, and apples of course.\n\nTom\n\nOn Monday, Robin wrote:\n> Yes please, hold it!", ["w1", "w2"]),
            m("y1", YUKI, ME, "Lantern workshop photos", 15, "08:12", "They came out beautifully. I put the best twelve in the folder.\n\nYuki", read=False),
            m("a1", ANA, ME, "Tram timetable draft", 15, "13:55", "Could you read the second page before Thursday?\n\nAna", read=False),
            m("w4", MIA, ME, "Re: Weekend on the island", 16, "09:15", "Booked! Here is what I have so far:\n\n- ferry on Saturday at 9:40, we meet at the harbour clock\n- Tom: the big pot, apples\n- me: bread, coffee, the map\n- Robin: cards, and your good torch?\n\nThe forecast says wind on Sunday, so pack something warm.\n\nMia\n\nOn Monday, Tom wrote:\n> I am in. I can bring the big pot, and apples of course.", ["w1", "w2", "w3"], read=False)]
        sent = [m("w2", ME, f"{MIA}, {TOM}", "Re: Weekend on the island", 14, "10:20", "Yes please, hold it!\n\nTom, are you coming too?\n\nRobin", ["w1"])]
        fold = {"Choir": [m("k1", CLUB, ME, "Altos: bar 40", 10, "19:00", "Breathe after the tie, not before it."), m("k2", "Klara Vogt <klara@harbour.invalid>", ME, "Seating for January", 13, "20:10", "A plan is attached.", read=False)],
                "Orchard": [m("o1", TOM, ME, "Pruning day", 9, "07:50", "First dry Saturday in January.")]}
        for n, l in {"Inbox": inbox, "Sent": sent, **fold}.items(): open(os.path.join(box, n), "w").write("".join(l))
        tiles = [dict(id="search", x=0, y=0, w=12, h=1), dict(id="unread", x=0, y=1, w=5, h=5), dict(id="folder1", x=5, y=1, w=7, h=5, uri="mailbox://me@pop.example.invalid/Choir"), dict(id="people", x=0, y=6, w=12, h=7)]
        prefs = dict(D.PREFS); prefs.update({"mail.identity.id1.fullName": "Robin Hale", "mail.identity.id1.useremail": "robin@harbour.invalid", "mail.server.server1.name": "Harbour mail",
            "mail.identity.id1.fcc_folder": "mailbox://me@pop.example.invalid/Sent", "mail.rights.version": 99, "eumail.grid.tiles": json.dumps({"v": 1, "tiles": tiles}), "layout.css.devPixelsPerPx": "1.0"})
        with open(os.path.join(profile, "user.js"), "w") as f:
            for k, v in prefs.items(): f.write(f"user_pref({json.dumps(k)}, {json.dumps(v)});\n")
        tb = subprocess.Popen([os.path.join(home, ".local/bin/eumail"), "--headless"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
        out = os.path.join(profile, "eumail-shots.json"); D.until(lambda: os.path.exists(out), 110)
        try: os.kill(tb.pid, signal.SIGTERM); tb.wait(15)
        except Exception: os.killpg(tb.pid, signal.SIGKILL)
        for n in os.listdir(profile):
            if n.startswith("eumail-") and n.endswith(".png"): shutil.copy(os.path.join(profile, n), to)
        print(open(out).read() if os.path.exists(out) else "no result")
    finally:
        shutil.rmtree(root, ignore_errors=True); shutil.rmtree(run, ignore_errors=True)
if __name__ == "__main__": main()
