package com.eumeter.eutube.films

import java.text.Normalizer

/**
 * What films and series are asked for when no title is named: "comedies", "animated films from the
 * 90s", "french thrillers on netflix" (Jim, 2026-12-20: "browsing around what one has access to,
 * with intelligent searches like comedies or animated films"). Every part is something the
 * catalogue can be asked, so what was understood can be shown as chips and changed.
 */
data class FilmAsk(
    val genres: List<String> = emptyList(),
    /** Any of the genres rather than all of them together. */ val any: Boolean = false,
    val series: Boolean? = null,
    val from: Int? = null, val to: Int? = null,
    /** Two letters: the language it was made in. */ val language: String? = null,
    /** Out of 100. */ val rating: Int? = null,
    val order: Order = Order.POPULAR,
    /** Only on these of the person's services; none = all of them. */ val services: List<String> = emptyList(),
    val keyword: String = "",
) {
    enum class Order(val by: String) { POPULAR("popularity_1month"), NEW("release_date"), BEST("popularity_alltime") }
}

/**
 * Words into a [FilmAsk]: by a list, no guessing and no AI, so the same words always ask the same.
 * The list is [TABLE]; eutube on the computer holds the same text (desktop/layer/EutubeFilmAsk.sys.mjs)
 * and one set of examples tests both (eutubephone/src/test/…/films/film_words.txt).
 */
object FilmAsks {
    /** [left]: what was not understood. [sure]: the words can hardly be a title ("comedies"; "comedy" alone can). */
    data class Heard(val ask: FilmAsk, val left: List<String>, val sure: Boolean) {
        val all: Boolean get() = left.isEmpty() && ask != FilmAsk()
    }

    /** The catalogue's genres, in the order they are offered: the most asked for first. */
    val GENRES = listOf("comedy" to "Comedy", "drama" to "Drama", "action" to "Action", "thriller" to "Thriller", "romance" to "Romance", "animation" to "Animation", "documentary" to "Documentary", "crime" to "Crime",
        "scifi" to "Science fiction", "horror" to "Horror", "family" to "Family", "fantasy" to "Fantasy", "adventure" to "Adventure", "mystery" to "Mystery", "history" to "History", "war" to "War", "western" to "Western", "music" to "Music", "reality" to "Reality", "talk" to "Talk shows", "news" to "News")
    val LANGUAGES = listOf("en" to "English", "fr" to "French", "es" to "Spanish", "de" to "German", "it" to "Italian", "ja" to "Japanese", "ko" to "Korean", "hi" to "Hindi", "pt" to "Portuguese", "da" to "Danish", "sv" to "Swedish", "no" to "Norwegian", "nl" to "Dutch", "pl" to "Polish", "tr" to "Turkish", "zh" to "Chinese", "ar" to "Arabic")

    /** One line a meaning: the words, "=", what they ask. "!" first: the words alone are enough. g genre, k kind, l language, y years, o order, r rating, w word in the story. */
    const val TABLE = """
!comedies, !sitcoms = g:comedy
comedy, funny, hilarious = g:comedy
!romcoms, !rom coms, !romantic comedies = g:comedy g:romance
romcom, rom com = g:comedy g:romance
!dramas = g:drama
drama, dramatic = g:drama
!action films, !action movies = g:action k:film
action = g:action
!thrillers = g:thriller
thriller, suspense, suspenseful, tense = g:thriller
!romances, !love stories = g:romance
romance, romantic = g:romance
!cartoons = g:animation
animation, animated, cartoon = g:animation
!anime = g:animation l:ja
!documentaries, !docs = g:documentary
documentary, docuseries = g:documentary
!true crime = g:documentary g:crime
crime, gangster, detective = g:crime
!whodunits, !mysteries = g:mystery
mystery, whodunit = g:mystery
!film noir = g:crime y:-1960
!sci fi, !science fiction = g:scifi
scifi, sf = g:scifi
horror, scary = g:horror
family, kids, childrens, children, for kids, for children = g:family
fantasy = g:fantasy
adventure, adventures = g:adventure
historical, history, period = g:history
war = g:war
!westerns = g:western
western = g:western
musical, musicals, music, concert = g:music
!reality tv, !reality shows = g:reality
reality = g:reality
!talk shows = g:talk
news = g:news
films, film, movies, movie = k:film
series, shows, show, tv shows, tv show, tv series, tv = k:series
!miniseries, !mini series = k:series
english = l:en
french = l:fr
spanish = l:es
german = l:de
italian = l:it
japanese = l:ja
korean = l:ko
!k dramas, !kdramas = l:ko g:drama k:series
indian, hindi, bollywood = l:hi
portuguese, brazilian = l:pt
danish = l:da
swedish = l:sv
norwegian = l:no
dutch = l:nl
polish = l:pl
turkish = l:tr
chinese = l:zh
arabic = l:ar
new, newest, latest, recent, just out = o:new
popular, trending, most watched = o:popular
best, greatest, top, top rated, highest rated = o:best r:80
good, great, well rated, highly rated = r:70
old, classic, classics = y:-1979
superhero, superheroes = w:superhero
zombie, zombies = w:zombie
vampire, vampires = w:vampire
spy, spies = w:spy
heist, heists = w:heist
christmas = w:christmas
space = w:space
dinosaur, dinosaurs = w:dinosaur
"""
    private val FILLER = setOf("a", "an", "the", "some", "any", "in", "on", "from", "of", "to", "and", "or", "with", "that", "are", "is", "i", "me", "my", "we", "can", "watch", "find", "something", "things", "please", "made", "language", "ones", "era", "years")

