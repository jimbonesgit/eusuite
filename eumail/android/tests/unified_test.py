#!/usr/bin/env python3
"""eumail: judges "every account's Starred, Drafts, Sent, Archive, Spam and Trash together" (docs/EUMAIL.md §25).

    unified_test.py <what UnifiedTest.kt printed> <the accounts file it was given> <thunderbird-android source>

Three made-up accounts, each a mail store of its own in memory, built with Thunderbird's own table definitions
(StoreSchemaDefinition.java) and asked with Thunderbird's own three questions, taken from its source as they stand
(the mail list, the mail list as conversations, a figure), with what EumailUnified asks of each account put in.
Run by unified_test.sh. Nothing is asked of any server; no mail here is anyone's.
"""
import re, sqlite3, sys

out, accounts_file, src = sys.argv[1:4]
STORAGE = src + "/legacy/storage/src/main/java/com/fsck/k9/storage/"
failed = []; passed = 0


def check(what, ok, detail=""):
    global passed
    if ok: passed += 1
    else: failed.append(what + (": " + str(detail) if detail else "")); print("FAILED", what, detail)


# ── Thunderbird's own tables and questions, as they stand in its source ──
schema = open(STORAGE + "StoreSchemaDefinition.java", encoding="utf-8").read()


def table(name):
    m = re.search(r'db\.execSQL\("(CREATE TABLE %s \(.*?\))"\);' % name, schema, re.S)
    assert m, f"Thunderbird's definition of the table {name} moved"
    return re.sub(r'"\s*\+\s*"', "", m.group(1)).replace('\\"', '"')


def question(path, after):
    text = open(STORAGE + "messages/" + path, encoding="utf-8").read()
    at = text.index(after)
    a = text.index('"""', at) + 3
    return text[a:text.index('"""', a)]


LIST = question("RetrieveMessageListOperations.kt", "fun <T> getMessages(")
THREADS = question("RetrieveMessageListOperations.kt", "fun <T> getThreadedMessages(")
COUNT = question("RetrieveFolderOperations.kt", "private fun getMessageCount(")
for q, words in ((LIST, ("$selection", "$sortOrder")), (THREADS, ("$selection", "$orderBy")), (COUNT, ("$condition", "$where"))):
    for w in words: assert w in q, f"Thunderbird's question no longer has {w}: mend this test"

# ── the made-up accounts. Folder numbers collide across accounts on purpose: 1 is Harbour's inbox and Quay's Sent. ──
#    name → (folders {number: name}, what the ACCOUNT names: drafts sent archive spam trash)
ACCOUNTS = {
    "harbour": ({1: "INBOX", 2: "Drafts", 3: "Sent", 4: "Archive", 5: "Spam", 6: "Trash", 7: "Choir"},
                dict(drafts=2, sent=3, archive=4, spam=5, trash=6)),
    # Quay names a folder called Quarantine as its spam, has a folder called "Archive" it does NOT name as its
    # archive, and an old folder called "Sent Items" that is not its Sent.
    "quay": ({1: "Sent", 2: "INBOX", 3: "Trash", 4: "Drafts", 5: "Sent Items", 6: "Quarantine", 7: "Archive"},
             dict(drafts=4, sent=1, archive=None, spam=6, trash=3)),
    # Gull has only an inbox and drafts.
    "gull": ({1: "INBOX", 2: "Drafts", 3: "Sent", 4: "Trash"},
             dict(drafts=2, sent=None, archive=None, spam=None, trash=None)),
}
KINDS = ["STARRED", "DRAFTS", "SENT", "ARCHIVE", "SPAM", "TRASH"]
given = {}
for line in open(accounts_file):
    p = line.split()
    if p: given[p[0]] = dict(zip(("drafts", "sent", "archive", "spam", "trash"), (None if x == "-" else int(x) for x in p[1:])))
check("the accounts file is the one judged here", given == {k: v[1] for k, v in ACCOUNTS.items()}, given)

