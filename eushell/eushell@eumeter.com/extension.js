// eushell: one eu family app's tab inside another (docs/SHARED_TABS.md).
//
// An OWNER app asks that a window of its own be laid over a page; a HOST app
// says where, in a window of its own. Both name the same key, which only they
// two know. Until both have asked, nothing happens; when either says it is
// over, leaves the bus or closes its window, the owner's window is an
// ordinary window again.
//
// Who may ask: programs of the family, told by the file they run from (the
// kernel's word, /proc/<pid>/exe). What they may ask: only for windows of
// their own process. No network, no settings, no files but that one link.

import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';

const NAME = 'com.eumeter.eushell';
const PATH = '/com/eumeter/eushell';
const XML = `<node><interface name="${NAME}"><method name="Say">
  <arg type="s" name="ask" direction="in"/><arg type="s" name="answer" direction="out"/>
</method></interface></node>`;

const MAX_PAGES = 64;
const KEY = /^[A-Za-z0-9_-]{16,64}$/;

// The family's programs, by the path they run from (install-desktop.sh, eubrowser/ and eumail/desktop/install.sh).
// Those under /opt belong to root; the two Mozilla ones are in the person's own home.
const IN_OPT = ['eumeter', 'eusync', 'eufiles', 'euview', 'euweather', 'eumessages', 'eutime'].map(n => `/opt/${n}/bin/${n}`);
const HOME = GLib.get_home_dir();
const PROGRAMS = new Set([
    ...IN_OPT,
    '/opt/euoffice/bin/coda-qt',
    `${HOME}/.local/share/eubrowser/firefox/firefox`, `${HOME}/.local/share/eubrowser/firefox/firefox-bin`,
    `${HOME}/.local/share/eumail/thunderbird/thunderbird`, `${HOME}/.local/share/eumail/thunderbird/thunderbird-bin`,
]);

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
    }

    /** Looks for the two windows again and lays the one over the other, when both are there. */
    update() {
        const hostWin = this.host && this.shell.find(this.host);
        const guestWin = this.owner && this.shell.find(this.owner);
        if (hostWin !== this.hostWin || guestWin !== this.guestWin) {
            this.unhook();
            this.hostWin = hostWin ?? null;
            this.guestWin = guestWin ?? null;
            if (this.hostWin && this.guestWin && this.hostWin !== this.guestWin)
                this.hook();
        }
        this.lay();
    }

    hook() {
        const on = (o, name, f) => this.signals.push([o, o.connect(name, f)]);
        on(this.hostWin, 'position-changed', () => this.lay());
        on(this.hostWin, 'size-changed', () => this.lay());
        on(this.hostWin, 'notify::minimized', () => this.lay());
        on(this.hostWin, 'workspace-changed', () => this.lay());
        on(this.hostWin, 'unmanaging', () => this.free());
        on(this.guestWin, 'unmanaging', () => this.free());
        this.guestWin.hide_from_window_list();
        this.guestWin.change_workspace(this.hostWin.get_workspace());
    }

    unhook() {
        for (const [o, id] of this.signals)
            o.disconnect(id);
        this.signals = [];
    }

    /** The windows are ordinary ones again (the page stays asked for: a window shown again is found again). */
    free() {
        const guest = this.guestWin;
        this.unhook();
        this.guestWin = null;
        this.hostWin = null;
        if (!guest)
            return;
        guest.show_in_window_list();
        guest.get_compositor_private()?.show();
    }

    get laid() {
        return this.signals.length > 0;
    }

    lay() {
        if (!this.laid)
            return;
        const {left, top, right, bottom, shown} = this.host;
        const actor = this.guestWin.get_compositor_private();
        if (!shown || this.hostWin.minimized) {
            actor?.hide();
            return;
        }
        actor?.show();
        const inside = this.hostWin.frame_rect_to_client_rect(this.hostWin.get_frame_rect());
        const w = inside.width - left - right, h = inside.height - top - bottom;
        if (w < 50 || h < 50)
            return;
        const ws = this.hostWin.get_workspace();
        if (this.guestWin.get_workspace() !== ws)
            this.guestWin.change_workspace(ws);
        const at = this.guestWin.get_frame_rect();
        if (at.x !== inside.x + left || at.y !== inside.y + top || at.width !== w || at.height !== h)
            this.guestWin.move_resize_frame(false, inside.x + left, inside.y + top, w, h);
        this.above();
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
}

