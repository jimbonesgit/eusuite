// SPDX-License-Identifier: GPL-3.0-only
package com.google.android.apps.inputmethod.libs.mozc.session;

/**
 * eukeyboard: Mozc's door into the app. libmozc.so (Mozc at the commit eukeyboard/android/apply.py pins, built by
 * eukeyboard/android/mozc-build.sh) looks for a class of exactly this name and these four methods
 * (src/android/jni/mozcjni.cc): the name is Mozc's, the file is ours. Nothing here is Google's code; the app's
 * side of the conversation is com.eumeter.eukeyboard.japanese.
 */
public final class MozcJni {
    private MozcJni() {}

    /** Ties the three methods below to the library. Called once, after the library is loaded. */
    public static native boolean initialize();

    /** One exchange: a `mozc.commands.Command` in, the same with its output filled. */
    public static native byte[] evalCommand(byte[] command);

    /** Makes the engine: where it keeps what it learns, and the dictionary file. True when it stands. */
    public static native boolean onPostLoad(String profileDirectory, String dataFile);

    /** The dictionary's version, or an empty text when the engine stands without its dictionary. */
    public static native String getDataVersion();
}
