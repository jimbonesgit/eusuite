// eushell: one eu family app's tab inside another (docs/SHARED_TABS.md).
//
// An OWNER app asks that a window of its own be laid over a page; a HOST app
// says where, in a window of its own. Both name the same key, which only they
// two know. Until both have asked, nothing happens; when either says it is
// over, leaves the bus or closes its window, the owner's window is an
// ordinary window again.
// Unless the host closed it on purpose (`ending`, §25): then what was in it
// is closing too, and is not shown again on its way out (LINGER_MS).
//
// Who may ask: programs of the family, told by the file they run from (the
// kernel's word, /proc/<pid>/exe). What they may ask: only for windows of
// their own process. No network, no settings, no files but that one link.
//
// Two doors, the same words: the session bus (the JVM apps), and a socket of
// its own, $XDG_RUNTIME_DIR/eu/eushell.sock, one JSON line in and one out
// (eubrowser and eumail: a Mozilla program has no bus of its own to ask on).
// Either way the asker is known by the kernel (the bus's and the socket's own
// word for its process), and what it asked for ends when its line does.

import Clutter from 'gi://Clutter';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import GObject from 'gi://GObject';
import Graphene from 'gi://Graphene';
import Meta from 'gi://Meta';
import Mtk from 'gi://Mtk';
import St from 'gi://St';
import GShell from 'gi://Shell';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';

/**
 * LOCKED (docs/SHARED_TABS.md §24, Jim 2026-12-02: "eumail had left its tab" after the computer was locked). GNOME turns
 * every extension off when the screen locks unless it says it may stay ("session-modes" in metadata.json), and on again
 * after; turned off, eushell gave every held window back, and on again it knew nothing of them. It now stays on through
 * the lock (and so through a suspend, which locks first) for one reason: what is in a tab stays in its tab. While the
 * screen is locked it keeps only that: pages keep their places (under the lock screen, never over it: windows are
 * always below the shell's own lock screen) and the asks that keep a tab alive are answered. Nothing is focused, raised,
 * started, brought in, listed or asked to close, and no tab is chosen. Turned off for real (the person turns it off,
 * logs out), every window is given back as before.
 */
const locked = () => Main.sessionMode.isLocked;

/** What a family program may not ask while the screen is locked: anything that shows, starts, lists or closes. */
const NOT_WHILE_LOCKED = new Set(['launch', 'raise', 'adopt', 'others', 'close', 'from']);

const NAME = 'com.eumeter.eushell';
const PATH = '/com/eumeter/eushell';
const XML = `<node><interface name="${NAME}"><method name="Say">
  <arg type="s" name="ask" direction="in"/><arg type="s" name="answer" direction="out"/>
</method></interface></node>`;

const MAX_PAGES = 64;

/**
 * CLOSING A WINDOW CLOSES WHAT IS IN IT (docs/SHARED_TABS.md §25, Jim 2026-12-02: "so just closes everything that's in
 * the window you hit x on"). A host closing on purpose says `ending` for each page it holds before it lets go (and an owner
 * closing its own page may say it too): from then, a page let go for any reason (the host's window gone, `drop`, the
 * asker's line ended) does NOT give its window back on screen. The window is kept out of sight and out of the window list
 * (LINGER) until it goes away, as its program is closing it; shown at once where it was if a dialog of its own opens (a
 * question must be seen and answered), and shown where it was after LINGER_MS if it is still there (its program refused or
 * hung: never lost). A host that crashes or is killed never said `ending`: its windows are given back as before.
 */
const LINGER_MS = 8000;
const KEY = /^[A-Za-z0-9_-]{16,64}$/;

/**
 * THE EDGES ARE THE WINDOW'S (docs/SHARED_TABS.md §29, Jim 2026-12-04: "when one window is housed as a tab in another,
 * the edge and corner resize drags should be owned by the window not the tab"). A page is laid over its host's page area,
 * which reaches the host's left, right and bottom edges, and is drawn above the host: so its own resize borders stood over
 * the host's, and a drag at the host's edge or corner resized the page (mutter's grab on the page, laid back at once by
 * [Page.layNow]), never the host. Mutter starts no second grab while one is on and ends none it was not asked to end, so
 * the page must never get that press:
 *  - its window takes the pointer only inside its own frame: the margin round it (a Wayland window's shadow and the resize
 *    border in it, mutter's invisible borders round an X11 frame) is clipped off its actor, which also takes it out of
 *    what the pointer can hit; there the host's own border (or whatever is below) is found, as with nothing laid; and
 *    because the pointer coming from inside the page still finds the page there (Clutter does not look again while it
 *    stays where it found it), the shell covers that margin, where it lies beyond the host's edges, with the host's
 *    edges: a press there resizes the host ([Page.edges]);
 *  - a window that resizes from just inside its edges (an undecorated X11 window: the family's one-bar windows, eu-look
 *    EuWindowEdges, 5 px, 12 px corners) has those few pixels covered at the host's edges by the shell, where a press
 *    resizes the host ([Page.edges]); the host's own such edges, under the page, count the same;
 *  - the keyboard's resize (Alt+F8) and the window menu's Resize, asked for a page, resize its host.
 * The page then follows its host, as it always did. Moving a window by its own title bar is untouched (§22).
 */
const EDGE = 5;
const CORNER = 12;
const OUTSIDE = 16;
const RESIZE_OPS = new Set([
    Meta.GrabOp.RESIZING_N, Meta.GrabOp.RESIZING_NE, Meta.GrabOp.RESIZING_E, Meta.GrabOp.RESIZING_SE,
    Meta.GrabOp.RESIZING_S, Meta.GrabOp.RESIZING_SW, Meta.GrabOp.RESIZING_W, Meta.GrabOp.RESIZING_NW,
    Meta.GrabOp.KEYBOARD_RESIZING_UNKNOWN, Meta.GrabOp.KEYBOARD_RESIZING_N, Meta.GrabOp.KEYBOARD_RESIZING_NE,
    Meta.GrabOp.KEYBOARD_RESIZING_E, Meta.GrabOp.KEYBOARD_RESIZING_SE, Meta.GrabOp.KEYBOARD_RESIZING_S,
    Meta.GrabOp.KEYBOARD_RESIZING_SW, Meta.GrabOp.KEYBOARD_RESIZING_W, Meta.GrabOp.KEYBOARD_RESIZING_NW,
]);

// The family's programs, by the path they run from (install-desktop.sh, eubrowser/ and eumail/desktop/install.sh).
// Those under /opt belong to root; the two Mozilla ones are in the person's own home.
const IN_OPT = ['eumeter', 'eusync', 'eufiles', 'euview', 'euweather', 'eumessages', 'eutime', 'eusafe', 'eubooks', 'euhome', 'eucalendar', 'eustudio', 'eureferences'].map(n => `/opt/${n}/bin/${n}`);
const HOME = GLib.get_home_dir();
const PROGRAMS = new Set([
    ...IN_OPT,
    '/opt/euoffice/bin/coda-qt',
    `${HOME}/.local/share/eubrowser/firefox/firefox`, `${HOME}/.local/share/eubrowser/firefox/firefox-bin`,
    `${HOME}/.local/share/eumail/thunderbird/thunderbird`, `${HOME}/.local/share/eumail/thunderbird/thunderbird-bin`,
]);

/** How long a place eubrowser asked eusafe from is good for (an eusafe being started takes seconds). */
const FROM_MS = 20000;

/** The family app a program file is, by the same list ('' for none). */
function appOfProgram(path) {
    const opt = /^\/opt\/([a-z]+)\/bin\/([a-z-]+)$/.exec(path);
    if (opt)
        return opt[2] === 'coda-qt' ? 'euoffice' : opt[1];
    if (path.includes('/eubrowser/firefox/'))
        return 'eubrowser';
    if (path.includes('/eumail/thunderbird/'))
        return 'eumail';
    return '';
}

/** One page: the owner's window over a place in the host's. */
class Page {
    constructor(shell, key) {
        this.shell = shell;
        this.key = key;
        this.owner = null;   // {sender, pid, window}
        this.host = null;    // {sender, pid, window, title, left, top, right, bottom, shown}
        this.guestWin = null;
        this.hostWin = null;
        this.signals = [];
        this.was = null;     // the guest's own place before it was laid: given back
        this.focus = false;  // the guest takes the keyboard when next shown (the person chose its tab)
        this.holding = [];   // UNSEEN: signals keeping a window born for a page out of sight until it is laid
        this.fresh = false;  // just hooked: shown only once it stands where it is laid (never seen moving there)
        this.ending = false; // its host (or owner) closes it on purpose: let go, its window is never shown again (LINGER)
        this.edgeBox = null; // THE EDGES ARE THE WINDOW'S: the host's edges over the page, where a press resizes the host
        this.edgeKey = '';
        this.edgeBind = null;
    }

    /**
     * UNSEEN (2026-12-01, Jim: eumail started for eubrowser's tab "jumps open, dances around, closes"): an owner
     * started only to be a page (`unseen`) asks before its window exists. That window is kept out of sight and out
     * of the window list from the moment it is made until the page is laid; given up first (the owner drops the
     * page, leaves, or the host never comes), it is an ordinary window again where the desktop put it.
     */
    hold(win) {
        if (this.holding.length || !win)
            return;
        this.shell.unlinger(win, false);
        const off = () => {
            try {
                win.get_compositor_private()?.hide();
            } catch (e) {}
        };
        this.holding.push([win, win.connect('shown', off)]);
        this.holding.push([win, win.connect('unmanaging', () => {
            this.unhold(false);
            if (this.guestWin === win)
                this.guestWin = null;
        })]);
        const actor = win.get_compositor_private();
        if (actor)
            this.holding.push([actor, actor.connect('notify::visible', () => actor.visible && !this.laid && off())]);
        off();
        win.hide_from_window_list();
        this.was ??= {rect: null, max: false};
    }

    unhold(show) {
        const win = this.guestWin;
        for (const [o, id] of this.holding) {
            try {
                o.disconnect(id);
            } catch (e) {}
        }
        const had = this.holding.length > 0;
        this.holding = [];
        if (had && show && win?.get_compositor_private()) {
            win.show_in_window_list();
            win.get_compositor_private().show();
        }
    }

