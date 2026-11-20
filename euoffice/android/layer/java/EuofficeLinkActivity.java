// euoffice's layer (copied into Collabora's app module by euoffice/android/apply.py).
package com.eumeter.euoffice;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * THE FAMILY'S LINKS INTO EUOFFICE (eu://euoffice/…), opened from a tile on
 * eumeter's grid, a note, eufiles: a trampoline that hands each to
 * Collabora's own screen and closes.
 *
 *  eu://euoffice/doc/<document uri>[?label=…]   that document, in the editor
 *  eu://euoffice/home                           euoffice's start screen (recent documents)
 *
 * Only euoffice is opened here — the link names it — and only with a document
 * the person already opened in euoffice (a URI it still holds a grant for) or
 * a file address. Opening any OTHER kind of thing (a link inside a document,
 * sharing, "open with") stays upstream's: the system chooser / the person's
 * default, never a family app forced (Jim, 2026-11-20).
 * Not BROWSABLE: a web page cannot fire these.
 */
public class EuofficeLinkActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { open(getIntent() == null ? null : getIntent().getData()); } catch (Exception ignored) { }
        finish();
    }

    private void open(Uri uri) {
        if (uri == null || !"eu".equals(uri.getScheme()) || !"euoffice".equals(uri.getHost())) return;
        String kind = uri.getPathSegments().isEmpty() ? "home" : uri.getPathSegments().get(0);
        if ("doc".equals(kind) && uri.getPathSegments().size() > 1) {
            String encoded = uri.getEncodedPath().substring("/doc/".length());
            Uri doc = Uri.parse(Uri.decode(encoded));
            String scheme = doc.getScheme();
            if (!"content".equals(scheme) && !"file".equals(scheme)) return;
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(doc, getContentResolver().getType(doc))
                    .setClassName(this, "org.libreoffice.androidlib.LOActivity")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivity(i);
        } else {
            startActivity(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(this, "org.libreoffice.androidapp.ui.LibreOfficeUIActivity"));
        }
    }
}