class Shell {
    constructor() {
        this.pages = new Map();     // key → Page
        this.watches = new Map();   // bus name → watch id
        this.signals = [
            [global.display, global.display.connect('window-created', (_, w) => this.later(() => this.updateAll()))],
            [global.display, global.display.connect('restacked', () => this.restacked())],
        ];
        this.idles = new Set();
        this.obj = Gio.DBusExportedObject.wrapJSObject(XML, this);
        this.obj.export(Gio.DBus.session, PATH);
        this.name = Gio.DBus.session.own_name(NAME, Gio.BusNameOwnerFlags.NONE, null, null);
    }

    destroy() {
        this.obj.unexport();
        Gio.DBus.session.unown_name(this.name);
        for (const id of this.idles)
            GLib.source_remove(id);
        for (const [o, id] of this.signals)
            o.disconnect(id);
        for (const id of this.watches.values())
            Gio.DBus.session.unwatch_name(id);
        for (const p of this.pages.values())
            p.free();
        this.pages.clear();
        this.watches.clear();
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
            if (p.laid && p.host.shown)
                p.above();
        }
        this.stacking = false;
    }

    isGuest(w) {
        return [...this.pages.values()].some(p => p.guestWin === w);
    }

    /** The asked-for window: of that process and no other, by its X id, or (a Wayland window has none) by its whole title. */
    find({pid, window, title}) {
        const x = window ? `0x${window.toString(16)}` : null;
        return global.get_window_actors().map(a => a.meta_window).find(w =>
            w.get_pid() === pid && (x ? w.get_description().split(' ')[0] === x : title && w.get_title() === title)) ?? null;
    }

    // ── the bus ────────────────────────────────────────────────────────────

    async SayAsync([text], invocation) {
        let answer;
        try {
            answer = await this.say(JSON.parse(text.slice(0, 4096)), invocation.get_sender());
        } catch (e) {
            answer = {ok: false, error: 'bad ask'};
        }
        invocation.return_value(new GLib.Variant('(s)', [JSON.stringify(answer)]));
    }

    async say(ask, sender) {
        const no = error => ({ok: false, error});
        const pid = await this.pidOf(sender);
        if (!pid || !PROGRAMS.has(this.programOf(pid)))
            return no('not family');
        if (ask.op === 'hello')
            return {ok: true, app: 'eushell', version: 1};
        if (typeof ask.key !== 'string' || !KEY.test(ask.key))
            return no('bad key');
        const side = n => Number.isInteger(n) && n >= 0 && n <= 20000 ? n : null;
        const window = Number.isInteger(ask.window) && ask.window > 0 ? ask.window : 0;
        const title = typeof ask.title === 'string' ? ask.title.slice(0, 500) : '';
        let page = this.pages.get(ask.key);
        if (ask.op === 'drop') {
            if (page && [page.owner?.sender, page.host?.sender].includes(sender))
                this.drop(page);
            return {ok: true};
        }
        if (ask.op !== 'lend' && ask.op !== 'host')
            return no('unknown');
        if (!window && !title)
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
        if (!page) {
            if (this.pages.size >= MAX_PAGES)
                return no('too many');
            page = new Page(this, ask.key);
            this.pages.set(ask.key, page);
        }
        if (me === 'owner') {
            page.owner = {sender, pid, window, title};
        } else {
            const sides = [ask.left, ask.top, ask.right, ask.bottom].map(side);
            if (sides.includes(null))
                return no('bad place');
            const [left, top, right, bottom] = sides;
            page.host = {sender, pid, window, title, left, top, right, bottom, shown: ask.shown === true};
        }
        this.watch(sender);
        page.update();
        return {ok: true};
    }

    exists(window) {
        const x = `0x${window.toString(16)}`;
        return global.get_window_actors().some(a => a.meta_window.get_description().split(' ')[0] === x);
    }

    drop(page) {
        page.free();
        this.pages.delete(page.key);
        const used = new Set([...this.pages.values()].flatMap(p => [p.owner?.sender, p.host?.sender]));
        for (const [name, id] of this.watches) {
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
        this.watches.set(sender, Gio.DBus.session.watch_name(sender, Gio.BusNameWatcherFlags.NONE, null, () => {
            for (const p of [...this.pages.values()]) {
                if (p.owner?.sender === sender || p.host?.sender === sender)
                    this.drop(p);
            }
        }));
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
    }

    disable() {
        this._shell?.destroy();
        this._shell = null;
    }
}
