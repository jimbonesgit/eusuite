package com.eumeter.keys.fill

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.pointer.pointerInput
import com.eumeter.keys.ui.EusafeMark
import com.eumeter.keys.ui.IconLabel
import com.eumeter.keys.ui.SecretField
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.keys.MainActivity
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Forms
import com.eumeter.keys.core.Choice
import com.eumeter.keys.core.Limits
import com.eumeter.keys.core.Made
import com.eumeter.keys.core.Matching
import com.eumeter.keys.core.SiteMemory
import com.eumeter.keys.core.SiteRules
import com.eumeter.keys.core.Suggest
import com.eumeter.keys.ui.SuggestControls
import com.eumeter.keys.ui.madeWhen
import com.eumeter.keys.ui.EuLockTheme
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockedScreen
import com.eumeter.keys.ui.matches
import com.eumeter.keys.ui.Page
import com.eumeter.keys.ui.Section
import com.eumeter.keys.ui.Warning
import com.eumeter.look.EuShapes
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The only place autofill touches the vault's lock, and it comes up OVER the app the person is in (2026-12-23,
 * docs/EUSAFE.md §14.39): a small card at the foot of the screen to unlock (the fingerprint prompt at once where one is
 * set; eusafe's PIN or passphrase), then, by the line that was tapped ([FillPlan]):
 *  - "Unlock eusafe": the one login of the place is filled; several go back to Android as lines of its own list
 *    under the box; none, or a fill that wants a word first, shows eusafe's sheet here;
 *  - a suggested login for an app ([AppSites]): a card that names the app as Android knows it, before anything goes in;
 *  - "Search eusafe", a new password to suggest, a card or an identity: eusafe's sheet, over the lower part of the screen.
 * Confirming a login to save keeps the whole screen. Opened by the system for [FillService]; never on its own.
 *
 * Until this date it was eusafe's whole screen for every fill, it answered Android with one login where Android
 * takes a list (so nothing was ever filled), and its line under the box was drawn in a colour the list does not have.
 */
class FillActivity : ComponentActivity() {
    private lateinit var own: LockModel
    /** The model this sheet reads: eusafe's own screen's while that is open, else the fill prompt's own ([FillOpen]). */
    private var model by mutableStateOf<LockModel?>(null)
    /** The person unlocked eusafe on this prompt (and not before it came up): [FillPlan.after]. */
    private var unlockedHere = false
    /**
     * WHAT THE SCREEN THAT ASKS TURNED OUT TO BE, or null while it is still being read ([judge]). NOTHING OF THE VAULT IS
     * MATCHED, LISTED, SHOWN OR FILLED BEFORE IT IS HERE (2026-12-27, docs/EUSAFE.md §14.58): the unlock no longer waits for the
     * reading, the answer does.
     */
    private var judged by mutableStateOf<Judged?>(null)
    private val behind = kotlinx.coroutines.MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        com.eumeter.keys.Obscured.hide(this)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        val save = if (intent.getStringExtra(EXTRA_MODE) == MODE_SAVE) {
            SaveStash.take(intent.getIntExtra(EXTRA_SAVE_TOKEN, -1)) ?: run { finish(); return }
        } else null
        // the bars over another app's screen under eusafe's shade: light icons; the save screen's follow eusafe's own look
        com.eumeter.look.euBarsAtStart(this)
        // WHICH SITE OR APP ASKS, WHICH BOXES AND WHICH LINE WAS TAPPED: what the service kept in this process under the
        // intent's two numbers ([FillStash]; docs/EUSAFE.md §14.12), and only where it is about the app and site the
        // line was made for ([FillSeal]: sealed with a key of eusafe's own, so nothing the app being filled can add
        // to the intent counts).
        // ANDROID ENDS A PROCESS NOBODY LOOKS AT, on a phone short of memory within seconds (seen 2026-12-23): what
        // was kept is then gone while the line still stands under the box. The screen is then read again from what
        // Android hands over with the tap, and counts only if it is the sealed app and site; the tap then unlocks
        // and lists again. So a forged screen can say nothing but which of the asking app's own boxes to fill.
        //
        // THE SEAL IS JUDGED BEFORE ANYTHING IS DRAWN, THE SCREEN BEHIND THE CARD (2026-12-27, docs/EUSAFE.md §14.58; Jim: "should
        // be very very snappy and immediate"). The whole screen of the other app was read here first, on the thread that draws,
        // and the person looked at a darkened app with nothing on it. The seal is eusafe's own and small, and says which app and
        // site the line was made for: without a true one there is no card and no box to type a PIN into. Everything else the
        // answer hangs on is read off the drawing thread ([judge]) while the card already takes the PIN.
        val who = if (save == null) FillSeal.read(this, intent) else null
        if (save == null && who == null) { changed(); return }
        own = FillOpen.attach(this)
        own.stillOpen()   // (asked of the clock before anything is drawn from it: a phone that slept ran no timer)
        model = com.eumeter.keys.Held.open() ?: own
        // (Android's fingerprint prompt covers the card, and its words cannot be changed once it is up: it comes at once only for
        //  a page the seal itself vouches for; else when the screen has been judged, with the app's name in it. [FillPlan.sealedPage])
        val page = who?.let { FillPlan.sealedPage(it.site) }
        FillOpen.about(if (page != null) FillPlan.promptWords(page, who.pkg, null, false, null) else null)
        if (who != null) behind.launch {
            val v = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { judge(who) }.getOrNull() }
            if (isFinishing || isDestroyed) return@launch
            if (v == null) { if (unlockedHere) own.lock(); changed(); return@launch }   // (what was opened for a screen that is not the one asked about)
            if (page == null) FillOpen.about(v.promptWords)
            // A LOGIN'S LINE HOLDS NO PASSWORD (2026-12-24, docs/EUSAFE.md §14.44): Android keeps the lines it was answered
            // with and shows them again, also after eusafe has locked. They used to carry the values, so a tap filled
            // from Android's copy while eusafe said "Locked". Now the tap comes here: with the vault open (asked of the
            // clock) the login goes in at once and nothing is drawn; locked, the unlock card comes first.
            val m = model
            if (v.offer.kind == FillPlan.Kind.LOGIN && !unlockedHere && m != null && m.isOpen) {
                val h = FillOffers.matching(v.asked, m.vault).firstOrNull { it.uid == v.offer.uid }
                if (h != null && FillPlan.tapFills(h.current.urls, v.asked.form.webDomain) && v.asked.form.let { it.usernames.isNotEmpty() || it.passwords.isNotEmpty() }) {
                    answer(FillOffers.filled(this@FillActivity, v.asked.form, h)); m.used(h.uid)
                    finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0); return@launch
                }
            }
            judged = v
        }

        // eusafe's theme choice (dark unless chosen otherwise), as in the app itself
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        setContent {
            // What was typed into "Save this login?" is held here, above the screens: the sheet locking (30 s away)
            // swaps the screen for the lock and back, and the typing used to be gone. Memory only, never saved state.
            val saveEdits = remember { mutableStateOf<List<String>?>(null) }
            // Suggesting a password (null = the list of logins). Opened by itself where the screen asks for a new
            // password and eusafe has nothing for it yet; otherwise from the list's "Suggest a password".
            var suggesting by remember { mutableStateOf<Boolean?>(null) }
            // What the open vault shows here: nothing yet (decided once it is open), eusafe's sheet, or a suggested login's card.
            var stage by remember { mutableStateOf<Stage?>(null) }
            val m = model ?: return@setContent
            // eusafe's own screen's vault locked meanwhile (its half minute away is over): the fill prompt's own takes over, locked.
            if (m !== own && !m.isOpen) androidx.compose.runtime.SideEffect { model = own }
            // one clipboard and one selection bar for the whole app (OwnToolbar.kt)
            EuLockTheme { com.eumeter.keys.OwnTextRoot({ m.copy(it, sensitive = true) }) {
                if (save != null) {
                    // the bars' icons follow eusafe's own dark or light from the first frame (eu-look EuBars)
                    com.eumeter.look.EuBars(this@FillActivity, com.eumeter.look.euDark())
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.safeDrawingPadding().fillMaxSize()) {
                            when (m.screen) {
                                LockModel.Screen.Locked -> LockedScreen(m)
                                LockModel.Screen.Open ->
                                    if (save.typed != null) FormSaveScreen(m, save, save.typed, onDone = ::finish)
                                    else SaveScreen(m, save, saveEdits, onDone = ::finish)
                                LockModel.Screen.Loading -> {}
                                else -> NotReady(m.screen == LockModel.Screen.Damaged, full = true)
                            }
                            Notice(m)
                        }
                    }
                    return@OwnTextRoot
                }
                val open = m.screen == LockModel.Screen.Open
                if (m.screen == LockModel.Screen.Locked) androidx.compose.runtime.SideEffect { unlockedHere = true }
                // (the prompt's own vault found locked, or locked while the sheet is up: a time in sight begins, so the unlock made here is not at once "away too long")
                if (m === own) androidx.compose.runtime.LaunchedEffect(m.screen == LockModel.Screen.Locked) { if (m.screen == LockModel.Screen.Locked) own.shown() }
                val j = judged
                // THE VAULT IS OPEN AND THE SCREEN JUDGED: what the tapped line does now, decided once.
                if (open && j != null && stage == null) androidx.compose.runtime.LaunchedEffect(m) {
                    val asked = j.asked; val form = asked.form; val offer = j.offer
                    val matching = FillOffers.matching(asked, m.vault)
                    val suggested = if (matching.isEmpty()) FillOffers.suggested(this@FillActivity, asked, m.vault) { m.byUse(it) } else emptyList()
                    val f = FillOffers.facts(form)
                    stage = when (offer.kind) {
                        FillPlan.Kind.SUGGESTED -> suggested.firstOrNull { it.login.uid == offer.uid }?.let { Stage.Suggested(it) } ?: Stage.Sheet
                        // (the tapped login, after the unlock its line asked for: the tap named it, the unlock was the yes)
                        FillPlan.Kind.LOGIN -> matching.firstOrNull { it.uid == offer.uid && !FillPlan.wantsSheet(f) && FillPlan.tapFills(it.current.urls, form.webDomain) }
                            ?.let { answer(FillOffers.filled(this@FillActivity, form, it)); m.used(it.uid); finish(); return@LaunchedEffect } ?: Stage.Sheet
                        FillPlan.Kind.UNLOCK -> when (FillPlan.after(unlockedHere, f, matching.size, suggested.size, exact = matching.size == 1 && FillOffers.exact(asked, matching.first()))) {
                            FillPlan.After.FILL_ONE -> { answer(FillOffers.filled(this@FillActivity, form, matching.first())); m.used(matching.first().uid); finish(); return@LaunchedEffect }
                            FillPlan.After.LIST -> { relist(m, asked); finish(); return@LaunchedEffect }
                            FillPlan.After.SHEET -> Stage.Sheet
                        }
                        else -> Stage.Sheet
                    }
                }
                // (open already, and not judged yet: nothing is drawn over the app for that moment)
                if (open && j == null && !unlockedHere) return@OwnTextRoot
                val st = stage
                Over(tall = open && st == Stage.Sheet, onDismiss = ::finish) {
                    when (m.screen) {
                        LockModel.Screen.Locked, LockModel.Screen.Loading -> UnlockCard(m, j?.where ?: page?.let { FillPlan.whereWords(it, who!!.pkg, null, false, false, null) }.orEmpty(),
                            j?.idLine ?: FillPlan.idLine(page, who!!.pkg, page == null), fingerMay = page != null || j != null, onOpenEusafe = { startActivity(Intent(this@FillActivity, MainActivity::class.java)); finish() }, onCancel = ::finish)
                        LockModel.Screen.Open -> if (j != null) { j.run { when (st) {
                            null -> {}
                            is Stage.Suggested -> SuggestedCard(m, asked.app!!, st.s,
                                onFill = { keep -> fill(m, st.s.login.current, users, passwords, if (keep) asked.app.cert?.let { AppSites.remember(st.s.login.current.urls, pkg, it) } else null) },
                                // (the list under the box is made again, without that login: Android would go on showing the old one)
                                onNot = { Apps.decline(this@FillActivity, pkg, st.s.login.uid); relist(m, asked); finish() }, onCancel = ::finish)
                            Stage.Sheet ->
                                if (passwords.isEmpty() && (cardBoxes.isNotEmpty() || identityBoxes.isNotEmpty()))
                                    FormPickScreen(m, domain, pkg, asked.app?.label, cardBoxes, identityBoxes, form.formPlace, form.formInside, named = form.named,
                                        nowhere = form.formNowhere || (form.unproven && form.claimed == null && form.formPlace == null), browser = form.browser,
                                        onFill = { e -> fillForm(m, e, if (e.kind == Forms.CARD) cardBoxes else identityBoxes, structure) }, onCancel = ::finish)
                                else {
                                    val into = fresh.ifEmpty { passwords }
                                    // (a password can be made and kept only for a place eusafe can name: a page, or an app with its signer)
                                    val canKeep = site != null || place != null
                                    val nothingHere = remember(m.vault) {
                                        FillOffers.matching(asked, m.vault).isEmpty() && (!unproven || Unproven.lists(m.vault.logins, form.claimed, form.named, asked.app).claims.isEmpty()) &&
                                            Made.held(m.vault, site, place).isEmpty()
                                    }
                                    if (canKeep && (suggesting ?: (fresh.isNotEmpty() && nothingHere)))
                                        SuggestScreen(m, site, place, where, rules, typedUser, canFill = into.isNotEmpty(),
                                            onFill = { fillMade(it, into) }, onBack = { suggesting = false }, onCancel = ::finish)
                                    else PickScreen(m, asked, where, site, place, inside, onFill = { e, urls -> fill(m, e, users, passwords, urls) },
                                        onFillMade = { fillMade(it, into) }, onSuggest = if (passwords.isNotEmpty() && canKeep) ({ suggesting = true }) else null,
                                        noMaking = passwords.isNotEmpty() && unproven,
                                        onCancel = ::finish)
                                }
                        } } }
                        else -> NotReady(m.screen == LockModel.Screen.Damaged, full = false)
                    }
                    Notice(m)
                }
            }
        } }
    }

    /** "That screen changed": said, and nothing of eusafe stays up. */
    private fun changed() {
        android.widget.Toast.makeText(this, "That screen changed. Tap the box again to fill.", android.widget.Toast.LENGTH_LONG).show()
        finish()
    }

    /** The screen that asks, read and held against the seal; null: it is not the one the line was made for. Off the drawing thread. */
    private fun judge(who: FillSeal.Who): Judged? {
        @Suppress("DEPRECATION")
        val structure = runCatching { intent.getParcelableExtra<android.app.assist.AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE) }.getOrNull()
        // THE SCREEN ANDROID HANDS OVER WITH THE TAP IS HELD AGAINST THE SEAL IN BOTH CASES (2026-12-24, §14.41): also
        // where the request is still kept here. Until this date only the case after the process had ended looked.
        val again = structure?.let { st -> runCatching { FormParser.parse(st) { Browsers.isBrowser(this, it) } }.getOrNull() }
        val kept = FillStash.get(intent.getIntExtra(EXTRA_FILL_TOKEN, -1))?.takeIf { who.isFor(it.form) && again != null && who.isFor(again) }
        val first = kept ?: again?.takeIf { !it.isEmpty && who.isFor(it) }?.let { Asked(it, emptyList(), null) } ?: return null
        val offer = (if (kept != null) kept.offers.getOrNull(intent.getIntExtra(EXTRA_OFFER, -1))
            else FillPlan.Offer(if (intent.getStringExtra(EXTRA_MODE) == MODE_FILL) FillPlan.Kind.SHEET else FillPlan.Kind.UNLOCK, "")) ?: return null
        // (the asking app as Android says it now, with the other installed apps of its name counted: the service leaves that out while eusafe is locked)
        val asked = Asked(first.form, first.inline, if (first.form.webDomain == null) runCatching { Apps.read(this, first.form.packageName) }.getOrNull() else null).also { it.offers = first.offers }
        return Judged(asked, offer, structure, again).takeIf { !it.formsGone }
    }

    /** Everything the sheets need to know of the screen that asks, from one reading of it. */
    private class Judged(val asked: Asked, val offer: FillPlan.Offer, val structure: android.app.assist.AssistStructure?, again: Form?) {
        val form = asked.form
        val users = form.usernames
        val passwords = form.passwords
        val domain = form.webDomain
        val pkg = form.packageName
        // The login boxes are in a frame of another site than the page around it: that page's host (asked about before any fill).
        val inside = FillPlan.around(form.inside)
        val unproven = form.unproven
        // Boxes that ask for a NEW password, and what the first says a password may be (FormParser): where a
        // password can be suggested. The username already typed on that screen, for "Save as a login".
        val fresh = form.fresh
        val rules = form.rules
        val typedUser = runCatching { structure?.let { st -> users.firstNotNullOfOrNull { FormParser.wordsOf(st, it) } } }.getOrNull().orEmpty()
        // The boxes of a card and of an identity on that screen (FormParser; none beside a password box).
        // LOOKED AT AGAIN at the pick (docs/EUSAFE.md §14.13): Android hands the screen's structure over with the tap; a box
        // that is no longer there, in view and what it said it was gets nothing. (Where Android hands over the earlier
        // look, this changes nothing.)
        private fun still(boxes: List<FormBox>, now: Form?) = when {
            now == null -> boxes
            // (the tap on the suggestion may have taken the focus away: then the boxes are looked at one by one)
            !now.focused -> boxes.filter { now.inView[it.id] == it.name }
            now.formPlace != form.formPlace -> emptyList()
            else -> (now.card + now.identity).let { there -> boxes.filter { b -> there.any { it.id == b.id && it.name == b.name } } }
        }
        val cardBoxes = still(form.card, again); val identityBoxes = still(form.identity, again)
        val formsGone = form.hasForms && cardBoxes.isEmpty() && identityBoxes.isEmpty() && passwords.isEmpty() && users.isEmpty()
        // (an app is named as an app, with its id: a name can be anything, a site's address too)
        val where = FillPlan.whereWords(domain, pkg, asked.app?.label, unproven, form.named, form.claimed, browser = form.browser)
        // THE PLACE AS EUSAFE-CORE TAKES IT (2026-12-24, §14.41): a page a believed browser shows, by its address and
        // never the browser's id; an app's own screen, by its id WITH its signer ([AppSites.place]); a page eusafe
        // cannot vouch for, by the page it claims and never the app ([Unproven]: each fill is asked about).
        // NOTHING IS MADE, HELD, KEPT OR UPDATED UNDER A CLAIMED PLACE (2026-12-24, §14.45; [Unproven.keepSite]): on a
        // page eusafe cannot vouch for there is no site here at all. It was the page the app CLAIMED: a hostile app
        // naming a real site had "Suggest a password" hold the password for that site, hand it to the app, and offer
        // "Update" on the real login.
        val site = Unproven.keepSite(unproven, domain)
        val place = if (domain == null && !unproven) AppSites.place(pkg, asked.app?.cert) else null
        val idLine = FillPlan.idLine(domain, pkg, unproven)
        val promptWords = FillPlan.promptWords(domain, pkg, asked.app?.label, unproven, form.claimed)
    }

    private sealed interface Stage {
        data object Sheet : Stage
        class Suggested(val s: AppSites.Suggestion) : Stage
    }

    /** The lines of the open vault, as Android's own list under the box the person is in, in place of the ones it has. */
    private fun relist(m: LockModel, asked: Asked) {
        val matching = FillOffers.matching(asked, m.vault)
        val suggested = if (matching.isEmpty()) FillOffers.suggested(this, asked, m.vault) { m.byUse(it) } else emptyList()
        val next = Asked(asked.form, asked.inline, asked.app)
        next.offers = FillPlan.offers(true, FillOffers.facts(asked.form), matching, suggested, asked.form.webDomain)
        FillOffers.response(this, next, FillStash.put(next), next.offers, m.vault)?.let(::answer)
    }

    /** What goes back to Android: one login's values, or the lines of the open vault. */
    private fun answer(result: android.os.Parcelable) { setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, result)) }

    /** THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14), as eusafe's own window shows it. */
    @Composable
    private fun androidx.compose.foundation.layout.BoxScope.Notice(m: LockModel) {
        // (on the small unlock card a wrong try is said at the field itself)
        if (m.screen == LockModel.Screen.Locked && m.hasTyped) return
        m.notice?.let { n ->
            com.eumeter.look.EuChip(text = n, onDismiss = { m.notice = null }, lines = 4, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }

    @Composable
    private fun NotReady(damaged: Boolean, full: Boolean) {
        val body: @Composable () -> Unit = {
            Hint(if (damaged) "eusafe needs your 24 words once on this phone before it can fill: what you kept is still here."
                else "eusafe isn't ready to fill on this phone yet: open it once and finish setting it up.")
            FilledTonalButton(onClick = { startActivity(Intent(this@FillActivity, MainActivity::class.java)); finish() }) { Label("Open eusafe") }
        }
        if (full) Page("eusafe", onBack = ::finish) { body() }
        else Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) { body() }
    }

    /** [urls]: the login's addresses from now on, so it is offered here by itself (the page's address added, or the app with its signer: [AppSites.remember]); null: as they are. */
    private fun fill(m: LockModel, e: EntryVersion, users: List<AutofillId>, passwords: List<AutofillId>, urls: List<String>?) {
        val shown = FillOffers.row(this, e.title.ifBlank { "eusafe" }, "")
        val b = Dataset.Builder()
        @Suppress("DEPRECATION") users.forEach { b.setValue(it, AutofillValue.forText(e.user), shown) }
        @Suppress("DEPRECATION") passwords.forEach { b.setValue(it, AutofillValue.forText(e.password), shown) }
        answer(b.build())
        m.used(e.uid)
        // (the address is added to the entry that was offered, where it was offered: never to one that came to stand in its place)
        val at = m.vault.entry(e.uid)?.takeIf { h -> h.versions.any { it.line == e.line } }
        if (urls != null && urls != e.urls && at != null) m.save(e.uid, EntryDraft.of(e).copy(urls = urls), at.place) { finish() }
        else finish()
    }

    /**
     * The picked identity or card into its boxes on that screen: each box
     * gets the shape of the value it takes (eusafe-core [Forms.values]; a
     * list box the option that says it), and a box nothing fits gets nothing.
     * Android puts a value only into the boxes named here, which are the ones
     * [FormParser] found: in view, in the page or frame the person is in.
     */
    private fun fillForm(m: LockModel, e: EntryVersion, boxes: List<FormBox>, structure: android.app.assist.AssistStructure?) {
        val values = Forms.values(e, boxes.map { it.name })
        val shown = FillOffers.row(this, e.title.ifBlank { "eusafe" }, "")
        val b = Dataset.Builder()
        var any = false
        for (box in boxes) {
            val v = values[box.name] ?: continue
            val value = if (box.list) {
                val options = structure?.let { FormParser.optionsOf(it, box.id) }.orEmpty()
                FormRules.option(v, options)?.let { AutofillValue.forList(it) }
            } else FormRules.text(v, box.max.takeIf { it > 0 }, box.lines)?.let { AutofillValue.forText(it) }
            if (value != null) { @Suppress("DEPRECATION") b.setValue(box.id, value, shown); any = true }
        }
        if (any) answer(b.build())
        m.used(e.uid)
        finish()
    }

    /** A password eusafe made (and already holds) into the new-password boxes; the username is left as the person has it. */
    private fun fillMade(password: String, into: List<AutofillId>) {
        if (into.isEmpty()) { finish(); return }
        val shown = FillOffers.row(this, "eusafe", "")
        val b = Dataset.Builder()
        @Suppress("DEPRECATION") into.forEach { b.setValue(it, AutofillValue.forText(password), shown) }
        answer(b.build())
        finish()
    }

    // In sight and out of sight, by the rule of eusafe's own screen ([FillOpen]): half a minute after this prompt or
    // sheet has gone, what it opened is locked, by the model's own timer.
    // ONLY AN UNLOCK MADE HERE ENDS AN ABSENCE (2026-12-24, docs/EUSAFE.md §14.44). This prompt coming up used to count as
    // "in sight" whatever it found, and the app that is being filled can bring it up as often as it likes (it holds
    // the lines' intents): each time the half minute began again and the place's logins were handed over anew, for
    // as long as the app kept asking. Now a vault that is open when the prompt comes keeps the clock of the absence
    // it is in; the half minute is counted from the unlock, or from the last time eusafe's own sheet was left.
    override fun onStart() {
        super.onStart()
        if (::own.isInitialized && FillSight.endsAbsence(openAlready = own.stillOpen())) own.shown()
    }

    // A PROMPT NOBODY CAN DRAW OVER (2026-12-24, docs/EUSAFE.md §14.41): a tap that came through another app's window, or
    // while one lies anywhere over this prompt, is not taken ([com.eumeter.keys.Obscured]). The questions asked here
    // ("Fill it here?") are drawn in this window for the same reason: a dialog is a window of its own that this
    // never sees. Until this date one view looked, at the tapped point only, and the dialogs not at all.
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean =
        if (com.eumeter.keys.Obscured.drop(this, ev, prompt = true)) true else super.dispatchTouchEvent(ev)
    override fun onStop() { if (::own.isInitialized) own.hidden(); super.onStop() }   // (said again while already away, it starts nothing over: [LockModel.hidden])
    override fun onDestroy() { behind.cancel(); FillOpen.detach(this); super.onDestroy() }

    companion object {
        const val EXTRA_MODE = "eulock.mode"
        const val MODE_FILL = "fill"
        const val MODE_UNLOCK = "unlock"
        const val MODE_LOGIN = "login"
        const val MODE_SUGGESTED = "suggested"
        const val MODE_SAVE = "save"
        const val EXTRA_SAVE_TOKEN = "eulock.save"
        const val EXTRA_FILL_TOKEN = "eulock.fill"
        const val EXTRA_OFFER = "eulock.offer"
    }
}

