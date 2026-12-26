// SPDX-License-Identifier: GPL-3.0-only
// habits_bench: a stand-in with only what the bench asks of the real class (see ../habits_bench.sh)
package helium314.keyboard.latin.utils;
public final class Log {
    public static void d(String t, String m) {}
    public static void e(String t, String m, Throwable e) { throw new RuntimeException(m, e); }
}
