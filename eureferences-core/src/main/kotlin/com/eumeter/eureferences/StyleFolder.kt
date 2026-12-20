package com.eumeter.eureferences

import java.io.File

/**
 * The styles on a computer or a phone: the CSL project's own that come with the program (`resources/csl`, unchanged,
 * with its NOTICE), and in [dir] the person's: `styles/` what they added from files, `styles/mine/` what they made.
 * Plain .csl files all, which Zotero installs as they are. [write] is a safe write.
 */
class StyleFolder(private val dir: File?, private val write: (File, String) -> Unit = { f, t -> f.writeText(t) }) : StyleFiles {
    private val added = dir?.let { File(it, "styles") }; private val mine = dir?.let { File(it, "styles/mine") }
    private val seen = HashMap<String, Pair<Long, StyleAbout?>>()

    private fun res(name: String) = StyleFolder::class.java.getResourceAsStream("/csl/$name")
    private fun names(name: String) = res("$name/index")?.use { it.reader().readLines() }?.filter { it.isNotBlank() } ?: emptyList()
    private val own: List<StyleAbout> by lazy { names("styles").mapNotNull { n -> res("styles/$n.csl")?.use { head(it) }?.let { StyleAbout.of(n, it, "") } } }
    private fun head(s: java.io.InputStream): String { val r = s.reader(); val sb = StringBuilder(); val b = CharArray(4096); while (true) { val n = r.read(b); if (n < 0) break; val from = maxOf(0, sb.length - 8); sb.append(b, 0, n); if (sb.indexOf("</info>", from) >= 0) break }; return sb.toString() }

    private fun list(d: File?, where: String): List<StyleAbout> = d?.listFiles { f -> f.isFile && f.extension == "csl" }?.sortedByDescending { it.lastModified() }?.mapNotNull { f ->
        val stamp = f.lastModified() * 31 + f.length(); synchronized(seen) { seen[f.path]?.takeIf { it.first == stamp } ?: (stamp to try { f.inputStream().use { StyleAbout.of(f.nameWithoutExtension, head(it), where) } } catch (e: java.io.IOException) { null }).also { seen[f.path] = it } }.second } ?: emptyList()
    /** A person's file goes before one of the program's with the same name. */
    override fun all(): List<StyleAbout> = (list(mine, "mine") + list(added, "added") + own).distinctBy { it.id }
    private fun file(id: String): File? = if (!safe(id)) null else listOfNotNull(mine, added).map { File(it, "$id.csl") }.firstOrNull { it.isFile }
    private fun safe(id: String) = id.isNotEmpty() && id.none { it == '/' || it == '\\' } && !id.startsWith('.')
    override fun style(id: String): String? = file(id)?.let { try { it.readText() } catch (e: java.io.IOException) { null } } ?: if (safe(id)) res("styles/$id.csl")?.use { it.reader().readText() } else null
    override fun locale(lang: String): String? = if (safe(lang)) res("locales/locales-$lang.xml")?.use { it.reader().readText() } else null
    override val languages: List<String> by lazy { names("locales") }

    /** Keeps a style the person picked, read whole first; throws [Styles.Unusable] with what is wrong with it. */
    fun add(xml: String, fileName: String): StyleAbout {
        val s = check(xml); val id = s.info.id.substringAfterLast('/').removeSuffix(".csl").filter { it.isLetterOrDigit() || it in "-_." }.trim('.').ifEmpty { StyleEdit.slug(fileName) }
        return keep(added, id, xml, "added")
    }
    fun keepMine(id: String, xml: String): StyleAbout { check(xml); return keep(mine, id, xml, "mine") }
    private fun check(xml: String): CslStyle = try { CslStyle.parse(xml.removePrefix("\uFEFF")) } catch (e: XmlTree.Bad) { throw Styles.Unusable(e.message ?: "not a citation style") }
    private fun keep(d: File?, id: String, xml: String, where: String): StyleAbout { require(safe(id)); d!!.mkdirs(); write(File(d, "$id.csl"), xml); return StyleAbout.of(id, xml, where) ?: throw Styles.Unusable("the style does not say its name") }
    /** Takes a person's style away and gives back what it said, to undo with. Never one of the program's. */
    fun remove(id: String): String? { val f = file(id) ?: return null; val t = f.readText(); return if (f.delete()) t else null }
    fun isMine(id: String) = mine != null && safe(id) && File(mine, "$id.csl").isFile

    /** Every style of another program's folder (Zotero's `styles`), only read. The number that came in, and what did not. */
    fun addAll(from: File): Pair<Int, List<String>> {
        var n = 0; val bad = ArrayList<String>(); val had = all().map { it.id }.toSet()
        for (f in from.listFiles { f -> f.isFile && f.extension == "csl" }.orEmpty().sortedBy { it.name } + File(from, "hidden").listFiles { f -> f.isFile && f.extension == "csl" }.orEmpty().sortedBy { it.name }) {
            if (f.nameWithoutExtension in had) continue
            try { add(f.readText(), f.nameWithoutExtension); n++ } catch (e: Styles.Unusable) { bad += "${f.name}: ${e.message}" } catch (e: java.io.IOException) { bad += "${f.name}: ${e.message}" }
        }
        return n to bad
    }
}
