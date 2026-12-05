package com.eumeter.eutube.phone.core

import java.net.URI
import java.nio.charset.Charset

/** One entry of a feed, as far as eutube shows it. */
data class FeedItem(
    val id: String,
    val title: String,
    /** Its page on the web. */
    val link: String? = null,
    /** An address the feed gives that plays as it is (a video or sound file, an HLS or DASH list); null when it gives none. */
    val mediaUrl: String? = null,
    val audioOnly: Boolean = false,
    /** Set when the feed is one of YouTube's own (a channel's or a playlist's): the video's id there. */
    val youtubeId: String? = null,
    val thumbnail: String? = null,
    val durationSeconds: Long? = null,
    /** The day it was published, as short text; null when the feed does not say. */
    val day: String? = null,
    val author: String? = null,
    val description: String = "",
)

data class Feed(val title: String?, val items: List<FeedItem>)

/**
 * Reading feeds: RSS 2.0 and Atom, with the usual additions that carry media (enclosures, Media
 * RSS "media:content" / "media:thumbnail", the podcast "itunes:" fields, YouTube's "yt:videoId").
 * That covers podcasts, PeerTube channels, YouTube's own channel feeds and most sites that
 * publish video or sound. Nothing here fetches anything.
 *
 * The additions are recognised by their usual prefixes ("media:", "itunes:", "yt:", "dc:"), as
 * written in the document: a feed that binds those namespaces to other prefixes is read without
 * them.
 */
object Feeds {
    /** Null when [text] is not a feed. [base] is where it was fetched from: relative addresses are completed against it. */
    fun parse(text: String, base: String? = null): Feed? {
        val root = Xml.parse(text) ?: return null
        return when (root.local) {
            "rss" -> root.children.firstOrNull { it.local == "channel" }?.let { rss(it, it.children, base) }
            "rdf" -> root.children.firstOrNull { it.local == "channel" }?.let { rss(it, root.children, base) }   // RSS 1.0: items beside the channel
            "feed" -> atom(root, base)
            else -> null
        }
    }

    private fun rss(channel: XmlNode, siblings: List<XmlNode>, base: String?): Feed {
        val art = channel.child("itunes:image")?.attr("href") ?: channel.child("image")?.child("url")?.text
        val by = channel.child("itunes:author")?.text?.takeIf { it.isNotEmpty() }
        val items = siblings.filter { it.local == "item" }.mapNotNull { item ->
            val link = resolve(base, item.child("link")?.text?.takeIf { it.isNotEmpty() })
            val title = plain(item.child("title")?.deep.orEmpty())
            val media = media(item, base)
            val id = item.child("guid")?.text?.takeIf { it.isNotEmpty() } ?: link ?: media?.url ?: title
            if (id.isEmpty()) return@mapNotNull null
            FeedItem(
                id = id,
                title = title.ifEmpty { link ?: id },
                link = link,
                mediaUrl = media?.url,
                audioOnly = media?.audio == true,
                youtubeId = youtubeId(item),
                thumbnail = resolve(base, thumbnail(item) ?: art),
                durationSeconds = duration(item),
                day = day(item.child("pubdate")?.text ?: item.child("dc:date")?.text),
                author = (item.child("dc:creator")?.text ?: item.child("itunes:author")?.text ?: item.child("author")?.text)?.takeIf { it.isNotEmpty() } ?: by,
                description = plain(item.child("description")?.deep ?: item.child("itunes:summary")?.deep ?: item.child("content:encoded")?.deep ?: ""),
            )
        }
        return Feed(channel.child("title")?.text?.let(::plain)?.takeIf { it.isNotEmpty() }, items)
    }

    private fun atom(feed: XmlNode, base: String?): Feed {
        val by = feed.children.firstOrNull { it.local == "author" }?.children?.firstOrNull { it.local == "name" }?.text?.takeIf { it.isNotEmpty() }
        val art = feed.child("logo")?.text?.takeIf { it.isNotEmpty() } ?: feed.child("icon")?.text?.takeIf { it.isNotEmpty() }
        val items = feed.children.filter { it.local == "entry" }.mapNotNull { entry ->
            val links = entry.children.filter { it.local == "link" && it.name.substringBefore(':', "") != "media" }
            val link = resolve(base, (links.firstOrNull { it.attr("rel") == "alternate" } ?: links.firstOrNull { it.attr("rel") == null })?.attr("href"))
            val title = plain(entry.children.firstOrNull { it.local == "title" && !it.name.contains(':') }?.deep ?: entry.below().firstOrNull { it.lower == "media:title" }?.deep ?: "")
            val media = media(entry, base)
            val id = entry.children.firstOrNull { it.local == "id" && !it.name.contains(':') }?.text?.takeIf { it.isNotEmpty() } ?: link ?: media?.url ?: title
            if (id.isEmpty()) return@mapNotNull null
            FeedItem(
                id = id,
                title = title.ifEmpty { link ?: id },
                link = link,
                mediaUrl = media?.url,
                audioOnly = media?.audio == true,
                youtubeId = youtubeId(entry),
                thumbnail = resolve(base, thumbnail(entry) ?: art),
                durationSeconds = duration(entry),
                day = day(entry.child("published")?.text ?: entry.child("updated")?.text),
                author = entry.children.firstOrNull { it.local == "author" }?.children?.firstOrNull { it.local == "name" }?.text?.takeIf { it.isNotEmpty() } ?: by,
                description = plain(entry.child("summary")?.deep ?: entry.below().firstOrNull { it.lower == "media:description" }?.deep ?: entry.child("content")?.deep ?: ""),
            )
        }
        return Feed(feed.child("title")?.text?.let(::plain)?.takeIf { it.isNotEmpty() }, items)
    }