    /** Looks for the two windows again and lays the one over the other, when both are there. */
    update() {
        // a window once found is kept while it lives (a Wayland window is found by its title, which changes);
        // the host's is looked for again at each ask of its own (its title then is the one to go by)
        const alive = w => !!w?.get_compositor_private();
        const hostWin = (this.host && this.shell.find(this.host)) ?? (alive(this.hostWin) ? this.hostWin : null);
        const guestWin = alive(this.guestWin) || (this.guestWin && this.holding.length) ? this.guestWin : this.owner && this.shell.find(this.owner, this);
        if (hostWin !== this.hostWin || guestWin !== this.guestWin) {
            this.unhook();
            if (guestWin !== this.guestWin)
                this.unhold(true);
            this.hostWin = hostWin ?? null;
            this.guestWin = guestWin ?? null;
            if (this.hostWin && this.guestWin && this.hostWin !== this.guestWin)
                this.hook();
        }
        // UNSEEN: no host yet (or not laid): the window born for the page stays out of sight
        if (this.owner?.unseen && this.guestWin && !this.laid)
            this.hold(this.guestWin);
        this.lay();
    }

    hook() {
        // a window lingering after an earlier host closed (LINGER) is this page's now
        this.shell.unlinger(this.guestWin, false);
        const on = (o, name, f) => this.signals.push([o, o.connect(name, f)]);
        on(this.hostWin, 'position-changed', () => this.lay());
        on(this.hostWin, 'size-changed', () => this.lay());
        on(this.hostWin, 'notify::minimized', () => this.lay());
        // SHOW DESKTOP (Super+D; Jim, 2026-12-08: eumail "stayed up even as browser around it went down"): the desktop
        // shown hides every window without minimising any, so the host says nothing of its own. The page follows the
        // host out of sight and back ([hostAway]).
        on(global.workspace_manager, 'showing-desktop-changed', () => this.lay());
        {
            const hostActor = this.hostWin.get_compositor_private();
            if (hostActor)
                on(hostActor, 'notify::visible', () => this.lay());
        }
        on(this.hostWin, 'workspace-changed', () => this.lay());
        on(this.hostWin, 'unmanaging', () => { this.why = "its host's window went"; this.free(); });
        // a window going away is never touched again: moving or showing it then can bring the desktop down
        on(this.guestWin, 'unmanaging', () => this.free(true));
        // a window just made is placed by the window manager after it is first asked to stand somewhere, and a page
        // moved by anything but this is put back: it stands where its host says, always
        on(this.guestWin, 'shown', () => this.lay());
        on(this.guestWin, 'position-changed', () => this.lay());
        on(this.guestWin, 'size-changed', () => this.lay());
        // shown only when laid so: the window manager shows a window again of its own accord (after it is unmaximised,
        // resized, raised), which here would be the page seen where it is not to be, or on its way
        const actor = this.guestWin.get_compositor_private();
        this.wanted = false;
        if (actor)
            on(actor, 'notify::visible', () => actor.visible && !this.wanted && actor.hide());
        // its own place, kept once per lending (a page found again keeps the first); a window born for the page
        // (UNSEEN) has none: given back, it stays where it was laid (maximised again if it opened so)
        this.was ??= {rect: this.guestWin.get_frame_rect(), max: this.guestWin.is_maximized?.() ?? false};
        if (this.holding.length && !this.was.rect)
            this.was.max = this.guestWin.is_maximized?.() ?? false;
        // NEVER MAXIMISED OR FULL SCREEN IN A TAB (2026-12-02): a window brought in full screen leaves it (given back, it is
        // full screen again); maximised, it is unmaximised here and again in [layNow] whenever it maximises later
        if (this.guestWin.is_fullscreen()) {
            this.was.full = true;
            this.guestWin.unmake_fullscreen();
        }
        this.unmax();
        if (this.guestWin.minimized)
            this.guestWin.unminimize();
        this.unhold(false);
        // seen only where it is laid, never on its way there (FRESH, in layNow)
        this.fresh = true;
        // a family page is out of Alt-Tab and the dock's list (it is its host's tab); a brought-in program's window stays in
        // them, so the dock's icon (or Alt-Tab) still finds it: chosen there, its tab is chosen (`winwant`, [Shell.focused])
        if (this.owner?.adopted)
            this.guestWin.show_in_window_list();
        else
            this.guestWin.hide_from_window_list();
        this.guestWin.change_workspace(this.hostWin.get_workspace());
    }

    unhook() {
        for (const [o, id] of this.signals)
            o.disconnect(id);
        this.signals = [];
    }

    /**
     * The windows are ordinary ones again (the page stays asked for: a window shown again is found again). [stay]: the
     * window is left where it stands now (pulled out of its tab by its own title bar, or let go at the pointer), not put
     * back at its own place.
     */
    free(guestGoing = false, stay = false) {
        const guest = this.guestWin;
        // SAID IN THE JOURNAL (2026-12-15, Jim: eumail "pops out of browser" again): a held window let go is the one
        // thing nobody could reconstruct afterwards. One line, why; never a title (a mail's subject is the person's).
        if (guest)
            console.log(`eushell: ${this.key} let its window go (${this.why ?? (guestGoing ? 'the window went' : stay ? 'left where it stands' : 'asked')})`);
        this.why = null;
        // LINGER: closed on purpose by its host (or owner): never shown again here, kept out of sight until it goes
        const linger = !guestGoing && !stay && this.ending && !!guest?.get_compositor_private();
        this.unedge();
        if (!guestGoing) {
            this.unhold(!linger);
            try {
                const actor = guest?.get_compositor_private();
                if (actor?.has_clip) {
                    actor.remove_clip();
                    actor.opacity = 255;
                }
            } catch (e) {}
        }
        this.holding = [];
        this.unhook();
        this.guestWin = null;
        this.hostWin = null;
        const was = this.was;
        this.was = null;
        // ALWAYS SEEN WHEN LET GO: a page that stays asked for (its host's window went) finds its window again later, but
        // never holds it out of sight again as one born for it (UNSEEN is for a window not there yet, once)
        if (this.owner?.unseen)
            this.owner.unseen = false;
        for (const t of ['freshTimer', 'settling']) {
            if (this[t]) {
                GLib.source_remove(this[t]);
                this[t] = 0;
            }
        }
        this.fresh = false;
        if (!guest || guestGoing)
            return;
        if (linger) {
            this.shell.linger(guest, was);
            return;
        }
        try {
            guest.show_in_window_list();
            guest.get_compositor_private()?.show();
            // its own place again (unpinned, or the host gone)
            if (was && !stay && guest.get_compositor_private()) {
                const r = was.rect;
                if (r)
                    guest.move_resize_frame(true, r.x, r.y, r.width, r.height);
                if (was.max)
                    guest.maximize();
                if (was.full)
                    guest.make_fullscreen();
            }
        } catch (e) {
            logError(e, 'eushell: giving a window back');
        }
    }

    /**
     * MAXIMISED ESCAPED THE TAB (2026-12-02: eumail remembering it was maximised, lent to eubrowser, stood over the whole
     * screen). A window asks to be maximised before it is first shown (Thunderbird restoring `sizemode`, a Java app's
     * WindowPlacement.Maximized); the window manager keeps that for when it is placed and only maximises it then, AFTER
     * [hook] had looked (not maximised yet) — and a maximised window ignores being moved and sized, so it was never
     * laid, and FRESH showed it after its half second, over everything. Now any maximising (either way, or tiled) while
     * in a tab is undone at once. A window born for the tab that maximises then was asked to open so: given back, it is.
     */
    unmax() {
        const w = this.guestWin;
        const flags = w?.get_maximize_flags?.() ?? (w?.is_maximized?.() ? 3 : 0);
        if (!flags)
            return false;
        if (this.was && !this.was.rect && this.fresh)
            this.was.max = true;
        w.unmaximize();
        return true;
    }

    get laid() {
        return this.signals.length > 0;
    }

    lay() {
        if (!this.laid)
            return;
        try {
            this.layNow();
        } catch (e) {
            logError(e, 'eushell: laying a page');
        }
    }

    /** The host is out of sight where it stands: minimised, or hidden with every window by "show desktop". */
    hostAway() {
        if (this.hostWin.minimized)
            return true;
        try {
            return !this.hostWin.showing_on_its_workspace();
        } catch (e) {
            return false;
        }
    }