/** eusafe over the app the person is in: a shade over that app's screen, and at its foot the card or (tall) the sheet. A tap on the shade puts it away. */
@Composable
private fun Over(tall: Boolean, onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().then(if (tall) Modifier.fillMaxHeight(0.8f) else Modifier).pointerInput(Unit) { detectTapGestures { } },
            shape = EuShapes.SheetTop, color = MaterialTheme.colorScheme.background,
        ) { Box(content = content) }
    }
}

/**
 * The unlock, small: eusafe's mark, what it is for, and the way in this phone has. The fingerprint prompt (Android's
 * own) comes at once where one is set; the PIN or passphrase is typed here. A phone whose only way in is the 24
 * words is sent to eusafe itself: twenty-four words are not typed over another app.
 */
@Composable
private fun UnlockCard(model: LockModel, where: String, id: String?, fingerMay: Boolean, onOpenEusafe: () -> Unit, onCancel: () -> Unit) {
    // THE CARD DOES NOT WAIT FOR THE RECORD (2026-12-27, docs/EUSAFE.md §14.58): until it has been read the card stands as it stood the last
    // time ([CardHint]), its box takes what is typed, and an Enter given then is the first try once the record is there ([EarlyEnter]).
    val context = androidx.compose.ui.platform.LocalContext.current
    val hint = remember { CardHint.read(context) }
    val ready = model.screen == LockModel.Screen.Locked
    val finger = if (ready) model.hasFinger else hint.finger
    val typed = if (ready) model.hasTyped && !model.pinDead else hint.typed
    val digits = if (ready) model.typedIsDigits else hint.digits
    var secret by remember { mutableStateOf("") }
    var waits by remember { mutableStateOf(false) }
    LaunchedEffect(ready, finger, typed, digits) { if (ready) CardHint(finger, typed, digits).keep(context, hint) }
    LaunchedEffect(ready && finger && fingerMay, model.timesShown) { if (ready && finger && fingerMay) model.askQuick() }
    val go = {
        when (EarlyEnter.pressed(secret.isEmpty(), ready, model.busy)) {
            EarlyEnter.Do.WAIT -> waits = true
            EarlyEnter.Do.TRY -> { val s = secret.toCharArray(); secret = ""; model.notice = null; model.unlockTyped(s) }
            else -> {}
        }
    }
    LaunchedEffect(ready) { if (ready) { val was = waits; waits = false; when (EarlyEnter.settled(was, typed)) { EarlyEnter.Do.TRY -> go(); EarlyEnter.Do.FORGET -> secret = ""; else -> {} } } }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EusafeMark(32.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Unlock eusafe", style = MaterialTheme.typography.titleMedium)
                if (where.isNotBlank()) Text("to fill $where", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onCancel) { Label("Cancel") }
        }
        // THE APP'S ID ON A LINE OF ITS OWN, never cut ([FillPlan.idLine]): whatever the app called itself above, this is what Android says it is.
        if (id != null) IdLine(id)
        if (typed) {
            SecretField(secret, { secret = it; if (model.notice != null) model.notice = null }, model.typedLabel, digits = digits, focus = !finger, again = model.busy, onGo = go)
            model.notice?.let { androidx.compose.foundation.text.selection.SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) } }
        }
        if (finger || typed) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (finger) FilledTonalButton(onClick = { model.askQuick() }, enabled = ready && fingerMay && !model.busy, modifier = Modifier.weight(1f)) { IconLabel(Icons.Outlined.Fingerprint, "Fingerprint") }
            if (typed) FilledTonalButton(onClick = go, enabled = secret.isNotEmpty() && !model.busy, modifier = Modifier.weight(1f)) { Label(if (model.busy || waits) "Opening…" else "Unlock") }
        } else {
            Hint("On this phone eusafe opens with your 24 words. Unlock it in eusafe itself and come back within half a minute: your logins are then offered here.")
            FilledTonalButton(onClick = onOpenEusafe, modifier = Modifier.fillMaxWidth()) { Label("Open eusafe") }
        }
    }
}

