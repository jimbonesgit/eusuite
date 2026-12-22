// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.swipe

import android.util.Log

/** The open swipe engine, built into the app's own native build (jni/euswipe). Nothing is loaded from outside the APK. */
object EuSwipeJni {
    @JvmField
    val loaded: Boolean = try {
        System.loadLibrary("euswipe")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.e("EuSwipe", "the swipe engine is not in this build", e)
        false
    }

    @JvmStatic external fun nativeCreate(model: ByteArray, labels: IntArray, boxes: FloatArray, words: ByteArray, out: IntArray): Long
    @JvmStatic external fun nativeDecode(handle: Long, points: FloatArray, aspect: Float, count: Int): ByteArray?
    @JvmStatic external fun nativeDestroy(handle: Long)
}