    layNow() {
        this.shell.corners?.soon();
        const {left, top, right, bottom, shown} = this.host;
        const actor = this.guestWin.get_compositor_private();
        // never maximised in a tab (MAXIMISED ESCAPED THE TAB, [unmax]); one made full screen before it is first shown
        // (FRESH: the person never chose that here) is not either
        if (this.fresh && this.guestWin.is_fullscreen()) {
            if (this.was)
                this.was.full = true;
            this.guestWin.unmake_fullscreen();
        }
        this.unmax();
        // a lent page that goes full screen (a slideshow, a video) is the person's whole screen until it
        // leaves it: never laid back into the host's page while it is
        if (this.guestWin.is_fullscreen()) {
            // the whole screen is its own: nothing of the tab's (no clip, no host's edges) over it
            this.unedge();
            if (actor?.has_clip) {
                actor.remove_clip();
                actor.opacity = 255;
            }
            this.wanted = true;
            actor?.show();
            return;
        }
        if (!shown || this.hostAway()) {
            this.unedge();
            this.wanted = false;
            actor?.hide();
            // a page put out of sight never keeps the keyboard: its host has it (another tab chosen there, a menu of its own)
            if (!this.hostAway() && !locked() && global.display.focus_window === this.guestWin)
                this.hostWin.activate(global.get_current_time());
            return;
        }
        // the inside of the host: an X11 window's frame holds a title bar of mutter's; a Wayland window draws its own
        // bar inside its frame, and its 'client' rectangle would count the shadow round it as well
        const frame = this.hostWin.get_frame_rect();
        const inside = this.hostWin.get_client_type() === Meta.WindowClientType.X11 ? this.hostWin.frame_rect_to_client_rect(frame) : frame;
        const w = inside.width - left - right, h = inside.height - top - bottom;
        if (w < 50 || h < 50)
            return;
        const ws = this.hostWin.get_workspace();
        if (this.guestWin.get_workspace() !== ws)
            this.guestWin.change_workspace(ws);
        const adopted = !!this.owner?.adopted;
        // ANY WINDOW IN A TAB, an X11 program: its INSIDE is laid over the page, so the title bar mutter draws for it stands
        // above the page, under the host's own bars, and is cut off with everything else outside the page (below)
        const x11 = adopted && this.guestWin.get_client_type() === Meta.WindowClientType.X11 && this.guestWin.decorated;
        const at = x11 ? this.guestWin.frame_rect_to_client_rect(this.guestWin.get_frame_rect()) : this.guestWin.get_frame_rect();
        const there = at.x === inside.x + left && at.y === inside.y + top && at.width === w && at.height === h;
        if (!there) {
            if (x11) {
                const want = new Mtk.Rectangle({x: inside.x + left, y: inside.y + top, width: w, height: h});
                const f = this.guestWin.client_rect_to_frame_rect(want);
                this.guestWin.move_resize_frame(false, f.x, f.y, f.width, f.height);
            } else {
                this.guestWin.move_resize_frame(false, inside.x + left, inside.y + top, w, h);
            }
        }
        // a brought-in window is never seen outside the page: a smallest size of its own larger than the page, or its X11
        // title bar, is cut off at the page's edges rather than drawn over the host's bars or below its window
        // (a clipped window must not count as covering what is behind it: mutter would then leave the cut-off part unpainted,
        // garbage. A window not fully opaque is never counted so: 254 of 255, which no eye tells apart.)
        // THE EDGES ARE THE WINDOW'S (§29): every page, a family one too, is clipped at least to its own frame, so the margin
        // round it (its shadow and the resize border in it, mutter's invisible borders) never takes the pointer over its
        // host's edges; nothing that was drawn is lost but the shadow the page cast over its host
        if (actor) {
            const b = this.guestWin.get_buffer_rect(), f = this.guestWin.get_frame_rect();
            const over = adopted && (f.x < inside.x + left || f.y < inside.y + top || f.x + f.width > inside.x + left + w || f.y + f.height > inside.y + top + h);
            if (over) {
                actor.set_clip(inside.x + left - b.x, inside.y + top - b.y, w, h);
                actor.opacity = 254;
            } else {
                actor.set_clip(f.x - b.x, f.y - b.y, f.width, f.height);
                if (actor.opacity === 254)
                    actor.opacity = 255;
            }
        }
        // FRESH: a window just taken in is seen only once it stands where it is laid (its program answers a new size a
        // frame or more later); never longer than half a second, should it keep a size of its own
        // (the frame's numbers are right a moment before its program has drawn it at that size: a few frames more)
        if (this.fresh) {
            this.wanted = false;
            actor?.hide();
            if (there && !this.settling) {
                this.settling = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 90, () => {
                    this.settling = 0;
                    this.fresh = false;
                    this.lay();
                    return GLib.SOURCE_REMOVE;
                });
            }
            if (!this.freshTimer) {
                this.freshTimer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 600, () => {
                    this.freshTimer = 0;
                    this.fresh = false;
                    this.lay();
                    return GLib.SOURCE_REMOVE;
                });
            }
            return;
        }
        this.fresh = false;
        this.wanted = true;
        actor?.show();
        this.above();
        try {
            this.edges(inside.x + left, inside.y + top, w, h, {left: left === 0, top: top === 0, right: right === 0, bottom: bottom === 0});
        } catch (e) {
            logError(e, 'eushell: the host\'s edges over a page');
        }
        if (this.focus) {
            // LOCKED: nothing takes the keyboard behind the lock screen (the ask is let go, never kept for after)
            this.focus = false;
            if (!locked())
                this.guestWin.activate(global.get_current_time());
        }
    }

    /** Just above its host, below whatever is above the host. */
    above() {
        const all = global.get_window_actors().map(a => a.meta_window);
        const h = all.indexOf(this.hostWin), g = all.indexOf(this.guestWin);
        if (h < 0 || g < 0 || g === h + 1)
            return;
        if (g > h && all.slice(h + 1, g).every(w => this.shell.isGuest(w)))
            return;
        if (g > h)
            this.hostWin.raise();
        this.guestWin.raise();
    }

    /**
     * MENUS OVER THE PAGE (v7, 2026-12-02): a menu, list or dialog of the host's own (right-click on its address bar, its
     * app menu) is drawn above the page, as it is above a site's page, and the page stays where it is underneath; it is
     * never put out of sight for one (Jim: "eumail tab goes blank" on a right-click near the address bar). Only the
     * drawing order: a window of the host's that the page is laid above is drawn above the page.
     */
    liftMenus() {
        const g = this.guestWin?.get_compositor_private();
        if (!g || !this.hostWin)
            return;
        const parent = g.get_parent();
        // above the host's edges over the page too (§29): a menu at the host's edge is the menu's
        const top = this.edgeBox?.get_parent() === parent ? this.edgeBox : g;
        for (const d of this.shell.dialogsOf(this.hostWin)) {
            if (d === this.guestWin || this.shell.isGuest(d))
                continue;
            const a = d.get_compositor_private();
            if (!a || a.get_parent() !== parent)
                continue;
            const kids = parent.get_children();
            if (kids.indexOf(a) < kids.indexOf(top))
                parent.set_child_above_sibling(a, top);
        }
    }

    /**
     * THE EDGES ARE THE WINDOW'S (§29): where the page reaches its host's edges, the host's edges over the page, where a
     * press resizes the host as its own edge would (the pointer shows the resize there):
     *  - outside the host's edge, as far as the page's own margin reaches beyond it (at most OUTSIDE): the clip in [layNow]
     *    alone is not enough, for the pointer coming from inside the page keeps finding the page there (Clutter does not
     *    look again while the pointer stays in the area it found the page's actor in, its clip not counted; seen live);
     *    shell actors above the page are looked for again;
     *  - inside it, EDGE pixels (CORNER at the corners), only for a host or a page that resizes from just inside its edges
     *    (an undecorated X11 window: the family's one-bar windows); a page that does not keeps every pixel of its own.
     * [x, y, w, h]: the page on the screen; [at]: the host's edges it reaches.
     */
    edges(x, y, w, h, at) {
        const inner = win => win.get_client_type() === Meta.WindowClientType.X11 && !win.decorated;
        const actor = this.guestWin.get_compositor_private();
        if (!actor) {
            this.unedge();
            return;
        }
        const ins = inner(this.hostWin) || inner(this.guestWin) ? EDGE : 0;
        const c = ins ? Math.min(CORNER, Math.floor(w / 3), Math.floor(h / 3)) : CORNER;
        // how far the page's own margin reaches beyond each of the host's edges it is at
        const b = this.guestWin.get_buffer_rect();
        const out = (on, n) => on ? Math.max(0, Math.min(OUTSIDE, n)) : 0;
        const oL = out(at.left, x - b.x), oT = out(at.top, y - b.y);
        const oR = out(at.right, b.x + b.width - (x + w)), oB = out(at.bottom, b.y + b.height - (y + h));
        const iT = at.top && ins ? 3 : 0;
        const C = Clutter.CursorType, O = Meta.GrabOp;
        const R = x + w, B = y + h;
        // sides first, corners over them; [name, op, cursor, x1, y1, x2, y2]
        const all = [
            at.top && ['n', O.RESIZING_N, C.N_RESIZE, x, y - oT, R, y + iT],
            at.bottom && ['s', O.RESIZING_S, C.S_RESIZE, x - oL, B - ins, R + oR, B + oB],
            at.left && ['w', O.RESIZING_W, C.W_RESIZE, x - oL, y - oT, x + ins, B],
            at.right && ['e', O.RESIZING_E, C.E_RESIZE, R - ins, y - oT, R + oR, B],
        ];
        // a corner: one square over the page's corner where the edges are inside it too, else only its part outside
        const corner = (name, op, cur, sx, sy) => {
            const xs = sx < 0 ? [x - oL, x + c] : [R - c, R + oR];
            const ys = sy < 0 ? [y - oT, y + c] : [B - c, B + oB];
            if (ins)
                return [[name, op, cur, xs[0], ys[0], xs[1], ys[1]]];
            const ex = sx < 0 ? [x - oL, x] : [R, R + oR], ey = sy < 0 ? [y - oT, y] : [B, B + oB];
            return [[name, op, cur, xs[0], ey[0], xs[1], ey[1]], [`${name}2`, op, cur, ex[0], ys[0], ex[1], ys[1]]];
        };
        if (at.top && at.left)
            all.push(...corner('nw', O.RESIZING_NW, C.NW_RESIZE, -1, -1));
        if (at.top && at.right)
            all.push(...corner('ne', O.RESIZING_NE, C.NE_RESIZE, 1, -1));
        if (at.bottom && at.left)
            all.push(...corner('sw', O.RESIZING_SW, C.SW_RESIZE, -1, 1));
        if (at.bottom && at.right)
            all.push(...corner('se', O.RESIZING_SE, C.SE_RESIZE, 1, 1));
        const want = all.filter(r => r && r[5] > r[3] && r[6] > r[4]).map(([n, op, cur, x1, y1, x2, y2]) => [n, op, cur, x1, y1, x2 - x1, y2 - y1]);
        if (!want.length) {
            this.unedge();
            return;
        }
        const key = want.map(b => b[0]).join(',');
        if (this.edgeBox && this.edgeKey !== key)
            this.unedge();
        if (!this.edgeBox) {
            const box = new Clutter.Actor({name: 'eushell-edges'});
            for (const [name, op, cursor] of want) {
                const band = new Clutter.Actor({name: `eushell-edge-${name}`, reactive: true});
                band.set_cursor_type(cursor);
                band.connect('button-press-event', (_a, event) => event.get_button() === Clutter.BUTTON_PRIMARY ? this.edgePress(op, event) : Clutter.EVENT_PROPAGATE);
                band.connect('touch-event', (_a, event) => event.type() === Clutter.EventType.TOUCH_BEGIN ? this.edgePress(op, event) : Clutter.EVENT_PROPAGATE);
                box.add_child(band);
            }
            this.edgeBox = box;
            this.edgeKey = key;
            // seen (and so hit) only while the page is: hidden with it, on another workspace with it
            this.edgeBind = actor.bind_property('visible', box, 'visible', GObject.BindingFlags.SYNC_CREATE);
        }
        const bands = this.edgeBox.get_children();
        want.forEach(([, , , bx, by, bw, bh], i) => {
            bands[i].set_position(bx, by);
            bands[i].set_size(bw, bh);
        });
        this.stackEdges();
    }

    /** The host's edges just above the page (and so below whatever is above the page: the host's menus, other windows). */
    stackEdges() {
        const g = this.guestWin?.get_compositor_private();
        const box = this.edgeBox;
        if (!box || !g)
            return;
        const parent = g.get_parent();
        if (!parent)
            return;
        if (box.get_parent() !== parent) {
            box.get_parent()?.remove_child(box);
            parent.add_child(box);
        }
        const kids = parent.get_children();
        if (kids.indexOf(box) !== kids.indexOf(g) + 1)
            parent.set_child_above_sibling(box, g);
    }

    unedge() {
        this.edgeBind?.unbind();
        this.edgeBind = null;
        this.edgeBox?.destroy();
        this.edgeBox = null;
        this.edgeKey = '';
    }

    /** A press on the host's edge over the page: the host is resized from there, the pointer's own grab, as at its own edge. */
    edgePress(op, event) {
        if (locked() || !this.hostWin?.get_compositor_private() || !this.hostWin.allows_resize())
            return Clutter.EVENT_PROPAGATE;
        const backend = global.stage.get_context().get_backend();
        const sprite = backend.get_sprite(global.stage, event);
        const [px, py] = event.get_coords();
        this.hostWin.begin_grab_op(op, sprite, event.get_time(), new Graphene.Point({x: px, y: py}));
        return Clutter.EVENT_STOP;
    }
}

