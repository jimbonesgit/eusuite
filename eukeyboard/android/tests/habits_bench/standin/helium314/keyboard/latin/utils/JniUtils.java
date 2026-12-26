// SPDX-License-Identifier: GPL-3.0-only
// habits_bench: a stand-in with only what the bench asks of the real class (see ../habits_bench.sh)
package helium314.keyboard.latin.utils;
public final class JniUtils {
    static { System.load(System.getProperty("habits.native")); }
    public static void loadNativeLibrary() {}
}
