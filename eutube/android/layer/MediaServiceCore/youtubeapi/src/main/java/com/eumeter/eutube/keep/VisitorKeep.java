package com.eumeter.eutube.keep;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * eutube: who YouTube takes this device for while nobody is signed in is kept until YouTube itself gives another.
 *
 * SmartTube keeps the cookies YouTube's TV page sets (the visitor identity: what the unsigned-in recommendations
 * are learnt against), sends them back at the next start, and then REPLACES what it keeps with whatever that
 * answer set. An answer that sets nothing (an error page, a page that sees no reason to set again what it was
 * just sent) or only some of them left nothing, or a part, kept: the next start was a stranger's, and what had
 * been learnt was gone (docs/EUTUBE.md, "What an update must keep"; every update is such a start). Here the
 * answer is laid over what is kept, name by name: a cookie set again takes the new value, one not named stays,
 * one set to nothing (the way a site takes a cookie back) goes. No rule of time: the service decides.
 *
 * No Android in it; tested in eutubephone (keep/VisitorKeepTest.kt).
 */
public final class VisitorKeep {
    private VisitorKeep() {}

    /** [kept] and [fresh] are "name=value; name=value" (RetrofitHelper.getCookies), or null. What to keep now, or null for nothing. */
    public static String merge(String kept, String fresh) {
        Map<String, String> all = new LinkedHashMap<>();
        lay(all, kept, false);
        lay(all, fresh, true);
        if (all.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (out.length() > 0) out.append("; ");
            out.append(e.getKey()).append('=').append(e.getValue());
        }
        return out.toString();
    }

    private static void lay(Map<String, String> all, String cookies, boolean takesBack) {
        if (cookies == null) return;
        for (String one : cookies.split(";")) {
            String c = one.trim();
            int eq = c.indexOf('=');
            if (eq <= 0) continue; // no name: nothing to keep it under
            String name = c.substring(0, eq).trim(), value = c.substring(eq + 1).trim();
            if (name.isEmpty()) continue;
            if (value.isEmpty()) { if (takesBack) all.remove(name); continue; }
            all.put(name, value);
        }
    }
}