    // ── the media an entry carries ──

    private class Media(val url: String, val audio: Boolean, val height: Int)

    /**
     * The address to play, of all an entry offers: RSS "enclosure", Atom link rel="enclosure",
     * and every "media:content" (PeerTube lists one per size). A picture first, then sound; of
     * several sizes the largest up to 1080, else the smallest above it. Torrents, web pages and
     * Flash are not media a player can open.
     */
    private fun media(entry: XmlNode, base: String?): Media? {
        val found = ArrayList<Media>()
        fun offer(url: String?, type: String?, medium: String?, height: String?) {
            val address = resolve(base, url?.trim()?.takeIf { it.isNotEmpty() }) ?: return
            val kind = kind(address, type?.trim()?.lowercase().orEmpty(), medium?.trim()?.lowercase().orEmpty()) ?: return
            found += Media(address, kind == AUDIO, height?.toIntOrNull() ?: 0)
        }
        for (node in entry.children) {
            if (node.lower == "enclosure") offer(node.attr("url"), node.attr("type"), null, null)
            if (node.local == "link" && node.attr("rel") == "enclosure") offer(node.attr("href"), node.attr("type"), null, null)
        }
        for (node in entry.below()) if (node.lower == "media:content") offer(node.attr("url"), node.attr("type"), node.attr("medium"), node.attr("height"))
        val videos = found.filter { !it.audio }
        if (videos.isEmpty()) return found.firstOrNull()
        val sized = videos.filter { it.height > 0 }
        if (sized.isEmpty()) return videos.first()
        return sized.filter { it.height <= 1080 }.maxByOrNull { it.height } ?: sized.minByOrNull { it.height }
    }

    private const val VIDEO = 1
    private const val AUDIO = 2
    private val VIDEO_ENDS = setOf("mp4", "m4v", "webm", "mkv", "mov", "m3u8", "mpd", "ogv")
    private val PAGE_ENDS = setOf("html", "htm", "php", "asp", "aspx", "torrent", "swf", "jpg", "jpeg", "png", "gif", "webp")
    private val AUDIO_ENDS = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav")

    /** VIDEO, AUDIO, or null for what a player cannot open. The stated type decides; without one, the address's ending. */
    private fun kind(address: String, type: String, medium: String): Int? {
        if (!address.startsWith("http://") && !address.startsWith("https://")) return null
        val ending = address.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return when {
            type.startsWith("video/") -> VIDEO
            type.startsWith("audio/") -> AUDIO
            type == "application/x-mpegurl" || type == "application/vnd.apple.mpegurl" || type == "application/dash+xml" -> VIDEO
            type.isNotEmpty() && type != "application/octet-stream" -> null     // a torrent, a page, Flash, a picture
            ending in VIDEO_ENDS -> VIDEO
            ending in AUDIO_ENDS -> AUDIO
            ending in PAGE_ENDS -> null
            medium == "video" -> VIDEO                                           // Media RSS says what it is when the address does not
            medium == "audio" -> AUDIO
            else -> null
        }
    }

    private fun youtubeId(entry: XmlNode): String? = entry.child("yt:videoid")?.text?.takeIf { it.isNotEmpty() }

    private fun thumbnail(entry: XmlNode): String? =
        entry.below().firstOrNull { it.lower == "media:thumbnail" }?.attr("url")?.takeIf { it.isNotBlank() }
            ?: entry.child("itunes:image")?.attr("href")?.takeIf { it.isNotBlank() }
            ?: entry.children.firstOrNull { it.lower == "enclosure" && it.attr("type").orEmpty().startsWith("image/") }?.attr("url")

    private fun duration(entry: XmlNode): Long? =
        clockSeconds(entry.child("itunes:duration")?.text) ?: entry.below().firstOrNull { it.lower == "media:content" && it.attr("duration") != null }?.attr("duration")?.trim()?.toDoubleOrNull()?.toLong()?.takeIf { it > 0 }

    /** "3723", "62:03" or "1:02:03" as seconds. */
    fun clockSeconds(text: String?): Long? {
        val parts = text?.trim()?.takeIf { it.isNotEmpty() }?.split(':') ?: return null
        if (parts.size > 3) return null
        var total = 0L
        for (part in parts) total = total * 60 + (part.trim().toDoubleOrNull()?.toLong() ?: return null)
        return total.takeIf { it > 0 }
    }

