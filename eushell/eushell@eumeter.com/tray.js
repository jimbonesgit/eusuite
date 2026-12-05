// eushell's tray part: a single LEFT click on a family program's tray icon
// opens what the program gives for it (euweather: the graph panel) instead
// of the menu; the RIGHT click still opens the menu (Jim, 2026-11-29).
//
// The icons belong to the AppIndicator extension (Ubuntu's, for shell 45–50).
// On its own it opens an item's menu on a single left click and calls the
// item's Activate only on a double click, after waiting out the double-click
// time. Here, a press of the primary button on one of OUR items is taken
// before the icon sees it ('button-press-event' handlers run before the
// icon's own vfunc, and a handler that stops the event stops it there), and
// the item's Activate(x, y) is called through the extension's own call (so
// the program is also handed the activation token to raise its window).
//
// OUR items only: an item is ours when the program that owns its bus name
// runs from one of the family's files (the same list and the same kernel's
// word, /proc/<pid>/exe, as the tab pages). Every other app's icon is never
// touched. An item that says it cannot be activated keeps its menu.
//
// If the AppIndicator extension is not there or has changed (no status icon
// with an indicator, a bus name and open()), nothing is hooked and clicks
// behave as the extension makes them: it falls back silently.
//
// Hooked from extension.js by one line in enable(); taken off with the shell.

import Clutter from 'gi://Clutter';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';

class TrayClicks {
    constructor(programs) {
        this.programs = programs;
        this.icons = new Map();   // status icon → [press id, destroy id]
        this.asked = new Set();   // status icons whose program is being looked up
        this.boxes = [];
        this.dead = false;
        const panel = Main.panel;
        for (const box of [panel?._leftBox, panel?._centerBox, panel?._rightBox]) {
            if (box?.connect)
                this.boxes.push([box, box.connect('child-added', () => this.scan())]);
        }
        this.scan();
    }

    destroy() {
        this.dead = true;
        for (const [box, id] of this.boxes)
            box.disconnect(id);
        this.boxes = [];
        for (const [icon, ids] of this.icons) {
            for (const id of ids)
                icon.disconnect(id);
        }
        this.icons.clear();
    }

    /** Every AppIndicator icon in the top bar not looked at yet. */
    scan() {
        let all;
        try {
            all = Object.values(Main.panel.statusArea ?? {});
        } catch (e) {
            return;
        }
        for (const icon of all) {
            if (this.dead || !icon || this.icons.has(icon) || this.asked.has(icon))
                continue;
            const ind = icon._indicator;
            if (!ind || typeof ind.busName !== 'string' || typeof ind.open !== 'function' || !icon.menu)
                continue;
            this.asked.add(icon);
            this.ours(ind.busName).then(yes => {
                this.asked.delete(icon);
                if (yes && !this.dead && !this.icons.has(icon) && icon._indicator === ind)
                    this.take(icon);
            });
        }
    }

    take(icon) {
        try {
            const press = icon.connect('button-press-event', (_, event) => this.press(icon, event));
            const gone = icon.connect('destroy', () => this.icons.delete(icon));
            this.icons.set(icon, [press, gone]);
        } catch (e) {
            // not an actor of the kind expected: leave it as it is
        }
    }

    press(icon, event) {
        try {
            const ind = icon._indicator;
            // (never while the screen is locked: eushell stays on then only to keep tabs, docs/SHARED_TABS.md §24)
            if (Main.sessionMode.isLocked || event.get_button() !== Clutter.BUTTON_PRIMARY || !ind || ind.supportsActivation === false)
                return Clutter.EVENT_PROPAGATE;
            if (icon.menu?.isOpen) {
                // a left click on an open menu's icon closes it, as before
                icon.menu.close();
                return Clutter.EVENT_STOP;
            }
            const [x, y] = event.get_coords();
            ind.open(Math.round(x), Math.round(y), event.get_time())?.catch?.(() => {});
            return Clutter.EVENT_STOP;
        } catch (e) {
            return Clutter.EVENT_PROPAGATE;
        }
    }

    /** The program owning [name] runs from one of the family's files. */
    ours(name) {
        return new Promise(done => {
            Gio.DBus.session.call('org.freedesktop.DBus', '/org/freedesktop/DBus', 'org.freedesktop.DBus',
                'GetConnectionUnixProcessID', new GLib.Variant('(s)', [name]), new GLib.VariantType('(u)'),
                Gio.DBusCallFlags.NONE, 2000, null, (c, r) => {
                    try {
                        const [pid] = c.call_finish(r).deepUnpack();
                        done(this.programs.has(GLib.file_read_link(`/proc/${pid}/exe`)));
                    } catch (e) {
                        done(false);
                    }
                });
        });
    }
}

/** Starts the tray part beside [ext]'s shell and ends it with that shell. */
export function attach(ext, programs) {
    const shell = ext._shell;
    if (!shell || shell._tray)
        return;
    shell._tray = new TrayClicks(programs);
    const destroy = shell.destroy;
    shell.destroy = function () {
        this._tray?.destroy();
        this._tray = null;
        return destroy.call(this);
    };
}
