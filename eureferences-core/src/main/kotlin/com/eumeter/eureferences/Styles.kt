package com.eumeter.eureferences

/** A style in the person's list, before it is read whole. [where]: "" it came with the program, "added" from a file, "mine" made here. */
data class StyleAbout(val id: String, val title: String, val short: String = "", val format: String = "", val fields: List<String> = emptyList(), val parent: String = "", val where: String = "", val rights: String = "", val address: String = "") {
    /** What kind of style it is, in plain words. */
    val kind: String get() = when (format) { "numeric" -> "By number"; "note" -> "In footnotes"; "author" -> "Name and page"; "label" -> "By label"; "author-date" -> "Name and year"; else -> "Other" }
    val field: String get() = fields.firstOrNull { it != "generic-base" }?.let { FIELDS[it] } ?: "Any field"
    /** The first few of its fields in one line; empty when it is for any. */
    val fieldsSaid: String get() = fields.filter { it != "generic-base" }.map { FIELDS[it] ?: it }.let { l -> l.take(4).mapIndexed { i, f -> if (i == 0) f else f.replaceFirstChar { it.lowercase() } }.joinToString(", ") + if (l.size > 4) " and ${l.size - 4} more" else "" }
    val words: String by lazy { Names.fold("$title $short $id ${fields.joinToString(" ") { FIELDS[it] ?: it }} $kind") }

    companion object {
        /** CSL's names for the fields, as people say them. */
        val FIELDS = linkedMapOf("humanities" to "Humanities", "history" to "History", "literature" to "Literature", "philosophy" to "Philosophy", "theology" to "Theology", "linguistics" to "Linguistics", "communications" to "Media", "anthropology" to "Anthropology",
            "social_science" to "Social science", "sociology" to "Sociology", "political_science" to "Political science", "psychology" to "Psychology", "geography" to "Geography", "law" to "Law", "medicine" to "Medicine", "biology" to "Biology", "botany" to "Botany",
            "zoology" to "Zoology", "chemistry" to "Chemistry", "physics" to "Physics", "astronomy" to "Astronomy", "geology" to "Geology", "math" to "Mathematics", "engineering" to "Engineering", "science" to "Science")

        /** Only the top of the file is read: thousands of styles may stand in a folder. [file]: its name without .csl. */
        fun of(file: String, xml: String, where: String): StyleAbout? {
            val end = xml.indexOf("</info>"); if (end < 0) return null
            val s = try { XmlTree.parse(xml.substring(0, end) + "</info></style>") } catch (e: XmlTree.Bad) { return null }
            val i = s.child("info") ?: return null
            val address = i.child("id")?.text?.trim().orEmpty()
            return StyleAbout(file, i.child("title")?.text?.trim().orEmpty().ifEmpty { return null }, i.child("title-short")?.text?.trim().orEmpty(), i.all("category").firstNotNullOfOrNull { it["citation-format"] }.orEmpty(), i.all("category").mapNotNull { it["field"] },
                i.all("link").firstOrNull { it["rel"] == "independent-parent" }?.get("href").orEmpty(), where, i.child("rights")?.text?.trim().orEmpty(), address)
        }
    }
}

/** Where styles and languages are kept: the program's own, the person's, or what an add-on carries. */
interface StyleFiles {
    fun all(): List<StyleAbout>
    /** The style's file, or null when there is none called that. */
    fun style(id: String): String?
    fun locale(lang: String): String?
    /** The languages there are, "en-US"… */
    val languages: List<String>
}

/** Every style at hand, read once and kept. */
class Styles(private val files: StyleFiles) {
    /** Words for the person about a style that cannot be used. */
    class Unusable(message: String) : Exception(message)

    private val hands = Platform.sharedMap<String, CslHand>(); private val locales = Platform.sharedMap<String, CslLocale>()
    fun all(): List<StyleAbout> = files.all()
    fun forget() { hands.clear() }
    fun text(id: String): String? = files.style(now(id))
    val languages: List<String> get() = files.languages

    /** The style called [name] (its id, its address, or one of the six old names) at work in [lang], or in its own language. */
    fun hand(name: String, lang: String = ""): CslHand = hands.getOrPut("${now(name)}|$lang") { make(now(name), lang) }
    fun handOrNull(name: String, lang: String = ""): CslHand? = try { hand(name, lang) } catch (e: Unusable) { null }

    /** [name] as it is kept today. */
    fun now(name: String): String { val n = OLD[name] ?: name.substringAfterLast('/').removeSuffix(".csl"); return RENAMED[n]?.takeIf { files.style(n) == null } ?: n }

    private fun make(id: String, lang: String): CslHand {
        val s = read(id, files.style(id) ?: throw Unusable("The style “$id” is not here."))
        if (!s.dependent) return of(id, s, lang)
        val p = now(s.info.parent); val parent = files.style(p)?.let { read(p, it) } ?: throw Unusable("“${s.info.title}” is written by the rules of another style, “$p”, which is not here. Add that one too.")
        if (parent.dependent) throw Unusable("“${s.info.title}” stands for “$p”, which stands for yet another style.")
        return of(id, parent, lang.ifEmpty { s.lang }, s.info)
    }
    private fun read(id: String, xml: String) = try { CslStyle.parse(xml) } catch (e: XmlTree.Bad) { throw Unusable("The style “$id” cannot be read: ${e.message}") }
    /** A style in hand that is in no folder, such as one being made. */
    fun of(id: String, s: CslStyle, lang: String = "", info: CslInfo = s.info): CslHand = CslHand(id, s, words(lang.ifEmpty { s.lang }.ifEmpty { "en-US" }, s), info)