    private val ISO_DAY = Regex("""^(\d{4})-(\d{2})-(\d{2})""")
    private val RFC_DAY = Regex("""(\d{1,2})\s+([A-Za-z]{3})[a-z]*\s+(\d{4})""")
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** The day in a date as feeds write them ("Tue, 01 Dec 2026 10:00:00 +0000", "2026-12-01T10:00:00Z"), as 2026-12-01; null when it is neither. */
    fun day(text: String?): String? {
        val t = text?.trim() ?: return null
        ISO_DAY.find(t)?.let { return it.value }
        val m = RFC_DAY.find(t) ?: return null
        val month = MONTHS.indexOf(m.groupValues[2].lowercase()) + 1
        if (month == 0) return null
        return "%s-%02d-%02d".format(java.util.Locale.ROOT, m.groupValues[3], month, m.groupValues[1].toInt())
    }

    private val BREAKS = Regex("""<\s*(br|/p|/div|/li|/h[1-6])\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val TAGS = Regex("""<[^>]{0,2000}>""")
    private val SPACES = Regex("""[ \t ]+""")
    private val LINES = Regex("""\s*\n\s*\n\s*""")

    /** Text a feed wrote as HTML, as plain text: tags gone, paragraphs kept as line ends. */
    fun plain(html: String): String {
        if (html.isEmpty()) return ""
        val text = if (html.indexOf('<') < 0) html else TAGS.replace(BREAKS.replace(html, "\n"), "")
        return LINES.replace(SPACES.replace(Xml.decode(text), " "), "\n\n").lines().joinToString("\n") { it.trim() }.trim().take(MAX_TEXT)
    }

    private const val MAX_TEXT = 6000

    /** [href] made whole against [base]; as it is when it already is, or when there is no base. Null stays null. */
    fun resolve(base: String?, href: String?): String? {
        val h = href?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (h.startsWith("http://") || h.startsWith("https://") || base == null) return h
        return try { URI(base).resolve(h).toString() } catch (e: Exception) { h }
    }

    private val LINK_TAG = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val TAG_ATTR = Regex("""([A-Za-z-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")

    /**
     * The feed a web page says it has (<link rel="alternate" type="application/rss+xml" href=…>,
     * or atom+xml), so the person can put in a site's ordinary address. The first one named.
     */
    fun discover(html: String, base: String): String? {
        for (tag in LINK_TAG.findAll(html.take(400_000))) {
            val attrs = TAG_ATTR.findAll(tag.value).associate { it.groupValues[1].lowercase() to Xml.decode(it.groups[2]?.value ?: it.groups[3]?.value ?: it.groups[4]?.value ?: "") }
            val type = attrs["type"]?.trim()?.lowercase() ?: continue
            if (attrs["rel"]?.lowercase()?.split(' ')?.contains("alternate") != true) continue
            if (type != "application/rss+xml" && type != "application/atom+xml") continue
            val found = resolve(base, attrs["href"]) ?: continue
            if (found.startsWith("http://") || found.startsWith("https://")) return found
        }
        return null
    }

    private val XML_ENCODING = Regex("""^<\?xml[^>]*encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""")
    private val HEADER_CHARSET = Regex("""charset\s*=\s*"?([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)

    /**
     * Bytes as text: by the byte-order mark, else what the document's first line says, else what
     * the server's Content-Type said, else UTF-8.
     */
    fun text(bytes: ByteArray, contentType: String?): String {
        fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        if (at(0) == 0xFF && at(1) == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1).trimStart()
        val named = XML_ENCODING.find(head)?.groupValues?.get(1) ?: contentType?.let { HEADER_CHARSET.find(it)?.groupValues?.get(1) }
        val charset = named?.let { try { Charset.forName(it) } catch (e: Exception) { null } } ?: Charsets.UTF_8
        return String(bytes, charset)
    }

    /**
     * A feed's entries as the cards every other part of eutube already draws. An entry of
     * YouTube's own feeds is a YouTube card like any other (it plays through SmartTube's engine
     * and can be sent to a TV). Anything else is a card of the source: played from its address
     * when the feed gave one, else opened as a page.
     */
    fun cards(feed: Feed, source: Source): List<Card> {
        val seen = HashSet<String>()
        return feed.items.mapNotNull { item ->
            val subtitle = listOfNotNull(item.author ?: feed.title, item.day).joinToString(" · ")
            val badge = item.durationSeconds?.let { PlayerModel.clock(it * 1000) }
            val card = if (item.youtubeId != null) Card(videoId = item.youtubeId, title = item.title, subtitle = subtitle, thumbnail = item.thumbnail, badge = badge, link = item.link, description = item.description)
            else Card(videoId = "src:${source.id}:${item.id}", title = item.title, subtitle = subtitle, thumbnail = item.thumbnail, badge = badge,
                mediaUrl = item.mediaUrl, link = item.link, description = item.description, fromSource = true)
            card.takeIf { seen.add(it.videoId) }
        }
    }
}
