package com.eumeter.eumusic.core

/**
 * A PLAYLIST, ALBUM OR ANYTHING ELSE THE PERSON KEEPS HERE (Jim, 2026-12-20: "ideally know Spotify albums and
 * playlists and have buttons for desired actions like shuffle a playlist"): a link they shared or pasted, a name, and
 * the app it plays in. eumusic never asks a service for anything: no list is read but what the person hands it.
 */
data class Kept(val link: String, val name: String, /** The app's package. */ val app: String) {
    val about: String get() = Links.of(link)?.kind?.title ?: "Link"
    val key: String get() = "kept:$link"

    companion object {
        fun encode(l: List<Kept>): String = l.joinToString("\n") { listOf(it.link, it.app, it.name.replace('\t', ' ').replace('\n', ' ')).joinToString("\t") }
        fun decode(s: String?): List<Kept> = s.orEmpty().lines().mapNotNull { l ->
            val p = l.split('\t'); if (p.size < 3 || p[0].isBlank()) null else Kept(p[0], p.drop(2).joinToString(" "), p[1])
        }.distinctBy { it.link }
    }
}

/** What a shared link is. Read from the link's own shape; nothing is fetched to find out. */
object Links {
    enum class Kind(val title: String, val list: Boolean) {
        PLAYLIST("Playlist", true), ALBUM("Album", true), ARTIST("Artist", true), SHOW("Podcast", true),
        TRACK("Song", false), EPISODE("Episode", false), VIDEO("Video", false), OTHER("Link", false),
    }

    /** [uri]: what the app is asked to open; [link]: the address as kept, without who shared it. */
    data class Found(val link: String, val uri: String, val kind: Kind, val service: Service)
    enum class Service(val apps: List<String>) {
        SPOTIFY(listOf("com.spotify.music")),
        YOUTUBE(listOf("com.eumeter.eutube", "com.google.android.youtube")),
        YOUTUBE_MUSIC(listOf("com.google.android.apps.youtube.music", "com.eumeter.eutube")),
        OTHER(emptyList()),
    }

    private val URL = Regex("""(https?://[^\s<>"]+|spotify:[a-z]+:[A-Za-z0-9]+)""")
    private val SPOTIFY = Regex("""(?:https?://open\.spotify\.com/(?:intl-[a-z-]+/)?|spotify:)(playlist|album|artist|track|show|episode)[/:]([A-Za-z0-9]+)""")
    private val LIST = Regex("""[?&]list=([A-Za-z0-9_-]+)""")
    private val WATCH = Regex("""(?:[?&]v=|youtu\.be/|/shorts/|/live/)([A-Za-z0-9_-]{6,})""")

    /** The first link in what was shared ("Listen to this: https://…"), or null when there is none. */
    fun of(text: String): Found? {
        val url = URL.find(text)?.value?.trimEnd('.', ',', ')', '!') ?: return null
        SPOTIFY.find(url)?.let { m ->
            val (what, id) = m.destructured
            return Found("https://open.spotify.com/$what/$id", "spotify:$what:$id", Kind.valueOf(what.uppercase()), Service.SPOTIFY)
        }
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase().removePrefix("www.").removePrefix("m.")
        if (host == "youtube.com" || host == "youtu.be" || host == "music.youtube.com") {
            val music = host.startsWith("music.")
            val service = if (music) Service.YOUTUBE_MUSIC else Service.YOUTUBE
            val base = if (music) "https://music.youtube.com" else "https://www.youtube.com"
            val list = LIST.find(url)?.groupValues?.get(1); val video = WATCH.find(url)?.groupValues?.get(1)
            // a song shared from within a list names both: the song is what was shared
            if (video != null) return "$base/watch?v=$video".let { Found(it, it, if (music) Kind.TRACK else Kind.VIDEO, service) }
            if (list != null) return "$base/playlist?list=$list".let { Found(it, it, if (list.startsWith("OLAK")) Kind.ALBUM else Kind.PLAYLIST, service) }
            return Found(url, url, Kind.OTHER, service)
        }
        return Found(url, url, Kind.OTHER, Service.OTHER)
    }

    /** A name offered from the words shared with the link ("Check out Morning on Spotify! https://…"), "" when they say nothing. */
    fun nameIn(text: String, subject: String?): String {
        val plain = text.replace(URL, " ").replace(Regex("""\s+"""), " ").trim().trim('-', '·', ':', ' ', '!', '.')
        return (subject?.trim()?.takeIf { it.isNotBlank() } ?: plain).take(80)
    }
}
