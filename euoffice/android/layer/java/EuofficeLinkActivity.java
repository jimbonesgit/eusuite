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
 * the person already opened in euoffice (a content URI it still holds a grant
 * for: its recent list, like upstream's own start screen). Anything else lands
 * on the start screen, so a tap is never dead. Opening any OTHER kind of thing (a link inside a document,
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
            if ("content".equals(doc.getScheme()) && holds(doc, Intent.FLAG_GRANT_READ_URI_PERMISSION)) {
                // Pass on only the access euoffice itself holds (its own pick or a new document's
                // lasting grant): Android refuses to start an activity with a grant its starter lacks,
                // and LOActivity reads the WRITE flag as "this document can be saved back".
                Intent i = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(doc, getContentResolver().getType(doc))
                        .setClassName(this, "org.libreoffice.androidlib.LOActivity")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (holds(doc, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
                    i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try {
                    startActivity(i);
                    return;
                } catch (Exception gone) {
                    // the document moved, or its access ended: the start screen instead (never a dead tap)
                }
            }
            // a file:// address or a document euoffice can no longer read: the start screen, where the
            // person finds it again (opening a file:// address directly is refused on Android 7+)
        }
        startActivity(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(this, "org.libreoffice.androidapp.ui.LibreOfficeUIActivity"));
    }

    private boolean holds(Uri doc, int mode) {
        return checkUriPermission(doc, android.os.Process.myPid(), android.os.Process.myUid(), mode)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
}
