package com.eumeter.eutube.keep;

import java.io.File;

/**
 * eutube: restoring one of SmartTube's backups leaves what SmartTube's backup never held.
 *
 * SmartTube's "Backup and restore" empties the app's whole preferences folder before it lays the backup's
 * files there. Its backups hold SmartTube's own stores only; ours (the phone interface's sources and
 * arrangement, the TVs paired and this device's keys for them, the films key, where the subtitles stand:
 * every file named eutube_…, android/keeps.list) are not in them, on purpose: some hold private keys, and a
 * backup is a file in the person's Documents. So a restore took them away and gave nothing back: the TV had
 * to be paired again. Here the folder is emptied of everything but those.
 *
 * No Android in it; tested in eutubephone (keep/OursStayTest.kt).
 */
public final class OursStay {
    private OursStay() {}

    /** Empties [dir] as SmartTube's restore does, but leaves the layer's own preference files where they are. */
    public static void clear(File dir) {
        File[] all = dir == null ? null : dir.listFiles();
        if (all == null) return;
        boolean prefs = "shared_prefs".equals(dir.getName());
        for (File f : all) {
            if (prefs && f.isFile() && f.getName().startsWith("eutube_")) continue;
            delete(f);
        }
    }

    private static void delete(File f) {
        File[] inside = f.isDirectory() ? f.listFiles() : null;
        if (inside != null) for (File i : inside) delete(i);
        f.delete();
    }
}
