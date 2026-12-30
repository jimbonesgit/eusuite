package com.eumeter.eutube.errors;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * eutube: the last playback errors, kept so they can be read (Jim, 2026-12-27: "errors flash too fast to read").
 * The rules only, plain Java: what an error is written as, what is taken out of it before it is kept, and the
 * list of the last {@link #MOST}. Nothing that says which video, whose account or which address is kept:
 * {@link #scrub} takes out web addresses (only YouTube's own site names stay), named values (tokens, signatures, ids,
 * cookies), mail addresses, network addresses, and every run of eleven signs or more that is not plainly words.
 * The store is {@link ErrorStore}; tested in eutubephone's PlaybackErrorsTest with planted values.
 */
public final class PlaybackErrors {
    /** How many are kept. */
    public static final int MOST = 30;
    public static final String OUT = "(taken out)";
    private static final int LONGEST = 600;

    private PlaybackErrors() {}

    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?|wss?)://([^\\s/\"'<>?#]*)[^\\s\"'<>]*");
    private static final Pattern NAMED = Pattern.compile(
            "(?i)(?<![A-Za-z0-9])(pot|po_?token|sig|signature|lsig|n|key|api_?key|token|access_token|refresh_token|visitor_?data|visitor_?id"
            + "|video_?id|docid|cpn|ei|ip|id|v|list|expire|authorization|cookie|set-cookie|user|email|account"
            + "|[A-Z0-9_]*(?:SID|VISITOR|LOGIN_INFO|YSC|PREF)[A-Z0-9_]*)\"?(\\s*[=:]\\s*)\"?(?:Bearer\\s+)?[^\\s&\",;)\\]}]+");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[^\\s\",;]+");
    private static final Pattern MAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");
    private static final Pattern IP4 = Pattern.compile("(?<![0-9.])\\d{1,3}(?:\\.\\d{1,3}){3}(?![0-9.])");
    private static final Pattern IP6 = Pattern.compile("(?<![0-9A-Za-z:])(?:[0-9a-fA-F]{0,4}:){3,7}[0-9a-fA-F]{0,4}(?![0-9A-Za-z:])");
    private static final Pattern LONG = Pattern.compile("[A-Za-z0-9_\\-%+=]{24,}");
    /** A video's id is eleven signs; a viewer's, a machine's name and the like are longer. */
    private static final Pattern RUN = Pattern.compile("[A-Za-z0-9_\\-]{11,}");
    /** What a run may be and stay: words written together (SourceError), one word, a CONSTANT_NAME, some-small-words, a number. */
    private static final Pattern WORDS = Pattern.compile("[A-Za-z]?[a-z]{2,}(?:[A-Z][a-z]{2,})*|[A-Z_]+|[a-z_\\-]+|[0-9]+");
    /** A machine named with no address around it ("Unable to resolve host …"). */
    private static final Pattern HOST = Pattern.compile("(?i)\\b(host(?:name)?|connect(?:ion)? to)(\\s+\"?)([a-z0-9\\-]+(?:\\.[a-z0-9\\-]+)*\\.[a-z]{2,})");
    private static final Pattern MEDIA_HOST = Pattern.compile("(?i)[a-z0-9.\\-]+\\.googlevideo\\.com");
    private static final Pattern THEIRS = Pattern.compile("(?i)(?:googlevideo|youtube|youtube-nocookie|googleapis|google|ytimg|ggpht)\\.com|youtu\\.be");
    private static final Pattern A_CLASS = Pattern.compile("(?:[A-Z][a-z0-9]*)+(?:Exception|Error)");

    /** The text with everything taken out that could say which video, whose account or which address. */
    public static String scrub(String text) {
        if (text == null) return "";
        String s = text;
        Matcher m = URL.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement("(address at " + site(m.group(1)) + ")"));
        m.appendTail(out);
        m = HOST.matcher(out.toString());
        out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(m.group(1) + m.group(2) + site(m.group(3))));
        m.appendTail(out);
        s = MEDIA_HOST.matcher(out.toString()).replaceAll("googlevideo.com");
        s = NAMED.matcher(s).replaceAll("$1=" + Matcher.quoteReplacement(OUT));
        s = BEARER.matcher(s).replaceAll(Matcher.quoteReplacement("Bearer " + OUT));
        s = MAIL.matcher(s).replaceAll(Matcher.quoteReplacement(OUT));
        s = IP4.matcher(s).replaceAll("(network address)");
        s = IP6.matcher(s).replaceAll("(network address)");
        m = LONG.matcher(s);
        out = new StringBuffer();
        while (m.find()) {
            String run = m.group();
            m.appendReplacement(out, Matcher.quoteReplacement(plain(run) ? run : OUT));
        }
        m.appendTail(out);
        m = RUN.matcher(out.toString());
        out = new StringBuffer();
        while (m.find()) {
            String run = m.group();
            m.appendReplacement(out, Matcher.quoteReplacement(plain(run) ? run : OUT));
        }
        m.appendTail(out);
        s = out.toString();
        return s.length() > LONGEST ? s.substring(0, LONGEST) + " …" : s;
    }

    private static boolean plain(String run) {
        // (exactly as long as a video's id: only one word, or signs of one kind; words written together could be an id)
        if (run.length() == 11 && !run.matches("[A-Za-z][a-z]{10}|[A-Z_]{11}|[a-z_\\-]{11}|[0-9]{11}")) return false;
        return WORDS.matcher(run).matches() || A_CLASS.matcher(run).matches();
    }

    /** The site of an address: YouTube's own by name, any other (a person's own source) as "a site", never the machine, never a number. */
    static String site(String host) {
        if (host == null) return "a site";
        String h = host;
        int at = h.lastIndexOf('@');
        if (at >= 0) h = h.substring(at + 1);
        if (h.startsWith("[") || h.matches("[0-9.:]*")) return "a network address";
        int port = h.indexOf(':');
        if (port >= 0) h = h.substring(0, port);
        String[] names = h.split("\\.");
        if (names.length < 2) return "a site";
        String site = names[names.length - 2] + "." + names[names.length - 1];
        return THEIRS.matcher(site).matches() ? site.toLowerCase(java.util.Locale.ROOT) : "a site";
    }

    /** One error in words: what kind, the error and what caused it (each scrubbed), and where in the program. */
    public static String describe(String kind, Throwable error) {
        StringBuilder text = new StringBuilder(kind == null ? "Playback error" : kind);
        Throwable at = error, last = error;
        for (int depth = 0; at != null && depth < 4; depth++) {
            text.append('\n').append(depth == 0 ? "" : "caused by ").append(at.getClass().getName());
            String said = at.getMessage();
            if (said != null && !said.isEmpty()) text.append(": ").append(scrub(said));
            last = at;
            at = at.getCause() == at ? null : at.getCause();
        }
        if (last != null) {
            StackTraceElement[] frames = last.getStackTrace();
            for (int i = 0; frames != null && i < frames.length && i < 5; i++) {
                text.append("\n  at ").append(frames[i].getClassName()).append('.').append(frames[i].getMethodName())
                        .append(':').append(frames[i].getLineNumber());
            }
        }
        return text.toString();
    }

    // ── the list: one record a line, "time<TAB>times<TAB>text", the text with its line ends written out ──

    public static String record(long time, int times, String text) {
        return time + "\t" + times + "\t" + text.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("\r", "");
    }

    public static long time(String record) {
        try { return Long.parseLong(record.split("\t", 3)[0]); } catch (RuntimeException e) { return 0; }
    }

    public static int times(String record) {
        try { return Integer.parseInt(record.split("\t", 3)[1]); } catch (RuntimeException e) { return 1; }
    }

    public static String text(String record) {
        String[] parts = record.split("\t", 3);
        if (parts.length < 3) return "";
        StringBuilder out = new StringBuilder();
        String s = parts[2];
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                out.append(next == 'n' ? '\n' : next == 't' ? '\t' : next);
            } else out.append(c);
        }
        return out.toString();
    }

    /** The list with one more: the same error again right after itself is counted, not written twice; the oldest go. */
    public static List<String> add(List<String> kept, long now, String text) {
        List<String> list = new ArrayList<>(kept == null ? new ArrayList<String>() : kept);
        if (!list.isEmpty() && text(list.get(list.size() - 1)).equals(text)) {
            int n = times(list.get(list.size() - 1));
            list.set(list.size() - 1, record(now, n + 1, text));
        } else list.add(record(now, 1, text));
        while (list.size() > MOST) list.remove(0);
        return list;
    }

    public static List<String> decode(String stored) {
        List<String> list = new ArrayList<>();
        if (stored == null) return list;
        for (String line : stored.split("\n")) if (line.split("\t", 3).length == 3) list.add(line);
        while (list.size() > MOST) list.remove(0);
        return list;
    }

    public static String encode(List<String> list) {
        StringBuilder out = new StringBuilder();
        for (String record : list) { if (out.length() > 0) out.append('\n'); out.append(record); }
        return out.toString();
    }

    /** The whole list as a page to read and copy, the newest first. */
    public static String page(List<String> list, DateFormat when) {
        StringBuilder out = new StringBuilder();
        for (int i = list.size() - 1; i >= 0; i--) {
            String record = list.get(i);
            if (out.length() > 0) out.append("\n\n");
            out.append(when.format(new Date(time(record))));
            if (times(record) > 1) out.append("  (").append(times(record)).append(" times, this the last)");
            out.append('\n').append(text(record));
        }
        return out.toString();
    }
}
