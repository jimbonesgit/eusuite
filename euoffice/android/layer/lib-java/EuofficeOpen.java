// euoffice's layer (copied into Collabora's editor module, android/lib, by euoffice/android/apply.py).
package com.eumeter.euoffice;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.util.Log;

import org.libreoffice.androidlib.ProgressDialog;
import org.libreoffice.androidlib.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.util.Locale;

/**
 * OPENING A DOCUMENT HANDED OVER BY ANOTHER APP (open-with from a file manager, a mail
 * attachment, euoffice's own start screen and recent list: every content:// address).
 *
 * The editor works on a copy in its cache, which upstream (LOActivity.copyFileToTemp) made
 *  - ON THE MAIN THREAD's watch: a copy thread the main thread waited for (join), with no
 *    progress shown. A large deck (Jim's talk: 780 MB) froze the screen for the whole copy
 *    and Android offered to close euoffice as "not responding";
 *  - a kilobyte at a time (1 KB buffer: hundreds of thousands of calls for a large deck);
 *  - catching only I/O errors: a document whose access had ended (SecurityException, e.g. a
 *    recent document moved or its grant gone) ended the whole app from the copy thread;
 *  - and never removing it: each opening left a full copy in the cache, so a few openings of a
 *    large deck filled the phone and the next copy failed ("Couldn't open the document").
 * Here the copy runs off the main thread with its progress, through the file descriptor in
 * large blocks, every failure ends in a message, and copies left by earlier documents go.
 *
 * Also the "unpacked once" stamp (assetsStamp): upstream re-extracts the engine's unpacked
 * files only when the source commit changes; every euoffice build has the same commit, so an
 * updated APK kept the files of the first one installed (fonts, font aliases, dictionaries).
 */
public final class EuofficeOpen {
    private static final String TAG = "EuofficeOpen";
    /** Upstream's name for the copies (LOActivity: createTempFile("CollaboraOffice", …)). */
    private static final String PREFIX = "CollaboraOffice";
    /** A copy untouched for this long belongs to a document closed before (one document at a time). */
    private static final long STALE_MS = 5 * 60 * 1000L;
    /** Room kept free beyond the copy itself (the engine writes beside it while it works). */
    private static final long SPARE = 64L * 1024 * 1024;
    /** Below this the copy is too quick to be worth a progress bar. */
    private static final long SHOW_PROGRESS = 8L * 1024 * 1024;

    /** The copy's outcome: a file, or null with an error (null error: upstream's "Couldn't open"). */
    public static final class Copy {
        public volatile File file;
        public volatile String error;
    }

    private EuofficeOpen() { }

    /** True for a document upstream copies first (a content:// address). */
    public static boolean needsCopy(Intent intent) {
        Uri uri = intent == null ? null : intent.getData();
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }

