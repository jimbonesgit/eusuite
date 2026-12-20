package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*

import com.eumeter.eureferences.ZoteroFetch
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/** eureferences' pictures for its store page (store/README.md): invented works and an invented paper, nothing asked of anyone. Does nothing unless STORE_SHOTS names a folder. */
class StoreShotsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val side = object : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(suggested)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
    }
    private val works = """
        @article{a, author = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, number = {3}, pages = {45--67}, doi = {10.5555/jcs.2019.0345}}
        @book{b, author = {Tanaka, Hiro}, title = {The slow archive: Notes on keeping}, year = {2018}, publisher = {Harbour Lane Press}, address = {Leeds}, edition = {2}}
        @article{c, author = {Brandt, Eva and Tanaka, Hiro}, title = {Why do archives forget?}, journal = {Memory Quarterly}, year = {2021}, volume = {8}, number = {1}, pages = {3--19}}
        @article{d, author = {Moreau, Ines}, title = {Walking a river in eleven maps}, journal = {Cartographic Essays}, year = {2016}, volume = {4}, number = {2}, pages = {101--128}}
        @incollection{e, author = {Adeyemi, Tunde and Holt, Mary}, title = {Footpaths as common knowledge}, booktitle = {Ways of Going}, editor = {Holt, Mary}, year = {2020}, publisher = {Harbour Lane Press}, pages = {55--80}}
        @article{f, author = {Sato, Yuki and Brandt, Eva}, title = {Counting herons: Twelve winters on one bank}, journal = {Journal of Patient Observation}, year = {2022}, volume = {15}, number = {4}, pages = {210--233}}
        @book{g, author = {Lindqvist, Bo}, title = {Mud: A short history}, year = {2014}, publisher = {Estuary Books}, address = {Lund}}
        @phdthesis{h, author = {Pereira, Ana}, title = {Who names a bend in the river?}, school = {University of Harbour}, year = {2023}}
        @article{i, author = {Holt, Mary}, title = {The ferry timetable as a diary}, journal = {Memory Quarterly}, year = {2017}, volume = {4}, number = {3}, pages = {77--92}}
    """.trimIndent()
    private fun arrange(s: Store) {
        fun id(y: Int) = s.rows.first { it.work.year == y }.id
        s.newFolder("River walks", ""); val t = s.arrangement.folders[0].id; s.newFolder("1 What mud keeps", t); s.newFolder("2 Who draws the bank", t); s.newFolder("To read", "")
        val (a, b, c) = s.arrangement.folders.drop(1).map { it.id }
        s.file(setOf(id(2019), id(2014), id(2021)), a); s.file(setOf(id(2016), id(2020), id(2023)), b); s.file(setOf(id(2022), id(2021)), c)
        s.tag(setOf(id(2019), id(2014)), "sediment"); s.tag(setOf(id(2021), id(2018), id(2017)), "memory"); s.tag(setOf(id(2016), id(2020)), "maps"); s.colour("memory", "#8E6BB0"); s.colour("sediment", "#D4860A")
        s.note(id(2021), null, "Page 7: forgetting as housekeeping, not as loss."); s.relate(id(2021), setOf(id(2018)))
        s.newFolder("Since 2020", "", com.eumeter.eureferences.Find(from = 2020)); s.chips.notes.toList().forEach { n -> s.chips.dismiss(n.id) }
    }
    private fun paper(): File {
        val p = listOf("River walks", "A river keeps its own record (Okafor et al., 2019). People keep another one, and lose it (Brandt & Tanaka, 2021).",
            "Maps of the same bank disagree for good reasons (Moreau, 2015), and footpaths carry what maps leave out (Adeyemi & Holt, 2020).", "Twelve winters of counting show the herons do not mind (Sato & Brandt, 2022).", "References",
            "Adeyemi, T., & Holt, M. (2020). Footpaths as common knowledge. In M. Holt (Ed.), Ways of Going (pp. 55–80). Harbour Lane Press.",
            "Brandt, E., & Tanaka, H. (2021). Why do archives forget? Memory Quarterly, 8(1), 3–19.", "Lindqvist, B. (2014). Mud: A short history. Estuary Books.",
            "Moreau, I. (2016). Walking a river in eleven maps. Cartographic Essays, 4(2), 101–128.",
            "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345")
        val xml = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" + p.joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">${it.replace("&", "&amp;")}</w:t></w:r></w:p>" } + "</w:body></w:document>"
        val f = File(tmp.root, "River walks.docx")
        java.util.zip.ZipOutputStream(f.outputStream()).use { z -> for ((n, d) in listOf("[Content_Types].xml" to "<Types></Types>", "_rels/.rels" to "<Relationships></Relationships>", "word/document.xml" to xml)) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }
        return f
    }
    @Test fun pictures() {
        val out = System.getenv("STORE_SHOTS")?.let { File(it).apply { mkdirs() } }; assumeTrue(out != null)
        Screen(Store(File(tmp.root, "data"), side, now, now, ZoteroFetch { null }), 1120, 720, 1.5f, shots = out).use {
            s.fromText(works); s.brought = null; arrange(s); shot("eureferences-library")
            press("Why do archives forget?"); shot("eureferences-work"); press(s.style.label); press("Add styles"); press("Make one of my own"); shot("eureferences-style"); backs.back(); backs.back(); backs.back(); pump()
            s.handed(listOf(paper())); shot("eureferences-check"); s.makeLive(); shot("eureferences-live")
        }
        val phone = object : Side by side { override val phone = true }
        Screen(Store(File(tmp.root, "phone"), phone, now, now, ZoteroFetch { null }), 400, 820, 2.5f, shots = out).use {
            s.fromText(works); s.brought = null; arrange(s); shot("eureferences-phone")
            press("1 What mud keeps"); shot("eureferences-phone-folder"); press("Why do archives forget?"); shot("eureferences-phone-work"); press(s.style.label); shot("eureferences-phone-styles")
        }
    }
}
