package com.eumeter.eutube.tv;

import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

/**
 * A TV shows itself in YouTube's and eutube's list of TVs without anything being set up on it
 * (Jim, 2026-12-08: "detect one another no set up needed"). SmartTube has this as a switch that
 * starts off; on a TV eutube turns it on, once. Turned off by the person afterwards it stays off:
 * Settings > Remote control > "Show in YouTube cast list (DIAL)". Never on a phone.
 */
public final class TvInCastList {
    private static final String DONE = "eutube_tv_in_cast_list";

    private TvInCastList() { }

    /** True the first time this is asked on a TV, never again. */
    public static boolean turnOnNow(Context context, AppPrefs prefs) {
        if (!isTv(context) || prefs.getData(DONE) != null) return false;
        prefs.setData(DONE, "1");
        return true;
    }

    /** The same question as the phone interface's (PhoneHomeActivity.isTv): which face of eutube this device has. */
    private static boolean isTv(Context context) {
        PackageManager pm = context.getPackageManager();
        UiModeManager mode = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        return (mode != null && mode.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION)
                || pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) || !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
    }
}