stores, mails = {}, {}
for name, (folders, named) in ACCOUNTS.items():
    db = sqlite3.connect(":memory:")
    for t in ("folders", "messages", "threads"): db.execute(table(t))
    rows = []
    for fid, fname in folders.items():
        db.execute("INSERT INTO folders (id, name, integrate, visible) VALUES (?, ?, ?, 1)", (fid, fname, 1 if fname == "INBOX" else 0))
        # in every folder: unread, read, starred and unread, starred and read, one deleted, one empty placeholder
        for n, (read, flagged, deleted, empty) in enumerate(((0, 0, 0, 0), (1, 0, 0, 0), (0, 1, 0, 0), (1, 1, 0, 0), (0, 1, 1, 0), (0, 1, 0, 1))):
            mid = fid * 100 + n
            db.execute("INSERT INTO messages (id, folder_id, uid, subject, date, internal_date, read, flagged, deleted, empty) "
                       "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", (mid, fid, f"u{mid}", f"{name} {fname} {n}", mid, mid, read, flagged, deleted, empty))
            db.execute("INSERT INTO threads (id, message_id, root) VALUES (?, ?, ?)", (mid, mid, mid))
            rows.append(dict(id=mid, folder=fid, read=read, flagged=flagged, live=not deleted and not empty))
    stores[name], mails[name] = db, rows


def expected(kind, name):
    """The mail that belongs in the kind for one account, said from the made-up data alone."""
    named = ACCOUNTS[name][1]
    live = [m for m in mails[name] if m["live"]]
    if kind == "STARRED":
        return {m["id"] for m in live if m["flagged"] and m["folder"] not in (named["trash"], named["spam"])}
    folder = named[kind.lower()]
    return {m["id"] for m in live if folder is not None and m["folder"] == folder}


def ask(name, selection, args, threaded=False):
    q = (THREADS if threaded else LIST).replace("$selection", selection).replace("$sortOrder", "date DESC").replace("$orderBy", "aggregated.date DESC")
    return [(r[0], r[2]) for r in stores[name].execute(q, args)]   # (mail, the folder it is in)


def unread(name, selection, args):
    q = COUNT.replace("$condition", "messages.read = 0").replace("$where", f"AND ({selection})")
    return stores[name].execute(q, args).fetchone()[0]


# ── what UnifiedTest.kt printed ──
lines = [l.rstrip("\n").split("\t") for l in open(out, encoding="utf-8")]
asked = {(l[1], l[2]): l for l in lines if l[0] == "ASK"}
handed = {l[1]: l for l in lines if l[0] == "HANDED"}
kind_lines = {l[1]: l for l in lines if l[0] == "KIND"}


def args_of(text): return [a for a in text.split("|")] if text else []


# 1 · each kind holds exactly the mail of that folder from every account, and none else
for kind in KINDS:
    for name in ACCOUNTS:
        l = asked.get((kind, name))
        check(f"{kind} is asked of {name}", l is not None)
        if not l: continue
        check(f"{kind}: what is asked of {name} is asked of that account alone", l[3] == name, l[3])
        sel, args = l[4], args_of(l[5] if len(l) > 5 else "")
        want = expected(kind, name)
        got = ask(name, sel, args)
        check(f"{kind} of {name}: exactly its mail (the list)", {g[0] for g in got} == want and len(got) == len(want), (sorted(g[0] for g in got), sorted(want)))
        got_t = ask(name, sel, args, threaded=True)
        check(f"{kind} of {name}: exactly its mail (as conversations)", {g[0] for g in got_t} == want, (sorted(g[0] for g in got_t), sorted(want)))
        # 2 · every row is in a folder of ITS account: the folder the account names for the kind. That number and
        #     the account are what Thunderbird acts on (MessageReference), so an action goes to the mail's own account.
        if kind != "STARRED":
            folder = ACCOUNTS[name][1][kind.lower()]
            check(f"{kind} of {name}: every row is in the folder the account names", all(g[1] == folder for g in got), got)
        else:
            named = ACCOUNTS[name][1]
            check(f"STARRED of {name}: nothing binned, nothing spam", all(g[1] not in (named["trash"], named["spam"]) for g in got), got)
    whole = sum(len(expected(kind, n)) for n in ACCOUNTS)
    check(f"{kind}: made-up data has mail for it", whole > 0)

# what the accounts' numbers colliding would do if one account's answer were asked of another
l = asked.get(("SENT", "harbour"))
if l:
    wrong = {g[0] for g in ask("quay", l[4], args_of(l[5] if len(l) > 5 else ""))}
    check("the trap is real: Harbour's Sent number is another folder in Quay", wrong != expected("SENT", "quay") and len(wrong) > 0, wrong)
check("a folder only NAMED Archive is not the account's archive", expected("ARCHIVE", "quay") == set() and
      ask("quay", asked[("ARCHIVE", "quay")][4], args_of(asked[("ARCHIVE", "quay")][5])) == [] if ("ARCHIVE", "quay") in asked else False)