/**
 * A login SUGGESTED for an app ([AppSites]): before anything goes in, the app is named as Android knows it (its
 * name as a name, its id, what put it on, by id), with why eusafe thinks the login is its, in plain words. Only
 * what Android itself checked is said without a warning. Under a warning THE SAFE ANSWER HAS THE WEIGHT
 * (docs/FAMILY_UI.md §10; until 2026-12-24 the one filled button there was "Fill this once"): "Not for this app" is
 * the button, the fills are plain text. "Fill and remember" adds the app, by its id AND its signing certificate, to
 * the login; "Not for this app" stops the suggestion here.
 */
@Composable
private fun SuggestedCard(model: LockModel, app: AppSites.App, s: AppSites.Suggestion, onFill: (remember: Boolean) -> Unit, onNot: () -> Unit, onCancel: () -> Unit) {
    val e = s.login.current
    val strong = AppSites.strong(s.why)
    // (a login shared with other people is not changed from here; an app whose signer Android does not tell is asked about each time)
    // (and never for a login that carries only the app's bare id: [AppSites.mayRemember])
    val canRemember = app.cert != null && s.login.share == null && !model.readOnly && AppSites.mayRemember(s.why)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Fill this login into the app?", style = MaterialTheme.typography.titleMedium)
        androidx.compose.foundation.text.selection.SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val saved = e.urls.mapNotNull { u -> if (u.trim().startsWith(Matching.APP_SCHEME, true)) null else com.eumeter.keys.core.Import.hostOf(u)?.let { com.eumeter.keys.core.Shown.hostShown(it, 40) } }.distinct()
                Text("The login: ${FillPlan.name(s.login)}" + (if (e.user.isNotBlank()) ", ${e.user}" else "") + (if (saved.isNotEmpty()) ", saved for ${saved.joinToString()}" else "") + ".", style = MaterialTheme.typography.bodyMedium)
                Text(AppSites.appWords(app), style = MaterialTheme.typography.bodyMedium)
                Text("App id: ${app.pkg}", style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                // (where it came from, a line of its own in heavier type: the one thing here the app cannot choose for itself)
                Text(AppSites.installerWords(app), style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    color = if (AppSites.fromAStore(app)) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
            }
        }
        if (strong) Hint(AppSites.words(s.why, s.site)) else Warning(AppSites.words(s.why, s.site))
        if (strong) {
            if (canRemember) FilledTonalButton(onClick = { onFill(true) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Fill and remember this app") }
            FilledTonalButton(onClick = { onFill(false) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label(if (canRemember) "Fill this once" else "Fill") }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onNot) { Label("Not for this app") }
                TextButton(onClick = onCancel) { Label("Cancel") }
            }
        } else {
            FilledTonalButton(onClick = onNot, modifier = Modifier.fillMaxWidth()) { Label("Not for this app") }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { onFill(false) }, enabled = !model.busy) { Label("Fill this once") }
                if (canRemember) TextButton(onClick = { onFill(true) }, enabled = !model.busy) { Label("Fill and remember this app") }
            }
            TextButton(onClick = onCancel) { Label("Cancel") }
        }
    }
}

