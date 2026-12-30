package com.eumeter.eutube.phone.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Choice
import com.eumeter.eutube.phone.core.EndMode
import com.eumeter.eutube.phone.core.SettingsSearch
import com.eumeter.eutube.phone.core.Sources
import com.eumeter.eutube.phone.data.PhoneHub
import com.eumeter.eutube.phone.data.PhoneStore
import com.eumeter.eutube.phone.data.PlayService
import com.eumeter.eutube.phone.data.RemoteHub
import com.eumeter.eutube.phone.data.Watched
import com.eumeter.eutube.phone.ui.Look.show
import com.liskovsoft.smartyoutubetv2.common.R.string as Shared

/**
 * The phone interface's settings: one page in groups, with a field that finds a row by what it
 * says. How a video starts and ends, and SponsorBlock, are SmartTube's own settings (data/Watched),
 * shared with the TV face, and start as SmartTube has them; leaving the player (the small window,
 * sound in the background) is the phone's own (core/PhoneSettings); TVs, sources and arranging
 * home open their own screens; and what this phone keeps can be looked at and cleared, kind by
 * kind, each asked first. Holding a row copies what it says.
 */
class PhoneSettingsActivity : Activity() {
    private class Row(val title: String, val note: String? = null, val value: String? = null, val on: Boolean? = null, val words: String = "", val onClick: () -> Unit)
    private class Group(val title: String, val rows: List<Row>)

