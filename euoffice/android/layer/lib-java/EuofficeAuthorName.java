// euoffice's layer (copied into Collabora's editor module, android/lib, by euoffice/android/apply.py).
package com.eumeter.euoffice;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.libreoffice.androidlib.R;

/**
 * THE AUTHOR NAME, ASKED ONCE (docs/EUOFFICE.md §6.2). Upstream signs comments
 * and tracked changes made on the phone "Guest User" until Settings › User Name
 * is filled in, and nothing tells the person so. euoffice asks once, before the
 * first document opens, and stores the answer where upstream's setting keeps it
 * (the same preference, so Settings shows and changes it).
 *
 * Why before the first document and not at the first edit: the engine takes the
 * name once, when the app's first document loads (androidapp.cpp keeps it for
 * the life of the process), so a name asked at the first edit would only sign
 * the comments of the next session.
 *
 * "Not now", Back or an empty field keep upstream's "Guest User" and are never
 * asked again. A name already set (not upstream's guest default) is never asked.
 */
public final class EuofficeAuthorName {
    private static final String ASKED = "EUOFFICE_AUTHOR_NAME_ASKED";

    private EuofficeAuthorName() { }

    /**
     * True when the question is showing: the caller returns, and {@code then} runs
     * once it is answered. False when there is nothing to ask: the caller goes on.
     */
    public static boolean askOnce(Activity activity, SharedPreferences prefs, String key, Runnable then) {
        if (prefs == null || prefs.getBoolean(ASKED, false)) return false;
        String current = prefs.getString(key, "");
        if (current != null && !current.trim().isEmpty() && !isGuest(activity, current)) {
            prefs.edit().putBoolean(ASKED, true).apply();
            return false;
        }
        final EditText field = new EditText(activity);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        FrameLayout box = new FrameLayout(activity);
        int pad = (int) (20 * activity.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(field);
        final boolean[] done = { false };
        final Runnable finish = () -> {
            if (done[0]) return;
            done[0] = true;
            String name = field.getText().toString().trim();
            SharedPreferences.Editor e = prefs.edit().putBoolean(ASKED, true);
            if (!name.isEmpty()) e.putString(key, name);
            e.apply();
            then.run();
        };
        new AlertDialog.Builder(activity)
                .setTitle(R.string.eu_author_title)
                .setMessage(R.string.eu_author_message)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> finish.run())
                .setNegativeButton(R.string.eu_author_later, (d, w) -> { field.setText(""); finish.run(); })
                .setOnCancelListener(d -> { field.setText(""); finish.run(); })
                .show();
        return true;
    }

    /** Upstream's default, in English or in the app's language (the app module's pref_user_name_guest). */
    private static boolean isGuest(Activity activity, String name) {
        if ("Guest User".equals(name)) return true;
        int id = activity.getResources().getIdentifier("pref_user_name_guest", "string", activity.getPackageName());
        return id != 0 && name.equals(activity.getString(id));
    }
}