    /**
     * Copies the intent's document into the cache on a thread of its own, its progress in
     * {@code progress} when it is large; {@code then} runs on the main thread when it is done
     * (with the result in the returned Copy), unless the activity has gone meanwhile.
     */
    public static Copy start(final Activity activity, final Intent intent, final ProgressDialog progress, final Runnable then) {
        final Copy copy = new Copy();
        final Context app = activity.getApplicationContext();
        final Uri uri = intent.getData();
        final String type = intent.getType();
        new Thread(() -> {
            boolean shown = false;
            try {
                ContentResolver cr = app.getContentResolver();
                String name = null;
                long size = -1;
                try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), s = c.getColumnIndex(OpenableColumns.SIZE);
                        if (n >= 0 && !c.isNull(n)) name = c.getString(n);
                        if (s >= 0 && !c.isNull(s)) size = c.getLong(s);
                    }
                } catch (Exception e) {
                    Log.i(TAG, "no name or size for " + uri + ": " + e);
                }
                File cache = app.getCacheDir();
                removeStale(cache);
                if (size > 0 && cache.getUsableSpace() < size + SPARE) {
                    copy.error = app.getString(R.string.eu_open_no_space, megabytes(size + SPARE), megabytes(cache.getUsableSpace()));
                    return;
                }
                if (size > SHOW_PROGRESS) {
                    progress.determinate(R.string.loading);
                    shown = true;
                }
                File out = File.createTempFile(PREFIX, suffix(type != null ? type : safeType(cr, uri), name), cache);
                long t0 = SystemClock.uptimeMillis();
                long bytes;
                try {
                    bytes = copy(cr, uri, out, size, shown ? progress : null);
                } catch (Exception e) {
                    out.delete();
                    throw e;
                }
                Log.i(TAG, "copied " + bytes + " bytes of " + uri + " to " + out + " in " + (SystemClock.uptimeMillis() - t0) + " ms");
                copy.file = out;
            } catch (Throwable e) {
                // SecurityException (access ended), FileNotFoundException (moved), IOException (full) …
                Log.e(TAG, "could not copy " + uri + ": " + e);
                if (copy.error == null && e.getMessage() != null && e.getMessage().contains("ENOSPC"))
                    copy.error = app.getString(R.string.eu_open_no_space, megabytes(SPARE), megabytes(app.getCacheDir().getUsableSpace()));
            } finally {
                if (shown) progress.dismiss();
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        if (copy.file != null) copy.file.delete();
                        return;
                    }
                    then.run();
                });
            }
        }, "euoffice-copy").start();
        return copy;
    }

    /** Upstream's suffix by MIME type (Calc needs .csv), else the document's own extension. */
    static String suffix(String type, String name) {
        if ("text/comma-separated-values".equals(type) || "text/csv".equals(type)) return ".csv";
        if ("application/pdf".equals(type)) return ".pdf";
        if ("application/vnd.ms-excel".equals(type)) return ".xls";
        if ("application/vnd.ms-powerpoint".equals(type)) return ".ppt";
        if (name != null) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
            if (ext.matches("[a-z0-9]{1,5}")) return "." + ext;
        }
        return null; // upstream's ".tmp": the engine tells the format by the content
    }

    private static String safeType(ContentResolver cr, Uri uri) {
        try { return cr.getType(uri); } catch (Exception e) { return null; }
    }

    /** Through the file descriptor (a channel when it is a real file), in large blocks. */
    private static long copy(ContentResolver cr, Uri uri, File out, long size, ProgressDialog progress) throws Exception {
        ParcelFileDescriptor pfd = null;
        try {
            pfd = cr.openFileDescriptor(uri, "r");
        } catch (Exception e) {
            Log.i(TAG, "no file descriptor for " + uri + ", reading it as a stream: " + e);
        }
        if (pfd != null) {
            try (FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd);
                 FileOutputStream os = new FileOutputStream(out)) {
                FileChannel src = in.getChannel(), dst = os.getChannel();
                long total = -1;
                try { total = src.size(); } catch (Exception ignored) { }
                if (total > 0) {
                    long done = 0, step = 16L * 1024 * 1024;
                    while (done < total) {
                        long n = src.transferTo(done, Math.min(step, total - done), dst);
                        if (n <= 0) break;
                        done += n;
                        report(progress, done, total);
                    }
                    if (done == total) return done;
                    // a pipe or a size that lied: what is left goes as a stream
                    src.position(done);
                    return done + stream(in, os, size, progress, done);
                }
                return stream(in, os, size, progress, 0);
            }
        }
        try (InputStream in = cr.openInputStream(uri); OutputStream os = new FileOutputStream(out)) {
            if (in == null) throw new java.io.FileNotFoundException("no stream for " + uri);
            return stream(in, os, size, progress, 0);
        }
    }

    private static long stream(InputStream in, OutputStream os, long size, ProgressDialog progress, long already) throws Exception {
        byte[] buf = new byte[1024 * 1024];
        long done = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            os.write(buf, 0, n);
            done += n;
            report(progress, already + done, size);
        }
        return done;
    }

    private static void report(ProgressDialog progress, long done, long total) {
        if (progress != null && total > 0) progress.determinateProgress((int) Math.min(100, done * 100 / total));
    }

    /** Copies left by documents closed before (one document is open at a time; its copy is fresh). */
    private static void removeStale(File cache) {
        File[] files = cache.listFiles();
        if (files == null) return;
        long now = System.currentTimeMillis();
        for (File f : files) {
            if (f.isFile() && f.getName().startsWith(PREFIX) && now - f.lastModified() > STALE_MS) {
                long len = f.length();
                if (f.delete()) Log.i(TAG, "removed an earlier document's copy " + f.getName() + " (" + len + " bytes)");
            }
        }
    }

    private static String megabytes(long bytes) {
        return String.format(Locale.getDefault(), "%,d MB", Math.max(1, bytes / (1024 * 1024)));
    }

    /** The "unpacked once" stamp: the source commit AND this install of the APK. */
    public static String assetsStamp(Context context, String gitCommit) {
        try {
            return gitCommit + "/" + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
        } catch (Exception e) {
            return gitCommit;
        }
    }
}