check("an account with no Sent gives nothing to Sent", ("SENT", "gull") in asked and ask("gull", asked[("SENT", "gull")][4], args_of(asked[("SENT", "gull")][5])) == [])
check("a starred mail in a folder of the person's own is among the starred", 702 in expected("STARRED", "harbour") and
      ("STARRED", "harbour") in asked and 702 in {g[0] for g in ask("harbour", asked[("STARRED", "harbour")][4], args_of(asked[("STARRED", "harbour")][5]))})

# 3 · the search that is handed around: every account, not a search the person typed, and by itself it finds nothing
for kind in KINDS:
    l = handed.get(kind)
    check(f"{kind}: a search is handed around", l is not None)
    if not l: continue
    check(f"{kind}: it is over every account", l[2] == "true", l[2])
    check(f"{kind}: it is not a typed search", l[3] == "false", l[3])
    for name in ACCOUNTS:
        check(f"{kind}: by itself it lists nothing of {name}", ask(name, l[4], args_of(l[5])) == [] and ask(name, l[4], args_of(l[5]), True) == [])
        check(f"{kind}: by itself it counts nothing of {name}", unread(name, l[4], args_of(l[5])) == 0)

# 4 · figures: the unread mail of those folders, as each account's own row says it, summed; Starred says none
for kind in KINDS:
    k = kind_lines.get(kind)
    check(f"{kind}: its line", k is not None)
    if not k: continue
    check(f"{kind}: its id finds it again", k[3] == kind, k[3])
    check(f"{kind}: a figure {'is not' if kind == 'STARRED' else 'is'} shown", k[4] == ("false" if kind == "STARRED" else "true"), k[4])
    check(f"{kind}: its row's number is no folder's", int(k[5]) < 0, k[5])
    if kind == "STARRED": continue
    total = 0; want = 0
    for name in ACCOUNTS:
        l = asked[(kind, name)]
        total += unread(name, l[4], args_of(l[5] if len(l) > 5 else ""))
        folder = ACCOUNTS[name][1][kind.lower()]
        own_row = stores[name].execute("SELECT COUNT(id) FROM messages WHERE empty = 0 AND deleted = 0 AND read = 0 AND folder_id = ?", (folder,)).fetchone()[0] if folder else 0
        want += own_row
    check(f"{kind}: the figure is the accounts' own rows summed", total == want and want > 0, (total, want))
check("row numbers differ", len({kind_lines[k][5] for k in KINDS if k in kind_lines}) == len(KINDS))
check("ids differ and none is Thunderbird's own", len({kind_lines[k][2] for k in KINDS if k in kind_lines}) == len(KINDS) and
      all(kind_lines[k][2] not in ("unified_folders", "new_messages", "unified_inbox") for k in KINDS if k in kind_lines))
theirs = [l for l in lines if l[0] == "THEIRS"]
check("Thunderbird's own Unified Inbox and any other search are not ours", theirs and theirs[0][1:] == ["null", "null", "null"], theirs)

# 5 · the order: by use, never by name
order = [l for l in lines if l[0] == "ORDER"][0][1].split(",")
check("the order is Starred, Drafts, Sent, Archive, Spam, Trash", order == KINDS, order)
check("the order is not by name", order != sorted(order))

# 6 · one account: nothing is added
shown = {l[1]: l[2] for l in lines if l[0] == "SHOWN"}
check("no account, one account: no unified folders", shown.get("0") == "false" and shown.get("1") == "false", shown)
check("two accounts or more: they are there", shown.get("2") == "true" and shown.get("3") == "true", shown)

# 7 · actions act in the mail's own account: Thunderbird's own lines that do it are still there
def has(rel, text): return text in open(src + "/" + rel, encoding="utf-8").read()
HOME = "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageHomeActivity.kt"
check("a mail opens in the account it is in", has(HOME, "val account = accountManager.getAccount(messageReference.accountUuid) ?: error(\"Account not found\")"))
check("a draft opens in the composer when it is in ITS account's drafts", has(HOME, "if (draftsFolderId != null && folderId == draftsFolderId) {") and has(HOME, "MessageActions.actionEditDraft(this, messageReference)"))
check("a reply is written from the account the mail is in", has("legacy/ui/legacy/src/main/java/com/fsck/k9/activity/MessageCompose.java", "relatedMessageReference.getAccountUuid() :"))
check("each row of a list carries its own account", has("legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagelist/MessageListLoader.kt", "loadMessageListForAccount(account, config)"))

print(f"unified: {passed} passed, {len(failed)} failed")
sys.exit(1 if failed else 0)
