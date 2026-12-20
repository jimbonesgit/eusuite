// THE SAME CORNERS ON EVERY FAMILY WINDOW (Jim, 2026-12-20: "rounded vs sharp corner at app edges, wildly varying!!!
// make aesthetics CONSISTENT please"; docs/FAMILY_UI.md §20). Who draws a window's edge decided its corners: GNOME rounds a
// titled window's top and leaves its foot square, Firefox and Thunderbird round their own, and a window whose tabs are its
// title bar was square all round. Here the family's windows all get the desktop's own radius, 15, at all four corners:
// what lies outside the curve is simply not drawn. A window that fills the screen, or its height or width, has square
// corners, as GNOME's have. A page laid in another window's tab has none of its own: it takes the curve only where its
// corner is its host's corner. Nothing about the window itself changes, and no other program's window is touched.

import Cogl from 'gi://Cogl';
import GLib from 'gi://GLib';
import GObject from 'gi://GObject';
import Meta from 'gi://Meta';
import GShell from 'gi://Shell';

const RADIUS = 15;         // libadwaita's window corner, which GNOME also gives a titled window's top (measured, GNOME 50)
// An effect's picture is drawn with a margin (clutter's enlarge for effects: 2 px before, 1 after), whole pixels.
const BEFORE = 2, MARGIN = 3;
const NAME = 'eushell-corners';
const HOOK = (Cogl.SnippetHook ?? GShell.SnippetHook).FRAGMENT;

const DECLARATIONS = `
uniform vec2 eu_full;
uniform vec4 eu_box;
uniform vec4 eu_radii;`;
// (the colour has its alpha multiplied in: scaling all four fades it out)
const CODE = `
vec2 p = cogl_tex_coord_in[0].xy * eu_full;
if (p.x >= eu_box.x && p.x <= eu_box.z && p.y >= eu_box.y && p.y <= eu_box.w) {
    bool left = p.x < (eu_box.x + eu_box.z) * 0.5;
    bool top = p.y < (eu_box.y + eu_box.w) * 0.5;
    float r = top ? (left ? eu_radii.x : eu_radii.y) : (left ? eu_radii.w : eu_radii.z);
    vec2 c = vec2(left ? eu_box.x + r : eu_box.z - r, top ? eu_box.y + r : eu_box.w - r);
    if (r > 0.0 && (left ? p.x < c.x : p.x > c.x) && (top ? p.y < c.y : p.y > c.y))
        cogl_color_out *= clamp(r - distance(p, c) + 0.5, 0.0, 1.0);
}`;

const Corners = GObject.registerClass(class EushellCorners extends GShell.GLSLEffect {
    vfunc_build_pipeline() {
        this.add_glsl_snippet(HOOK, DECLARATIONS, CODE, false);
    }

    lay(full, box, radii) {
        const now = JSON.stringify([full, box, radii]);
        if (now === this._now)
            return;
        this._now = now;
        this._full ??= this.get_uniform_location('eu_full');
        this._box ??= this.get_uniform_location('eu_box');
        this._radii ??= this.get_uniform_location('eu_radii');
        this.set_uniform_float(this._full, 2, full);
        this.set_uniform_float(this._box, 4, box);
        this.set_uniform_float(this._radii, 4, radii);
        this.queue_repaint();
    }
});

const KINDS = new Set([Meta.WindowType.NORMAL, Meta.WindowType.DIALOG, Meta.WindowType.MODAL_DIALOG]);
const square = w => w.is_fullscreen() || w.maximized_horizontally || w.maximized_vertically;

/** [family]: is this window one of the family's programs'; [hostOf]: the window [w] is laid in as a page now, or null. */
export class RoundCorners {
    constructor(family, hostOf) {
        this.family = family;
        this.hostOf = hostOf;
        this.held = new Map();   // window → {signals}
        this.later = 0;
        this.made = global.display.connect('window-created', (_, w) => this.take(w));
        for (const a of global.get_window_actors())
            this.take(a.meta_window);
    }

    take(w) {
        if (!w || this.held.has(w) || w.is_override_redirect() || !KINDS.has(w.get_window_type()) || !this.family(w))
            return;
        const go = () => this.soon();
        const signals = ['size-changed', 'position-changed', 'notify::maximized-horizontally', 'notify::maximized-vertically', 'notify::fullscreen', 'shown']
            .map(s => w.connect(s, go));
        signals.push(w.connect('unmanaged', () => this.held.delete(w)));
        this.held.set(w, signals);
        const actor = w.get_compositor_private();
        actor?.connectObject?.('first-frame', go, this);
        this.soon();
    }

    /** All of them once, after what is happening now is done: a page follows its host, so one change moves two. */
    soon() {
        if (this.later)
            return;
        this.later = GLib.idle_add(GLib.PRIORITY_HIGH_IDLE, () => {
            this.later = 0;
            for (const w of this.held.keys()) {
                try {
                    this.lay(w);
                } catch (e) {
                    console.warn(`eushell corners: ${e}`);
                }
            }
            return GLib.SOURCE_REMOVE;
        });
    }

    /** top left, top right, bottom right, bottom left */
    radii(w) {
        const host = this.hostOf(w);
        if (!host)
            return square(w) ? [0, 0, 0, 0] : [RADIUS, RADIUS, RADIUS, RADIUS];
        if (square(host))
            return [0, 0, 0, 0];
        const f = w.get_frame_rect();
        const h = host.get_frame_rect();
        const near = (a, b) => Math.abs(a - b) <= 1;
        const l = near(f.x, h.x), t = near(f.y, h.y), r = near(f.x + f.width, h.x + h.width), b = near(f.y + f.height, h.y + h.height);
        return [l && t, r && t, r && b, l && b].map(on => on ? RADIUS : 0);
    }

    lay(w) {
        // what the window shows, without the shadow the desktop draws round it: that stays whole
        const surface = w.get_compositor_private()?.get_first_child();
        if (!surface)
            return;
        const radii = this.radii(w);
        let effect = surface.get_effect(NAME);
        if (!radii.some(r => r > 0)) {
            // (nothing to cut: no effect, so a window filling the screen is drawn as directly as before)
            if (effect)
                surface.remove_effect(effect);
            return;
        }
        const f = w.get_frame_rect();
        const b = w.get_buffer_rect();
        if (!f.width || !b.width)
            return;
        if (!effect) {
            effect = new Corners();
            surface.add_effect_with_name(NAME, effect);
        }
        const x = f.x - b.x + BEFORE, y = f.y - b.y + BEFORE;
        effect.lay([b.width + MARGIN, b.height + MARGIN], [x, y, x + f.width, y + f.height], radii);
    }

    destroy() {
        if (this.later)
            GLib.source_remove(this.later);
        this.later = 0;
        global.display.disconnect(this.made);
        for (const [w, signals] of this.held) {
            signals.forEach(id => w.disconnect(id));
            const actor = w.get_compositor_private();
            actor?.disconnectObject?.(this);
            const surface = actor?.get_first_child();
            const effect = surface?.get_effect(NAME);
            if (effect)
                surface.remove_effect(effect);
        }
        this.held.clear();
    }
}
