package com.eumeter.eutube.errors;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEngineEventListener;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

/**
 * eutube: where the last playback errors are kept on the device (the rules: {@link PlaybackErrors}), and what
 * SmartTube's player and the phone's player call when one happens. Kept in a store of the layer's own
 * (eutube/android/keeps.list), never sent anywhere, cleared by the person from the page.
 */
public final class ErrorStore {
    public static final String PREFS = "eutube_errors";
    private static final String LIST = "list";

    private ErrorStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized List<String> all(Context context) {
        return PlaybackErrors.decode(prefs(context).getString(LIST, null));
    }

    public static synchronized void note(Context context, String kind, Throwable error) {
        if (context == null) return;
        try {
            List<String> list = PlaybackErrors.add(all(context), System.currentTimeMillis(), PlaybackErrors.describe(kind, error));
            prefs(context).edit().putString(LIST, PlaybackErrors.encode(list)).apply();
        } catch (RuntimeException e) { /* keeping an error must never be one */ }
    }

    /** The person's own press on "Clear the list". */
    public static synchronized void forget(Context context) {
        prefs(context).edit().remove(LIST).apply();
    }

    public static String page(Context context) {
        return PlaybackErrors.page(all(context), new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.ROOT));
    }

    // ── SmartTube's TV player (ErrorFixerController, through apply.py) ──

    /** The engine gave an error and SmartTube is about to try again: kept, and said in one line while it tries. */
    public static void engine(Context context, Activity player, int type, int renderer, Throwable error) {
        note(context, kind(type, renderer), error);
        if (context != null) ErrorLine.show(player, context.getString(R.string.eutube_errors_retry));
    }

    /** The video's formats could not be loaded. */
    public static void format(Context context, Activity player, Throwable error) {
        note(context, "The video could not be loaded", error);
        if (context != null) ErrorLine.show(player, context.getString(R.string.eutube_errors_retry));
    }

    /** SmartTube switched subtitles off because of an error: said, so the person knows why they went. */
    public static void subtitlesOff(Context context, Activity player) {
        note(context, "Subtitles were switched off by the player, after an error or a stall in loading them", null);
        if (context != null) ErrorLine.show(player, context.getString(R.string.eutube_errors_subs_off), true);
    }

    public static String kind(int type, int renderer) {
        String what = type == PlayerEngineEventListener.ERROR_TYPE_SOURCE ? "Source error"
                : type == PlayerEngineEventListener.ERROR_TYPE_RENDERER ? "Renderer error"
                : type == PlayerEngineEventListener.ERROR_TYPE_UNEXPECTED ? "Unexpected error" : "Player error " + type;
        String where = renderer == PlayerEngineEventListener.RENDERER_INDEX_VIDEO ? "video"
                : renderer == PlayerEngineEventListener.RENDERER_INDEX_AUDIO ? "sound"
                : renderer == PlayerEngineEventListener.RENDERER_INDEX_SUBTITLE ? "subtitles" : "which part is not known";
        return what + " (" + where + ")";
    }
}
