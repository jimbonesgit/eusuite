package com.eumeter.desk

import org.json.JSONArray
import org.json.JSONObject

/**
 * SHARED TABS, THE WORDS EVERY FAMILY APP ANSWERS beside its owner's and host's own
 * (docs/SHARED_TABS.md §4, §13). One `tab` line on an app's family socket comes here first:
 *
 *   offer {drag}         a tab let go over this app (or "Move to…" chosen in its owner): taken as a guest,
 *                        or, when the tab is this app's own, brought home
 *   list                 → {tabs: [{tab, title, link, host}]}: this app's tabs that may be handed over (euhome)
 *   give {tab, host}     this app hands one of them to [host], as "Move to…" would (euhome's "Bring here")
 *   again {tab, link, title, host}   a tab of this app's that was shown in [host] and closed there is wanted back
 *                        (the host's Ctrl+Shift+T, docs/SHARED_TABS.md §30) → {drag}: what the host takes it by, as a
 *                        drop. The tab still open here goes as it is; one closed is opened again from its link where
 *                        the app can ([again]); neither: `closed`, and the host says so, opening nothing else
 *
 * Every other `tab` word is the owner's ([TabLender]) or the host's ([TabGuests]).
 */
object TabDoor {
    fun answer(req: JSONObject, me: String, lender: TabLender?, take: ((String) -> Unit)?, listed: (() -> List<TabLender.Tab>)? = null, guests: TabGuests? = null,
               /** A closed tab of this app's opened again from its link, to be lent: its id, offered to [lender]; null: it cannot. */
               again: ((link: String, title: String) -> String?)? = null): JSONObject? {
        when (req.optString("act")) {
            "offer" -> {
                val text = req.optString("drag")
                // ANOTHER PROGRAM'S WINDOW held in a tab, passed on from another family app's strip (docs/SHARED_TABS.md §22):
                // the host takes it by eushell's ticket (eu-look HostTabs)
                if (EuShell.windowDrag(text) != null) { val t = take ?: return FamilySocket.err("hosts nothing"); t(text); return FamilySocket.ok(me) }
                val d = TabWire.Drag.parse(text) ?: return FamilySocket.err("bad drag")
                if (d.owner == me) return if (lender?.droppedHome(d) == true) FamilySocket.ok(me) else FamilySocket.ok(me).put("home", false)
                val t = take ?: return FamilySocket.err("hosts nothing")
                t(text)
                return FamilySocket.ok(me)
            }
            "list" -> {
                val l = lender ?: return FamilySocket.ok(me).put("tabs", JSONArray())
                val tabs = (listed?.invoke() ?: l.tabs()).map { t ->
                    JSONObject().put("tab", t.id).put("title", t.title).put("link", t.link).put("host", l.hostOf(t.id) ?: JSONObject.NULL)
                }
                return FamilySocket.ok(me).put("tabs", JSONArray(tabs))
            }
            "give" -> {
                val l = lender ?: return FamilySocket.err("lends nothing")
                val host = req.optString("host").takeIf { TabWire.isApp(it) && it != me } ?: return FamilySocket.err("bad host")
                return if (offerTo(host, me, req.optString("tab"), l)) FamilySocket.ok(me) else FamilySocket.err("not taken")
            }
            "again" -> {
                val l = lender ?: return FamilySocket.err("lends nothing")
                req.optString("host").takeIf { TabWire.isApp(it) && it != me } ?: return FamilySocket.err("bad host")
                val link = req.optString("link").takeIf { TabWire.link(it, me) != null } ?: return FamilySocket.err("bad link")
                val open = listed?.invoke() ?: l.tabs()
                val id = (open.firstOrNull { it.id == req.optString("tab") } ?: open.firstOrNull { it.link == link })?.id
                    ?: again?.invoke(link, TabWire.title(req.optString("title")))?.takeIf { TabWire.isTab(it) }
                    ?: return FamilySocket.err("closed")
                l.hostOf(id)?.let { return FamilySocket.err("elsewhere").put("host", it) }
                val ticket = l.ticket(id) ?: return FamilySocket.err("closed")
                return FamilySocket.ok(me).put("drag", TabWire.Drag(me, id, ticket).text())
            }
        }
        // the owner's words (take, wake, here, pinned, back, place), then the host's (recall, said, closed)
        return lender?.answer(req)?.takeUnless { it.optString("error") == "bad tab" && guests != null } ?: guests?.answer(req) ?: FamilySocket.err("unknown")
    }

    /** [tab] of [me] handed to [host]: a ticket made for it, offered to the host. */
    fun offerTo(host: String, me: String, tab: String, lender: TabLender): Boolean {
        val ticket = lender.ticket(tab) ?: return false
        val d = TabWire.Drag(me, tab, ticket)
        val ok = offer(host, d)
        if (!ok) lender.cancel(ticket)
        return ok
    }

    /** A drag let go over [host]'s window, or "Move to…": the host is asked to take it. */
    fun offer(host: String, d: TabWire.Drag): Boolean =
        FamilySocket.ask(socket(host), JSONObject().put("op", TabWire.OP).put("v", TabWire.VERSION).put("act", "offer").put("drag", d.text()), 3_000)?.optBoolean("ok") == true

    /** The family apps that take tabs now (they answer `hello` with `tab`), [me] left out. */
    fun hosts(me: String): List<String> = com.eumeter.common.EuApps.ALL.map { it.name }.filter { it != me && socket(it).exists() }.filter { h ->
        FamilySocket.ask(socket(h), JSONObject().put("op", "hello"), 500)?.optJSONArray("offers")?.let { o -> (0 until o.length()).any { o.optString(it) == TabWire.OP } } == true
    }

    /**
     * An app's door for tabs: its family socket (eubrowser's is served by its layer, EubrowserFamily.sys.mjs);
     * eumail's family socket is its MailExtension's helper, so its tabs have a door of their own (EumailTabs.sys.mjs).
     */
    fun socket(app: String): java.io.File = if (app == "eumail") java.io.File(XdgPaths.socket(app).parentFile, "eumail-tabs.sock") else XdgPaths.socket(app)
}
