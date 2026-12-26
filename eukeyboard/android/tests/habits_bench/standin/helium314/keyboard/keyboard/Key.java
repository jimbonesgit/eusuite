// SPDX-License-Identifier: GPL-3.0-only
// habits_bench: a stand-in with only what the bench asks of the real class (see ../habits_bench.sh)
package helium314.keyboard.keyboard;
import android.graphics.Rect;
public final class Key {
    private final int code, x, y, w, h; private final Rect hit;
    /** The key as drawn, and the box it is hit in: HeliBoard's Key makes both from its KeyParams in the same way. */
    public Key(int code, int x, int y, int w, int h, Rect hit) { this.code = code; this.x = x; this.y = y; this.w = w; this.h = h; this.hit = hit; }
    public int getCode() { return code; }
    public int getX() { return x; }
    public int getY() { return y; }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
    public Rect getHitBox() { return hit; }
    public boolean isSpacer() { return false; }
    public int squaredDistanceToEdge(final int px, final int py) {
        final int edgeX = px < x ? x : Math.min(px, x + w), edgeY = py < y ? y : Math.min(py, y + h);
        return (px - edgeX) * (px - edgeX) + (py - edgeY) * (py - edgeY);
    }
}