/**
 * A QUESTION ASKED BEFORE A FILL, DRAWN IN THE SHEET ITSELF (2026-12-24, docs/EUSAFE.md §14.41): never a dialog, which is
 * a window of its own that the prompt's guard against other apps' windows does not see. The safe answer is the
 * button; the fill is plain text (docs/FAMILY_UI.md §10). [tick]: something to remember with the fill, said in words.
 */
private class Ask(val title: String, val text: String, val risky: String, val tick: String? = null, val ticked: Boolean = false, val go: (ticked: Boolean) -> Unit)

/** The asking app's id, apart from every sentence and never cut: [FillPlan.idLine]. */
@Composable
private fun IdLine(id: String) = androidx.compose.foundation.text.selection.SelectionContainer {
    Text(id, style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun AskPane(a: Ask, onNo: () -> Unit) {
    var ticked by remember(a) { mutableStateOf(a.ticked) }
    Page(a.title, onBack = onNo) {
        Warning(a.text)
        if (a.tick != null) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(ticked, { ticked = it }); Text(a.tick) }
        FilledTonalButton(onClick = onNo, modifier = Modifier.fillMaxWidth()) { Label("Don't fill") }
        TextButton(onClick = { a.go(ticked) }) { Label(a.risky) }
    }
}

/**
 * eusafe's sheet for a login. [site] and [place]: the place as eusafe-core takes it (a page's address; an app's id
 * with its signer); [where]: its words. On a page eusafe cannot vouch for ([Form.unproven], [Unproven]) nothing is
 * the place's own by the app's id, the page is named as the app's claim, and every login but one that remembers
 * this very app for that very site is asked about before it goes in, with nothing remembered for a browser.
 */
@Composable
private fun PickScreen(model: LockModel, asked: Asked, where: String, site: String?, place: String?, inside: String?, onFill: (EntryVersion, List<String>?) -> Unit,
                       onFillMade: (String) -> Unit, onSuggest: (() -> Unit)?, noMaking: Boolean = false, onCancel: () -> Unit) {
    val form = asked.form; val app = asked.app
    val unproven = form.unproven
    val says = FillPlan.says(form.claimed)
    val idLine = FillPlan.idLine(form.webDomain, form.packageName, unproven)
    val plain = !unproven && FillPlan.plain(form.webDomain)
    val numbers = !unproven && FillPlan.numbers(form.webDomain)
    val lists = remember(model.vault) { if (unproven) Unproven.lists(model.vault.logins, form.claimed, form.named, app) else null }
    val matching = remember(model.vault) { lists?.own ?: FillOffers.matching(asked, model.vault) }
    val claims = lists?.claims.orEmpty()
    val others = remember(model.vault) { lists?.others ?: model.vault.logins.filter { h -> matching.none { it.uid == h.uid } } }
    // What eusafe made here and holds, not yet a login: never lost, filled again from here.
    val held = remember(model.vault) { if (site == null && place == null) emptyList() else Made.held(model.vault, site, place) }
    var query by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf<Ask?>(null) }
    // (a frame with no address says it belongs to nobody: only the page around it is named)
    val frame = if (inside == null) "" else if (says != null) " The boxes are in a part of the page that says it belongs to $says; the page around it is $inside." else " The page around these boxes is $inside."
    // A FRAME OF ANOTHER SITE (docs/EUSAFE.md §14.12): the boxes are a part of the page that belongs to [where], and the
    // page around it is [inside]'s. Nothing goes into it before the person has been told and said yes.
    val framed = { go: () -> Unit ->
        Ask("Fill into this part of the page?", "The boxes belong to $where, shown inside a page of $inside. A page can show another site's sign-in inside itself, and it can also dress up its own. " +
            "If you did not expect $where here, stop.", "Fill anyway") { go() }
    }
    val guarded = { go: () -> Unit -> if (inside != null) ask = framed(go) else go() }
    fun savedFor(e: EntryVersion) = e.urls.mapNotNull { u -> if (u.trim().startsWith(Matching.APP_SCHEME, true)) null else com.eumeter.keys.core.Import.hostOf(u)?.let { com.eumeter.keys.core.Shown.hostShown(it, 40) } }.distinct().joinToString().ifBlank { "no site" }
    // A PAGE THAT IS NOT SECURE, OR AT A NUMBER ADDRESS (2026-12-24, §14.45): the place's own login is asked about too,
    // but for one whose own saved line says http for exactly this host ([FillPlan.tapFills]).
    val own = { h: EntryHistory ->
        if (FillPlan.tapFills(h.current.urls, form.webDomain)) guarded { onFill(h.current, null) }
        else ask = Ask(if (numbers) "Fill it at this address?" else "Fill it on a page that is not secure?",
            (if (numbers) "This page is at a number address or this device's own name ($where). Android does not tell eusafe which port a page is on, and at such an address each port can be another program's page: on this phone, any app can serve one. "
            else "This page came over http, not https ($where): what is filled can be read and changed on its way, and the page need not be the site's own. ") +
                "\"${h.current.title}\" is saved for ${savedFor(h.current)}. If you did not open this page yourself, stop.", "Fill anyway") { guarded { onFill(h.current, null) } }
    }
    // ANOTHER LOGIN THAN THE PLACE'S OWN: asked about, with what it is saved for beside where it would go.
    val elsewhere = { h: EntryHistory ->
        val e = h.current
        val can = h.share == null && !model.readOnly
        if (!unproven) {
            val urls = when {
                !can -> null
                site != null -> Matching.here(site, null)?.let { here -> if (e.urls.any { it.equals(here, ignoreCase = true) }) null else e.urls + here }
                // (a login that carries this app's bare id is not rewritten with whoever signs the app now: [AppSites.mayRemember])
                AppSites.bare(h, form.packageName) -> null
                else -> app?.cert?.let { AppSites.remember(e.urls, form.packageName, it) }
            }
            Ask("Fill it here?", "\"${e.title}\" is saved for ${savedFor(e)}, not for $where. If you didn't expect to sign in to $where, stop: a look-alike page is how passwords get stolen.",
                "Fill anyway", tick = if (urls != null) "Offer it for $where from now on" else null, ticked = false) { t -> onFill(e, if (t) urls else null) }
        } else {
            // (remembered only in an app, never a browser, and only for a login that already carries the claimed page's address)
            // (the line is for this very page in this very app, [AppSites.pageLink]: never the app's own line, never a browser)
            val urls = if (can && !form.named && !form.browser && app?.cert != null && claims.any { it.uid == h.uid }) AppSites.rememberPage(e.urls, form.packageName, app.cert, form.claimed.orEmpty()) else null
            Ask("Fill it here?", "\"${e.title}\" is saved for ${savedFor(e)}. This is $where. eusafe cannot check which page this really is: only the " +
                (if (form.named || form.browser) "browser" else "app") + " says so.$frame If you didn't expect to sign in here, stop: a look-alike page is how passwords get stolen.",
                "Fill anyway", tick = if (urls != null) "Don't ask again for this login in this app" else null, ticked = false) { t -> onFill(e, if (t) urls else null) }
        }
    }
    ask?.let { a -> AskPane(a, onNo = { ask = null }); return }
    Page(if (unproven) "Fill with eusafe" else FillPlan.title(where, form.webDomain, unproven), onBack = onCancel) {
        if (idLine != null) IdLine(idLine)
        // (what this sheet does not offer because two collections claim it: said here, where it would be missed)
        com.eumeter.keys.ui.HiddenAsk(model)
        if (numbers) Warning("This page is at a number address or this device's own name. eusafe is not told which port it is on, so it asks before every fill here.")
        else if (plain) Warning("This page is not secure (http): what is filled here can be read on its way. eusafe asks before it fills a login that was not saved for this http address.")
        if (inside != null && !unproven) Warning("These boxes are in a part of the page that belongs to $where. The page around it is $inside.")
        if (unproven) Warning((if (form.named) "eusafe does not know this browser by its signature, so it cannot be sure which page asks. "
            else if (form.browser) "These boxes are in $where: a frame that a page wrote itself, or the browser's own screen. eusafe cannot tell which site they belong to. "
            else "This is ${where.substringBefore(", which says")}: the app shows a page of its own choosing, and eusafe cannot check which. ") +
            (if (says != null) "It says the page is $says. " else "It names no page. ") + "Nothing goes in without your yes" + (if (form.named || form.browser) ", and nothing is remembered for this browser." else "."))
        if (matching.isEmpty() && claims.isEmpty()) Hint(if (unproven) (if (says != null) "No login saved for $says." else "Pick the login yourself below.") else "No login saved for $where yet.")
        matching.forEach { h -> LoginRow(h, model.vault, if (unproven) null else FillPlan.lineNote(h.current.urls, form.webDomain).takeIf { it.isNotBlank() }) { if (unproven) guarded { onFill(h.current, null) } else own(h) } }
        if (claims.isNotEmpty()) Hint("Saved for $says, the page it names:")
        claims.forEach { h -> LoginRow(h, model.vault) { ask = elsewhere(h) } }
        held.forEach { h ->
            // (made for another host of this site: said, and asked about; on plain http or at a number address, asked about as any login is)
            val madeHere = site == null || (Matching.exact(h.current, site) && !plain && !numbers)
            val madeFor = Made.madeFor(h).ifBlank { where }
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, EuShapes.Card)
                .clickable {
                    if (!madeHere) ask = Ask("Fill it here?", "This password was made for $madeFor. This is $where." + (if (plain) " The page is not secure (http)." else "") + " If you didn't expect this page, stop.", "Fill anyway") { guarded { onFillMade(h.current.password) } }
                    else guarded { onFillMade(h.current.password) }
                }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(if (madeHere) "Fill the password made here" else "Fill the password made for $madeFor", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("Made ${madeWhen(h.current.at)} · kept in eusafe, not yet a login", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onSuggest != null) TextButton(onClick = onSuggest) { Label("Suggest a password") }
        // (2026-12-24, §14.45: on a page eusafe cannot vouch for nothing is made or kept, and it is said, never a button that is silently missing)
        if (noMaking) Hint("eusafe makes no password here: it cannot tell whose page this is, and a password it made would be kept for a place it cannot name. Make one in eusafe itself (Generate), or on the site in a browser eusafe knows.")
        com.eumeter.look.EuSearchField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Another login")
        val q = query.trim().lowercase()
        // The most recently used first, never by name; looked for wherever home's search looks.
        if (q.isNotEmpty()) {
            val hits = model.byUse(others.filter { it.matches(q) })
            if (hits.isEmpty()) Hint("No login matches \"$query\".")
            hits.forEach { h -> LoginRow(h, model.vault) { ask = elsewhere(h) } }
        } else if (matching.isEmpty() && claims.isEmpty()) Hint("Type a name above to pick one of your other logins, or go back and sign in by hand: Android then offers to save it in eusafe.")
        TextButton(onClick = onCancel) { Label("Cancel") }
    }
}

/**
 * A suggested password for the screen that asked (docs/EUSAFE.md, "Suggested
 * passwords"): made here by the rules the desktop uses (eusafe-core), shaped
 * first by what the box says it takes and by what the person last set for
 * this site, adjusted with the controls on it. Fill (or Copy) HOLDS it in the
 * vault at once, and the question "Save it as a login?" comes right then,
 * before this sheet goes back to the app with the password.
 */
@Composable
private fun SuggestScreen(model: LockModel, domain: String?, pkg: String?, where: String, rules: SiteRules, typedUser: String, canFill: Boolean,
                          onFill: (String) -> Unit, onBack: () -> Unit, onCancel: () -> Unit) {
    // ([domain], [pkg]: the place as eusafe-core takes it: a page a believed browser shows, or an app with its signer. NEVER a page an app only
    // claims: this screen is not reached there, [Unproven.keepSite].)
    val limits = remember(rules) { Limits.of(rules) }
    // remember, never rememberSaveable: nothing of a password may reach saved state.
    var choice by remember { mutableStateOf(SiteMemory.choice(model.vault, domain, pkg) ?: Choice()) }
    var adjusted by remember { mutableStateOf(false) }
    var seed by remember { mutableStateOf(0) }
    val recipe = remember(choice, limits) { Suggest.recipe(choice, limits) }
    val password = remember(recipe, seed) { Suggest.make(recipe) }
    // Once held: the password that is now in the vault, and whether it goes back to the app's boxes.
    var kept by remember { mutableStateOf<String?>(null) }
    var fillIt by remember { mutableStateOf(true) }
    var user by remember { mutableStateOf(typedUser) }
    val before = remember(model.vault, kept) { if (kept == null) Made.held(model.vault, domain, pkg).firstOrNull() else null }

    val hold = { fill: Boolean ->
        val pw = password
        val set = recipe.choice
        val keepChoice = adjusted
        model.change(then = { fillIt = fill; kept = pw; if (!fill) model.copy(pw, sensitive = true, what = "Password copied") }) { s ->
            checkNotNull(Made.hold(s, domain, pkg, pw)) { "there is no site or app to keep it for" }
            if (keepChoice) SiteMemory.remember(s, domain, pkg, set)
        }
    }
    val done = { kept?.let { if (fillIt) onFill(it) else onCancel() } ?: onCancel() }

    val k = kept
    if (k == null) Page("A password for $where", onBack = onBack) {
        SuggestControls(recipe, password, onChoice = { choice = it; adjusted = true }, onAnother = { seed++ }, onCopy = { hold(false) })
        if (before != null) Hint("Using this one replaces the password made ${madeWhen(before.current.at)}. That one stays in its history.")
        if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to keep a password here.")
        if (canFill) FilledTonalButton(onClick = { hold(true) }, enabled = !model.busy && !model.readOnly, modifier = Modifier.fillMaxWidth()) { Label("Fill") }
        TextButton(onClick = onCancel) { Label("Cancel") }
    } else Page("Kept in eusafe", onBack = done) {
        // (a login shared with other people is never the one updated from here: the password would reach them. In eusafe, knowingly.)
        // ONLY A LOGIN OF EXACTLY THIS HOST, OR OF THIS VERY APP (2026-12-24, §14.45; [Made.mayUpdate], the one rule): it
        // was every login of the "site", so a page at evil.example.com had "Update" for example.com's login, with a
        // password that page had just been handed.
        val logins = remember(model.vault) { Matching.split(model.vault, domain, pkg).first.filter { Made.mayUpdate(it, domain, pkg) } }
        val held = Made.held(model.vault, domain, pkg).firstOrNull { it.current.password == k }
        Hint("The password made for $where is kept in eusafe from now on. It is not yet a login. Save it as a login?")
        OutlinedTextField(user, { user = it }, label = { Label("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        // a login already saved here: its password may be what is being changed (its old one stays in its history)
        val into = if (user.isNotBlank()) logins.firstOrNull { it.current.user == user.trim() } else logins.singleOrNull()
        val keep = { target: String? ->
            if (held != null) model.change(then = done) { s -> Made.keep(s, held.uid, domain, pkg, user.trim(), target, exact = true) }
        }
        if (into != null) FilledTonalButton(onClick = { keep(into.uid) }, enabled = !model.busy && held != null, modifier = Modifier.fillMaxWidth()) {
            Label("Update \"${into.current.title.ifBlank { "(untitled)" }}\"")
        }
        FilledTonalButton(onClick = { keep(null) }, enabled = !model.busy && held != null, modifier = Modifier.fillMaxWidth()) {
            Label(if (into != null) "Save as a new login" else "Save as a login")
        }
        TextButton(onClick = done) { Label("Not now") }
    }
}

@Composable
private fun LoginRow(h: EntryHistory, vault: com.eumeter.keys.core.VaultState, note: String? = null, onClick: () -> Unit) {
    // an entry of a shared collection says so, and with whom
    val shared = if (h.share != null) "shared" + vault.sharedWithWords(h).let { if (it.isNotEmpty()) " with $it" else "" } else null
    val line = listOfNotNull(h.current.user.takeIf { it.isNotBlank() }, shared, note).joinToString(" · ")
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, EuShapes.Card)
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(h.current.title.ifBlank { "(untitled)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The words for what a set of boxes asks for: "name, address, phone and email". */
private fun words(names: Collection<String>): String {
    val w = LinkedHashSet<String>()
    for (n in names) w += when {
        n.startsWith("cc-") -> when (n) { "cc-number" -> "number"; "cc-csc" -> "security code"; "cc-name", "cc-given-name", "cc-family-name" -> "name on the card"; "cc-type" -> "kind of card"; else -> "expiry" }
        n in setOf("name", "given-name", "additional-name", "family-name") -> "name"
        n == "organization" -> "company"
        n.startsWith("tel") -> "phone"
        n == "email" -> "email"
        n.startsWith("bday") -> "birthday"
        else -> "address"
    }
    val l = w.toList()
    return if (l.size <= 1) l.joinToString() else l.dropLast(1).joinToString(", ") + " and " + l.last()
}

/** One card or identity in a list: its title, one telling line (a card: its kind and last four figures; an identity: its city) and, where it is shared, with whom. */
@Composable
private fun FormRow(h: EntryHistory, vault: com.eumeter.keys.core.VaultState, onClick: () -> Unit) {
    val shared = if (h.share != null) "shared" + vault.sharedWithWords(h).let { if (it.isNotEmpty()) " with $it" else "" } else null
    val line = listOfNotNull(Forms.line(h.current).takeIf { it.isNotBlank() }, shared).joinToString(" · ")
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, EuShapes.Card)
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(h.current.title.ifBlank { "(untitled)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Pick a card or an identity for the screen that asked. WHAT WOULD BE FILLED
 * is said before the pick, and WHERE: the page or frame the boxes are of, as
 * the app says it ([place]; a claim where eusafe does not know the browser,
 * or the app is none), and the page around it where that is another site
 * ([inside]), which is asked about before anything goes in (docs/EUSAFE.md §14.13).
 */
@Composable
private fun FormPickScreen(model: LockModel, domain: String?, pkg: String, label: String?, cards: List<FormBox>, identities: List<FormBox>, place: String?, inside: String?,
                           named: Boolean, nowhere: Boolean, browser: Boolean, onFill: (EntryVersion) -> Unit, onCancel: () -> Unit) {
    // ([named]: a browser eusafe knows only by its name; [nowhere]: the boxes are in a page that has no address, or the app names none; [browser]: a believed browser's own part)
    val claimed = FillPlan.says(place)
    val idLine = FillPlan.idLine(domain, pkg, domain == null)
    val plain = domain != null && FillPlan.plain(place ?: domain)
    // a page is named as the place only from a browser eusafe believes; otherwise the app is, and the page is its claim
    val where = if (domain != null && claimed != null) claimed else FillPlan.place(null, pkg)
    var framed by remember { mutableStateOf<EntryVersion?>(null) }
    // (asked in the sheet itself, never in a dialog: [AskPane])
    framed?.let { e ->
        AskPane(Ask("Fill into this part of the page?", "The boxes belong to ${claimed ?: where}, shown inside a page of $inside. Shops often take payment this way, through a payment firm's own form; a page can also dress up its own. " +
            "If you did not expect ${claimed ?: where} here, stop.", "Fill") { framed = null; onFill(e) }, onNo = { framed = null })
        return
    }
    Page(FillPlan.title(where, domain, domain == null), onBack = onCancel) {
        com.eumeter.keys.ui.HiddenAsk(model)
        if (inside != null) Warning("These boxes are in a part of the page that ${if (domain != null) "belongs to" else "says it belongs to"} ${claimed ?: where}. The page around it is $inside.")
        if (idLine != null) IdLine(idLine)
        // WHOSE PAGE IT IS, SAID AS FOR LOGINS (2026-12-24, §14.45): an identity's boxes in a page with no address were
        // named by the app's id alone, as if the app's own screen asked.
        FormPlaceWords.of(domain != null, claimed, named, nowhere, browser, FillPlan.appName(label).orEmpty())?.let { (warn, text) -> if (warn) Warning(text) else Hint(text) }
        if (plain) Warning("This page is not secure (http): what is filled here can be read on its way.")
        for ((kind, boxes, none) in listOf(Triple(Forms.CARD, cards, "No payment card in eusafe yet."), Triple(Forms.IDENTITY, identities, "No identity in eusafe yet."))) {
            if (boxes.isEmpty()) continue
            val list = remember(model.vault, kind) { model.byUse(Forms.offered(model.vault, kind)) }
            Section(if (kind == Forms.CARD) "Payment cards" else "Identities")
            Text("Fills the ${words(boxes.map { it.name })}.", style = MaterialTheme.typography.bodyMedium)
            if (list.isEmpty()) Hint("$none Add one in eusafe, or fill the form by hand: Android then offers to save it here.")
            list.forEach { h -> FormRow(h, model.vault) { if (inside != null) framed = h.current else onFill(h.current) } }
        }
        Hint("Only the boxes in view on that screen are filled. If you didn't expect $where to ask for this, stop.")
        TextButton(onClick = onCancel) { Label("Cancel") }
    }
}

/**
 * Android's "Save to eusafe?" for a card or an address typed into a form:
 * what would be kept, said in words; a card's security code only if the box
 * here is ticked (it starts unticked). Update where eusafe holds that card,
 * or that person, with something different: each change is shown, from what to
 * what. An entry SHARED with other people is said as that, and the first
 * answer keeps what was typed the person's own (docs/EUSAFE.md §14.13).
 */
@Composable
private fun FormSaveScreen(model: LockModel, p: SaveStash.Pending, t: SaveStash.Typed, onDone: () -> Unit) {
    val where = FillPlan.place(p.webDomain, p.packageName)
    val card = t.kind == Forms.CARD
    val code = t.values["cc-csc"].orEmpty()
    var keepCode by remember { mutableStateOf(false) }
    val plain = remember(t) { t.values - "cc-csc" }
    val check = remember(model.vault) { Forms.check(model.vault, t.kind, plain) }
    val update = check as? Forms.Check.Update
    val shared = check as? Forms.Check.Shared
    val read = remember(t) { Forms.read(t.kind, plain).orEmpty() }
    val send = { into: String?, intoShared: String?, fresh: Boolean ->
        val withCode = card && keepCode && code.isNotEmpty()
        model.change(then = onDone) { s ->
            // (an entry that went, or was shared, since this sheet was drawn takes nothing: said, never passed over)
            if (Forms.save(s, t.kind, if (withCode) t.values else plain, into, fresh, withCode, intoShared) == Forms.Saved.NOTHING) error("that entry changed meanwhile")
        }
    }
    Page(when {
        update != null && card -> "Update the card?"
        update != null -> "Update the address?"
        card -> "Save this card?"
        else -> "Save this address?"
    }, onBack = onDone) {
        com.eumeter.keys.ui.HiddenAsk(model)
        when (check) {
            is Forms.Check.Known -> Hint("eusafe already holds this: \"${check.entry.current.title.ifBlank { "(untitled)" }}\".")
            Forms.Check.Nothing -> Hint("There is too little here to keep.")
            else -> {
                Hint(if (update != null) "\"${update.entry.current.title.ifBlank { "(untitled)" }}\" would change as below. What it held stays in its history."
                    else "Typed into $where.")
                if (shared != null) {
                    val whom = model.vault.sharedWithWords(shared.entry)
                    Warning("\"${shared.entry.current.title.ifBlank { "(untitled)" }}\" in eusafe is ${if (card) "this card" else "this person"}, and it is shared" + (if (whom.isNotEmpty()) " with $whom" else "") +
                        ". Saved as your own, what you typed stays yours. Updating the shared one gives it to " + whom.ifEmpty { "everyone it is shared with" } + ".")
                }
                // what the person typed, theirs to read and copy (the sheet is kept out of screenshots)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Column {
                        if (card) Text(Forms.cardLine(plain["cc-number"].orEmpty()), style = MaterialTheme.typography.titleMedium)
                        val changes = update?.changes ?: shared?.changes
                        val held = (update?.entry ?: shared?.entry)?.current
                        if (changes != null && held != null) for (n in changes) {
                            val was = held.field(n)
                            Text("$n: " + (if (was.isNotBlank()) "$was → " else "") + FillPlan.typed(read[n]), style = MaterialTheme.typography.bodyMedium)
                        } else for ((name, value) in plain) if (name != "cc-number") Text(FillPlan.typed(value), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Hint("Kept: ${words(plain.keys)}.")
                if (card && code.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(keepCode, { keepCode = it }); Text("Keep its security code too")
                }
                if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to save here.")
                val can = !model.busy && !model.readOnly
                val fresh: @Composable (String) -> Unit = { words -> FilledTonalButton(onClick = { send(null, null, true) }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label(words) } }
                when {
                    shared != null -> {
                        fresh("Save as my own")
                        TextButton(onClick = { send(null, shared.entry.uid, false) }, enabled = can) { Label("Update the shared one") }
                    }
                    update != null -> {
                        // another street or postcode is as likely a second address: then "Save as new" comes first
                        if (!card && update.moved) fresh("Save as new")
                        FilledTonalButton(onClick = { send(update.entry.uid, null, false) }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label("Update") }
                        if (!card && !update.moved) fresh("Save as new")
                    }
                    else -> FilledTonalButton(onClick = { send(null, null, false) }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label("Save") }
                }
            }
        }
        TextButton(onClick = onDone) { Label(if (check is Forms.Check.Known || check == Forms.Check.Nothing) "Close" else "Not now") }
    }
}

/**
 * "Save this login?" after a sign-in. WHERE IT IS SAVED FOR (2026-12-24, docs/EUSAFE.md §14.41): a page a browser eusafe
 * believes showed, that page's address; an app's own screen, the app's id WITH its signer ([AppSites.link]; until
 * this date the bare id, which then matched any app of that id); a page eusafe cannot vouch for ([Unproven]: a page
 * inside an app, a browser it does not know), NEVER the app: the site's address is the person's to confirm or
 * type, and without one nothing is saved. Until this date every sign-in in such a browser was saved under the
 * browser's id, each a login "of" every page there, and a sign-in to another site with the same name read as
 * "Update the password?" of the first. Only a login of exactly that host is updated ([Matching.exact]).
 */
@Composable
private fun SaveScreen(model: LockModel, p: SaveStash.Pending, edits: androidx.compose.runtime.MutableState<List<String>?>, onDone: () -> Unit) {
    val says = FillPlan.says(p.claimed)
    // (what the app says, to check: the host, with "http://" before it where the page was plain http, so it is saved as it was)
    // THE ADDRESS BOX STARTS EMPTY (2026-12-24, §14.44): it used to start with what the app said, which for a hostile
    // app is whatever it likes, standing in eusafe's own box as if eusafe had read it. What the app says is offered
    // beside the box, as its saying, for one tap.
    val offered = Unproven.offered(p.claimed)
    var address by remember { mutableStateOf(edits.value?.getOrNull(3).orEmpty()) }
    val site = if (p.unproven) Unproven.address(address) else p.webDomain
    val place = if (p.unproven) null else p.place
    val host = site?.let { com.eumeter.keys.core.Import.hostOf(it) }
    val where = if (p.unproven) FillPlan.says(host) ?: "the site" else FillPlan.whereWords(p.webDomain, p.packageName, p.label, false, false, null)
    // (an app whose signer Android does not tell: the bare id, which is never a match, only a reason to ask: AppSites.Why.BARE)
    val here = if (p.unproven || p.webDomain != null) site?.let { Matching.here(it, null) } else Matching.appRef(place ?: p.packageName)
    // What this sign-in is against the vault (eusafe-core Made, the rule the desktop's bridge uses): a password eusafe
    // made here and holds BECOMES the login, or updates the one that is there; it never makes a second entry.
    val submit = remember(model.vault, site, place) { Made.onSubmit(model.vault, site, place, p.user, p.password, exact = true) }
    // (the person's OWN login of exactly this place and name: one that is shared with other people is never taken for it)
    val same = remember(model.vault, site, place) {
        Matching.split(model.vault, site, place).first.firstOrNull { it.share == null && it.current.user == p.user && Matching.exact(it.current, site) }
    }
    // eusafe has this site and name only as an entry SHARED with other people (docs/EUSAFE.md §14.12): what was typed would
    // reach them. So it is said, with whom, and the first answer keeps the password the person's own.
    val shared = (submit as? Made.Submit.Shared)?.login?.takeIf { same == null }
    // FROM A PAGE EUSAFE CANNOT VOUCH FOR, "SAVE" NEVER WRITES INTO A LOGIN THAT IS THERE (2026-12-24, §14.44): with the
    // address an app claimed and a matching name, the screen read "Update the password?" and two presses replaced
    // the real login's password with whatever was typed into the app's page. There it is always a new login; the
    // login that is there can be updated by a plain line under the button, named as what it is ([Unproven.saveInto]).
    // EVERY WRITE INTO A LOGIN THAT IS THERE GOES THROUGH THE ONE RULE ([Made.mayUpdate]; §14.45): exactly this host or
    // this very app, the person's own, never from no place. (A password eusafe made here and holds is no login yet: it becomes one.)
    fun may(h: EntryHistory?) = h?.takeIf { it.current.kind != EntryVersion.KIND_LOGIN || Made.mayUpdate(it, site, place) }
    val choice = Unproven.saveInto(p.unproven, may(submit.into ?: same), may((submit as? Made.Submit.Update)?.login ?: (submit as? Made.Submit.Complete)?.login ?: same))
    val existing = if (p.unproven) null else may((submit as? Made.Submit.Update)?.login ?: (submit as? Made.Submit.Complete)?.login ?: same)
    val into = choice.into
    var title by remember { mutableStateOf(edits.value?.get(0) ?: into?.current?.title?.takeIf { it.isNotBlank() } ?: (if (p.webDomain != null || p.unproven) host else FillPlan.appName(p.label)) ?: Matching.label(p.webDomain, p.packageName)) }
    var user by remember { mutableStateOf(edits.value?.get(1) ?: p.user) }
    var password by remember { mutableStateOf(edits.value?.get(2) ?: p.password) }
    var show by remember { mutableStateOf(false) }
    edits.value = listOf(title, user, password, address)
    Page(if (existing != null) "Update the password?" else "Save this login?", onBack = onDone) {
        // (a login that is hidden now looks like one eusafe never had, and would be saved a second time)
        com.eumeter.keys.ui.HiddenAsk(model)
        Hint(if (existing != null) "\"${existing.current.title}\" gets the new password; the old one stays in its history."
            else "For $where.")
        if (!p.unproven && p.webDomain == null) IdLine("App id: ${p.packageName}")
        // (a page at no name of the web, §14.54: until now the button was grey and nothing said why)
        if (!p.unproven && p.webDomain != null && here == null) Warning("eusafe keeps no login for $where: it is this device's own name, or a name only one network knows, and whatever answers there could ask for it. " +
            "To keep this one, add it in eusafe by hand.")
        else if (!p.unproven && FillPlan.plain(p.webDomain)) Warning("This page is not secure (http): the login is saved for its http address, and what you typed there could be read on its way.")
        if (p.unproven) {
            val app = "\"${FillPlan.appName(p.label) ?: "(no name)"}\" (${p.packageName})"
            IdLine("App id: ${p.packageName}")
            Warning("This was typed into " + (if (p.named) "a page in the browser $app, which eusafe does not know by its signature" else if (p.browser) "a part of the browser $app that has no address (a frame a page wrote itself, or the browser's own screen)" else "a page shown inside the app $app") +
                ". eusafe cannot check which page it was" + (if (says != null) ": it is said to be $says" else ", and none was named") + ". Check the site's address. The login is saved for it and offered there.")
            OutlinedTextField(address, { address = it }, label = { Label("Site address") }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = site == null)
            if (site == null) Hint("Type the site's address (for example example.com) to save this login.")
            if (offered != null && address.isBlank()) TextButton(onClick = { address = offered }) { Label("Use the address it says: $offered") }
            choice.instead?.let { Hint("eusafe already has \"${it.current.title.ifBlank { "(untitled)" }}\" for this address and name. Saved as a new login, that one stays as it is.") }
        }
        if (shared != null) {
            val whom = model.vault.sharedWithWords(shared)
            Warning("\"${shared.current.title.ifBlank { "(untitled)" }}\" in eusafe is for $where with this name, and it is shared" + (if (whom.isNotEmpty()) " with $whom" else "") +
                ". Saved as your own, what you typed stays yours. Updating the shared one gives " + (whom.ifEmpty { "everyone it is shared with" }) + " this password.")
        }
        OutlinedTextField(title, { title = it }, label = { Label("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Label("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        // (the one box for a secret: the keyboard is told it is a password, so it neither learns nor suggests what is typed; eusafe-ui SecretBox)
        com.eumeter.keys.ui.SecretBox(password, { password = it }, "Password", shown = show)
        TextButton(onClick = { show = !show }) { Label(if (show) "Hide" else "Show") }
        if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to save here.")
        val can = !model.busy && !model.readOnly && password.isNotEmpty() && here != null
        FilledTonalButton(onClick = {
            val base = into?.current?.let { EntryDraft.of(it) } ?: EntryDraft()
            val urls = if (base.urls.any { Matching.matchesUrl(it, site, place) }) base.urls else base.urls + here!!
            val draft = base.copy(kind = EntryVersion.KIND_LOGIN, title = title.trim().ifBlank { host ?: Matching.label(null, p.packageName) }, user = user.trim(), password = password, urls = urls)
            val spent = if (p.unproven) null else submit.spent
            // ("as my own": into the vault's own entry, or a new one; never into a collection's, whatever has come to hold that id)
            model.change(then = onDone) { s -> s.save(into?.uid, draft, openedIn = into?.let { com.eumeter.keys.core.VaultSession.VAULT }); spent?.let { s.delete(it.uid) } }
        }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label(if (shared != null) "Save as my own" else if (p.unproven) "Save as a new login" else "Save") }
        choice.instead?.let { old ->
            TextButton(onClick = { val pw = password; model.change(then = onDone) { s -> s.save(old.uid, EntryDraft.of(old.current).copy(password = pw), openedIn = old.place) } }, enabled = can) {
                Label("Update \"${old.current.title.ifBlank { "(untitled)" }}\" with this password instead")
            }
        }
        if (shared != null) TextButton(onClick = {
            val t = title.trim(); val u = user.trim(); val pw = password
            model.change(then = onDone) { s -> Made.save(s, site, place, u, pw, t, intoShared = shared.uid, exact = true) }
        }, enabled = can) { Label("Update the shared one") }
        TextButton(onClick = onDone) { Label("Not now") }
    }
}

/** eusafe's Settings section for filling in other apps (the phone only). */
@Composable
fun AutofillSettings(activity: ComponentActivity) {
    val afm = remember { activity.getSystemService(AutofillManager::class.java) }
    var on by remember { mutableStateOf(afm?.hasEnabledAutofillServices() == true) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        on = afm?.hasEnabledAutofillServices() == true
    }
    var failed by remember { mutableStateOf(false) }
    // Android's page for this may be missing on some phones: said here, with the way round, never a crash or a dead button.
    val ask = {
        failed = runCatching { chooser.launch(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData(Uri.parse("package:${activity.packageName}"))) }.isFailure
    }
    when {
        afm == null || !afm.isAutofillSupported -> Warning("This phone doesn't let apps fill passwords in other apps. Copy them from eusafe instead: each login has copy buttons.")
        on -> {
            Text("Autofill is on", style = MaterialTheme.typography.titleMedium)
            Hint("In apps and browsers, eubrowser among them, a login box offers \"Unlock eusafe\", under the box or in the keyboard's strip. After the unlock, which comes up over the app you are in, " +
                "your logins for that place are listed there and a tap fills one; a single one saved for exactly that address is filled at once. For half a minute after, the next box lists them without another unlock. " +
                "When you sign in somewhere new, Android offers to save it here.")
            Hint("In an app that has no login of its own yet, eusafe suggests the login of the site the app plainly belongs to. It is marked as a suggestion, and eusafe names the app and asks before it fills.")
            Hint("A form that asks for an address or a payment card offers the same: you pick the identity or the card after unlocking, and only the boxes in view are filled. " +
                "A card is filled on a web page only over https.")
            Hint("A page that is not https is marked \"not secure (http)\", and eusafe asks before it fills there unless the login was saved for that http address. " +
                "At a number address (a router's, 127.0.0.1) it always asks: Android does not tell eusafe which port a page is on. A login saved for another address of the same site says which.")
            Hint("After eusafe locks, a box that had already listed your logins can go on showing their names and accounts until you leave that screen: Android keeps the list, and eusafe cannot take it back. " +
                "No password is in it, and a tap on a line asks for the unlock.")
            Hint("Some browsers also need it switched on in their own settings (\"autofill using another service\").")
            TextButton(onClick = ask) { Label("Change in Android settings") }
        }
        else -> {
            Text("Have your logins filled in for you", style = MaterialTheme.typography.titleMedium)
            Hint("In apps and browsers, eubrowser among them, a login box then offers \"Unlock eusafe\". Nothing is shown or filled until you unlock, which comes up over the app you are in; then your logins for that place are listed under the box.")
            Hint("What the button shows: Android's own list, \"Autofill service\". Choose eusafe there. Android then warns that the app you pick " +
                "can see what is on screen to fill it in. That is what filling is; eusafe has no internet and sends nothing anywhere. Press OK, then Back to return here.")
            FilledTonalButton(onClick = ask, modifier = Modifier.fillMaxWidth()) { Label("Open Android's autofill list") }
            Hint("Some browsers also need it switched on in their own settings (\"autofill using another service\").")
        }
    }
    if (failed) Warning("Android's autofill list didn't open. Open the phone's Settings, search for \"Autofill service\", and choose eusafe there.")
}
