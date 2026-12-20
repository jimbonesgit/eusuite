package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.OpenIn
import com.eumeter.eutube.phone.core.PhoneExport
import com.eumeter.eutube.phone.core.Source
import com.eumeter.eutube.phone.core.SourceKind
import com.eumeter.eutube.phone.core.Sources
import com.eumeter.eutube.phone.data.PhoneStore
import com.eumeter.eutube.phone.ui.Look.show

/**
 * The person's own sources: what they added, in their order, with adding, changing, moving and
 * taking away. Nothing is listed until they add it. The rules are core/Sources; one page that
 * scrolls.
 */
class PhoneSourcesActivity : Activity() {
    private lateinit var sources: Sources
    private lateinit var rows: LinearLayout
    private lateinit var none: TextView
    private lateinit var formTitle: TextView
    private lateinit var name: EditText
    private lateinit var address: EditText
    private lateinit var kinds: LinearLayout
    private lateinit var kindNote: TextView
    private lateinit var problem: TextView
    private lateinit var save: TextView
    private lateinit var cancel: TextView
    private var kind = SourceKind.FEED
    private var openIn = OpenIn.HERE
    private lateinit var opens: LinearLayout
    private lateinit var undo: LinearLayout
    private lateinit var undoText: TextView
    private lateinit var store: PhoneStore
    private var removed: Pair<Source, Int>? = null
    /** The source being changed; null while the form adds a new one. */
    private var editing: String? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        store = PhoneStore(this)
        sources = Sources(store)
        setContentView(build())
        editing = saved?.getString(KEY_EDITING)?.takeIf { sources.find(it) != null }
        kind = SourceKind.values().firstOrNull { it.name == saved?.getString(KEY_KIND) } ?: SourceKind.FEED
        draw()
    }

    private fun dp(value: Int) = Look.dp(this, value)
    private fun below(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun beside() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(16), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        top.addView(Look.text(this, 20f).apply { setText(R.string.eutubephone_sources_title); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(32)) }
        page.addView(Look.text(this, 14f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_sources_about); setTextIsSelectable(true); setLineSpacing(0f, 1.15f) }, below(0))
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(Look.button(this, getString(R.string.eutubephone_arrange_title)) { startActivity(android.content.Intent(this, PhoneArrangeActivity::class.java)) }, beside())
        tools.addView(Look.button(this, getString(R.string.eutubephone_export)) { export() }, beside())
        tools.addView(Look.button(this, getString(R.string.eutubephone_import)) { import() }, beside())
        page.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tools) }, below(12))
        undo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        undoText = Look.text(this, 15f, R.color.eutubephone_text_muted)
        undo.addView(undoText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        undo.addView(Look.button(this, getString(R.string.eutubephone_undo)) { removed?.let { (source, at) -> sources.putBack(source, at) }; removed = null; draw() })
        page.addView(undo, below(12))
        none = Look.text(this, 15f, R.color.eutubephone_text_muted).apply { setText(R.string.eutubephone_sources_none) }
        page.addView(none, below(16))
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(rows, below(8))

        formTitle = Look.text(this, 17f).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        page.addView(formTitle, below(28))
        address = Look.field(this, getString(R.string.eutubephone_address_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        page.addView(address, below(8))
        name = Look.field(this, getString(R.string.eutubephone_source_name_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        page.addView(name, below(4))
        kinds = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        page.addView(kinds, below(12))
        kindNote = Look.text(this, 13f, R.color.eutubephone_text_muted).apply { setLineSpacing(0f, 1.15f) }
        page.addView(kindNote, below(6))
        opens = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        page.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(opens) }, below(8))
        problem = Look.text(this, 14f, R.color.eutubephone_error)
        page.addView(problem, below(8))
        val ends = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        save = Look.button(this, "") { submit() }
        cancel = Look.button(this, getString(R.string.eutubephone_cancel)) { editing = null; clearForm(); draw() }
        ends.addView(save, beside())
        ends.addView(cancel, beside())
        page.addView(ends, below(12))

        root.addView(ScrollView(this).apply { addView(page) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun draw() {
        none.show(sources.list.isEmpty())
        rows.removeAllViews()
        sources.list.forEachIndexed { at, source -> rows.addView(row(source, at), below(12)) }
        formTitle.setText(if (editing == null) R.string.eutubephone_source_add_title else R.string.eutubephone_source_edit_title)
        save.setText(if (editing == null) R.string.eutubephone_add else R.string.eutubephone_save)
        cancel.show(editing != null)
        kinds.removeAllViews()
        kinds.addView(Look.chip(this, getString(R.string.eutubephone_kind_feed), kind == SourceKind.FEED) { kind = SourceKind.FEED; draw() }, beside())
        kinds.addView(Look.chip(this, getString(R.string.eutubephone_kind_page), kind == SourceKind.PAGE) { kind = SourceKind.PAGE; draw() }, beside())
        kindNote.setText(if (kind == SourceKind.FEED) R.string.eutubephone_kind_feed_note else R.string.eutubephone_kind_page_note)
        // Where a page opens is asked only of a page.
        opens.removeAllViews()
        if (kind == SourceKind.PAGE) for ((choice, label) in listOf(OpenIn.HERE to R.string.eutubephone_open_in_eutube, OpenIn.BROWSER to R.string.eutubephone_open_in_my_browser, OpenIn.ASK to R.string.eutubephone_open_ask))
            opens.addView(Look.chip(this, getString(label), openIn == choice) { openIn = choice; draw() }, beside())
        undo.show(removed != null)
        removed?.let { undoText.text = getString(R.string.eutubephone_removed, it.first.name) }
        problem.show(problem.text.isNotEmpty())
    }

    private fun row(source: Source, at: Int): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Look.rounded(Look.color(context, R.color.eutubephone_raised), dp(12).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }
        box.addView(Look.text(this, 16f).apply { text = source.name; setTextIsSelectable(true) })
        box.addView(Look.text(this, 13f, R.color.eutubephone_text_muted).apply { text = source.address; setTextIsSelectable(true) }, below(2))
        box.addView(Look.text(this, 13f, R.color.eutubephone_text_muted).apply { setText(if (source.kind == SourceKind.FEED) R.string.eutubephone_kind_feed else R.string.eutubephone_kind_page) }, below(2))
        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (at > 0) acts.addView(Look.button(this, "↑") { sources.move(source.id, -1); draw() }.apply { contentDescription = getString(R.string.eutubephone_move_earlier) }, beside())
        if (at < sources.list.lastIndex) acts.addView(Look.button(this, "↓") { sources.move(source.id, 1); draw() }.apply { contentDescription = getString(R.string.eutubephone_move_later) }, beside())
        acts.addView(Look.button(this, getString(R.string.eutubephone_edit)) { edit(source) }, beside())
        acts.addView(Look.button(this, getString(R.string.eutubephone_open_in_browser)) { Look.openOutside(this, source.address) }, beside())
        acts.addView(Look.button(this, getString(R.string.eutubephone_remove)) { remove(source) }, beside())
        box.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(acts) }, below(8))
        return box
    }

    private fun edit(source: Source) {
        editing = source.id
        kind = source.kind
        openIn = source.open
        name.setText(source.name)
        address.setText(source.address)
        problem.text = ""
        draw()
        address.requestFocus()
    }

    private fun submit() {
        val id = editing
        val outcome = if (id == null) sources.add(name.text.toString(), address.text.toString(), kind, openIn) else sources.edit(id, name.text.toString(), address.text.toString(), kind, openIn)
        problem.text = when (outcome.problem) {
            Sources.Problem.ADDRESS -> getString(R.string.eutubephone_problem_address)
            Sources.Problem.ALREADY -> getString(R.string.eutubephone_problem_already)
            null -> ""
        }
        if (outcome.problem == null) { editing = null; clearForm() }
        draw()
    }

    private fun clearForm() { name.setText(""); address.setText(""); problem.text = "" }

    /** A source leaving the list is asked first; gone, it can be put back, in its place, while this screen is up. */
    private fun remove(source: Source) {
        AlertDialog.Builder(this).setMessage(getString(R.string.eutubephone_remove_ask, source.name))
            .setPositiveButton(R.string.eutubephone_remove) { _, _ ->
                removed = sources.remove(source.id)
                if (editing == source.id) { editing = null; clearForm() }
                draw()
            }
            .setNegativeButton(R.string.eutubephone_cancel, null).show()
    }

    // The phone interface's own settings as a file the person keeps where they choose (the system's own
    // file chooser: no storage permission). Sources and the arrangement of home; never linked TVs.
    private fun export() = try {
        startActivityForResult(android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(android.content.Intent.EXTRA_TITLE, "eutube-phone-settings.txt"), ASK_EXPORT)
    } catch (e: Exception) { say(R.string.eutubephone_no_file_chooser) }

    private fun import() = try {
        startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("text/*"), ASK_IMPORT)
    } catch (e: Exception) { say(R.string.eutubephone_no_file_chooser) }

    private fun say(text: Int) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()

    override fun onActivityResult(request: Int, result: Int, data: android.content.Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        try {
            if (request == ASK_EXPORT) {
                contentResolver.openOutputStream(uri)?.use { it.write(PhoneExport.write(store).toByteArray(Charsets.UTF_8)) }
                say(R.string.eutubephone_exported)
            } else if (request == ASK_IMPORT) {
                val text = contentResolver.openInputStream(uri)?.use { input -> String(input.readBytes().let { if (it.size > 1_000_000) ByteArray(0) else it }, Charsets.UTF_8) }.orEmpty()
                if (PhoneExport.read(text, store)) { sources = Sources(store); removed = null; editing = null; clearForm(); draw(); say(R.string.eutubephone_imported) }
                else say(R.string.eutubephone_not_settings)
            }
        } catch (e: Exception) { say(R.string.eutubephone_file_failed) }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        editing?.let { out.putString(KEY_EDITING, it) }
        out.putString(KEY_KIND, kind.name)
    }

    private companion object {
        const val KEY_EDITING = "editing"
        const val KEY_KIND = "kind"
        const val ASK_EXPORT = 1
        const val ASK_IMPORT = 2
    }
}