    private class Meaning(val sure: Boolean, val parts: List<String>)
    private val MEANINGS: Map<List<String>, Meaning> = HashMap<List<String>, Meaning>().apply {
        for (line in TABLE.trim().lines()) {
            val (words, means) = line.split(" = ")
            for (one in words.split(", ")) put(one.removePrefix("!").split(" "), Meaning(one.startsWith("!"), means.split(" ")))
        }
    }

    /** Small letters without accents; what joins words or stands inside them made plain: "Sci-Fi" → "sci fi", "90's" → "90s", "Disney+" → "disney". */
    fun plain(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace(Regex("['’]"), "").replace(Regex("[^\\p{L}\\p{Nd}]+"), " ").trim()

    private val DECADE = Regex("(?:(19|20))?([0-9])0s")
    private val YEAR = Regex("(?:19|20)[0-9]{2}")

    fun hear(text: String, services: List<Service> = emptyList()): Heard {
        val words = plain(text).split(" ").filter { it.isNotEmpty() }
        val named = services.map { plain(it.name).split(" ") to it.id }
        var ask = FilmAsk(); var sure = false; var kind = false; var nouns = 0; var and = false
        val left = ArrayList<String>()
        var at = 0
        while (at < words.size) {
            val word = words[at]
            fun year(i: Int) = words.getOrNull(i)?.takeIf { YEAR.matches(it) }?.toInt()
            if (word == "about" && at + 1 < words.size) {                 // "films about the sea": the rest is what it is about
                ask = ask.copy(keyword = words.drop(at + 1).dropWhile { it in FILLER }.joinToString(" ")); sure = sure || ask.keyword.isNotEmpty(); break
            }
            val decade = DECADE.matchEntire(word)
            if (decade != null) {
                val ten = decade.groupValues[2].toInt() * 10
                val start = (if (decade.groupValues[1].isNotEmpty()) decade.groupValues[1].toInt() * 100 else if (ten < 30) 2000 else 1900) + ten
                ask = ask.copy(from = minOf(ask.from ?: start, start), to = maxOf(ask.to ?: 0, start + 9)); at++; continue
            }
            if (word in setOf("since", "after", "from") && year(at + 1) != null) {
                val until = if (words.getOrNull(at + 2) in setOf("to", "until", "till")) year(at + 3) else null
                val first = year(at + 1)!! + if (word == "after") 1 else 0
                ask = ask.copy(from = first, to = until ?: if (word == "from") first else null); at += if (until != null) 4 else 2; continue
            }
            if (word in setOf("before", "until") && year(at + 1) != null) { ask = ask.copy(to = year(at + 1)!! - if (word == "before") 1 else 0); at += 2; continue }
            if (year(at) != null) {
                val until = if (words.getOrNull(at + 1) == "to") year(at + 2) else null
                ask = ask.copy(from = year(at), to = until ?: year(at)); at += if (until != null) 3 else 1; continue
            }
            val service = named.filter { (name, _) -> words.drop(at).take(name.size) == name }.maxByOrNull { it.first.size }
            if (service != null) { ask = ask.copy(services = (ask.services + service.second).distinct()); at += service.first.size; continue }
            if (word == "show" && words.getOrNull(at + 1) == "me") { at += 2; continue }
            val long = (4 downTo 1).firstOrNull { n -> at + n <= words.size && words.subList(at, at + n) in MEANINGS }
            if (long != null) {
                val meaning = MEANINGS.getValue(words.subList(at, at + long))
                for (part in meaning.parts) {
                    val value = part.substring(2)
                    ask = when (part[0]) {
                        'g' -> ask.copy(genres = (ask.genres + value).distinct())
                        'k' -> ask.copy(series = if (ask.series != null && ask.series != (value == "series")) null else value == "series").also { kind = kind || words[at + long - 1].endsWith("s") }
                        'l' -> ask.copy(language = value)
                        'y' -> ask.copy(to = value.removePrefix("-").toInt())
                        'o' -> ask.copy(order = FilmAsk.Order.valueOf(value.uppercase()))
                        'r' -> ask.copy(rating = value.toInt())
                        else -> ask.copy(keyword = value)
                    }
                }
                if (meaning.sure) { sure = true; if (meaning.parts.any { it[0] == 'g' }) nouns++ }
                at += long; continue
            }
            if (word == "or") ask = ask.copy(any = true)
            if (word == "and") and = true
            if (word !in FILLER) left += word
            at++
        }
        // "comedies and thrillers" is both kinds; "romantic comedies" is the one that is both.
        if (and && nouns > 1) ask = ask.copy(any = true)
        if (ask.genres.size < 2) ask = ask.copy(any = false)
        // With "films" or "series" said beside anything else, it is no title either ("Scary Movie" is one, "scary movies" is not).
        val more = ask != FilmAsk(series = ask.series)
        return Heard(ask, left, sure || kind && more)
    }
}
