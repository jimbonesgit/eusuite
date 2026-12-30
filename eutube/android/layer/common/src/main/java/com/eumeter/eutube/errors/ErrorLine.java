package com.eumeter.eutube.errors;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * eutube: one line at the top of the TV player while it tries again after an error. It says a change and then
 * goes: when playing resumes ({@link #gone}), or by itself after {@link #STAYS_MS} if playing never does.
 * A note that is not about trying again (subtitles were switched off) stays its {@link #STAYS_MS} through
 * playing, or nobody would have the time to read why the subtitles went.
 */
public final class ErrorLine {
    private static final String TAG = "eutube_error_line";
    private static final long STAYS_MS = 20_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LEAVING = new Object();
    private static boolean sNote; // main thread only: what stands is a note, not the trying-again line

    private ErrorLine() {}

    public static void show(Activity activity, final String text) { show(activity, text, false); }

    public static void show(Activity activity, final String text, final boolean note) {
        if (activity == null || text == null) return;
        final WeakReference<Activity> where = new WeakReference<>(activity);
        MAIN.post(() -> {
            try {
                Activity a = where.get();
                if (a == null || a.isFinishing()) return;
                ViewGroup root = a.findViewById(android.R.id.content);
                if (root == null) return;
                View had = root.findViewWithTag(TAG);
                TextView line = had instanceof TextView ? (TextView) had : null;
                if (line != null && sNote && !note) return; // the note is read first; the error is kept in the list all the same
                if (line == null) {
                    line = new TextView(a);
                    line.setTag(TAG);
                    line.setTextColor(0xFFE4DACD);
                    line.setBackgroundColor(0xE60D0A08);
                    line.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                    line.setGravity(Gravity.CENTER);
                    line.setFocusable(false);
                    line.setClickable(false);
                    int pad = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12, a.getResources().getDisplayMetrics()));
                    line.setPadding(pad * 2, pad, pad * 2, pad);
                    FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                    place.topMargin = pad * 2;
                    root.addView(line, place);
                }
                line.setText(text);
                sNote = note;
                MAIN.removeCallbacksAndMessages(LEAVING);
                MAIN.postAtTime(() -> take(where.get()), LEAVING, SystemClock.uptimeMillis() + STAYS_MS);
            } catch (RuntimeException e) { /* a line that cannot be drawn is not worth a crash */ }
        });
    }

    /** Playing resumed: the trying-again line goes. */
    public static void gone(Activity activity) {
        if (activity == null) return;
        final WeakReference<Activity> where = new WeakReference<>(activity);
        MAIN.post(() -> { if (!sNote) take(where.get()); });
    }

    /** The player closed: whatever stands goes. */
    public static void closed(Activity activity) {
        if (activity == null) return;
        final WeakReference<Activity> where = new WeakReference<>(activity);
        MAIN.post(() -> take(where.get()));
    }

    private static void take(Activity a) {
        try {
            MAIN.removeCallbacksAndMessages(LEAVING);
            sNote = false;
            if (a == null) return;
            ViewGroup root = a.findViewById(android.R.id.content);
            View had = root == null ? null : root.findViewWithTag(TAG);
            if (had != null) root.removeView(had);
        } catch (RuntimeException e) { /* as above */ }
    }
}
