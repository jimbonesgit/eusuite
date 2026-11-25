// euoffice's layer (copied into Collabora's editor module, android/lib, by euoffice/android/apply.py).
package com.eumeter.euoffice;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.view.View;

import com.google.android.material.snackbar.Snackbar;

import org.libreoffice.androidlib.R;

/**
 * SHARE A PDF IN ONE STEP (docs/EUOFFICE.md §6.4, §16). Upstream's Export as › PDF
 * ends at Android's save window; to send the PDF the person then had to find it in
 * the Files app. Once it is written, a bar says "PDF saved" with "Share", which
 * opens the system's share sheet for that file: the person's choice of app, never
 * one of ours forced. Nothing happens if the bar is left alone.
 */
public final class EuofficeShare {
    private EuofficeShare() { }

    public static void offer(final Activity activity, final Uri uri, final String mime) {
        if (activity == null || uri == null) return;
        View root = activity.findViewById(android.R.id.content);
        if (root == null) return;
        try {
            Snackbar.make(root, R.string.eu_pdf_saved, Snackbar.LENGTH_LONG)
                    .setAction(R.string.eu_share, v -> share(activity, uri, mime))
                    .show();
        } catch (RuntimeException e) {
            // a theme without the bar's attributes: nothing shown, the file is saved all the same
        }
    }

    static void share(Activity activity, Uri uri, String mime) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.setClipData(ClipData.newRawUri("", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            activity.startActivity(Intent.createChooser(send, null));
        } catch (ActivityNotFoundException e) {
            // no app can take it: nothing to offer
        }
    }
}
