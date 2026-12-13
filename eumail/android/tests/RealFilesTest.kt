// eumail: the phone translator's plain parts against Mozilla's REAL lists and files, already fetched (by the
// desktop's translate_real_test.py: its kept folder is the argument). Nothing is asked of any server here.
// Run by real_files_test.sh. Writes the unpacked files to <out> for the translator run that follows.
import com.fsck.k9.ui.messageview.EumailTranslateCore
import com.fsck.k9.ui.messageview.EumailZstd
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

fun main(args: Array<String>) {
    val kept = File(args[0]); val out = File(args[1]); out.mkdirs()
    var bad = 0
    fun check(name: String, ok: Boolean, got: Any? = null) { println((if (ok) "  ok    " else "  FAIL  ") + name + (if (ok) "" else "   got: $got")); if (!ok) bad++ }
    val models = EumailTranslateCore.parseRecords(File(kept, "translations-models-v2.json").readText())
    val wasm = EumailTranslateCore.parseRecords(File(kept, "translations-wasm-v2.json").readText())
    check("Mozilla's real list of languages is read (${models.size} files)", models.size > 100, models.size)
    check("Mozilla's real list of translators is read", wasm.isNotEmpty(), wasm)
    val plan = EumailTranslateCore.plan(models, wasm, "de", listOf("en"))
    check("German → English: one step, straight", plan != null && plan.steps.size == 1 && plan.steps[0].from == "de" && plan.steps[0].to == "en", plan)
    if (plan == null) { System.exit(1); return }
    val files = plan.steps[0].files
    println("        the plan's files: " + files.map { "${it.key}=${it.value.name} ${it.value.version} ${it.value.size}" } + "  translator ${plan.wasm.version} ${plan.wasm.size}")
    // the desktop kept each file as <record id>-<first 16 of its hash>: the phone must have picked the very same records
    val picked = (files.map { it.key to it.value } + ("wasm" to plan.wasm))
    for ((type, r) in picked) {
        val f = File(kept, r.id + "-" + r.hash.take(16))
        check("$type: the phone picks the file the desktop engine picked, and it passes the size + SHA-256 check", f.isFile && EumailTranslateCore.good(f, r), f.name)
        if (!f.isFile) continue
        val head = ByteArray(4); FileInputStream(f).use { it.read(head) }
        check("$type: packed as Zstandard, as expected", EumailZstd.isZstd(head))
        val raw = File(out, "$type.raw"); val t0 = System.currentTimeMillis()
        try {
            FileInputStream(f).buffered(1 shl 16).use { i -> FileOutputStream(raw).buffered(1 shl 16).use { o -> EumailZstd.decompress(i, o) } }
            println("        unpacked $type: ${f.length()} → ${raw.length()} bytes in ${System.currentTimeMillis() - t0} ms")
            File(out, "$type.info").writeText(r.id + "\n" + EumailTranslateCore.sha256(raw) + "\n" + r.name + "\n")
        } catch (e: Exception) { check("$type: unpacks", false, e) }
    }
    val fr = EumailTranslateCore.plan(models, wasm, "fr", listOf("de"))
    check("French → German goes through English (two steps)", fr != null && fr.steps.size == 2 && fr.steps[0].to == "en" && fr.steps[1].from == "en", fr?.steps?.map { it.from + ">" + it.to })
    val ja = EumailTranslateCore.plan(models, wasm, "ja", listOf("en"))
    check("Japanese → English is there", ja != null && ja.steps.size == 1, ja)
    check("English for an English reader: nothing to do", EumailTranslateCore.plan(models, wasm, "en", listOf("en")) == null)
    System.exit(if (bad == 0) 0 else 1)
}
