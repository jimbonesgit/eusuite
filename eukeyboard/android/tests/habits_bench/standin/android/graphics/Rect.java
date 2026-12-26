// SPDX-License-Identifier: GPL-3.0-only
// habits_bench: a stand-in with only what the bench asks of the real class (see ../habits_bench.sh)
package android.graphics;
public final class Rect {
    public int left, top, right, bottom;
    public Rect(int l, int t, int r, int b) { left = l; top = t; right = r; bottom = b; }
    public int width() { return right - left; }
    public int height() { return bottom - top; }
    public float exactCenterX() { return (left + right) * 0.5f; }
    public float exactCenterY() { return (top + bottom) * 0.5f; }
}
