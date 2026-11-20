// euoffice's layer (euoffice/android/apply.py copies this into Collabora's app module,
// android/app/src/main/java/com/eumeter/euoffice/). Not compiled in the eumeter repo:
// it is built only inside Collabora's source tree. Java, because that app module is Java.
package com.eumeter.euoffice;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * EUOFFICE'S DOOR TO THE FAMILY (eu-seam's contract, docs/EUOFFICE.md §Seam):
 * authority com.eumeter.euoffice.family, guarded by the family's signature
 * permission FAMILY_SEAM, so only apps signed with the family's key can call.
 *
 *  - `hello`  → version, app, offers
 *  - `recent` → `json`: [{"uri","name","kind","link"}], newest first. arg = how many (default 30).
 *               kind: text | sheet | slides | drawing | pdf | other (from the name's ending).
 *               link: eu://euoffice/doc/<uri>?label=<name>, opened by [EuofficeLinkActivity].
 *
 * Read-only. The list is Collabora's own recent-documents list (the start
 * screen's), read where upstream keeps it (SharedPreferences "EXPLORER_PREFS",
 * key "RECENT_DOCUMENTS_LIST", one URI per line); nothing of ours is stored.
 * Document CONTENT never leaves through here, only names and addresses.
 */
public class EuofficeFamilyProvider extends ContentProvider {

    static final String PREFS = "EXPLORER_PREFS";               // LOActivity.EXPLORER_PREFS_KEY
    static final String RECENTS = "RECENT_DOCUMENTS_LIST";      // LOActivity.RECENT_DOCUMENTS_KEY

    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        try {
            Bundle out;
            switch (method) {
                case "hello":
                    out = new Bundle();
                    out.putString("app", "euoffice");
                    out.putStringArrayList("offers", new ArrayList<>(Arrays.asList("recent")));
                    break;
                case "recent":
                    int max = 30;
                    try { if (arg != null) max = Math.max(1, Math.min(100, Integer.parseInt(arg.trim()))); } catch (NumberFormatException ignored) { }
                    out = new Bundle();
                    out.putString("json", recent(getContext(), max).toString());
                    break;
                default:
                    return null;
            }
            out.putInt("version", 1);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    static JSONArray recent(Context ctx, int max) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String joined = p.getString(RECENTS, "");
        JSONArray a = new JSONArray();
        if (joined == null || joined.isEmpty()) return a;
        ArrayList<String> seen = new ArrayList<>();
        for (String s : joined.split("\n")) {
            if (s.isEmpty() || seen.contains(s)) continue;
            seen.add(s);
            Uri u = Uri.parse(s);
            String name = displayName(ctx, u);
            a.put(new JSONObject()
                    .put("uri", s)
                    .put("name", name)
                    .put("kind", kind(name))
                    .put("link", "eu://euoffice/doc/" + Uri.encode(s) + "?label=" + Uri.encode(name)));
            if (a.length() >= max) break;
        }
        return a;
    }

    static String displayName(Context ctx, Uri u) {
        if ("content".equals(u.getScheme())) {
            try (Cursor c = ctx.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    String n = c.getString(0);
                    if (n != null && !n.isEmpty()) return n;
                }
            } catch (Exception ignored) { }   // the grant may be gone: fall back to the address
        }
        String last = u.getLastPathSegment();
        if (last == null) return u.toString();
        int slash = last.lastIndexOf('/');
        return slash >= 0 ? last.substring(slash + 1) : last;
    }

    static String kind(String name) {
        String n = name.toLowerCase();
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        switch (ext) {
            case "odt": case "ott": case "fodt": case "doc": case "docx": case "docm": case "dotx": case "rtf": case "txt":
                return "text";
            case "ods": case "ots": case "fods": case "xls": case "xlsx": case "xlsm": case "xltx": case "csv":
                return "sheet";
            case "odp": case "otp": case "fodp": case "ppt": case "pptx": case "ppsx": case "potx":
                return "slides";
            case "odg": case "otg": case "fodg": case "vsd": case "vsdx": case "svg":
                return "drawing";
            case "pdf":
                return "pdf";
            default:
                return "other";
        }
    }

    // Not a table: everything goes through call().
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String s, String[] a) { return 0; }
}