    private lateinit var watched: Watched
    private lateinit var page: LinearLayout
    private lateinit var none: TextView
    private var query = ""

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        watched = Watched(this)
        query = saved?.getString(KEY_QUERY).orEmpty()
        setContentView(build())
        draw()
    }

    override fun onResume() { super.onResume(); if (::page.isInitialized) draw() }

    private fun dp(value: Int) = Look.dp(this, value)
    private fun onOff(on: Boolean) = getString(if (on) R.string.eutubephone_on else R.string.eutubephone_off)

    private fun build(): View {
        val root = SearchPage(this)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, dp(16), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_back, R.string.eutubephone_back) { finish() })
        top.addView(Look.text(this, 20f).apply { setText(R.string.eutubephone_settings); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        val find = SearchField(this, getString(R.string.eutubephone_settings_find)).also { root.field = it }
        find.input.setText(query)
        find.input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty(); draw() }
        })
        root.addView(find, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(16); marginEnd = dp(16); bottomMargin = dp(4) })
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(32)) }
        none = Look.text(this, 15f, R.color.eutubephone_text_muted).apply { setPadding(dp(20), dp(24), dp(20), 0); setTextIsSelectable(true) }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(none); body.addView(page)
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    // ── what the page holds, in the order it is used ──
    private fun groups(): List<Group> {
        val settings = PhoneHub.settings(this)
        val out = ArrayList<Group>()

        // The account: SmartTube's own, shared with the TV face. Its screen signs in and out.
        val accounts = com.eumeter.eutube.phone.data.SmartTubeAccounts(this)
        out += Group(getString(R.string.eutubephone_account), listOf(Row(getString(R.string.eutubephone_account), getString(R.string.eutubephone_set_account_note),
            if (accounts.signedIn()) accounts.name() ?: getString(R.string.eutubephone_signed_in) else getString(R.string.eutubephone_signed_out), words = "sign in out login log youtube google") { PhoneSignInActivity.open(this) }))

        // How a video starts and ends: SmartTube's own settings, as the TV face has them.
        val playback = ArrayList<Row>()
        val cap = watched.qualityCap
        playback += Row(getString(R.string.eutubephone_quality), getString(R.string.eutubephone_set_quality_note), if (cap > 0) getString(R.string.eutubephone_up_to, cap) else null, words = "resolution 1080 720 4k data") { chooseQuality() }
        playback += Row(getString(R.string.eutubephone_set_keep_speed), getString(R.string.eutubephone_set_keep_speed_note), on = watched.keepsSpeed, words = getString(R.string.eutubephone_speed)) { watched.keepsSpeed = !watched.keepsSpeed }
        playback += Row(getString(R.string.eutubephone_captions), getString(R.string.eutubephone_set_captions_note), watched.captionLanguage?.let(::languageName) ?: getString(R.string.eutubephone_off), words = "subtitles") { chooseCaptions() }
        playback += Row(getString(R.string.eutubephone_set_captions_channel), on = watched.captionsPerChannel, words = "subtitles " + getString(R.string.eutubephone_captions)) { watched.captionsPerChannel = !watched.captionsPerChannel }
        val mode = watched.endMode
        playback += Row(getString(R.string.eutubephone_set_autoplay), getString(R.string.eutubephone_set_autoplay_note), on = mode == EndMode.ALL, words = "autoplay") { watched.endMode = if (mode == EndMode.ALL) EndMode.PAUSE else EndMode.ALL }
        playback += Row(getString(R.string.eutubephone_at_end), null, endName(mode)) {
            val modes = if (mode in EndMode.OFFERED) EndMode.OFFERED else EndMode.OFFERED + mode
            choose(R.string.eutubephone_at_end, modes.map { Choice(it.code, endName(it), it == mode) }) { watched.endMode = EndMode.of(it) }
        }
        playback += Row(getString(R.string.eutubephone_segments), getString(R.string.eutubephone_set_segments_note), on = watched.blocking, words = "sponsor sponsorblock skip") { watched.blocking = !watched.blocking }
        val skipped = watched.categories().filter { watched.act(it) == com.eumeter.eutube.phone.core.SegmentAct.SKIP || watched.act(it) == com.eumeter.eutube.phone.core.SegmentAct.SKIP_AND_SAY }
        playback += Row(getString(R.string.eutubephone_set_segment_kinds), skipped.joinToString(", ") { watched.name(it) }.ifEmpty { getString(R.string.eutubephone_none) }, words = "sponsor sponsorblock intro outro") { chooseKinds() }
        out += Group(getString(R.string.eutubephone_group_playback), playback)

        // Leaving the player: the phone's own.
        val leaving = ArrayList<Row>()
        val pipOffered = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        leaving += Row(getString(R.string.eutubephone_set_pip), getString(if (pipOffered) R.string.eutubephone_set_pip_note else R.string.eutubephone_set_pip_none), on = if (pipOffered) settings.pictureInPicture else null, words = "pip small window picture") { if (pipOffered) settings.pictureInPicture = !settings.pictureInPicture }
        leaving += Row(getString(R.string.eutubephone_set_background), getString(R.string.eutubephone_set_background_note), on = settings.backgroundSound, words = "audio screen off lock music next") {
            settings.backgroundSound = !settings.backgroundSound
            if (!settings.backgroundSound) PlayService.stop(this)
        }
        out += Group(getString(R.string.eutubephone_group_leaving), leaving)

        // TVs: their own screen holds linking, forgetting, the carrier and its log.
        val tvs = ArrayList<Row>()
        val linked = RemoteHub.model(this).ui.devices.size
        tvs += Row(getString(R.string.eutubephone_set_tvs), getString(R.string.eutubephone_set_tvs_note), if (linked > 0) linked.toString() else getString(R.string.eutubephone_none), words = "remote link cast") { startActivity(Intent(this, PhoneRemoteActivity::class.java)) }
        tvs += Row(getString(R.string.eutubephone_whole_open), getString(R.string.eutubephone_whole_note), words = "remote volume arrows power keyboard netflix") { PhoneTvActivity.open(this) }
        if (Build.VERSION.SDK_INT >= 26) tvs += Row(getString(R.string.eutubephone_notifications_settings), getString(R.string.eutubephone_set_notifications_note)) {
            try { startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)) } catch (e: Exception) { }
        }
        out += Group(getString(R.string.eutubephone_group_tvs), tvs)

        // The person's own sources and the arrangement of home.
        val own = ArrayList<Row>()
        val count = Sources(PhoneStore(this)).list.size
        own += Row(getString(R.string.eutubephone_sources_title), getString(R.string.eutubephone_set_sources_note), if (count > 0) count.toString() else getString(R.string.eutubephone_none), words = "feed follow file export import") { startActivity(Intent(this, PhoneSourcesActivity::class.java)) }
        own += Row(getString(R.string.eutubephone_arrange_title), getString(R.string.eutubephone_set_arrange_note)) { startActivity(Intent(this, PhoneArrangeActivity::class.java)) }
        out += Group(getString(R.string.eutubephone_group_sources), own)

        // Films and series from the services the person has: searched beside YouTube, opened in the service's app.
        val shelf = com.eumeter.eutube.films.FilmShelf(this)
        val filmWords = "films movies series shows netflix disney prime streaming catalogue"
        val films = ArrayList<Row>()
        films += Row(getString(R.string.eutubephone_films_browse), words = filmWords + " genre comedy") { PhoneFilmsActivity.open(this) }
        films += Row(getString(Shared.eutube_films_services), getString(R.string.eutubephone_films_services_note), shelf.ticked.joinToString(", ") { it.name }.ifEmpty { getString(R.string.eutubephone_none) }, words = filmWords) { chooseServices() }
        films += Row(getString(Shared.eutube_films_key), value = getString(if (shelf.key.isEmpty()) R.string.eutubephone_none else R.string.eutubephone_films_key_set), words = filmWords) { enterKey() }
        films += Row(getString(Shared.eutube_films_key_get), com.eumeter.eutube.films.Films.KEY_PAGE, words = filmWords) { Look.openOutside(this, com.eumeter.eutube.films.Films.KEY_PAGE) }
        films += Row(getString(Shared.eutube_films_country), value = com.eumeter.eutube.films.FilmWords.country(shelf.country), words = filmWords) {
            Sheet.show(this, getString(Shared.eutube_films_country), com.eumeter.eutube.films.FilmWords.countries(shelf.country).map { code -> Sheet.Row(com.eumeter.eutube.films.FilmWords.country(code), chosen = code == shelf.country) { shelf.country = code; draw() } })
        }
        films += Row(getString(Shared.eutube_films_how), words = filmWords) { AlertDialog.Builder(this).setTitle(Shared.eutube_films).setMessage(Shared.eutube_films_about).setPositiveButton(R.string.eutubephone_films_done, null).show() }
        out += Group(getString(Shared.eutube_films), films)

        // What this phone keeps, each with its own way out.
        val kept = ArrayList<Row>()
        val (finished, partway) = watched.counts()
        kept += Row(getString(R.string.eutubephone_set_watched), getString(R.string.eutubephone_set_watched_note), finished.toString(), words = "history clear") {
            ask(finished, getString(R.string.eutubephone_set_watched_ask, finished)) { watched.clear(finished = true) }
        }
        kept += Row(getString(R.string.eutubephone_set_places), getString(R.string.eutubephone_set_places_note), partway.toString(), words = "resume history clear") {
            ask(partway, getString(R.string.eutubephone_set_places_ask, partway)) { watched.clear(finished = false) }
        }
        val hidden = PhoneHub.hidden(this)
        kept += Row(getString(R.string.eutubephone_set_hidden), getString(R.string.eutubephone_set_hidden_note), hidden.list.size.toString(), words = "hide not interested") { showHidden() }
        val queue = Watched.trail.queue.size
        kept += Row(getString(R.string.eutubephone_set_queue), getString(R.string.eutubephone_set_queue_note), queue.toString(), words = "play next") {
            ask(queue, getString(R.string.eutubephone_set_queue_ask, queue)) { Watched.trail.clearQueue(); PhonePlayerActivity.showing?.queueChanged() }
        }
        kept += Row(getString(R.string.eutubephone_set_cookies), getString(R.string.eutubephone_set_cookies_note), words = "page web clear") {
            ask(1, getString(R.string.eutubephone_set_cookies_ask)) { try { android.webkit.CookieManager.getInstance().removeAllCookies(null) } catch (e: Exception) { } }
        }
        kept += Row(getString(Shared.eutube_errors_title), getString(Shared.eutube_errors_note), words = "playback errors failed 403 log copy") { showErrors() }
        out += Group(getString(R.string.eutubephone_group_kept), kept)

        // About: the credit, as in the TV face's About.
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { null }
        val about = ArrayList<Row>()
        about += Row(applicationInfo.loadLabel(packageManager).toString(), listOfNotNull(text("eutube_credit_title"), text("eutube_credit_line"), text("eutube_credit_source")).joinToString("\n"), version, words = "licence license MIT SmartTube version") {
            text("eutube_upstream_url")?.let { Look.openOutside(this, it) }
        }
        out += Group(getString(R.string.eutubephone_group_about), about)
        return out
    }

    /** The last playback errors (com.eumeter.eutube.errors): one text that scrolls and can be selected, copied whole or cleared. */
    private fun showErrors() {
        val page = com.eumeter.eutube.errors.ErrorStore.page(this)
        val words = android.widget.TextView(this).apply {
            text = if (page.isEmpty()) getString(Shared.eutube_errors_none) else getString(Shared.eutube_errors_note) + "\n\n" + page
            setTextIsSelectable(true); textSize = 13f; setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val dialog = AlertDialog.Builder(this).setTitle(Shared.eutube_errors_title).setView(android.widget.ScrollView(this).apply { addView(words) })
            .setPositiveButton(R.string.eutubephone_films_done, null)
        if (page.isNotEmpty()) dialog
            .setNeutralButton(Shared.eutube_errors_copy) { _, _ -> com.eumeter.eutube.errors.ErrorsPage.copy(this, page) }
            .setNegativeButton(Shared.eutube_errors_clear) { _, _ -> com.eumeter.eutube.errors.ErrorStore.forget(this) }
        dialog.show()
    }

    /** One of the app's own texts by name (the credit lives with SmartTube's texts, in another module). */
    private fun text(name: String): String? = resources.getIdentifier(name, "string", packageName).takeIf { it != 0 }?.let { getString(it) }

    private fun languageName(code: String): String = java.util.Locale(code).getDisplayLanguage(java.util.Locale.getDefault()).ifBlank { code }

    private fun endName(mode: EndMode): String = getString(when (mode) {
        EndMode.ALL -> R.string.eutubephone_end_all
        EndMode.ONE -> R.string.eutubephone_end_one
        EndMode.PAUSE -> R.string.eutubephone_end_pause
        EndMode.CLOSE -> R.string.eutubephone_end_close
        EndMode.SHUFFLE -> R.string.eutubephone_end_shuffle
        EndMode.LIST -> R.string.eutubephone_end_list
        EndMode.REVERSE_LIST -> R.string.eutubephone_end_reverse_list
    })

    // ── the choosers ──
    private fun choose(title: Int, choices: List<Choice>, onChosen: (key: Int) -> Unit) =
        Sheet.show(this, getString(title), choices.map { choice -> Sheet.Row(choice.label, chosen = choice.chosen) { onChosen(choice.key); draw() } })

    private fun chooseQuality() {
        val cap = watched.qualityCap
        val rows = ArrayList<Sheet.Row>()
        rows += Sheet.Row(getString(R.string.eutubephone_set_quality_own, watched.defaultQualityCap)) { watched.capQuality(0); draw() }
        for (height in Watched.QUALITY_CAPS.reversed()) rows += Sheet.Row(getString(R.string.eutubephone_up_to, height), chosen = height == cap) { watched.capQuality(height); draw() }
        Sheet.show(this, getString(R.string.eutubephone_quality), rows)
    }

    private fun chooseCaptions() {
        val now = watched.captionLanguage
        // Off, the phone's own language, then the languages used before (newest first): not a list of every language.
        val languages = (listOf(java.util.Locale.getDefault().language) + watched.captionLanguages() + listOfNotNull(now)).filter { it.isNotBlank() }.distinct()
        val rows = ArrayList<Sheet.Row>()
        rows += Sheet.Row(getString(R.string.eutubephone_off), chosen = now == null) { watched.captionsIn(null); draw() }
        for (code in languages) rows += Sheet.Row(languageName(code), chosen = code == now) { watched.captionsIn(code); draw() }
        Sheet.show(this, getString(R.string.eutubephone_captions), rows)
    }

    /** Each kind of marked part: skipped, or left alone. A tap changes the one and the list comes back. */
    private fun chooseKinds() {
        val rows = watched.categories().map { category ->
            val act = watched.act(category)
            val skips = act == com.eumeter.eutube.phone.core.SegmentAct.SKIP || act == com.eumeter.eutube.phone.core.SegmentAct.SKIP_AND_SAY
            val says = getString(when (act) {
                com.eumeter.eutube.phone.core.SegmentAct.SKIP, com.eumeter.eutube.phone.core.SegmentAct.SKIP_AND_SAY -> R.string.eutubephone_kind_skipped
                com.eumeter.eutube.phone.core.SegmentAct.ASK -> R.string.eutubephone_kind_offered
                com.eumeter.eutube.phone.core.SegmentAct.NOTHING -> R.string.eutubephone_kind_left
            })
            Sheet.Row(watched.name(category), says, chosen = skips) { watched.skip(category, !skips); draw(); chooseKinds() }
        }
        Sheet.show(this, getString(R.string.eutubephone_set_segment_kinds), rows)
    }

    /** The services of the country, several at a time; the list is the catalogue's own, so a new service is simply there. */
    private fun chooseServices() {
        val shelf = com.eumeter.eutube.films.FilmShelf(this)
        if (shelf.key.isEmpty()) { say(R.string.eutubephone_films_key_first); enterKey(); return }
        shelf.services { found, why ->
            if (isFinishing) return@services
            if (why != null) android.widget.Toast.makeText(this, com.eumeter.eutube.films.FilmWords.trouble(this, why), android.widget.Toast.LENGTH_LONG).show()
            val list = found ?: shelf.ticked
            if (list.isEmpty()) return@services
            val have = shelf.ticked.mapTo(HashSet()) { it.id }
            AlertDialog.Builder(this).setTitle(Shared.eutube_films_services)
                .setMultiChoiceItems(list.map { it.name }.toTypedArray(), BooleanArray(list.size) { list[it].id in have }) { _, at, on -> shelf.tick(list[at], on) }
                .setPositiveButton(R.string.eutubephone_films_done, null).setOnDismissListener { draw() }.show()
        }
    }

    private fun enterKey() {
        val shelf = com.eumeter.eutube.films.FilmShelf(this)
        val field = Look.field(this, getString(Shared.eutube_films_key), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).apply { setText(shelf.key); setSelection(text.length) }
        val box = android.widget.FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) }
        AlertDialog.Builder(this).setTitle(Shared.eutube_films_key).setView(box)
            .setPositiveButton(R.string.eutubephone_films_done) { _, _ -> shelf.key = field.text.toString(); draw(); if (shelf.ticked.isEmpty() && shelf.key.isNotEmpty()) chooseServices() }
            .setNegativeButton(R.string.eutubephone_cancel, null).show()
    }

    private fun showHidden() {
        val hidden = PhoneHub.hidden(this)
        if (hidden.list.isEmpty()) { say(R.string.eutubephone_nothing_kept); return }
        val rows = ArrayList<Sheet.Row>()
        rows += Sheet.Row(getString(R.string.eutubephone_set_hidden_all)) { hidden.showAll(); draw() }
        for (entry in hidden.list) rows += Sheet.Row(entry.title.ifBlank { entry.id }, getString(R.string.eutubephone_show)) { hidden.show(entry.id); draw(); if (hidden.list.isNotEmpty()) showHidden() }
        Sheet.show(this, getString(R.string.eutubephone_set_hidden_title), rows)
    }

    /** Clearing asks first, and says so when there is nothing to clear. */
    private fun ask(count: Int, question: String, onYes: () -> Unit) {
        if (count <= 0) { say(R.string.eutubephone_nothing_kept); return }
        AlertDialog.Builder(this).setMessage(question)
            .setPositiveButton(R.string.eutubephone_clear) { _, _ -> onYes(); draw() }
            .setNegativeButton(R.string.eutubephone_cancel, null).show()
    }

    private fun say(text: Int) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show()

    // ── drawing ──
    private fun draw() {
        page.removeAllViews()
        var any = false
        for (group in groups()) {
            val rows = group.rows.filter { SettingsSearch.matches(query, group.title, it.title, it.note, it.value, it.words) }
            if (rows.isEmpty()) continue
            any = true
            page.addView(Look.text(this, 13f, R.color.eutubephone_amber).apply { text = group.title; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); setPadding(dp(20), dp(20), dp(20), dp(4)) })
            for (row in rows) page.addView(line(row))
        }
        none.show(!any)
        if (!any) none.text = getString(R.string.eutubephone_settings_none, query.trim())
    }

    private fun line(row: Row): View {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(20), dp(8), dp(20), dp(8))
            background = RippleDrawable(ColorStateList.valueOf(Look.color(context, R.color.eutubephone_overlay)), null, Look.rounded(-1, 0f))
            isClickable = true; isFocusable = true
            setOnClickListener { row.onClick(); draw() }
            // Everything shown can be copied: holding a row copies what it says.
            setOnLongClickListener { Look.copy(context, listOfNotNull(row.title + (row.value?.let { ": $it" } ?: row.on?.let { ": " + onOff(it) } ?: ""), row.note).joinToString("\n")); true }
        }
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Look.text(this, 16f).apply { text = row.title })
        if (!row.note.isNullOrBlank()) words.addView(Look.text(this, 13f, R.color.eutubephone_text_muted).apply { text = row.note; setLineSpacing(0f, 1.15f) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        line.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val end = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(16) }
        if (row.on != null) line.addView(Switch(this).apply { isChecked = row.on; isClickable = false; isFocusable = false; contentDescription = onOff(row.on) }, end)
        else if (!row.value.isNullOrBlank()) line.addView(Look.text(this, 14f, R.color.eutubephone_text_muted, lines = 1).apply { text = row.value; maxWidth = dp(140) }, end)
        return line
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString(KEY_QUERY, query)
    }

    private companion object { const val KEY_QUERY = "query" }
}