    private fun locale(lang: String): CslLocale? = locales[lang] ?: files.locale(lang)?.let { CslLocale.parse(it) }?.also { locales[lang] = it }
    private fun words(lang: String, s: CslStyle): CslWords {
        val full = files.languages.firstOrNull { it.equals(lang, true) } ?: PRIMARY[lang.substringBefore('-').lowercase()] ?: files.languages.firstOrNull { it.substringBefore('-').equals(lang.substringBefore('-'), true) } ?: "en-US"
        return CslWords(if ('-' in lang) lang else full, s.locales, locale(full), locale("en-US"))
    }

    companion object {
        /** The names under which the first six were kept in settings and by the editors' panels. */
        val OLD = linkedMapOf("APA7" to "apa", "HARVARD" to "harvard-cite-them-right", "CHICAGO" to "chicago-author-date", "MLA" to "modern-language-association", "VANCOUVER" to "nlm-citation-sequence", "IEEE" to "ieee")
        /** The CSL project's own renamings of what it once had under these names. */
        val RENAMED: Map<String, String> = listOf(
            "american-medical-association" to "ama",
            "american-chemical-society" to "american-chemical-society-author-date american-chemical-society-page-first american-chemical-society-with-titles american-chemical-society-with-titles-brackets american-chemical-society-with-titles-doi-no-et-al american-chemical-society-with-titles-no-et-al american-chemical-society-with-titles-page-first american-chemical-society-with-titles-sentence-case american-chemical-society-with-titles-sentence-case-doi",
            "apa" to "apa-5th-edition apa-no-doi-no-issue apa-old-doi-prefix apa5th british-ecological-society bursa-uludag-universitesi-fen-bilimleri-enstitusu bursa-uludag-universitesi-sosyal-bilimler-enstitusu bursa-uludag-universitesi-sosyal-bilimler-enstitusu-metinici-atif technische-universitat-dresden-medizin",
            "american-political-science-association" to "apsa",
            "american-sociological-association" to "asa",
            "chicago-author-date" to "chicago-author-date-no-em-dash",
            "chicago-notes-bibliography" to "chicago-fullnote-bibliography chicago-fullnote-bibliography-no-em-dash chicago-fullnote-bibliography-no-ibid chicago-fullnote-bibliography-short-title-subsequent oxford-university-press-note",
            "chicago-shortened-notes-bibliography" to "chicago-note chicago-note-biblio-no-ibid chicago-note-bibliography",
            "harvard-cite-them-right" to "harvard-dublin-city-university harvard-university-of-west-london harvard-university-west-london harvard1 oxford-brookes-university-faculty-of-health-and-life-sciences",
            "ieee" to "ieee-w-url ieee-with-url",
            "mhra-notes" to "mhra mhra_note_without_bibliography modern-humanities-research-association modern-humanities-research-association-notes university-of-york-mhra",
            "modern-language-association" to "mla mla-underline mla-url modern-language-association-7th-edition modern-language-association-7th-edition-underline modern-language-association-7th-edition-with-url modern-language-association-8th-edition modern-language-association-underline modern-language-association-with-url",
            "nlm-citation-sequence" to "national-library-of-medicine nlm vancouver",
        ).flatMap { (now, old) -> old.split(' ').map { it to now } }.toMap()
        /** Which country's wording a language alone means. */
        val PRIMARY = mapOf("af" to "af-ZA", "bal" to "bal-PK", "bg" to "bg-BG", "brh" to "brh-PK", "ca" to "ca-AD", "cs" to "cs-CZ", "cy" to "cy-GB", "da" to "da-DK", "de" to "de-DE", "el" to "el-GR", "en" to "en-US", "es" to "es-ES", "et" to "et-EE", "fa" to "fa-IR", "fi" to "fi-FI", "fr" to "fr-FR", "gl" to "gl-ES", "he" to "he-IL", "hi" to "hi-IN", "hr" to "hr-HR", "hu" to "hu-HU", "hy" to "hy-AM", "id" to "id-ID", "is" to "is-IS", "it" to "it-IT", "ja" to "ja-JP", "km" to "km-KH", "ko" to "ko-KR", "lij" to "lij-IT", "lt" to "lt-LT", "lv" to "lv-LV", "mn" to "mn-MN", "ms" to "ms-MY", "nb" to "nb-NO", "nl" to "nl-NL", "nn" to "nn-NO", "pa" to "pa-PK", "pl" to "pl-PL", "pt" to "pt-PT", "ro" to "ro-RO", "ru" to "ru-RU", "sk" to "sk-SK", "sl" to "sl-SI", "sr" to "sr-Latn-RS", "sv" to "sv-SE", "th" to "th-TH", "tl" to "tl-PH", "tr" to "tr-TR", "uk" to "uk-UA", "vi" to "vi-VN", "zh" to "zh-CN")

        /**
         * A list to choose from: with words, the styles that have them all, those whose name begins with them first; with
         * none, what was used lately and the person's own. Never a wall of names in the order of the alphabet.
         */
        fun find(all: List<StyleAbout>, q: String, recent: List<String>): List<StyleAbout> {
            val words = Names.fold(q).split(' ').filter { it.isNotBlank() }
            fun rank(s: StyleAbout) = recent.indexOf(s.id).let { if (it >= 0) it else 1000 } + (if (s.where == "mine") 0 else if (s.where == "added") 200 else 400)
            if (words.isEmpty()) return all.sortedBy(::rank)
            return all.filter { s -> words.all { it in s.words } }.sortedWith(compareBy({ s -> if (Names.fold(s.short) == words.joinToString(" ")) 0 else if (Names.fold(s.title).startsWith(words.joinToString(" "))) 1 else 2 }, { if (it.parent.isEmpty()) 0 else 1 }, ::rank, { it.title.length }))
        }
    }
}