class Shell {
    constructor() {
        this.pages = new Map();     // key → Page
        this.lingering = new Map(); // window → {was, signals, timer}: let go by a host that closed on purpose (LINGER)
        this.served = 0;
        this.watches = new Map();   // bus name → watch id
        this.signals = [
            [global.display, global.display.connect('window-created', (_, w) => {
                // UNSEEN: a window made for a page that waits for it is taken at once, before its first frame is shown
                for (const p of this.pages.values()) {
                    const o = p.owner;
                    if (o?.unseen && o.newest && !p.guestWin && w.get_pid() === o.pid && !this.isGuest(w) &&
                        w.get_stable_sequence() > o.after && w.get_window_type() === Meta.WindowType.NORMAL) {
                        p.guestWin = w;
                        p.hold(w);
                    }
                }
                // A PROGRAM STARTED INTO A TAB: its first window held for the tab before it is ever seen
                try {
                    this.bornCheck(w);
                } catch (e) {
                    logError(e, 'eushell: a window for a tab');
                }
                this.later(() => this.updateAll());
                // a brought-in window's own dialog (its "save changes?" when its tab is closed): over its page, its tab chosen
                this.later(() => this.dialogOf(w));
                // LINGER: a window kept out of sight after its host closed that now asks something is shown, so it is answered
                // (a Wayland dialog may say whose it is a moment after it is made: looked at again then)
                this.later(() => this.askingNow(w));
                // MENUS OVER THE PAGE: a host's menu, once it is there, is drawn above the page laid over that host
                this.later(() => this.restacked());
                const again = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 300, () => {
                    this.idles.delete(again);
                    this.askingNow(w);
                    this.restacked();
                    return GLib.SOURCE_REMOVE;
                });
                this.idles.add(again);
            })],
            [global.display, global.display.connect('restacked', () => this.restacked())],
            // A WINDOW DRAGGED INTO A STRIP (docs/SHARED_TABS.md §22): a move of a window by its title bar is followed
            [global.display, global.display.connect('grab-op-begin', (_, w, op) => this.grabBegin(w, op))],
            [global.display, global.display.connect('grab-op-end', (_, w, op) => this.grabEnd(w, op))],
            // the dock (or anything) bringing forward a brought-in window whose tab is not the open one: its tab is chosen
            [global.display, global.display.connect('notify::focus-window', () => this.focused())],
            // LOCKED: the screen unlocked, every page laid again where its host says now (a screen added or taken away
            // meanwhile, a host moved): seen in its tab as it was
            [Main.sessionMode, Main.sessionMode.connect('updated', () => !locked() && this.later(() => this.updateAll()))],
        ];
        this.strips = new Map();    // sid → {sid, pid, sender, window, title, win, x, y, w, h}: where family hosts' strips are
        this.outs = new Map();      // socket sender → its output stream (what eushell says unasked: winhover, windrop, …)
        this.queues = new Map();    // bus asker's pid → {events, done}: the same, asked for by `wait`
        this.tickets = new Map();   // ticket → {key, until}: a brought-in window passed on to another host
        this.retired = new Set();   // keys a passed-on window had: never made again by a late `host`
        this.grab = null;
        this.idles = new Set();
        // THE EDGES ARE THE WINDOW'S (§29): the keyboard's resize (Alt+F8) and the window menu's Resize, asked for a page,
        // resize its host. Mutter's own grabs on a page cannot be ended once begun, so the ask is turned before it starts:
        // the keybinding's handler, and (for the shell's own callers: the window menu) the window's begin_grab_op.
        this.keyResizeSet = Meta.keybindings_set_custom_handler('begin-resize', (display, window, event) => this.keyResize(window, event));
        if (this.keyResizeSet)
            Main.wm.allowKeybinding('begin-resize', GShell.ActionMode.NORMAL);
        const shell = this;
        const begin = Meta.Window.prototype.begin_grab_op;
        this.grabOpWas = begin;
        Meta.Window.prototype.begin_grab_op = function (op, ...rest) {
            const host = RESIZE_OPS.has(op) ? shell.hostOfPage(this) : null;
            return begin.call(host ?? this, op, ...rest);
        };
        this.obj = Gio.DBusExportedObject.wrapJSObject(XML, this);
        this.obj.export(Gio.DBus.session, PATH);
        this.name = Gio.DBus.session.own_name(NAME, Gio.BusNameOwnerFlags.NONE, null, null);
        this.lines = new Set();
        this.listen();
    }

    // ── the socket ─────────────────────────────────────────────────────────

    listen() {
        const dir = GLib.build_filenamev([GLib.get_user_runtime_dir(), 'eu']);
        GLib.mkdir_with_parents(dir, 0o700);
        this.path = GLib.build_filenamev([dir, 'eushell.sock']);
        GLib.unlink(this.path);
        try {
            this.service = new Gio.SocketService();
            this.service.add_address(new Gio.UnixSocketAddress({path: this.path}), Gio.SocketType.STREAM, Gio.SocketProtocol.DEFAULT, null);
            GLib.chmod(this.path, 0o600);
            this.service.connect('incoming', (_, conn) => {
                this.serve(conn);
                return true;
            });
            this.service.start();
        } catch (e) {
            logError(e, 'eushell: no socket');
            this.service = null;
        }
    }

    async serve(conn) {
        if (this.lines.size >= 32) {
            conn.close(null);
            return;
        }
        let pid = 0;
        try {
            pid = conn.get_socket().get_credentials().get_unix_pid();
        } catch (e) {}
        const sender = `socket:${++this.served}`;
        this.lines.add(conn);
        const input = new Gio.DataInputStream({base_stream: conn.get_input_stream(), close_base_stream: false});
        const out = conn.get_output_stream();
        this.outs.set(sender, out);
        try {
            for (;;) {
                const [bytes] = await new Promise((done, fail) => input.read_line_async(GLib.PRIORITY_DEFAULT, null, (s, r) => {
                    try {
                        done(s.read_line_finish(r));
                    } catch (e) {
                        fail(e);
                    }
                }));
                if (bytes === null)
                    break;
                let answer;
                try {
                    const text = new TextDecoder().decode(bytes);
                    answer = text.length > 4096 ? {ok: false, error: 'too long'} : await this.say(JSON.parse(text), sender, pid);
                } catch (e) {
                    answer = {ok: false, error: 'bad ask'};
                }
                out.write_all(new TextEncoder().encode(`${JSON.stringify(answer)}\n`), null);
            }
        } catch (e) {
        } finally {
            this.lines.delete(conn);
            this.outs.delete(sender);
            this.gone(sender);
            try {
                conn.close(null);
            } catch (e) {}
        }
    }

    destroy() {
        try {
            this.service?.stop();
            this.service?.close();
        } catch (e) {}
        for (const c of this.lines) {
            try {
                c.close(null);
            } catch (e) {}
        }
        this.lines.clear();
        if (this.path)
            GLib.unlink(this.path);
        this.obj.unexport();
        Gio.DBus.session.unown_name(this.name);
        for (const id of this.idles)
            GLib.source_remove(id);
        this.grabStop();
        // the keyboard's resize and begin_grab_op are mutter's own again (§29)
        if (this.keyResizeSet)
            Meta.keybindings_set_custom_handler('begin-resize', null);
        if (this.grabOpWas)
            Meta.Window.prototype.begin_grab_op = this.grabOpWas;
        for (const q of this.queues.values())
            q.done?.([]);
        this.queues.clear();
        for (const [o, id] of this.signals)
            o.disconnect(id);
        for (const id of this.watches.values())
            Gio.DBus.session.unwatch_name(id);
        for (const p of this.pages.values())
            p.free();
        this.pages.clear();
        this.watches.clear();
        // turned off: nothing stays out of sight
        for (const w of [...this.lingering.keys()])
            this.unlinger(w, true);
    }

    // ── LINGER: a window let go by a host that closed on purpose (see LINGER_MS) ─────────────────────────────

    linger(win, was) {
        if (this.lingering.has(win) || !win?.get_compositor_private())
            return;
        const l = {was, signals: [], timer: 0};
        const off = () => {
            try {
                win.get_compositor_private()?.hide();
            } catch (e) {}
        };
        const actor = win.get_compositor_private();
        l.signals.push([win, win.connect('shown', off)]);
        l.signals.push([actor, actor.connect('notify::visible', () => actor.visible && off())]);
        // going away, as it should: never touched again
        l.signals.push([win, win.connect('unmanaging', () => this.unlinger(win, false))]);
        this.lingering.set(win, l);
        off();
        try {
            win.hide_from_window_list();
        } catch (e) {}
        l.timer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, LINGER_MS, () => {
            l.timer = 0;
            this.unlinger(win, true);
            return GLib.SOURCE_REMOVE;
        });
        // it may already be asking (its question came before its host's window went)
        if (this.dialogsOf(win).length)
            this.unlinger(win, true);
    }

    /** No longer kept out of sight; [show]: seen again where it stood before it was laid (its question, or still there). */
    unlinger(win, show) {
        const l = win && this.lingering.get(win);
        if (!l)
            return;
        this.lingering.delete(win);
        for (const [o, id] of l.signals) {
            try {
                o.disconnect(id);
            } catch (e) {}
        }
        if (l.timer)
            GLib.source_remove(l.timer);
        if (!show || !win.get_compositor_private())
            return;
        try {
            win.show_in_window_list();
            win.get_compositor_private().show();
            const r = l.was?.rect;
            if (r)
                win.move_resize_frame(true, r.x, r.y, r.width, r.height);
            if (l.was?.max)
                win.maximize();
            if (l.was?.full)
                win.make_fullscreen();
        } catch (e) {
            logError(e, 'eushell: a window let go after its host closed');
        }
    }

    /** The open windows (dialogs) that belong to [win]. */
    dialogsOf(win) {
        return global.get_window_actors().map(a => a.meta_window).filter(d => d && d !== win && d.get_transient_for?.() === win);
    }

    /** [w] is a dialog of a lingering window: that window is shown with it. */
    askingNow(w) {
        try {
            const parent = w?.get_transient_for?.();
            if (parent && this.lingering.has(parent) && w.get_compositor_private())
                this.unlinger(parent, true);
        } catch (e) {}
    }

    later(f) {
        const id = GLib.idle_add(GLib.PRIORITY_DEFAULT_IDLE, () => {
            this.idles.delete(id);
            f();
            return GLib.SOURCE_REMOVE;
        });
        this.idles.add(id);
    }

    updateAll() {
        for (const p of this.pages.values())
            p.update();
    }

    restacked() {
        if (this.stacking)
            return;
        this.stacking = true;
        for (const p of this.pages.values()) {
            try {
                if (p.laid && p.host.shown && !p.hostAway()) {
                    p.above();
                    p.stackEdges();
                    p.liftMenus();
                }
            } catch (e) {
                logError(e, 'eushell: stacking');
            }
        }
        this.stacking = false;
    }

    isGuest(w) {
        return [...this.pages.values()].some(p => p.guestWin === w);
    }

    /** THE EDGES ARE THE WINDOW'S (§29): the window [w] is laid in as a page, while it is (null for any other). */
    hostOfPage(w) {
        if (!w)
            return null;
        const p = [...this.pages.values()].find(q => q.guestWin === w && q.laid && !q.guestWin.is_fullscreen());
        return p?.hostWin?.get_compositor_private() ? p.hostWin : null;
    }

    /** Alt+F8 (mutter's "begin-resize"), as mutter does it, but a page's goes to its host. */
    keyResize(window, event) {
        const target = this.hostOfPage(window) ?? window;
        if (!target?.allows_resize())
            return;
        const backend = global.stage.get_context().get_backend();
        const sprite = backend.get_sprite(global.stage, event) || backend.get_pointer_sprite(global.stage);
        target.begin_grab_op(Meta.GrabOp.KEYBOARD_RESIZING_UNKNOWN, sprite, event.get_time(), null);
    }

    /** The asked-for window: of that process and no other, by its X id, or (a Wayland window has none) by its whole title. */
    find({pid, window, title, newest, after = 0, adopted = null}, page = null) {
        // ONE PAGE A WINDOW: a window held by another page is never found for this one (two pages on one window: the one
        // that let it go would show it while the other hid it again, the window left out of sight by nobody's wish)
        const other = w => !!page && [...this.pages.values()].some(p => p !== page && p.guestWin === w);
        // ANY WINDOW IN A TAB: a window of another program the person brought in by name (`adopt`): that window, while it lives
        if (adopted)
            return adopted.get_compositor_private() ? adopted : null;
        const x = window ? `0x${window.toString(16)}` : null;
        const all = global.get_window_actors().map(a => a.meta_window).filter(w => w.get_pid() === pid);
        // a window the asker makes for the page now: the first of its windows newer than [after] (its title may be any other's
        // too); none yet, and it is looked for again when it comes
        if (newest && !x)
            return all.filter(w => !this.isGuest(w) && !other(w) && w.get_stable_sequence() > after && w.get_window_type() === Meta.WindowType.NORMAL).sort((a, b) => a.get_stable_sequence() - b.get_stable_sequence())[0] ?? null;
        return all.find(w => !other(w) && (x ? w.get_description().split(' ')[0] === x : title && w.get_title() === title)) ?? null;
    }

    // ── the bus ────────────────────────────────────────────────────────────

    async SayAsync([text], invocation) {
        let answer;
        try {
            const sender = invocation.get_sender();
            answer = await this.say(JSON.parse(text.slice(0, 4096)), sender, await this.pidOf(sender));
        } catch (e) {
            answer = {ok: false, error: 'bad ask'};
        }
        invocation.return_value(new GLib.Variant('(s)', [JSON.stringify(answer)]));
    }

    async say(ask, sender, pid) {
        const no = error => ({ok: false, error});
        if (!pid || !PROGRAMS.has(this.programOf(pid)))
            return no('not family');
        if (ask.op === 'hello')
            return {ok: true, app: 'eushell', version: 9};
        if (locked() && NOT_WHILE_LOCKED.has(ask.op))
            return no('locked');
        // A PROGRAM STARTED AS THE DOCK STARTS IT (eubrowser's address bar, docs/SHARED_TABS.md §20): one the desktop
        // lists to be shown, by its menu entry's id; never a family program (those are asked for their tab)
        if (ask.op === 'launch')
            return typeof ask.key === 'string' ? this.launchInto(String(ask.id ?? ''), ask.key, sender, pid) : this.launch(String(ask.id ?? ''));
        // ANY WINDOW IN A TAB (§21): every ordinary window of a program that is not the family's, for the person to pick
        if (ask.op === 'others')
            return {ok: true, windows: this.otherWindows().map(w => this.describeOther(w))};
        // what a brought-in window is now (title, still there), for its tab
        if (ask.op === 'adopted') {
            const page = this.pages.get(String(ask.key ?? ''));
            if (!page?.owner?.adopted || ![page.owner.by, page.host?.sender].includes(sender))
                return no('no page');
            const w = page.owner.adopted;
            // `asking`: a dialog of its own is open (its "save changes?"), for a host waiting for it to close (§25)
            return w.get_compositor_private() ? {ok: true, alive: true, asking: this.dialogsOf(w).length > 0, ...this.describeOther(w)} : {ok: true, alive: false};
        }
        // the family app whose window is under the pointer: where a tab dragged out of a strip was let go
        // (a drag between a program on XWayland and one on Wayland is not carried by the desktop; this is)
        if (ask.op === 'under')
            return {ok: true, ...this.under()};
        // the family's windows on this desktop, for euhome: which app, its title, its X id (0 on Wayland)
        if (ask.op === 'windows')
            return {ok: true, windows: this.familyWindows().map(({win, app}) => this.describe(win, app))};
        // one of them comes forward (euhome's "Open")
        if (ask.op === 'raise') {
            const it = this.familyWindows().find(({win}) => this.describe(win).id === String(ask.id ?? ''));
            if (!it)
                return no('no window');
            it.win.activate(global.get_current_time());
            return {ok: true};
        }
        // WHERE EUSAFE WAS ASKED FROM (docs/EUSAFE.md §14.63): eubrowser says the place inside its window in front (on Wayland
        // it does not know where that stands), eusafe asks for it once, and its panel drops down there and not at the tray
        if (ask.op === 'from')
            return this.from(ask, pid);
        // A WINDOW DRAGGED INTO A STRIP (§22): a host says where its strip stands in a window of its own (by X id, or by the
        // window's whole title), so a window moved over it is shown there and, let go, becomes a tab at that spot
        if (ask.op === 'strip')
            return this.stripSaid(ask, sender, pid);
        // what eushell has to say unasked, for a host on the bus (the socket's own line hears it at once): held until there is something
        if (ask.op === 'wait')
            return {ok: true, events: await this.waitFor(pid)};
        // a brought-in window passed on by another host (a tab dragged from its strip to this one): taken by the ticket it gave
        if (ask.op === 'claim' && typeof ask.ticket === 'string')
            return this.claimTicket(ask.ticket, sender, pid);
        if (typeof ask.key !== 'string' || !KEY.test(ask.key))
            return no('bad key');
        // a window let go over this host's strip: its tab here takes it (the host whose strip it was, only)
        if (ask.op === 'claim') {
            const page = this.pages.get(ask.key);
            if (!page?.owner?.adopted || page.owner.by || page.owner.pendingPid !== pid)
                return no('no page');
            this.own(page, sender, pid);
            return {ok: true, key: page.key, ...this.describeOther(page.owner.adopted)};
        }
        // the holder of a brought-in window lets it go to another host: a ticket that host claims it by (once, a minute)
        if (ask.op === 'pass') {
            const page = this.pages.get(ask.key);
            if (!page?.owner?.adopted || page.owner.by !== sender)
                return no('no page');
            const ticket = GLib.uuid_string_random().replace(/-/g, '');
            const now = GLib.get_monotonic_time() / 1000;
            for (const [t, v] of this.tickets) {
                if (v.until < now || v.key === page.key)
                    this.tickets.delete(t);
            }
            this.tickets.set(ticket, {key: page.key, until: now + 60000});
            return {ok: true, ticket};
        }
        // CLOSING A WINDOW CLOSES WHAT IS IN IT (§25): the page is closed on purpose; let go from now on, its window is
        // never shown again here (LINGER). Either side of the page may say it; `off` takes it back.
        if (ask.op === 'ending') {
            const page = this.pages.get(ask.key);
            if (!page || ![page.owner?.sender, page.owner?.by, page.host?.sender].includes(sender))
                return no('no page');
            page.ending = ask.off !== true;
            return {ok: true};
        }
        // its tab closed: the window is asked to close exactly as its own ✕ asks (its program may ask first about unsaved work;
        // the tab stays until the window has gone)
        if (ask.op === 'close') {
            const page = this.pages.get(ask.key);
            const w = page?.owner?.adopted;
            if (!w || page.owner.by !== sender)
                return no('no page');
            if (!w.get_compositor_private())
                return {ok: true, gone: true};
            page.focus = true;
            w.delete(global.get_current_time());
            return {ok: true};
        }
        const side = n => Number.isInteger(n) && n >= 0 && n <= 20000 ? n : null;
        const window = Number.isInteger(ask.window) && ask.window > 0 ? ask.window : 0;
        const title = typeof ask.title === 'string' ? ask.title.slice(0, 500) : '';
        let page = this.pages.get(ask.key);
        if (ask.op === 'drop') {
            if (page && [page.owner?.sender, page.owner?.by, page.host?.sender].includes(sender)) {
                // a brought-in window's tab dragged out and let go over nothing of the family: the window stands where it was let go
                if (ask.pointer === true && page.owner?.adopted)
                    this.dropAtPointer(page);
                else
                    this.drop(page);
            }
            return {ok: true};
        }
        // ANY WINDOW IN A TAB: the host names a window of another program, picked by the person in its own list (`others`);
        // it is the page's owner side, held for the host
        if (ask.op === 'adopt') {
            const w = this.otherWindows().find(o => this.describeOther(o).id === String(ask.id ?? ''));
            if (!w)
                return no('no window');
            if (page?.owner && page.owner.by !== sender)
                return no('taken');
            if ([...this.pages.values()].some(p => p !== page && p.guestWin === w))
                return no('in a tab already');
            if (!page) {
                if (this.pages.size >= MAX_PAGES)
                    return no('too many');
                page = new Page(this, ask.key);
                this.pages.set(ask.key, page);
            }
            page.owner = {sender: `${sender}#adopted`, by: sender, byPid: pid, pid: w.get_pid(), window: 0, title: '', adopted: w};
            if (!sender.startsWith('socket:'))
                this.watch(sender);
            // asked for before its tab is shown (the address bar's program, started for this tab): never seen on its own meanwhile
            if (ask.unseen === true)
                page.hold(w);
            page.update();
            return {ok: true, ...this.describeOther(w)};
        }
        if (ask.op !== 'lend' && ask.op !== 'host')
            return no('unknown');
        if (this.retired.has(ask.key))
            return no('passed on');
        const newest = ask.newest === true && ask.op === 'lend';
        if (!window && !title && !newest)
            return no('no window');
        const me = ask.op === 'lend' ? 'owner' : 'host';
        // a window that is there and is another process's is refused; one not there yet is looked for when it comes
        if (window && !this.find({pid, window}) && this.exists(window))
            return no('not your window');
        // whoever asked first for this side keeps it
        if (page?.[me] && page[me].sender !== sender)
            return no('taken');
        if (page?.[me === 'owner' ? 'host' : 'owner']?.sender === sender)
            return no('both sides');
        if (me === 'owner' && page?.owner?.adopted)
            return no('taken');
        if (!page) {
            if (this.pages.size >= MAX_PAGES)
                return no('too many');
            page = new Page(this, ask.key);
            this.pages.set(ask.key, page);
        }
        if (me === 'owner') {
            // told a new title for a window found by its title: the one held is let go when it is not that window, which
            // is when ANOTHER window of the asker carries that title. A held window that merely does not carry it yet
            // (its program said the new title here before the window had it; 2026-12-14) is kept: let go, it stood at
            // its own place and size again, maximised if it was, with its tab still open in its host.
            if (page.owner && title && page.guestWin && !window && page.guestWin.get_title() !== title) {
                const other = this.find({pid, window: 0, title}, page);
                if (other && other !== page.guestWin) {
                    page.why = 'its owner named another of its windows by title';
                    page.free();
                    page.guestWin = null;
                }
            }
            page.owner = {sender, pid, window, title, newest, after: Number.isInteger(ask.after) ? ask.after : 0,
                // UNSEEN (Page.hold): its window is to be out of sight until laid; only for a window not there yet
                unseen: ask.unseen === true && (page.owner?.unseen ?? !page.guestWin)};
        } else {
            const sides = [ask.left, ask.top, ask.right, ask.bottom].map(side);
            if (sides.includes(null))
                return no('bad place');
            const [left, top, right, bottom] = sides;
            page.host = {sender, pid, window, title, left, top, right, bottom, shown: ask.shown === true};
            if (ask.focus === true && ask.shown === true)
                page.focus = true;
        }
        if (!sender.startsWith('socket:'))
            this.watch(sender);
        page.update();
        return {ok: true};
    }

    /**
     * Every ordinary window of a program that is not the family's (nor eushell's own shell): what may be brought into a
     * tab. Not a dialog, not one already in a tab elsewhere ([isGuest] counts it), not one hidden from the window list.
     */
    otherWindows() {
        const out = [];
        for (const a of global.get_window_actors()) {
            const win = a.meta_window;
            if (!win || win.get_window_type() !== Meta.WindowType.NORMAL || win.get_transient_for())
                continue;
            if (win.is_skip_taskbar?.() && !this.isGuest(win))
                continue;
            if (this.appOf(win.get_pid()) || win.get_pid() === 0)
                continue;
            out.push(win);
        }
        return out;
    }

    describeOther(win) {
        const app = GShell.WindowTracker.get_default().get_window_app(win);
        // the program's icon as a file eubrowser can show (a themed name looked up in the desktop's icon theme)
        let icon = '';
        try {
            const gicon = app?.get_app_info()?.get_icon();
            if (gicon instanceof Gio.FileIcon)
                icon = gicon.get_file().get_path() ?? '';
            else if (gicon instanceof Gio.ThemedIcon)
                icon = new St.IconTheme().lookup_by_gicon(gicon, 32, 0)?.get_filename() ?? '';
        } catch (e) {}
        return {id: `w${win.get_stable_sequence()}`, title: win.get_title() ?? '', program: app?.get_name() || win.get_wm_class() || '',
            entry: app?.get_id() ?? '', icon, guest: this.isGuest(win), minimized: win.minimized};
    }

    /** A program the desktop lists to be shown, by its menu entry's id: started, or its window brought forward. */
    launch(id) {
        if (!/^[A-Za-z0-9._-]{1,200}\.desktop$/.test(id))
            return {ok: false, error: 'bad id'};
        const app = GShell.AppSystem.get_default().lookup_app(id);
        const info = app?.get_app_info();
        if (!app || !info?.should_show())
            return {ok: false, error: 'no program'};
        const exe = info.get_executable?.() ?? '';
        if (/\/(eu[a-z]+)$/.test(exe) || /^eu[a-z]+$/.test(exe))
            return {ok: false, error: 'family'};
        app.activate();
        return {ok: true, name: app.get_name()};
    }

    // ── a window dragged into a strip; a brought-in window's tab between hosts (docs/SHARED_TABS.md §22) ─────────────

    /** What eushell says unasked to [sender] (or, on the bus, to the program [pid]): a line on its socket, or kept for `wait`. */
    emit(sender, pid, ev) {
        const out = this.outs.get(sender);
        if (out) {
            try {
                out.write_all(new TextEncoder().encode(`${JSON.stringify(ev)}\n`), null);
            } catch (e) {}
            return;
        }
        if (!pid)
            return;
        let q = this.queues.get(pid);
        if (!q)
            this.queues.set(pid, q = {events: [], done: null});
        // a host that never asks keeps no more than a little (the latest hover counts, earlier ones are passed)
        if (ev.act === 'winhover')
            q.events = q.events.filter(e => e.act !== 'winhover' || e.sid !== ev.sid);
        q.events.push(ev);
        if (q.events.length > 50)
            q.events.splice(0, q.events.length - 50);
        if (q.done) {
            const d = q.done;
            q.done = null;
            d(q.events.splice(0));
        }
    }

    waitFor(pid) {
        let q = this.queues.get(pid);
        if (!q)
            this.queues.set(pid, q = {events: [], done: null});
        if (q.events.length)
            return Promise.resolve(q.events.splice(0));
        q.done?.([]);
        return new Promise(done => {
            q.done = done;
            const id = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 20000, () => {
                this.idles.delete(id);
                if (q.done === done) {
                    q.done = null;
                    done([]);
                }
                return GLib.SOURCE_REMOVE;
            });
            this.idles.add(id);
        });
    }

    /** Tells the host holding [page] (a brought-in window) something about it. */
    tellHost(page, ev) {
        const by = page.owner?.by;
        if (by)
            this.emit(by, page.owner.byPid, {...ev, key: page.key});
    }

    stripSaid(ask, sender, pid) {
        const sid = String(ask.sid ?? '');
        if (!/^[A-Za-z0-9_-]{4,64}$/.test(sid))
            return {ok: false, error: 'bad sid'};
        const was = this.strips.get(sid);
        if (was && was.pid !== pid)
            return {ok: false, error: 'taken'};
        if (ask.gone === true) {
            this.strips.delete(sid);
            return {ok: true};
        }
        const n = v => Number.isInteger(v) && v >= 0 && v <= 20000 ? v : null;
        const [x, y, w, h] = [ask.x, ask.y, ask.w, ask.h].map(n);
        if ([x, y, w, h].includes(null))
            return {ok: false, error: 'bad place'};
        if (!was && this.strips.size >= MAX_PAGES)
            return {ok: false, error: 'too many'};
        const window = Number.isInteger(ask.window) && ask.window > 0 ? ask.window : 0;
        const title = typeof ask.title === 'string' ? ask.title.slice(0, 500) : '';
        const s = {sid, pid, sender, window, title, x, y, w, h, win: was?.win ?? null};
        // the window is looked for now (its title is the one to go by now); one found before is kept while it lives
        s.win = this.find({pid, window, title}) ?? (s.win?.get_compositor_private() ? s.win : null);
        this.strips.set(sid, s);
        if (!sender.startsWith('socket:'))
            this.watch(sender);
        return {ok: true, found: !!s.win};
    }

    /** The inside of a window: what a host's numbers are counted from (as for a page: an X11 window's client, a Wayland one's frame). */
    insideOf(win) {
        const frame = win.get_frame_rect();
        return win.get_client_type() === Meta.WindowClientType.X11 ? win.frame_rect_to_client_rect(frame) : frame;
    }

    /** The strip under the point, not counting [not] (the window being moved): {s, x, y} in that window's own numbers, or null. */
    stripAt(px, py, not) {
        const stack = global.get_window_actors().map(a => a.meta_window)
            .filter(w => w && w !== not && !w.minimized && w.get_compositor_private()?.visible);
        for (let i = stack.length - 1; i >= 0; i--) {
            const r = stack[i].get_frame_rect();
            if (px < r.x || py < r.y || px >= r.x + r.width || py >= r.y + r.height)
                continue;
            // the window on top there (a page laid into a host counts as that host)
            const page = [...this.pages.values()].find(p => p.guestWin === stack[i] && p.laid);
            const w = page?.hostWin ?? stack[i];
            for (const s of this.strips.values()) {
                if (!s.win?.get_compositor_private())
                    s.win = this.find({pid: s.pid, window: s.window, title: s.title});
                if (s.win !== w)
                    continue;
                const inside = this.insideOf(w);
                const x = px - inside.x, y = py - inside.y;
                if (x >= s.x && x < s.x + s.w && y >= s.y && y < s.y + s.h)
                    return {s, x: Math.round(x), y: Math.round(y)};
            }
            return null;
        }
        return null;
    }

    /** A move by the title bar begins. A brought-in window pulled by its own bar comes out of its tab, and can go into another. */
    grabBegin(win, op) {
        try {
            if (!win || ![Meta.GrabOp.MOVING, Meta.GrabOp.MOVING_UNCONSTRAINED].includes(op))
                return;
            const page = [...this.pages.values()].find(p => p.owner?.adopted === win);
            if (page) {
                // out of its tab: the window stays under the pointer, its tab there goes
                this.tellHost(page, {act: 'winout'});
                page.free(false, true);
                this.forget(page);
            }
            if (!this.otherWindows().includes(win))
                return;
            this.grabStop();
            this.grab = {win, was: {rect: win.is_maximized?.() ? null : win.get_frame_rect(), max: win.is_maximized?.() ?? false}, over: null, opacity: win.get_compositor_private()?.opacity ?? 255};
            this.grab.timer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 40, () => {
                this.hover();
                return GLib.SOURCE_CONTINUE;
            });
        } catch (e) {
            logError(e, 'eushell: a move begins');
        }
    }

    /** Where the moved window is: over a strip, the host shows where it would go, and the window lets the strip be seen through it. */
    hover() {
        const g = this.grab;
        if (!g)
            return null;
        if (!g.win.get_compositor_private()) {
            this.grabStop();
            return null;
        }
        const [px, py] = global.get_pointer();
        const at = this.stripAt(px, py, g.win);
        const actor = g.win.get_compositor_private();
        if (g.over && (!at || at.s.sid !== g.over.sid))
            this.emit(g.over.sender, g.over.pid, {act: 'winhover', sid: g.over.sid, out: true});
        if (at) {
            if (!g.over || g.over.sid !== at.s.sid || g.overX !== at.x || g.overY !== at.y) {
                const d = this.describeOther(g.win);
                this.emit(at.s.sender, at.s.pid, {act: 'winhover', sid: at.s.sid, x: at.x, y: at.y, title: d.title, program: d.program, icon: d.icon});
            }
            g.overX = at.x;
            g.overY = at.y;
            actor.opacity = 90;
        } else {
            actor.opacity = g.opacity;
        }
        g.over = at?.s ?? null;
        return at;
    }

    grabStop() {
        const g = this.grab;
        if (!g)
            return;
        this.grab = null;
        if (g.timer)
            GLib.source_remove(g.timer);
        try {
            const actor = g.win.get_compositor_private();
            if (actor)
                actor.opacity = g.opacity;
        } catch (e) {}
    }

    /** The move ends. Over a strip: the window is held for a tab there (until the host claims it); anywhere else: nothing. */
    grabEnd(win) {
        const g = this.grab;
        if (!g || g.win !== win)
            return;
        let at = null;
        try {
            at = this.hover();
        } catch (e) {}
        const over = g.over;
        this.grabStop();
        if (!at || !over)
            return;
        try {
            this.emit(over.sender, over.pid, {act: 'winhover', sid: over.sid, out: true});
            if (this.pages.size >= MAX_PAGES)
                return;
            const key = GLib.uuid_string_random().replace(/-/g, '');
            const page = new Page(this, key);
            this.pages.set(key, page);
            page.owner = {sender: `pending#${key}`, by: null, pendingPid: over.pid, pid: win.get_pid(), window: 0, title: '', adopted: win};
            // given back later, it goes where it stood before this move
            page.was = g.was;
            page.guestWin = win;
            page.hold(win);
            this.emit(over.sender, over.pid, {act: 'windrop', sid: over.sid, x: at.x, y: at.y, key, ...this.describeOther(win)});
            // a host that never takes it: the window is its own again, where it stood
            page.pendingTimer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 8000, () => {
                page.pendingTimer = 0;
                if (!page.owner?.by && this.pages.get(key) === page)
                    this.drop(page);
                return GLib.SOURCE_REMOVE;
            });
        } catch (e) {
            logError(e, 'eushell: a window let go over a strip');
        }
    }

    /** [page]'s window is held for the host [sender] from now on. */
    own(page, sender, pid) {
        page.owner.by = sender;
        page.owner.byPid = pid;
        page.owner.sender = `${sender}#adopted`;
        delete page.owner.pendingPid;
        if (page.pendingTimer) {
            GLib.source_remove(page.pendingTimer);
            page.pendingTimer = 0;
        }
        if (!sender.startsWith('socket:'))
            this.watch(sender);
    }

    claimTicket(ticket, sender, pid) {
        const t = this.tickets.get(ticket);
        this.tickets.delete(ticket);
        const page = t && this.pages.get(t.key);
        if (!page?.owner?.adopted || t.until < GLib.get_monotonic_time() / 1000)
            return {ok: false, error: 'no ticket'};
        if (page.owner.by === sender)
            return {ok: true, key: page.key, ...this.describeOther(page.owner.adopted)};
        // the old holder's tab goes; a new key for the new holder; the old one is never made again (late words find nothing)
        this.tellHost(page, {act: 'winout'});
        this.retired.add(page.key);
        this.pages.delete(page.key);
        page.key = GLib.uuid_string_random().replace(/-/g, '');
        this.pages.set(page.key, page);
        page.host = null;
        this.own(page, sender, pid);
        page.update();
        // out of sight until its new tab lays it
        if (page.guestWin && !page.laid)
            page.hold(page.guestWin);
        return {ok: true, key: page.key, ...this.describeOther(page.owner.adopted)};
    }

    /** The page is gone from the list without touching its window again ([free] was done). */
    forget(page) {
        this.pages.delete(page.key);
        if (page.pendingTimer)
            GLib.source_remove(page.pendingTimer);
        page.pendingTimer = 0;
    }

    /** A brought-in window given back where the pointer is (its tab let go over nothing of the family). */
    dropAtPointer(page) {
        const w = page.guestWin;
        const was = page.was;
        page.free(false, true);
        page.was = was;
        this.forget(page);
        try {
            if (w?.get_compositor_private()) {
                const [x, y] = global.get_pointer();
                // its own size again (the one it had before it came into a tab), its top middle at the pointer
                const r = page.was?.rect ?? w.get_frame_rect();
                w.move_resize_frame(true, Math.round(x - r.width / 2), Math.round(y - 16), r.width, r.height);
                w.activate(global.get_current_time());
            }
        } catch (e) {
            logError(e, 'eushell: giving a window back at the pointer');
        }
    }

    /** A dialog of a brought-in window: centred over its page, and its tab chosen so the person sees what it asks. */
    dialogOf(w) {
        try {
            const parent = w?.get_transient_for?.();
            const page = parent && [...this.pages.values()].find(p => p.owner?.adopted === parent && p.hostWin);
            if (!page || !w.get_compositor_private())
                return;
            if (!page.host?.shown)
                this.wantTab(page);
            const inside = this.insideOf(page.hostWin);
            const {left, top, right, bottom} = page.host;
            const cx = inside.x + left + (inside.width - left - right) / 2, cy = inside.y + top + (inside.height - top - bottom) / 2;
            const r = w.get_frame_rect();
            w.move_frame(true, Math.round(cx - r.width / 2), Math.round(cy - r.height / 2));
        } catch (e) {
            logError(e, 'eushell: a dialog of a brought-in window');
        }
    }

    /** The host is asked to choose [page]'s tab (and comes forward). */
    wantTab(page) {
        if (locked())
            return;
        try {
            page.hostWin?.activate(global.get_current_time());
        } catch (e) {}
        this.tellHost(page, {act: 'winwant'});
    }

    /** A brought-in window brought forward while its tab isn't the open one (the dock's icon): its tab is chosen. */
    focused() {
        const f = global.display.focus_window;
        if (!f || locked())
            return;
        const page = [...this.pages.values()].find(p => p.owner?.adopted && p.owner.by && p.hostWin &&
            (p.owner.adopted === f || f.get_transient_for?.() === p.owner.adopted));
        if (page && !page.host?.shown && !page.holding.length)
            this.wantTab(page);
    }

    /**
     * A PROGRAM STARTED INTO A TAB (the address bar, §22): started as the dock starts it, and its first window, the moment
     * it is made, held for the asker's tab under [key], never seen on its own (as eumail's UNSEEN). A program already
     * running whose start only brings its window forward: that window. Said back as `winborn`, or `winnone` after 20 s.
     */
    launchInto(id, key, sender, pid) {
        if (!/^[A-Za-z0-9._-]{1,200}\.desktop$/.test(id) || !KEY.test(key) || this.pages.has(key))
            return {ok: false, error: 'bad ask'};
        const app = GShell.AppSystem.get_default().lookup_app(id);
        const info = app?.get_app_info();
        if (!app || !info?.should_show())
            return {ok: false, error: 'no program'};
        const exe = info.get_executable?.() ?? '';
        if (/\/(eu[a-z]+)$/.test(exe) || /^eu[a-z]+$/.test(exe))
            return {ok: false, error: 'family'};
        const page = new Page(this, key);
        this.pages.set(key, page);
        const seq = Math.max(0, ...global.get_window_actors().map(a => a.meta_window?.get_stable_sequence() ?? 0));
        page.owner = {sender: `${sender}#adopted`, by: sender, byPid: pid, pid: 0, window: 0, title: '', adopted: null, born: {id, after: seq}};
        if (!sender.startsWith('socket:'))
            this.watch(sender);
        const running = this.otherWindows().filter(w => GShell.WindowTracker.get_default().get_window_app(w) === app && !this.isGuest(w));
        app.activate();
        if (running.length) {
            // a program of one window (most): what its start shows is that window
            const w = running.sort((a, b) => b.get_user_time() - a.get_user_time())[0];
            this.later(() => this.born(page, w));
        } else {
            page.bornTimer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 20000, () => {
                page.bornTimer = 0;
                if (page.owner?.born && this.pages.get(key) === page) {
                    this.tellHost(page, {act: 'winnone'});
                    this.drop(page);
                }
                return GLib.SOURCE_REMOVE;
            });
        }
        return {ok: true, name: app.get_name(), running: running.length > 0};
    }

    /**
     * A window made just now: one a page waits for (launchInto) is held at once, before its first frame is seen. A Wayland
     * window often does not say yet whose it is when it is made (its app id comes a moment later): while a page waits, such
     * a window is kept out of sight until it says (at most a second), then held for the page or shown as it was.
     */
    bornCheck(w, again = false) {
        const waiting = [...this.pages.values()].filter(p => p.owner?.born && w.get_stable_sequence() > p.owner.born.after);
        if (!waiting.length || w.get_window_type() !== Meta.WindowType.NORMAL || w.get_transient_for() || this.appOf(w.get_pid()))
            return false;
        const app = GShell.WindowTracker.get_default().get_window_app(w);
        // (not the sandbox's id: a program started from inside another's sandbox carries that one's, e.g. an editor's snap)
        const names = [w.get_gtk_application_id?.(), w.get_wm_class(), w.get_wm_class_instance?.()].filter(Boolean).map(c => String(c).toLowerCase());
        for (const p of waiting) {
            const b = p.owner.born;
            const id = b.id.replace(/\.desktop$/, '').toLowerCase();
            if (app?.get_id() === b.id || names.includes(id)) {
                this.born(p, w);
                return true;
            }
        }
        if (again || names.length)
            return false;
        // not known yet: out of sight until it says whose it is
        const actor = w.get_compositor_private();
        const keep = [];
        const off = () => actor?.hide();
        keep.push([w, w.connect('shown', off)]);
        if (actor)
            keep.push([actor, actor.connect('notify::visible', () => actor.visible && off())]);
        off();
        let done = false;
        const decide = () => {
            if (done)
                return;
            done = true;
            for (const [o, id] of keep) {
                try {
                    o.disconnect(id);
                } catch (e) {}
            }
            if (!w.get_compositor_private())
                return;
            if (!this.bornCheck(w, true) && !this.isGuest(w))
                w.get_compositor_private()?.show();
        };
        keep.push([w, w.connect('notify::wm-class', () => this.later(decide))]);
        keep.push([w, w.connect('unmanaging', () => {
            done = true;
        })]);
        const t = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 1000, () => {
            this.idles.delete(t);
            decide();
            return GLib.SOURCE_REMOVE;
        });
        this.idles.add(t);
        return false;
    }

    born(page, w) {
        if (!page.owner?.born || this.pages.get(page.key) !== page || this.isGuest(w))
            return;
        if (page.bornTimer) {
            GLib.source_remove(page.bornTimer);
            page.bornTimer = 0;
        }
        delete page.owner.born;
        page.owner.adopted = w;
        page.owner.pid = w.get_pid();
        // a window that was open already keeps its own place to go back to; one made for the tab has none
        page.was = w.get_compositor_private()?.visible ? {rect: w.is_maximized() ? null : w.get_frame_rect(), max: w.is_maximized()} : {rect: null, max: false};
        page.guestWin = w;
        page.hold(w);
        // (its host may be known already: forgotten here, so the page is laid now that both windows are there)
        page.hostWin = null;
        page.update();
        this.tellHost(page, {act: 'winborn', ...this.describeOther(w)});
    }

    /** A family window: its program is one of the family's (a page lent into another window counts as its owner's). */
    familyWindows() {
        const out = [];
        for (const a of global.get_window_actors()) {
            const win = a.meta_window;
            if (!win || win.is_skip_taskbar?.() && !this.isGuest(win))
                continue;
            const app = this.appOf(win.get_pid());
            if (app)
                out.push({win, app});
        }
        return out;
    }

    describe(win, app = '') {
        const x11 = win.get_client_type() === Meta.WindowClientType.X11;
        return {app, title: win.get_title() ?? '', seq: win.get_stable_sequence(), id: x11 ? String(parseInt(win.get_description().split(' ')[0], 16)) : `w${win.get_stable_sequence()}`,
            x11, minimized: win.minimized, guest: this.isGuest(win)};
    }

    under() {
        const [x, y, mods] = global.get_pointer();
        // whether the first button is still down: a drag whose ending never reached its program
        // (a Wayland drag let go over an X11 window that never answered) is over when it is up
        const button = (mods & Clutter.ModifierType.BUTTON1_MASK) !== 0;
        return {...this.underAt(x, y), button};
    }

    underAt(x, y) {
        const stack = global.get_window_actors().map(a => a.meta_window).filter(w => w && !w.minimized && w.get_compositor_private()?.visible);
        for (let i = stack.length - 1; i >= 0; i--) {
            const r = stack[i].get_frame_rect();
            if (x < r.x || y < r.y || x >= r.x + r.width || y >= r.y + r.height)
                continue;
            // the window on top there; a lent page stands for its host (the drop lands in the host's strip)
            const page = [...this.pages.values()].find(p => p.guestWin === stack[i]);
            const w = page?.hostWin ?? stack[i];
            const app = this.appOf(w.get_pid());
            return app ? {app, ...this.describe(w, app), x, y} : {app: null};
        }
        return {app: null};
    }

    /** eubrowser: {x, y, end} from its window's corner ([end]: what drops down ends at x). eusafe: the same, on the screen. */
    from(ask, pid) {
        const app = this.appOf(pid), now = GLib.get_monotonic_time() / 1000;
        if (app === 'eubrowser') {
            const win = global.display.focus_window;
            if (win?.get_pid() !== pid || !Number.isFinite(ask.x) || !Number.isFinite(ask.y))
                return {ok: false, error: 'no place'};
            this.asked = {win, x: ask.x, y: ask.y, end: ask.end === true, at: now};
            return {ok: true};
        }
        const a = this.asked;
        if (app !== 'eusafe' || !a)
            return {ok: false, error: 'no place'};
        this.asked = null;
        if (now - a.at > FROM_MS || !a.win.get_compositor_private() || a.win.minimized)
            return {ok: false, error: 'no place'};
        // (inside that window, whatever was said)
        const r = a.win.get_frame_rect(), within = (v, most) => Math.round(Math.min(Math.max(v, 0), most));
        return {ok: true, x: r.x + within(a.x, r.width), y: r.y + within(a.y, r.height), end: a.end};
    }

    /** The family app a process is: its program file, or (a test's java, when listed) its main class. */
    appOf(pid) {
        if (!pid)
            return '';
        const exe = this.programOf(pid);
        if (!PROGRAMS.has(exe))
            return '';
        const app = appOfProgram(exe);
        if (app)
            return app;
        try {
            const [, bytes] = GLib.file_get_contents(`/proc/${pid}/cmdline`);
            // com.eumeter.<app>.desktop.MainKt; eumeter's own is com.eumeter.desktop.MainKt
            const m = /com\.eumeter\.(?:([a-z]+)\.)?desktop\.MainKt/.exec(new TextDecoder().decode(bytes));
            return m ? ({undefined: 'eumeter', euclock: 'eutime', keys: 'eusafe'}[m[1]] ?? m[1] ?? 'eumeter') : '';
        } catch (e) {
            return '';
        }
    }

    exists(window) {
        const x = `0x${window.toString(16)}`;
        return global.get_window_actors().some(a => a.meta_window.get_description().split(' ')[0] === x);
    }

    drop(page) {
        page.free();
        this.forget(page);
        if (page.bornTimer)
            GLib.source_remove(page.bornTimer);
        const used = new Set([...[...this.pages.values()].flatMap(p => [p.owner?.sender, p.owner?.by, p.host?.sender]), ...[...this.strips.values()].map(s => s.sender)]);
        for (const [name, id] of [...this.watches]) {
            if (!used.has(name)) {
                Gio.DBus.session.unwatch_name(id);
                this.watches.delete(name);
            }
        }
    }

    /** A program that leaves the bus (closed, crashed) takes back what it asked for. */
    watch(sender) {
        if (this.watches.has(sender))
            return;
        this.watches.set(sender, Gio.DBus.session.watch_name(sender, Gio.BusNameWatcherFlags.NONE, null, () => this.gone(sender)));
    }

    gone(sender) {
        for (const [sid, s] of [...this.strips]) {
            if (s.sender === sender)
                this.strips.delete(sid);
        }
        for (const p of [...this.pages.values()]) {
            if (p.owner?.sender === sender || p.owner?.by === sender || p.host?.sender === sender)
                this.drop(p);
        }
    }

    pidOf(sender) {
        return new Promise(done => {
            Gio.DBus.session.call('org.freedesktop.DBus', '/org/freedesktop/DBus', 'org.freedesktop.DBus',
                'GetConnectionUnixProcessID', new GLib.Variant('(s)', [sender]), new GLib.VariantType('(u)'),
                Gio.DBusCallFlags.NONE, 2000, null, (c, r) => {
                    try {
                        done(c.call_finish(r).deepUnpack()[0]);
                    } catch (e) {
                        done(0);
                    }
                });
        });
    }

    programOf(pid) {
        try {
            return GLib.file_read_link(`/proc/${pid}/exe`);
        } catch (e) {
            return '';
        }
    }
}

export default class EushellExtension extends Extension {
    enable() {
        this._shell = new Shell();
        const shell = this._shell;
        import('./corners.js').then(c => {
            // (turned off again before it was read: nothing to hold)
            if (this._shell !== shell)
                return;
            shell.corners = new c.RoundCorners(w => PROGRAMS.has(shell.programOf(w.get_pid())),
                w => [...shell.pages.values()].find(p => p.guestWin === w && p.laid)?.hostWin ?? null);
        }).catch(e => console.warn(`eushell corners: ${e}`));
        import('./tray.js').then(t => t.attach(this, PROGRAMS)).catch(e => console.warn(`eushell tray: ${e}`));
    }

    disable() {
        this._shell?.corners?.destroy();
        this._shell?.destroy();
        this._shell = null;
    }
}
