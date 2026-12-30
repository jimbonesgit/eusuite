package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Generator
import com.eumeter.keys.core.OtpScan
import com.eumeter.keys.core.Totp
import com.eumeter.keys.core.VaultSession
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import com.eumeter.look.EuShapes

// ---- locked -------------------------------------------------------------------

/**
 * Locked: one calm page with eusafe's mark, why it locked, and the one way in ready to use: the fingerprint asked at
 * once, or the caret already in the field (and again whenever the window comes to the front); Enter unlocks. A wrong
 * try is said right there. The 24 words stand behind one line, once they are written down. When it locks is one tap
 * away, after the unlock.
 */
@Composable
fun LockedScreen(model: LockModel) {
    val finger = model.hasFinger
    val typed = model.hasTyped
    var useWords by remember(finger || typed, model.pinDead) { mutableStateOf((!finger && !typed) || (model.pinDead && !finger)) }
    var words by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    androidx.compose.runtime.SideEffect { if (secret.isNotEmpty() || words.isNotEmpty()) model.keys.typed = true }
    val c = MaterialTheme.colorScheme
    // The phone asks for the fingerprint as soon as eusafe opens, and each time the person comes back to it locked.
    LaunchedEffect(finger, model.timesShown) { if (finger) model.askQuick() }
    Box(Modifier.fillMaxSize().background(c.background), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 400.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            EusafeMark(88.dp)
            Text("eusafe is locked", style = MaterialTheme.typography.titleLarge)
            // WHAT IS HERE, said while locked (2026-12-21, Jim: "I open eusafe now and see nothing telling me it's
            // ready to use or houses my passwords or synced"): the vault is on this device, where it is kept, and,
            // with no PIN or fingerprint yet, that the words are asked once more and then never again.
            // Kept with eusync is said as eusync says it, never from eusafe's own setting alone (VaultCarry: "kept" said
            // before anything had left the device left a person believing it was safe elsewhere).
            val withEusync = model.record?.folderRef == LockModel.EUSYNC_REF
            if (withEusync) LaunchedEffect(Unit) { if (model.platform.eusyncHere) model.askEusync(carry = false) }
            model.record?.let { r ->
                val d = model.platform.deviceWord
                val st = model.eusync
                val kept = when {
                    withEusync && !model.platform.eusyncHere -> "Your vault is on this $d. eusync isn't on this $d any more: changes here stay here until it is."
                    withEusync && st == null && !model.eusyncAsked -> "Your vault is on this $d."
                    withEusync && st == null -> "Your vault is on this $d. eusync didn't answer: whether it has sent your vault isn't known."
                    withEusync && !st!!.carrying -> "Your vault is on this $d. eusync isn't syncing your record on this $d."
                    withEusync && st!!.sent -> "Your vault is on this $d, kept in step with your other devices by eusync."
                    withEusync && st!!.why != null -> "Your vault is on this $d. eusync couldn't send it last time: ${st.why}."
                    withEusync -> "Your vault is on this $d. eusync hasn't sent everything of it yet."
                    r.folderRef.isNotEmpty() -> "Your vault is on this $d, with a copy in ${r.folderLabel}."
                    else -> "Your vault is on this $d."
                }
                Hint(kept)
                val way = if (model.platform.quickNeedsSecret) "passphrase" else "PIN or fingerprint"
                if (model.needsWayIn) Hint("This $d has no $way for eusafe yet. Choose one below and type your 24 words " +
                    "this last time: from then on eusafe opens with the $way.")
            }
            model.lockedWhy?.let {
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
            model.attention?.let { Warning(it) }
            if (!useWords) {
                if (finger) FilledTonalButton(onClick = { model.unlockQuick(null) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
                    IconLabel(Icons.Outlined.Fingerprint, "Unlock with fingerprint")
                }
                if (typed) {
                    // (an Enter that lands as the window comes in front is the end of a line typed elsewhere, not a try: LockModel.enterArmed)
                    val go = { if (secret.isNotEmpty() && !model.busy && model.enterArmed()) { val s = secret.toCharArray(); secret = ""; model.notice = null; model.unlockTyped(s) } }
                    // Where typing is the way in (no fingerprint), the caret is already in the field, and back in it after a wrong try.
                    SecretField(secret, { secret = it; if (model.notice != null) model.notice = null }, model.typedLabel, digits = model.typedIsDigits,
                        focus = !finger, again = model.cameFront to model.busy, onGo = go)
                    model.notice?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.error, modifier = Modifier.fillMaxWidth()) } }
                    FilledTonalButton(onClick = go, enabled = secret.isNotEmpty() && !model.busy, modifier = Modifier.fillMaxWidth()) { Label(if (model.busy) "Opening…" else "Unlock") }
                } else model.notice?.let { Hint(it) }
                // Always there: the words open every vault, written-down check done or not (hiding them locked out a
                // person with the paper in hand who had forgotten the PIN).
                TextButton(onClick = { useWords = true; model.notice = null }) { Label("Use the 24 words instead") }
                if (model.record?.wordsKept == false) Hint("If you wrote your 24 words down when eusafe showed them, they open it too.")
            } else {
                // No way in but the words: the PIN or passphrase is chosen HERE, first, and set with this opening
                val pl = model.platform
                val setting = model.needsWayIn && (pl.quickNeedsSecret || pl.offersPin)
                val canFinger = !pl.quickNeedsSecret && pl.quickAvailable()
                var pinA by remember { mutableStateOf("") }
                var pinB by remember { mutableStateOf("") }
                var alsoFinger by remember { mutableStateOf(canFinger) }
                val pinOk = !setting || (pinA.length >= pl.typedMin && pinA == pinB)
                if (setting) {
                    Text(if (pl.quickNeedsSecret) "1. A passphrase for this computer" else "1. Your PIN or passphrase for eusafe", style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
                    SecretField(pinA, { pinA = it; model.keys.typed = true }, if (pl.quickNeedsSecret) "Passphrase for this computer" else "PIN or passphrase")
                    SecretField(pinB, { pinB = it }, "The same again")
                    Hint(when {
                        pinA.isNotEmpty() && pinA.length < pl.typedMin -> "At least ${pl.typedMin} characters."
                        pinB.isNotEmpty() && pinA != pinB -> "The two don't match."
                        else -> "From now on eusafe opens with this. Forgetting it loses nothing: the 24 words still open eusafe."
                    })
                    if (canFinger) SwitchRow("Also open with fingerprint", alsoFinger, detail = pl.quickNote.ifEmpty { null }) { alsoFinger = it }
                    Text("2. Your 24 words, this last time", style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
                }
                WordsField(words, { words = it }, "Your 24 words")
                WordsFeedback(words)
                model.notice?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.error, modifier = Modifier.fillMaxWidth()) } }
                // (the PIN stays in its fields until the vault opens: wrong words never empty them)
                val open = {
                    model.notice = null
                    if (setting) model.unlockPhraseSetting(words, pinA.toCharArray(), alsoFinger) else model.unlockPhrase(words)
                }
                // all 24 words fitting together (and the PIN chosen) opens by itself, after a pause in the typing
                val whole = remember(words) { com.eumeter.keys.core.PhraseReader.read(words).phrase != null }
                var autoTried by remember { mutableStateOf("") }
                LaunchedEffect(words, whole, pinOk, pinA) {
                    kotlinx.coroutines.delay(700)
                    val key = words + "\u0000" + pinA
                    if (whole && pinOk && !model.busy && autoTried != key) { autoTried = key; open() }
                }
                FilledTonalButton(onClick = open, enabled = words.isNotBlank() && pinOk && !model.busy,
                    modifier = Modifier.fillMaxWidth()) { Label(if (model.busy) "Opening…" else "Open") }
                if (setting && !pinOk && words.isNotBlank()) Hint("Choose the ${if (pl.quickNeedsSecret) "passphrase" else "PIN or passphrase"} above first.")
                // the person's own choice stays possible: the words, every time
                if (setting) TextButton(onClick = { model.notice = null; model.unlockPhraseByChoice(words) }, enabled = words.isNotBlank() && !model.busy) {
                    Label("Keep opening with my 24 words")
                }
                if (finger || typed) TextButton(onClick = { useWords = false; words = ""; model.notice = null }) { Label(if (finger) "Use the fingerprint" else "Use your ${model.typedWord}") }
            }
            if (model.lockedWhy != null) {
                val asked = model.wanted == "locking"
                TextButton(onClick = { model.wanted = if (asked) null else "locking" }) { Label(if (asked) "Opens when it locks, after you unlock" else "Change when it locks") }
            }
        }
    }
}

// ---- the open vault ---------------------------------------------------------

sealed interface Route {
    /** Home: what the person keeps, and the doors to add more. */
    data object List : Route
    /** [from]: the page it was opened from, where Back goes. */
    class View(val uid: String, val from: Route = List) : Route
    /**
     * [code]: a scanned one-time-code key to put into the entry being edited.
     * [resume]: the text an editor held when the vault locked, put back as it was.
     * [from]: the page the entry was opened from, or the one a new entry was begun on.
     */
    class Edit(val uid: String?, val kind: String, val code: OtpScan.Result.Key? = null, val resume: EntryDraft? = null, val from: Route = List,
               /** The first entry of a vault just set up: said, with a way past it. */ val first: Boolean = false) : Route
    /** Every one-time code at once. */
    data object Codes : Route
    /** The passwords, or ([other]) everything else that is kept: search, the list, and what is done with it. */
    class Kept(val other: Boolean) : Route
    /** The settings' front page: a row for each place below. */
    data object Settings : Route
    /** This device: how eusafe opens here, locking by itself, the clipboard. [fingerOn]: straight to turning the fingerprint on (from the gear). */
    class Device(val fingerOn: Boolean = false, val fromHome: Boolean = false) : Route
    /** The words, the backup folder, the drill, the tool that needs no eusafe. */
    data object Recovery : Route
    /** Writing the recovery words down: why, the words, four typed back. */
    class Words(val fromHome: Boolean = false) : Route
    /** The same, straight after the PIN or passphrase of a new vault; [door] is where set-up was started from, and goes on to. */
    class FirstWords(val door: String?) : Route
    /** Setting up the backup folder. */
    class Backup(val fromHome: Boolean = false) : Route
    /** Filling logins in elsewhere on this device (the phone's autofill, the desktop's eubrowser). */
    class Fill(val fromHome: Boolean = false) : Route
    class Import(val fromHome: Boolean = false) : Route
    data object Export : Route
    /** A scanned one-time-code key (or an authenticator app's export), waiting to be placed. */
    data object PlaceCode : Route
    /** eusafe › Protect (backups of the family's apps) and its restore. */
    class Protect(val fromHome: Boolean = false) : Route
    class Restore(val fromHome: Boolean = false) : Route
    /** Every kind of entry, a door each ([com.eumeter.keys.core.Kinds]). */
    data object Add : Route
    /** Password health: reused, weak, old, made and not saved. */
    class Health(val fromHome: Boolean = true) : Route
    /** How passwords are made per site, as the person last set it there; Forget. */
    class Sites(val fromHome: Boolean = false) : Route
    /** The known-breach check: what it sends, its switch, Check now. [from]: where Back goes. */
    class Breach(val from: Route = Settings) : Route
    /** Sharing (docs/EUSAFE.md §14.11): who shares with you, what you share, your people, your code. */
    class Sharing(val fromHome: Boolean = false) : Route
    data object AddPerson : Route
    class Person(val uid: String) : Route
    class Collection(val cid: String) : Route
    /** "Share" on one entry. */
    class ShareEntry(val uid: String, val from: Route = List) : Route
    /** Travel (docs/EUSAFE.md §14.19): most of the vault taken off this device for a trip. */
    data object Travel : Route
    /** The 24 words in pieces for trusted people (docs/EUSAFE.md §14.28). */
    data object Pieces : Route
    /** A sealed page for someone without eusafe, holding [uids] (none: chosen on the page). [from]: where Back goes. */
    class SealedPage(val uids: kotlin.collections.List<String>, val from: Route) : Route
}

@Composable
fun OpenVault(model: LockModel, lists: ListMemories = remember { ListMemories() }) {
    // An editor put away when the vault locked comes back first, as it was. A vault just made shows its 24 words
    // first (2026-12-20), and then goes where the door it was started from leads ([afterSetUp]).
    val resumed = remember { model.takeParked() }
    // (asked before the words are taken: a vault just made whose words were wiped meanwhile, by a lock or the window going,
    // still opens on its words, behind the passphrase this time, and never as if they had been dealt with)
    val justMade = remember { model.justMade }
    val firstWords = remember { model.takeFirstWords() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { firstWords?.wipe() } }
    var route by remember {
        mutableStateOf<Route>(resumed?.let { Route.Edit(it.uid, it.draft.kind, resume = it.draft) }
            ?: model.takeStartDoor().let { door -> if (firstWords != null || (justMade && model.record?.wordsKept == false)) Route.FirstWords(door) else afterSetUp(door) })
    }
    if (resumed != null) LaunchedEffect(Unit) { model.notice = "What you hadn't saved is back. Save to keep it." }
    // A key scanned while not in a login's editor (the editor takes it itself): ask where it goes.
    val scanned = model.scannedCode
    val batch = model.scannedBatch
    // After an export's codes were added, the page to be on is Codes: there they are.
    var hadBatch by remember { mutableStateOf(false) }
    LaunchedEffect(scanned, batch, route) {
        val r = route
        if (r is Route.FirstWords) return@LaunchedEffect   // it waits: the words first
        if (batch != null) hadBatch = true
        // NEVER OVER AN EDITOR THAT IS OPEN (2026-12-24, docs/EUSAFE.md §14.46): this used to leave any editor but a
        // login's at once, and a login's too for an export, without the question a Back asks; and a link from any
        // app could do it. What came waits until the editor is left (a login's editor says so, and offers a key).
        if (r is Route.Edit) return@LaunchedEffect
        if ((batch != null || scanned != null) && r != Route.PlaceCode) route = Route.PlaceCode
    }
    // A launcher shortcut ("Codes"; "Search" is home's own) — never over an editor with text in it.
    val wanted = model.wanted
    LaunchedEffect(wanted, route, model.vault) {
        if (route is Route.FirstWords) return@LaunchedEffect
        if (wanted != null && route is Route.Edit) model.wanted = null
        else if (wanted == "codes") { model.wanted = null; route = Route.Codes }
        else if (wanted == "locking") { model.wanted = null; route = Route.Device() }   // asked for on the locked page
        // a family link to one entry (eu://eusafe/item/<uid or title>): its page; one that isn't here leaves the list showing
        // (waits while the entries are still being read in after the unlock)
        else if (wanted != null && wanted.startsWith("item:") && model.vault.live.isNotEmpty()) {
            model.wanted = null
            val id = wanted.removePrefix("item:")
            val live = model.vault.live
            val hit = live.firstOrNull { it.uid == id } ?: live.filter { it.current.title.equals(id, ignoreCase = true) }.singleOrNull()
            route = if (hit != null) Route.View(hit.uid) else { model.notice = "That entry is not in this safe."; Route.List }
        }
        else if (wanted == "search" && route !is Route.Edit && route != Route.List) route = Route.List
    }
    // A Wi-Fi network's QR code, scanned: a new Wi-Fi entry's editor with it filled in, saved only by Save.
    // Never over an editor that is open: what is typed there stays.
    val wifi = model.scannedWifi
    LaunchedEffect(wifi, route) {
        if (wifi == null || route is Route.FirstWords) return@LaunchedEffect
        model.scannedWifi = null
        when {
            model.readOnly -> model.fail("This vault was written by a newer eusafe; update eusafe to add to it.")
            route is Route.Edit -> model.fail("That code is a Wi-Fi network's (${wifi.name}). Save or leave what is open here, then scan it from home: it becomes an entry of its own.")
            else -> route = Route.Edit(null, com.eumeter.keys.core.Kinds.WIFI, resume = com.eumeter.keys.core.WifiQr.draft(wifi))
        }
    }
    // What eusync brings while the vault is open is read as it arrives.
    LaunchedEffect(model.withEusync) { while (model.withEusync) { model.lookForNews(); kotlinx.coroutines.delay(3_000) } }
    val home = { route = Route.List }
    val settings = { route = Route.Settings }
    // A SECOND CLICK OF A DOUBLE CLICK IS NOT A CLICK ON THE NEXT PAGE (2026-12-23). A row opened with a double click
    // changed the page on the first press, and the second landed on whatever the new page had under the pointer (a Copy
    // button, the star). A press at the place of the press that changed the page, straight after it, does nothing.
    val arrived = remember { ArrivalGuard() }
    arrived.changedTo(route)
    // Sharing's pages lead to one another and back to Sharing; Sharing itself goes back to where it was opened from.
    var sharingFromHome by remember { mutableStateOf(true) }
    val sharing = { route = Route.Sharing(sharingFromHome) }
    // WHERE THE PERSON IS IN THE SETTINGS (eu-look EuSettings): kept here, so a flow left from a group's page
    // (the words, a folder, bringing in) comes back to that page; leaving the settings for home starts them afresh.
    val settingsPages = remember { com.eumeter.look.EuSettingsState() }
    /** Settings › Recovery is the settings' own group now: a link to it opens the settings there. */
    // (opened from home's row, Back goes home: it went to the settings' first page, which the person never opened; 2026-12-23)
    val recovery = { settingsPages.go(GROUP_RECOVERY, direct = true); route = Route.Settings }
    // The order of use is taken again when a list is opened afresh, never on coming back from an entry ([ListMemory.settled]).
    val cameFrom = remember { arrayOfNulls<Route>(1) }
    if (cameFrom[0] != route) {
        if (route == Route.List && cameFrom[0] !is Route.View && cameFrom[0] !is Route.Edit) lists.home.afresh()
        (route as? Route.Kept)?.let { if (cameFrom[0] == Route.List) lists.of(it).afresh() }     // (a list opened from home is opened afresh, however it was left)
        cameFrom[0] = route
    }
    // the page left is gone at once, with what it held; the new one comes in
    com.eumeter.look.EuPageArrive(route, depthOf(route), arrived.modifier()) { when (val r = route) {
        Route.List -> HomeScreen(model, open = { route = Route.View(it) }, add = { route = Route.Edit(null, it) },
            settings = settings, go = { route = it }, memory = lists.home)
        // (a list left by its Back starts afresh the next time; left for one of its entries, it is as it was on coming back)
        is Route.Kept -> HomeScreen(model, open = { route = Route.View(it, r) }, add = { route = Route.Edit(null, it, from = r) },
            settings = settings, go = { route = it }, showing = r, back = { lists.of(r).forget(); home() }, memory = lists.of(r),
            // what is looked for and lies in the other list: that list, with the same words typed
            elsewhere = { typed -> Route.Kept(!r.other).let { lists.of(it).apply { forget(); type(typed) }; route = it } })
        is Route.View -> EntryScreen(model, r.uid, back = { route = r.from }, edit = { route = Route.Edit(r.uid, it, from = r.from) }, share = { route = Route.ShareEntry(r.uid, r.from) })
        is Route.Edit -> EditScreen(model, r.uid, r.kind, r.code, r.resume, r.first,
            done = { saved -> route = when {
                // an entry that was there goes back to its page; a new one kept is shown, and Back from it is home
                r.uid != null -> Route.View(saved ?: r.uid, r.from)
                saved != null -> Route.View(saved)
                else -> r.from
            } })
        Route.Codes -> CodesScreen(model, back = home, open = { route = Route.View(it, Route.Codes) }, bringIn = { route = Route.Import(fromHome = true) })
        Route.Settings -> SettingsScreen(model, back = { while (settingsPages.back()) Unit; home() }, go = { route = it }, pages = settingsPages)
        is Route.Device -> DevicePage(model, r.fingerOn, back = if (r.fromHome) home else settings, words = { route = Route.Words() })
        Route.Recovery -> LaunchedEffect(Unit) { recovery() }
        is Route.Words -> WordsFlow(model, done = { route = if (r.fromHome) Route.List else Route.Recovery })
        // (the last of setting up: the words are not written yet, and eusafe can be ended here as on the pages before)
        is Route.FirstWords -> WithQuit(model) { WordsFlow(model, first = firstWords, done = {
            route = afterSetUp(r.door)
            if (r.door == DOOR_IMPORT || r.door == DOOR_PROTECT) model.notice = "eusafe is set up."
        }) }
        is Route.Backup -> BackupFolderScreen(model, back = { route = if (r.fromHome) Route.List else Route.Recovery })
        is Route.Fill -> FillPage(model, back = { model.fillAnswered(); route = if (r.fromHome) Route.List else Route.Settings })
        is Route.Protect -> ProtectPage(model, back = if (r.fromHome) home else settings, restore = { route = Route.Restore(r.fromHome) })
        is Route.Restore -> RestorePage(model, back = { route = Route.Protect(r.fromHome) })
        is Route.Import -> ImportPage(model, back = { route = if (r.fromHome) Route.List else Route.Settings }, devices = { route = Route.Backup(fromHome = true) })
        Route.Export -> ExportPage(model, back = settings)
        Route.Add -> AddPage(model, back = home, add = { route = Route.Edit(null, it, from = Route.Add) })
        is Route.Health -> HealthPage(model, back = if (r.fromHome) home else settings, open = { route = Route.View(it, r) }, breach = { route = Route.Breach(r) })
        is Route.Breach -> BreachPage(model, back = { route = r.from })
        is Route.Sites -> SitesPage(model, back = if (r.fromHome) home else settings)
        is Route.Sharing -> { sharingFromHome = r.fromHome; SharingPage(model, back = if (r.fromHome) home else settings, go = { route = it }, fromHome = r.fromHome) }
        Route.AddPerson -> AddPersonPage(model, back = sharing, done = { route = Route.Person(it) })
        is Route.Person -> PersonPage(model, r.uid, back = sharing)
        is Route.Collection -> CollectionPage(model, r.cid, back = sharing, go = { route = it })
        is Route.ShareEntry -> ShareEntryPage(model, r.uid, back = { route = Route.View(r.uid, r.from) }, go = { route = it })
        is Route.SealedPage -> SealedPagePage(model, r.uids, back = { route = r.from })
        Route.Travel -> TravelPage(model, back = settings, done = home, backup = { route = Route.Backup() })
        Route.Pieces -> PiecesPage(model, back = recovery)
        Route.PlaceCode -> when {
            batch != null -> PlaceBatchScreen(model, batch, done = { hadBatch = false; model.dropCode(); route = Route.Codes },
                cancel = { hadBatch = false; model.dropCode(); route = Route.List })
            scanned != null -> PlaceCodeScreen(model, scanned,
                into = { uid -> model.dropCode(); route = Route.Edit(uid, EntryVersion.KIND_LOGIN, scanned) },
                cancel = { model.dropCode(); route = Route.List })
            else -> LaunchedEffect(Unit) { route = if (hadBatch) Route.Codes else Route.List; hadBatch = false }
        }
    } }
}

/**
 * How deep a page lies, for the way it comes in ([com.eumeter.look.EuPageArrive]: deeper comes from the right, back
 * from the left). An entry's page lies under the page it was opened from, and its editor under that: until 2026-12-23
 * a list and an entry's page had the same depth, so Back from an entry came in from the right, as if going on.
 */
internal fun depthOf(r: Route): Int = when (r) {
    Route.List, is Route.FirstWords -> 0
    is Route.Kept, Route.Codes, Route.Settings, Route.Add, Route.PlaceCode -> 1
    is Route.View -> depthOf(r.from) + 1
    is Route.Edit -> depthOf(r.from) + if (r.uid != null) 2 else 1
    is Route.ShareEntry -> depthOf(r.from) + 2
    is Route.Device -> if (r.fromHome) 1 else 2
    is Route.Words -> if (r.fromHome) 1 else 3
    is Route.Backup -> if (r.fromHome) 1 else 3
    is Route.Fill -> if (r.fromHome) 1 else 2
    is Route.Protect -> if (r.fromHome) 1 else 2
    is Route.Restore -> if (r.fromHome) 2 else 3
    is Route.Import -> if (r.fromHome) 1 else 2
    is Route.Health -> if (r.fromHome) 1 else 2
    is Route.Sites -> if (r.fromHome) 1 else 2
    is Route.Sharing -> if (r.fromHome) 1 else 2
    is Route.Breach -> depthOf(r.from) + 1
    is Route.SealedPage -> depthOf(r.from) + 1
    Route.AddPerson, is Route.Person, is Route.Collection -> 3
    Route.Recovery, Route.Export, Route.Travel -> 2
    Route.Pieces -> 3
}

/** [OpenVault]'s guard against the second click of a double click landing on the page the first one opened. */
internal class ArrivalGuard {
    private var page: Any? = null
    private var changedAt = 0L
    private var lastPress = androidx.compose.ui.geometry.Offset.Unspecified
    private var lastPressAt = 0L
    private var cause = androidx.compose.ui.geometry.Offset.Unspecified

    fun changedTo(route: Any) {
        if (route === page) return
        val first = page == null
        page = route
        if (first) return
        changedAt = System.currentTimeMillis()
        // the press that changed the page: only one made a moment ago counts (a key, or a page that changed by itself, has none)
        cause = if (changedAt - lastPressAt < 600) lastPress else androidx.compose.ui.geometry.Offset.Unspecified
    }

    fun modifier(): Modifier = Modifier.pointerInput(this) {
        val near = 6.dp.toPx(); val bar = 64.dp.toPx()
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (ev.type != androidx.compose.ui.input.pointer.PointerEventType.Press) continue
                val at = ev.changes.firstOrNull()?.position ?: continue
                val now = System.currentTimeMillis()
                // (not in the bar: Back pressed twice quickly at one place is two steps back, and meant)
                if (cause != androidx.compose.ui.geometry.Offset.Unspecified && cause.y > bar && now - changedAt < DOUBLE_CLICK_MS && (at - cause).getDistance() <= near) ev.changes.forEach { it.consume() }
                else { lastPress = at; lastPressAt = now }
            }
        }
    }

    private companion object { const val DOUBLE_CLICK_MS = 400L }
}

/**
 * WHAT A LIST HOLDS WHILE THE PERSON IS ON ONE OF ITS ENTRIES (2026-12-23, Jim: "the navigation is not smooth"): what
 * was typed in its search, the tag chosen, which long lists were opened whole, and how far it was scrolled. Until
 * then all four were the page's own and went with it: back from an entry was the top of an unsearched list, and the
 * search had to be typed again for the next entry. Words typed in a search are no secret (the search never looks
 * inside one), and this is gone with the open vault, at the lock.
 */
class ListMemory {
    var query by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    var tag by mutableStateOf<String?>(null)
    var whole by mutableStateOf(emptySet<String>())
    /** The row the arrow keys are on, and the search it was counted in. */
    var lit by mutableStateOf(0)
    var litFor by mutableStateOf("")
    var scroll = androidx.compose.foundation.ScrollState(0); private set
    fun forget() { query = androidx.compose.ui.text.input.TextFieldValue(""); tag = null; whole = emptySet(); scroll = androidx.compose.foundation.ScrollState(0); order = null; lit = 0; litFor = "" }

    /**
     * THE ROWS DO NOT MOVE UNDER THE PERSON (Jim, 2026-12-24). The lists stand last used first, and opening an entry is
     * a use: back from it, that entry had jumped to the top and every row above its old place had moved down one. The
     * order is now taken when the list is opened afresh and held while the person is in it or on one of its entries;
     * the next fresh opening has the new order. An entry that was not there when the order was taken (just made, just
     * arrived) stands first, in [byUse]'s own order.
     */
    private var order: List<String>? = null
    fun settled(byUse: List<EntryHistory>): List<EntryHistory> {
        val place = (order ?: byUse.map { it.uid }.also { order = it }).withIndex().associate { (i, uid) -> uid to i }
        return byUse.sortedBy { place[it.uid] ?: -1 }
    }
    /** The list is opened afresh: its order is taken again. What is typed, the tag and the place stay as they are. */
    fun afresh() { order = null }
    /** What is typed now, as the search takes it. */
    fun type(text: String) { query = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length)) }
}

/** The lists of an open vault, each with its own [ListMemory]: home, Passwords, Other things to keep. */
class ListMemories {
    val home = ListMemory(); val passwords = ListMemory(); val other = ListMemory()
    fun of(r: Route.Kept) = if (r.other) other else passwords
}

/** Where set-up goes on to from the [door] it was started by: never a blank form without a word of why ([Route.Edit.first]). */
internal fun afterSetUp(door: String?): Route = when (door) {
    null -> Route.List
    DOOR_PROTECT -> Route.Protect(fromHome = true)
    DOOR_IMPORT -> Route.Import(fromHome = true)
    else -> Route.Edit(null, door, first = true)
}

/** The 24 words, not yet on paper: the first thing on home for as long as that is so, with or without anything kept. */
@Composable
fun WordsAsk(model: LockModel, go: () -> Unit) {
    val d = model.platform.deviceWord
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, EuShapes.Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Text("Write down your 24 recovery words", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text("They are the only way back in if you forget your ${model.typedWord}, and the only thing that opens a copy kept elsewhere if this $d is lost. Nobody else has them, and nobody can reset them. " +
            "Three minutes, pen and paper.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        // filled: on this ground a tonal button cannot be told from the card, and nothing on home weighs more
        androidx.compose.material3.Button(onClick = go) { Label("Show my 24 words") }
    }
}

/**
 * THE ONE NEXT THING, at the top of home, or nothing at all (2026-12-20, Jim: "calmer and direct you to what you need").
 * At most one at a time, what puts most at risk first; the rows under it ([SafeRows]) say how everything stands.
 */
@Composable
fun NextAsk(model: LockModel, go: (Route) -> Unit) {
    val d = model.platform.deviceWord
    val r = model.record ?: return
    val s = model.folderStatus
    val fill = model.platform.fillName
    val some = model.vault.versionCount > 0
    when {
        !r.wordsKept -> WordsAsk(model) { go(Route.Words(fromHome = true)) }
        s is VaultSession.FolderStatus.Newer -> Warning("This vault was written by a newer eusafe. You can read it; update eusafe to change it.")
        s is VaultSession.FolderStatus.OtherVault -> Task(Icons.Outlined.Folder, "Choose another backup folder",
            "The chosen folder holds a different vault; nothing is written there.") { go(Route.Recovery) }
        model.vault.problems.isNotEmpty() -> Task(Icons.Outlined.History, "Some lines couldn't be read",
            "Everything else is here. Settings › Recovery lists them.") { go(Route.Recovery) }
        some && s == VaultSession.FolderStatus.NotChosen -> Task(Icons.Outlined.Devices, "Also on your ${otherDevice(d)}?",
            "Everything is on this $d only. If it is lost or broken, your 24 words have nothing to open.") { go(Route.Backup(fromHome = true)) }
        model.withEusync && model.eusync?.let { it.carrying && !it.running && it.waiting != false && it.why != null } == true ->
            Task(Icons.Outlined.Devices, "eusync could not take your vault", model.eusync?.why.orEmpty()) { go(Route.Backup(fromHome = true)) }
        recordStep(model) == RecordStep.Fix -> Task(Icons.Outlined.Shield, "Your record's backup needs a look", recordLine(model)) { go(Route.Protect(fromHome = true)) }
        // Offered once, right after the first login is saved: this is what "filled in for you" needs.
        fill != null && !r.fillAsked && !model.platform.fillOn() && model.vault.kept.any { it.current.kind == EntryVersion.KIND_LOGIN } ->
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, EuShapes.Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Have eusafe fill your passwords in?", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(model.platform.fillAbout, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button(onClick = { go(Route.Fill(fromHome = true)) }) { Label("Set it up") }
                    TextButton(onClick = { model.fillAnswered(); model.notice = "It stays in Settings › $fill." }) { Label("Not now") }
                }
            }
    }
}

/**
 * The search box of every list here: the family's search icon, a cross to
 * empty it. [requester]/[onFocus]: for the page that sends the keyboard there.
 */
@Composable
internal fun SearchField(query: String, onChange: (String) -> Unit, label: String = "Search",
                        requester: androidx.compose.ui.focus.FocusRequester? = null, onFocus: (Boolean) -> Unit = {}) {
    com.eumeter.look.EuSearchField(query, onChange, Modifier.fillMaxWidth().let { if (requester != null) it.focusRequester(requester) else it }.onFocusChanged { onFocus(it.isFocused) }, placeholder = label)
}

/** The same for a list that keeps what was typed while the person is away ([ListMemory]): the caret stays where it was. */
@Composable
internal fun SearchField(memory: ListMemory, requester: androidx.compose.ui.focus.FocusRequester, onFocus: (Boolean) -> Unit) {
    com.eumeter.look.EuSearchField(memory.query, { memory.query = it }, Modifier.fillMaxWidth().focusRequester(requester).onFocusChanged { onFocus(it.isFocused) }, placeholder = "Search")
}

/** How many results a search shows before "Show all": a letter or two match hundreds, and each is a row to draw. */
private const val RESULT_PREVIEW = 40

/** How many of the entries used last home shows. */
private const val LAST_USED = 4

/** How many of a group a list shows before "Show all". */
private const val GROUP_PREVIEW = 6

/** How long without use before eusafe locks by itself: the one list, for the gear and the settings page. */
internal val LOCK_MINUTES = com.eumeter.keys.core.DeviceRecord.LOCK_CHOICES
internal fun lockWords(m: Int) = if (m == 60) "1 hour" else "$m min"

/**
 * Home, and (with [showing]) the lists one tap behind it. Home is the same page from the first day on (2026-12-20):
 * search once there is something to find, the one next thing ([NextAsk]), what eusafe keeps in its few rows
 * ([SafeRows]), and the last few entries used. Hundreds of logins are one row there; their list, with tags, codes,
 * health, the bin and bringing in, is [Route.Kept]. Lists are grouped by kind, the most recently used first (never by
 * name); each row copies its username and password without being opened. The gear drops down the quick settings.
 *
 * With a real keyboard the caret starts in the search box: type, then Enter
 * opens the lit row, the arrows move it, Ctrl+B copies its username,
 * Ctrl+Shift+C its password (plain Ctrl+C too while the box is empty — with
 * text in it, Ctrl+C stays the box's own), Esc empties the search; Ctrl+F
 * comes back to it.
 */
@Composable
fun HomeScreen(model: LockModel, open: (String) -> Unit, add: (String) -> Unit, settings: () -> Unit, go: (Route) -> Unit = {}, showing: Route.Kept? = null, back: (() -> Unit)? = null,
               memory: ListMemory = remember { ListMemory() }, elsewhere: ((String) -> Unit)? = null) {
    val query = memory.query.text
    val scan = model.platform.codeScanner { model.offerCode(it) }
    val p = model.platform
    val r = model.record
    // what the person keeps; a password made for a site and not yet a login has its own quiet fold below
    val everything = model.vault.kept
    fun mine(h: EntryHistory) = showing == null || (h.current.kind == EntryVersion.KIND_LOGIN) != showing.other
    val all = remember(everything, showing) { everything.filter(::mine) }
    val can = !model.readOnly
    val q = query.trim().lowercase()
    // ONE TAG AT A TIME narrows home to the entries that carry it; a tag nobody carries any more is no filter.
    val tags = remember(all, r?.recent) { model.tagsInUse().filter { t -> all.any { t in it.current.tags } } }
    val tag = memory.tag?.takeIf { it in tags }
    // the front page itself: not a list, and nothing being looked for
    val front = showing == null && q.isEmpty()
    val made = model.vault.made.filter { showing?.other != true && !front && (q.isEmpty() || it.matches(q)) && tag == null }
    // WHAT IS LOOKED FOR (eusafe-core Search): every word typed somewhere in the entry, the best first (the name starts
    // with it, the name holds it, the rest), and among equals the most recently used.
    val found = remember(all, q, tag, r?.recent) {
        com.eumeter.keys.core.Search.ranked(memory.settled(model.byUse(all)).filter { tag == null || tag in it.current.tags }, q) { it.current }
    }
    // BY KIND, in the table's own order (what is reached for most first; never by name), the most recently used first
    // inside. A kind this eusafe does not know (a newer one wrote it) has a list of its own at the end, never among the logins.
    // A search is not grouped: its results are one list, the best first.
    val byKind = remember(found, q.isEmpty()) { if (q.isEmpty()) found.groupBy { com.eumeter.keys.core.Kinds.groupOf(it.current) } else emptyMap() }
    val results = if (q.isEmpty()) emptyList() else if ("results:$q" in memory.whole || found.size <= RESULT_PREVIEW + 1) found else found.take(RESULT_PREVIEW)
    val groups = com.eumeter.keys.core.Kinds.ALL.mapNotNull { k -> byKind[k.id]?.let { Triple(k.id, k.many, it) } } +
        listOfNotNull(byKind[com.eumeter.keys.core.Kinds.OTHER]?.let { Triple(com.eumeter.keys.core.Kinds.OTHER, "From a newer eusafe", it) })
    val favourites = if (q.isEmpty()) found.filter { it.current.favourite } else emptyList()
    val hasCodes = all.any { Totp.parse(it.current.totp) != null }
    // PASSWORD HEALTH, worked out here in memory each time the vault changes; a line on home only when it has something to say.
    val health = remember(model.vault, r?.healthOldYears) { com.eumeter.keys.core.Health.report(model.vault, System.currentTimeMillis(), r?.healthOldYears ?: 0) }
    // what the known-breach check found, read from the vault's own sealed line (nothing is asked for looking)
    val breached = remember(model.vault) { com.eumeter.keys.core.Breach.report(model.vault).found.size }

    // what is put away or deleted, found too when it is looked for (shown under the lists, each in its fold)
    val archived = model.vault.archived.filter { !front && mine(it) && (q.isEmpty() || it.matches(q)) && (tag == null || tag in it.current.tags) }
    val bin = model.vault.binShown.filter { !front && mine(it) && (q.isEmpty() || it.matches(q)) && tag == null }

    // ---- the keyboard ------------------------------------------------------
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var searching by remember { mutableStateOf(false) }
    // (the row the arrow keys are on is the list's, as its place is: back from an entry it is the row that was opened, not
    // the first again, 2026-12-24; another search starts at its first result)
    val lit = if (memory.litFor == q) memory.lit else 0
    val qNow by androidx.compose.runtime.rememberUpdatedState(q)
    val light = { n: Int -> memory.litFor = qNow; memory.lit = n }
    // what the keyboard walks: the rows on screen, in their order (a folded list has none)
    val rows = if (front) emptyList() else if (q.isNotEmpty()) results else groups.filter { it.first !in model.foldedKinds }.flatMap { it.third }
    val litUid = if (p.hasKeyboard && searching) rows.getOrNull(lit)?.uid else null
    val keys = LocalKeys.current
    val rowsNow by androidx.compose.runtime.rememberUpdatedState(rows)
    val litNow by androidx.compose.runtime.rememberUpdatedState(lit)
    val queryNow by androidx.compose.runtime.rememberUpdatedState(query)
    val searchingNow by androidx.compose.runtime.rememberUpdatedState(searching)
    androidx.compose.runtime.DisposableEffect(Unit) {
        val door: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = door@{ ev ->
            val ctrl = ev.isCtrlPressed || ev.isMetaPressed
            val row = rowsNow.getOrNull(litNow)?.current
            when {
                ctrl && ev.key == Key.F -> { runCatching { searchFocus.requestFocus() }; true }
                // Esc empties the search wherever the keyboard is (a second Esc is then the page's way back)
                ev.key == Key.Escape && queryNow.isNotEmpty() -> { memory.type(""); true }
                !searchingNow -> false
                ev.key == Key.DirectionDown -> { if (litNow < rowsNow.size - 1) light(litNow + 1); true }
                ev.key == Key.DirectionUp -> { if (litNow > 0) light(litNow - 1); true }
                (ev.key == Key.Enter || ev.key == Key.NumPadEnter) && row != null -> { open(row.uid); true }
                ctrl && ev.key == Key.B && row != null && row.user.isNotBlank() -> { model.copy(row.user, sensitive = false, what = "Username copied"); true }
                // Ctrl+C stays the search box's own while it holds text to copy; on an empty box it is the lit row's password.
                ctrl && ev.key == Key.C && row != null && row.password.isNotBlank() && queryNow.isEmpty() -> {
                    model.launch { if (model.confirmSecret()) model.copy(row.password, sensitive = true, what = "Password copied") }; true
                }
                ctrl && ev.isShiftPressed && ev.key == Key.C && row != null && row.password.isNotBlank() -> {
                    model.launch { if (model.confirmSecret()) model.copy(row.password, sensitive = true, what = "Password copied") }; true
                }
                else -> false
            }
        }
        keys.page = door
        onDispose { if (keys.page === door) keys.page = null }
    }
    // The caret starts in the search box where there is a keyboard — and after the launcher's "Search" shortcut.
    val wanted = model.wanted
    LaunchedEffect(all.isNotEmpty(), wanted) {
        if (all.isEmpty()) { if (wanted == "search") model.wanted = null; return@LaunchedEffect }
        if (p.hasKeyboard || wanted == "search") {
            // (the caret goes to the search and the list stays where it was scrolled to: a field taking the caret asks to be seen)
            val at = memory.scroll.value
            kotlinx.coroutines.delay(50); runCatching { searchFocus.requestFocus() }
            if (at > 0 && wanted != "search") { memory.scroll.scrollTo(at); kotlinx.coroutines.delay(50); if (memory.scroll.value != at) memory.scroll.scrollTo(at) }
        }
        if (wanted == "search") model.wanted = null
    }

    Page(if (showing == null) "eusafe" else if (showing.other) "Other things to keep" else "Passwords", onBack = back, actions = {
        GearMenu(onOpenSettings = settings) {
            Action("Lock now") { model.lock() }
            Action("Sharing") { go(Route.Sharing(fromHome = true)) }
            if (r != null && r.folderRef.isNotEmpty()) Action(if (model.withEusync) "Read what eusync brought" else "Read the backup folder again") { model.refresh() }
            Divider()
            if (r != null) {
                if (!p.quickNeedsSecret) {
                    val on = r.quick != null
                    // Off needs nothing (it only removes a way in); on leads to where a fresh PIN is asked.
                    Switch(p.quickSwitchLabel, checked = on, enabled = on || p.quickAvailable(), closes = true) {
                        if (on) model.fingerOff() else go(Route.Device(fingerOn = true, fromHome = true))
                    }
                }
                Choice("Lock after", LOCK_MINUTES.map(::lockWords), LOCK_MINUTES.indexOf(r.lockMinutes)) { model.setLockMinutes(LOCK_MINUTES[it]) }
                Choice("Clear copies after", DeviceRecord.CLIP_CHOICES.map(LockModel::clipWords), DeviceRecord.CLIP_CHOICES.indexOf(r.clipSeconds)) {
                    model.setClipSeconds(DeviceRecord.CLIP_CHOICES[it])
                }
            }
        }
    }, scroll = memory.scroll) {
        // ONE SEARCH FIELD, IN ONE PLACE, WHATEVER THE PAGE SHOWS UNDER IT (2026-12-23, Jim: "first letter starts searching
        // and rest get discarded"). Home drew the field in one branch while nothing was typed and in another once
        // something was: the first letter swapped one field for the other, the new one did not have the keyboard, and
        // every letter after it went nowhere. The field is drawn here, once, and what follows changes under it.
        val emptyList = showing != null && all.isEmpty() && made.isEmpty()
        if (if (front) all.isNotEmpty() else !emptyList) SearchField(memory, searchFocus) { searching = it }
        // (first, and beside whatever else there is to do: it says that something of the person's is not in sight)
        if (q.isEmpty()) HiddenAsk(model, go = go)
        if (front) NextAsk(model, go)
        // SHARED WITH YOU and not answered yet: news, so in the accent; nothing is shown when there is none
        if (front) model.vault.offered.firstOrNull()?.let { v ->
            NavRow("Sharing", null, (v.owner?.let { model.nameOf(it) } ?: "Someone") + " shares \u201c${v.name}\u201d with you" +
                (if (model.vault.offered.size > 1) ", and ${model.vault.offered.size - 1} more" else "")) { go(Route.Sharing(fromHome = true)) }
        }
        // BACK FROM A TRIP (or new to the vault): sharing through a room is off here though people have a room chosen.
        // News the person must have to get the return right, so in the accent; read from the vault, so a travelling
        // device (which holds no people) never shows it.
        if (front && remember(model.vault, model.peopleCarry) { model.roomsToSwitchOn })
            NavRow("Sharing", null, "Sharing through a room is off on this ${model.platform.deviceWord}: switch it on again") { go(Route.Sharing(fromHome = true)) }
        if (front) {
            // a password found in a breach is news they could not have had: in the accent, on home itself
            if (breached > 0) NavRow("Password health", health.line.ifEmpty { null }, news = "$breached found in known breaches") { model.launch { if (model.confirmSecret()) go(Route.Health()) } }
            SafeRows(model) { spot -> when (spot) {
                Spot.Passwords -> go(Route.Kept(other = false))
                Spot.BringIn -> go(Route.Import(fromHome = true))
                Spot.Other -> go(if (all.any { it.current.kind != EntryVersion.KIND_LOGIN }) Route.Kept(other = true) else Route.Add)
                Spot.Record -> go(Route.Protect(fromHome = true))
                Spot.Devices -> go(Route.Backup(fromHome = true))
                Spot.Words -> if (r?.wordsKept == false) go(Route.Words(fromHome = true)) else go(Route.Recovery)
            } }
            val last = memory.settled(model.byUse(all)).take(LAST_USED)
            if (last.isNotEmpty()) {
                ListHead("Used last")
                last.forEach { EntryRow(it, model) { open(it.uid) } }
            }
        } else if (showing != null && all.isEmpty() && made.isEmpty()) {
            Door(Icons.Outlined.Key, "Add a login", "A site or an app, its username and password.", enabled = can) { add(EntryVersion.KIND_LOGIN) }
            Door(Icons.Outlined.FileDownload, "Bring in passwords", "From 1Password, Bitwarden or a browser, all at once. You see what comes in before anything is kept.", enabled = can) { go(Route.Import(fromHome = true)) }
            // The scan door is here before any login exists: a code is often the first thing someone moves.
            Door(Icons.Outlined.QrCodeScanner, "Add an authenticator code",
                if (scan != null) "Scan the QR code a site shows for two-step sign-in, or an authenticator app's export." else "The six digits a site asks for after your password: paste its setup key.",
                enabled = can) { if (scan != null) scan() else go(Route.Codes) }
        } else {
            // (the line keeps its place while the caret is elsewhere: it came and went with the caret, and every row under it
            // moved up and down a line with each click on the page and each return to it; seen in the real window, 2026-12-24)
            if (p.hasKeyboard) Text("Enter opens · ↑ ↓ choose · Ctrl+B copies the username · Ctrl+Shift+C the password",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(if (searching) 1f else 0f))
            if (q.isEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showing?.other == true) FilledTonalButton(onClick = { go(Route.Add) }, enabled = can) { IconLabel(Icons.Outlined.Add, "Add something") }
                else {
                    FilledTonalButton(onClick = { add(EntryVersion.KIND_LOGIN) }, enabled = can) { IconLabel(Icons.Outlined.Add, "Add a login") }
                    OutlinedButton(onClick = { go(Route.Codes) }) { IconLabel(Icons.Outlined.Timer, "Codes") }
                    if (scan != null) OutlinedButton(onClick = scan, enabled = can) { IconLabel(Icons.Outlined.QrCodeScanner, "Scan a code") }
                }
            }
            // TAGS: the ones in use, the most used first; a tap narrows home to it, a second tap lets go.
            if (tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { t -> FilterChip(selected = t == tag, onClick = { memory.tag = if (t == tag) null else t }, label = { Label(t) }) }
            }
            // The person's own doing, so plain: no count in the accent, and nothing at all when there is nothing to say.
            // …but a password found in a breach is news they could not have had: that one line is in the accent.
            if (showing?.other == false && q.isEmpty() && tag == null && (health.anything || breached > 0)) NavRow("Password health", health.line.ifEmpty { null },
                news = if (breached > 0) "$breached found in known breaches" else null) {
                model.launch { if (model.confirmSecret()) go(Route.Health()) }
            }
            // WHAT IS LOOKED FOR AND IS NOT ON THIS LIST: a login looked for among the other things, or the other way
            // round, is said and one press away, never "nothing matches".
            val others = if (showing != null && q.isNotEmpty() && elsewhere != null) everything.count { !mine(it) && it.matches(q) } else 0
            if (others > 0) NavRow(if (showing?.other == true) "Passwords" else "Other things to keep",
                "$others found there for \"$query\"") { elsewhere?.invoke(query) }
            if (found.isEmpty() && made.isEmpty() && others == 0) {
                if (q.isEmpty()) Hint("Nothing here carries the tag \"$tag\".")
                // (never "nothing matches" over an entry that does and lies under Archived or Deleted: 2026-12-23)
                else if (archived.isNotEmpty() || bin.isNotEmpty()) Hint("Nothing in your lists matches \"$query\". What does is " +
                    listOfNotNull("archived".takeIf { archived.isNotEmpty() }, "deleted".takeIf { bin.isNotEmpty() }).joinToString(" or ") + ": below.")
                else Hint("Nothing matches \"$query\"" + (if (tag != null) " under the tag \"$tag\"" else "") +
                    ". Every word typed has to be somewhere in an entry: its name, kind, tags, username, websites, notes, or the names and shown values of its fields; never inside a password or a hidden field.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { memory.type(""); memory.tag = null }) { Label(if (q.isEmpty()) "Show everything" else "Clear the search") }
                    if (can) TextButton(onClick = { add(EntryVersion.KIND_LOGIN) }) { IconLabel(Icons.Outlined.Add, "Add a login") }
                }
            }
            // FAVOURITES first, when there are any: the same rows, a shorter way to them (each is in its kind's list too).
            if (favourites.isNotEmpty()) Group("favourites", "Favourites", favourites, memory, model, null, open) {}
            // A SEARCH'S RESULTS: one list, the best first, and Enter opens the first.
            if (q.isNotEmpty() && found.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ListHead(counted(found.size, "found", "found"))
                results.forEach { EntryRow(it, model, it.uid == litUid) { open(it.uid) } }
                if (results.size < found.size) TextButton(onClick = { memory.whole = memory.whole + "results:$q" }) { Label("Show all ${found.size}") }
            }
            groups.forEach { (id, title, entries) ->
                Group(id, title, entries, memory, model, litUid, open) {
                    // a list's own door: one more of this kind (logins have theirs above; an unknown kind has none)
                    if (id != EntryVersion.KIND_LOGIN && id != com.eumeter.keys.core.Kinds.OTHER)
                        TextButton(onClick = { add(id) }, enabled = can) { IconLabel(Icons.Outlined.Add, "Add") }
                }
            }
            if (showing?.other == false && !hasCodes && q.isEmpty() && scan == null) Hint("Authenticator codes: open a login, Edit, and paste the setup key the site gives. They then show under Codes.")
        }
        // MADE, NOT YET SAVED (2026-12-14): every suggested password is held from the moment it was filled or copied.
        // The person's own doing, so plain: no count in the accent, closed until looked for.
        if (made.isNotEmpty()) androidx.compose.runtime.key(q.isNotEmpty()) {
            Fold("Made, not yet saved (${made.size})", "Passwords eusafe made for a site, kept since they were filled or copied.", startOpen = q.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { made.forEach { EntryRow(it, model) { open(it.uid) } } }
            }
        }
        // ARCHIVED: put away by the person. Out of the lists above and never offered for filling; a row away, restorable.
        if (archived.isNotEmpty()) androidx.compose.runtime.key("archived", q.isNotEmpty()) {
            Fold("Archived (${archived.size})", "Out of your lists and never filled in. Open one to put it back.", startOpen = q.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { model.byUse(archived).forEach { EntryRow(it, model, false, copies = false) { open(it.uid) } } }
            }
        }
        // (a site's forgotten password settings are no entry of the person's: Settings › This vault has their page)
        // (open while something is looked for: an entry that is found is shown, wherever it lies)
        if (bin.isNotEmpty()) androidx.compose.runtime.key("deleted", q.isNotEmpty()) {
            Fold("Deleted (${bin.size})", "Kept, and can be restored.", startOpen = q.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { bin.forEach { EntryRow(it, model, false, copies = false) { open(it.uid) } } }
            }
        }
        // Always here, so it is found after the first entry too; also in Settings.
        if (showing?.other == false && all.isNotEmpty() && can && q.isEmpty()) NavRow("Bring in passwords", "From 1Password, Bitwarden, a browser, or an eusafe export.") { go(Route.Import(fromHome = true)) }
    }
}

/**
 * One kind's entries under its head; a long list shows its first few, the rest behind "Show all". A tap on the head
 * folds the list shut and open again ([LockModel.foldedKinds]: as it was left, until eusafe closes). A list opened whole
 * stays whole while the person is on one of its entries ([ListMemory.whole]).
 */
@Composable
private fun Group(id: String, title: String, entries: List<EntryHistory>, memory: ListMemory, model: LockModel, litUid: String?, open: (String) -> Unit,
                  tools: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val showAll = id in memory.whole
    val folded = id in model.foldedKinds
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ListHead(if (folded || entries.size > GROUP_PREVIEW + 1) "$title (${entries.size})" else title,
            onClick = { model.foldedKinds = if (folded) model.foldedKinds - id else model.foldedKinds + id }, folded = folded) {
            if (!folded) tools()
        }
        if (folded) return@Column
        val shown = if (showAll || entries.size <= GROUP_PREVIEW + 1) entries else entries.take(GROUP_PREVIEW)
        shown.forEach { EntryRow(it, model, it.uid == litUid) { open(it.uid) } }
        if (shown.size < entries.size) TextButton(onClick = { memory.whole = memory.whole + id }) { Label("Show all ${entries.size}") }
    }
}

/**
 * Whether [q] (lower case) is anywhere in what the entry holds that may be
 * looked for: its name, username, websites, notes, and its extra fields'
 * names and shown values. Never a password or a hidden field's value: a row
 * appearing as a secret is typed would say what the secret is.
 */
internal fun EntryHistory.matches(q: String): Boolean = com.eumeter.keys.core.Kinds.matches(current, q)

/**
 * One entry on a list. A tap opens it; a login's username and password are
 * copied from the row itself (2026-11-22: three taps each before), the
 * password after the same check as showing it. [lit]: the row the keyboard
 * acts on.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun EntryRow(h: EntryHistory, model: LockModel? = null, lit: Boolean = false, copies: Boolean = true, onClick: () -> Unit) {
    val c = h.current
    // the row the arrow keys are on is scrolled to (2026-12-23: it could be walked out of sight)
    val view = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    // (only when the keys MOVE to it: the row that is lit as the page arrives is the first one, and scrolling to it
    // put a list the person had scrolled back at its top on every return from an entry; seen in the real window, 2026-12-24)
    val arriving = remember { booleanArrayOf(true) }
    LaunchedEffect(lit) { if (lit && !arriving[0]) runCatching { view.bringIntoView() }; arriving[0] = false }
    Row(Modifier.fillMaxWidth().bringIntoViewRequester(view)
        .background(if (lit) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer, EuShapes.Card)
        .clickable(onClick = onClick).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // a favourite's star, small and plain: it is the person's own mark, not news
                if (c.favourite) {
                    Icon(Icons.Filled.Star, contentDescription = "Favourite", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.width(5.dp))
                }
                Text(c.title.ifBlank { "(no name)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                // shared: a small plain mark with whom (the person's own doing or long known: never in the accent)
                if (h.share != null && model != null) model.vault.share(h.share)?.let { v ->
                    androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                    Icon(Icons.Outlined.Share, contentDescription = "Shared", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
                    androidx.compose.foundation.layout.Spacer(Modifier.width(3.dp))
                    Text(sharedWith(model, v), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val tabled = com.eumeter.keys.core.Kinds.isTabled(c.kind)
            val sub = when {
                c.kind == EntryVersion.KIND_NOTE -> ""
                c.kind == EntryVersion.KIND_MADE -> "Made " + madeWhen(c.at)
                // a kind of the table: its own line, and an expiry that is near or past, said plainly
                tabled -> listOfNotNull(com.eumeter.keys.core.Kinds.rowLine(c).takeIf { it.isNotBlank() },
                    com.eumeter.keys.core.Kinds.expiry(c, java.time.LocalDate.now())?.short).joinToString("  · ")
                c.user.isNotBlank() -> c.user
                else -> c.urls.firstOrNull().orEmpty()
            } + if (c.totp.isNotBlank()) "  · code" else ""
            if (sub.isNotBlank()) Text(sub.trim(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (model != null && copies && c.kind != EntryVersion.KIND_NOTE) {
            if (c.user.isNotBlank() && (!tabledKind(c.kind) || com.eumeter.keys.core.Kinds.of(c.kind)?.has(com.eumeter.keys.core.Kinds.Slot.USER) == true)) RowCopy("User", "Copy the username") { model.used(h.uid); model.copy(c.user, sensitive = false, what = "Username copied") }
            if (c.password.isNotBlank()) RowCopy("Password", "Copy the password") {
                model.launch { if (model.confirmSecret()) { model.used(h.uid); model.copy(c.password, sensitive = true, what = "Password copied") } }
            }
        } else androidx.compose.foundation.layout.Spacer(Modifier.padding(end = 10.dp))
    }
}

/** When a password was made, as the history says its times (the day alone while the clock is hidden). */
internal fun madeWhen(at: Long): String =
    com.eumeter.look.EuClock.fullDate(at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at)))

/** A row's copy button: the copy icon WITH its word — two bare copy icons side by side say nothing. */
@Composable
private fun RowCopy(word: String, what: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        modifier = Modifier.semantics { contentDescription = what }) {
        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.width(3.dp))
        Text(word, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
    }
}

// ---- every one-time code at once ------------------------------------------------

/**
 * Codes: every login that makes a one-time code, with the code now, in threes,
 * and the seconds it has left — a tap copies it as a secret (2026-11-22: a
 * code could only be seen inside its entry). Most recently used first.
 */
@Composable
fun CodesScreen(model: LockModel, back: () -> Unit, open: (String) -> Unit, bringIn: (() -> Unit)? = null) {
    val scan = model.platform.codeScanner { model.offerCode(it) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis() / 1000; delay(1000) } }
    val entries = model.vault.kept
    val withCode = remember(entries, model.record?.recent) { model.byUse(entries).mapNotNull { h -> Totp.parse(h.current.totp)?.let { h to it } } }
    val can = !model.readOnly
    Page("Codes", onBack = back) {
        if (withCode.isEmpty()) {
            Text("No authenticator codes yet", style = MaterialTheme.typography.titleMedium)
            Hint("Sites that ask for six digits after your password show a QR code (or a setup key) when you switch two-step sign-in on. " +
                "Give it to eusafe, and the digits appear here.")
        }
        if (scan != null) FilledTonalButton(onClick = scan, enabled = can, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Outlined.QrCodeScanner, "Scan a QR code") }
        if (withCode.isEmpty()) Hint((if (scan != null) "Or by hand: open" else "Open") +
            " a login, press Edit, and paste the setup key into \"Authenticator code\". A new login works too: Add a login on home.")
        for ((h, spec) in withCode) {
            val code = Totp.code(spec, now)
            val left = Totp.secondsLeft(spec, now)
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, EuShapes.Card)
                .clickable { model.used(h.uid); model.copy(code, sensitive = true, what = "Code copied") }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(h.current.title.ifBlank { spec.issuer ?: "(no name)" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val who = h.current.user.ifBlank { spec.account.orEmpty() }
                    if (who.isNotBlank()) Text(who, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(code.chunked(3).joinToString(" "), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                }
                Text("$left s", color = if (left <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                TextButton(onClick = { open(h.uid) }) { Label("Open") }
            }
        }
        if (withCode.isNotEmpty()) Hint("A tap copies the code; it is cleared from the clipboard like a password." +
            (if (scan == null) " To add another: open a login, press Edit, and paste the setup key into \"Authenticator code\"." else ""))
        // (docs/EUSAFE.md §14.18) the codes another authenticator app makes, from that app's backup file
        if (bringIn != null && can) NavRow("Bring codes from another app", "From the backup file of Aegis, 2FAS and others. You see what comes in before anything is kept.", onClick = bringIn)
    }
}

// ---- a scanned one-time-code key ------------------------------------------------

/** What is said about a key or an export that came from outside eusafe, and about what an export held that was not taken: on plain values. */
internal object CodeWords {
    /** How many "not taken" lines are shown; an export's lines are its writer's, and a warning is not theirs to fill. */
    const val MAX_LINES = 6

    /** [from]: who handed it over, in words ([LockModel.codeFrom]). */
    fun linked(from: String, at: Long = 0L) = "eusafe did not read this code itself: it was handed to eusafe by $from" +
        (if (at <= 0L) "" else " at " + java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).let { "%02d:%02d".format(it.hour, it.minute) }) + ". " +
        "Another app or a page can hand over any key it likes. If you did not ask for it just now, or it is not the code you expected, don't take it."

    /** Said when a link comes from outside while another key waits for its answer. */
    const val SECOND = "Another one-time-code key was handed to eusafe and was not taken, because one is already waiting. Answer that one first, then open the other again."
    /** Said at the unlock, where a key came while eusafe was locked and waited too long. */
    const val LATE = "A one-time-code key was handed to eusafe while it was locked, more than a minute before you unlocked it. It was let go, in case it was not yours. If you asked for it, open it again now."
    fun offered(named: String) = if (named.isEmpty()) "It is a key for an authenticator code, with no name." else "It names itself: $named."

    /** The lines of what was not taken, at most [MAX_LINES] of them and the rest counted; null where there are none. */
    fun notTaken(skipped: List<String>): String? {
        if (skipped.isEmpty()) return null
        val more = skipped.size - MAX_LINES
        return "Not taken (the names are the export's own words):\n" + skipped.take(MAX_LINES).joinToString("\n") { "• $it" } +
            (if (more > 0) "\n• and $more more" else "")
    }
}

@Composable
fun PlaceCodeScreen(model: LockModel, key: OtpScan.Result.Key, into: (uid: String?) -> Unit, cancel: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val named = key.shown
    Page("Authenticator code", onBack = cancel) {
        Text(if (named.isEmpty()) "A key for an authenticator code." else "Key for: $named", style = MaterialTheme.typography.titleMedium)
        if (model.readOnly) { Warning("This vault was written by a newer eusafe; update eusafe to add to it."); return@Page }
        // (a key that came by a link: said to be one, and from whom; the safe answer is the button, FAMILY_UI §10)
        model.codeFrom?.let { from ->
            Warning(CodeWords.linked(from, model.codeAt))
            FilledTonalButton(onClick = cancel, modifier = Modifier.fillMaxWidth()) { Label("Don't take it") }
        }
        Hint("Which login does it belong to? Nothing is saved until you press Save there.")
        FilledTonalButton(onClick = { into(null) }, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Outlined.Add, "New login") }
        val logins = model.vault.logins
        if (logins.isNotEmpty()) {
            SearchField(query, { query = it }, "Or an existing login")
            val q = query.trim().lowercase()
            // The ones the code names come first; then the most recently used.
            val words = listOf(key.title, key.account).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            fun near(h: EntryHistory) = words.any { w -> h.current.title.lowercase().contains(w) || h.current.user.lowercase() == w }
            model.byUse(logins.filter { q.isEmpty() || it.matches(q) }).sortedByDescending(::near).forEach { h -> EntryRow(h) { into(h.uid) } }
        }
    }
}

/** An authenticator app's export, scanned: what it holds, and one button to add what isn't here yet. */
@Composable
fun PlaceBatchScreen(model: LockModel, batch: OtpScan.Result.Many, done: () -> Unit, cancel: () -> Unit) {
    val fresh = remember(batch, model.vault) { model.newInBatch(batch) }
    // Added: the batch is gone from the model; this page leaves for Codes.
    Page("Authenticator export", onBack = cancel) {
        Text("${counted(batch.keys.size, "code", "codes")} in this export" + (if (batch.part.isNotEmpty()) " (part ${batch.part})" else ""), style = MaterialTheme.typography.titleMedium)
        if (batch.part.isNotEmpty()) Warning("The authenticator app split its export over several QR codes. This is part ${batch.part}: scan the others too, one after the other.")
        if (model.readOnly) { Warning("This vault was written by a newer eusafe; update eusafe to add to it."); return@Page }
        batch.keys.forEach { k ->
            val here = fresh.none { it === k }
            Text("• " + k.shown.ifBlank { "(no name)" } + if (here) "  (already here)" else "",
                style = MaterialTheme.typography.bodyMedium, color = if (here) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
        model.codeFrom?.let { Warning(CodeWords.linked(it, model.codeAt)) }
        CodeWords.notTaken(batch.skipped)?.let { Warning(it) }
        if (fresh.isEmpty()) {
            Hint("Nothing new: every code in it is already in eusafe.")
            FilledTonalButton(onClick = done, modifier = Modifier.fillMaxWidth()) { Label("Show my codes") }
        } else {
            Hint("Each becomes a login of its own with its code; add its password later, or move the code into a login you have (Edit › Authenticator code).")
            Button(onClick = { model.addScannedBatch() }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Add ${counted(fresh.size, "code", "codes")}") }
            TextButton(onClick = cancel) { Label("Cancel") }
        }
        Hint("The codes keep working in the authenticator app too. Remove them there only once you have seen them work from eusafe.")
    }
}

// ---- one entry ----------------------------------------------------------------

@Composable
fun EntryScreen(model: LockModel, uid: String, back: () -> Unit, edit: (String) -> Unit, share: (() -> Unit)? = null) {
    val h = model.vault.entry(uid)
    if (h == null) { LaunchedEffect(uid) { back() }; return }
    val c = h.current
    var askDelete by remember { mutableStateOf(false) }
    LaunchedEffect(uid) { model.used(uid) }
    // With a keyboard: Ctrl+B copies this entry's username, Ctrl+Shift+C its password. Plain Ctrl+C is left alone:
    // everything on this page can be selected, and Ctrl+C must go on copying what was selected.
    val keys = LocalKeys.current
    val cur by androidx.compose.runtime.rememberUpdatedState(c)
    androidx.compose.runtime.DisposableEffect(uid) {
        val door: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { ev ->
            val ctrl = ev.isCtrlPressed || ev.isMetaPressed
            when {
                ctrl && ev.key == Key.B && cur.user.isNotBlank() -> { model.copy(cur.user, sensitive = false, what = "Username copied"); true }
                ctrl && ev.isShiftPressed && ev.key == Key.C && cur.password.isNotBlank() -> {
                    model.launch { if (model.confirmSecret()) model.copy(cur.password, sensitive = true, what = "Password copied") }; true
                }
                else -> false
            }
        }
        keys.page = door
        onDispose { if (keys.page === door) keys.page = null }
    }
    Page(c.title.ifBlank { "(no name)" }, onBack = back, actions = {
        val organised = organisedKind(c.kind)
        if (!h.deleted && !model.readOnly && organised)
            IconAction(if (c.favourite) Icons.Filled.Star else Icons.Outlined.StarBorder, if (c.favourite) "Favourite: take the star off" else "Make it a favourite",
                onClick = { model.mark(uid) { it.copy(favourite = !it.favourite) } },
                tint = if (c.favourite) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        if (!h.deleted && organised && share != null) IconAction(Icons.Outlined.Share, if (h.share != null) "Shared: with whom" else "Share", onClick = share)
        if (!h.deleted && !model.readOnly) {
            // The editor shows everything the entry holds: the same check as showing a password.
            IconAction(Icons.Outlined.Edit, "Edit", onClick = { model.launch { if (model.confirmSecret()) edit(c.kind) } })
            IconAction(Icons.Outlined.Delete, "Delete", onClick = { askDelete = true }, tint = MaterialTheme.colorScheme.error)
        }
    }) {
        if (h.deleted) {
            Warning("Deleted. Every version is still kept. Restore brings it back.")
            FilledTonalButton(onClick = { model.undelete(uid, h.place) }, enabled = !model.readOnly) { Label("Restore") }
        }
        if (!h.deleted && c.archived) {
            Warning("Archived. It is out of your lists and is never offered for filling. Nothing of it is gone.")
            FilledTonalButton(onClick = { model.archive(uid, false) }, enabled = !model.readOnly) { IconLabel(Icons.Outlined.Unarchive, "Put back") }
        }
        // an entry of a shared collection says so, and who wrote what it holds now
        h.share?.let { model.vault.share(it) }?.let { v ->
            val by = c.json.optString("by").let { k -> v.keyLines.values.flatMap { it.members }.firstOrNull { it.eKey == k } }
            Hint("Shared in \u201c${v.name}\u201d" + (by?.let { ". Last changed by ${model.nameOf(it)}" } ?: "") + ".")
            if (uid in model.vault.unsure) Warning("Another collection you left claimed this entry too, and you have not said yet that this is the right one: it is not filled, and it cannot be changed. The front page shows who made each.")
        }
        val shown = if (h.deleted) h.versions.lastOrNull { !it.deleted } ?: c else c
        val kind = com.eumeter.keys.core.Kinds.of(shown.kind)?.takeIf { tabledKind(it.id) }
        // A password eusafe made here and holds: said as what it is, with the one thing left to do.
        if (shown.kind == EntryVersion.KIND_MADE) {
            Hint("Made for ${shown.title.ifBlank { "a site" }}, ${madeWhen(shown.at)}. Kept since it was filled or copied; not yet a login." +
                (if (com.eumeter.keys.core.Made.earlier(h).isNotEmpty()) " The ones made before it are in its history." else ""))
            if (!h.deleted && !model.readOnly) FilledTonalButton(onClick = { model.launch { if (model.confirmSecret()) edit(EntryVersion.KIND_LOGIN) } }) { Label("Save as a login") }
        }
        // A kind of the table (Wi-Fi, a card, an identity …): its fields as the table names them, then whatever else the line holds.
        if (kind != null) KindRows(model, kind, shown)
        else {
        if (shown.user.isNotBlank()) ValueRow(model, "Username", shown.user, secret = false)
        if (shown.password.isNotBlank()) ValueRow(model, "Password", shown.password, secret = true)
        Totp.parse(shown.totp)?.let { TotpRow(model, it) }
        shown.urls.forEach { ValueRow(model, "Website", it, secret = false) }
        shown.fields.forEach { ValueRow(model, it.name.ifBlank { "Field" }, it.value, secret = it.hidden) }
        }
        // An SSH private key in a field (docs/EUSAFE.md §14.21): its public half and fingerprint, which are what a server
        // or a git host asks for and are no secret; or why eusafe cannot read it.
        when (val k = remember(shown) { runCatching { com.eumeter.keys.core.SshKeys.of(shown) }.getOrNull() }) {
            is com.eumeter.keys.core.SshKeys.Read.Ok -> {
                ValueRow(model, "SSH public key (${k.key.kindWords}): give this to the server or git host", k.key.publicLine(shown.title.ifBlank { k.key.comment }), secret = false)
                ValueRow(model, "Its fingerprint", k.key.fingerprint, secret = false)
            }
            is com.eumeter.keys.core.SshKeys.Read.No -> Hint("The private key here is kept, but eusafe cannot use it for ssh: ${k.why}.")
            null -> Unit
        }
        // A secret that is not a login is its text: hidden until asked for, like a password.
        if (kind != null) Unit
        else if (shown.kind == EntryVersion.KIND_NOTE) {
            if (shown.notes.isNotBlank()) ValueRow(model, "Secret", shown.notes, secret = true)
        } else if (shown.notes.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notes", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconAction(Icons.Outlined.ContentCopy, "Copy the notes", onClick = { model.copy(shown.notes, sensitive = true) })
            }
            SelectionContainer { Text(shown.notes) }
        }
        // what the known-breach check found for the password it has now (nothing when never asked)
        if (!h.deleted && organisedKind(c.kind)) BreachLine(model, h)
        if (model.platform.hasKeyboard && (shown.user.isNotBlank() || shown.password.isNotBlank()))
            Text("Ctrl+B copies the username · Ctrl+Shift+C the password · Esc goes back", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // how it is organised: its tags, and putting it away
        if (!h.deleted && organisedKind(c.kind)) OrganiseRows(model, h)
        // its passkeys (docs/EUSAFE.md §14.10): the site, the account, made, last used; never the key
        PasskeysSection(model, h)
        // the files kept with it (not offered on what eusafe holds for itself: a made password, a site's settings)
        if (organisedKind(c.kind) || h.fileSet.kept.isNotEmpty()) FilesSection(model, h)
        HistorySection(model, h)
        // what it was in this vault before it was shared: its history from then, here and not under Deleted
        model.vault.before(h)?.let { was ->
            Fold("Before it was shared (${counted(was.versions.count { !it.deleted }, "version", "versions")})", "Its earlier history in your own vault") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    was.versions.filter { !it.deleted }.asReversed().forEach { v ->
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, EuShapes.Small).padding(10.dp)) {
                            SelectionContainer { Text(madeWhen(v.at) + " · " + v.title.ifBlank { "(no name)" } + (if (v.user.isNotBlank()) " · ${v.user}" else ""), style = MaterialTheme.typography.bodySmall) }
                            if (v.password.isNotBlank()) ValueRow(model, "Password then", v.password, secret = true)
                        }
                    }
                }
            }
        }
    }
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Delete \"${c.title.ifBlank { "(no name)" }}\"?") },
        text = { Text("It moves to Deleted, where every version stays and it can be restored at any time.") },
        confirmButton = { TextButton(onClick = { askDelete = false; model.delete(uid, h.place) }) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askDelete = false }) { Label("Cancel") } },
    )
}

/**
 * One value with its copy icon. A [secret] one is drawn as dots until the
 * eye is pressed; showing or copying it asks [LockModel.confirmSecret] first.
 */
@Composable
fun ValueRow(model: LockModel, label: String, value: String, secret: Boolean, shownAs: String = value, copied: String = value) {
    var show by remember(value) { mutableStateOf(!secret) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                // [shownAs]: the value as it reads best (a card number in fours); [copied]: as a box takes it
                if (show) SelectionContainer { Text(shownAs, fontFamily = if (secret) FontFamily.Monospace else null) }
                else Text("••••••••••", fontFamily = FontFamily.Monospace)
            }
            if (secret) IconAction(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (show) "Hide" else "Show", onClick = {
                if (show) show = false else model.launch { if (model.confirmSecret()) show = true }
            })
            IconAction(Icons.Outlined.ContentCopy, "Copy", onClick = {
                if (!secret) model.copy(copied, sensitive = false)
                else model.launch { if (model.confirmSecret()) model.copy(copied, sensitive = true) }
            })
        }
    }
}

@Composable
fun TotpRow(model: LockModel, spec: Totp.Spec) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(spec) { while (true) { now = System.currentTimeMillis() / 1000; delay(1000) } }
    val code = Totp.code(spec, now)
    Column(Modifier.fillMaxWidth()) {
        Text("Authenticator code" + (spec.issuer?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SelectionContainer {
                    Text(code.chunked(3).joinToString(" "), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                }
            }
            Text("${Totp.secondsLeft(spec, now)} s", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            IconAction(Icons.Outlined.ContentCopy, "Copy the code", onClick = { model.copy(code, sensitive = true, what = "Code copied") })
        }
    }
}

@Composable
private fun HistorySection(model: LockModel, h: EntryHistory) {
    var open by remember { mutableStateOf(false) }
    if (h.versions.size < 2) return
    HorizontalDivider()
    TextButton(onClick = { open = !open }) {
        IconLabel(Icons.Outlined.History, (if (open) "Hide" else "Show") + " history (${counted(h.versions.size, "version", "versions")})")
    }
    if (!open) return
    // the clock hidden (eu-look EuClock; docs/FAMILY_UI.md §15): the day a version was made, not its time
    val clockHidden = com.eumeter.look.EuClock.hidden
    val time = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    h.versions.asReversed().forEachIndexed { i, v ->
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, EuShapes.Small).padding(10.dp)) {
            SelectionContainer {
                Column {
                    Text(com.eumeter.look.EuClock.fullDate(v.at, time.format(Date(v.at))) + (if (i == 0) " · current" else "") + (if (v.deleted) " · deleted" else ""),
                        style = MaterialTheme.typography.labelMedium)
                    if (!v.deleted) Text(v.title.ifBlank { "(no name)" } + (if (v.user.isNotBlank()) " · ${v.user}" else ""), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!v.deleted) {
                if (v.password.isNotBlank()) ValueRow(model, "Password then", v.password, secret = true)
                if (i != 0 && !model.readOnly) TextButton(onClick = { model.restore(v, h.place) }) { Label("Make this the current version") }
            }
        }
    }
}

// ---- editing ------------------------------------------------------------------

@Composable
fun EditScreen(model: LockModel, uid: String?, kind: String, code: OtpScan.Result.Key? = null, resume: EntryDraft? = null, first: Boolean = false, done: (String?) -> Unit) {
    // A password made for a site and held ("made") is edited INTO a login: saving this editor is the person's yes.
    val fromMade = remember(uid) { uid?.let { model.vault.entry(it)?.current?.kind } == EntryVersion.KIND_MADE }
    val start = remember(uid) {
        uid?.let { model.vault.entry(it)?.current }?.let { EntryDraft.of(it) }?.let { if (it.kind == EntryVersion.KIND_MADE) it.copy(kind = EntryVersion.KIND_LOGIN) else it }
            ?: EntryDraft(kind = resume?.kind ?: kind)
    }
    // remember, never rememberSaveable: saved state can be written to disk by the system (in plain text).
    // [resume]: what this editor held when the vault locked, opened again with the vault's key.
    var title by remember { mutableStateOf(resume?.title ?: start.title.ifBlank { code?.title.orEmpty() }) }
    var user by remember { mutableStateOf(resume?.user ?: start.user.ifBlank { code?.account.orEmpty() }) }
    var password by remember { mutableStateOf(resume?.password ?: start.password) }
    // After a lock the password starts hidden again, whatever it was before.
    var showPassword by remember { mutableStateOf(uid == null && resume == null) }
    var urls by remember { mutableStateOf((resume?.urls ?: start.urls).joinToString("\n")) }
    var totp by remember { mutableStateOf(resume?.totp ?: code?.text ?: start.totp) }
    var notes by remember { mutableStateOf(resume?.notes ?: start.notes) }
    var fields by remember { mutableStateOf(resume?.fields ?: start.fields) }
    // Which hidden fields are shown while editing (by position; memory only, like the password's eye).
    var shownFields by remember { mutableStateOf(emptySet<Int>()) }
    var generating by remember { mutableStateOf(false) }
    val isNote = start.kind == EntryVersion.KIND_NOTE
    // A kind of the table (Wi-Fi, a card, an identity …): its fields come from the table; a login and the other
    // secret keep the editor they had.
    val kindDef = com.eumeter.keys.core.Kinds.of(start.kind)?.takeIf { tabledKind(it.id) }
    val isLogin = !isNote && kindDef == null

    // A key scanned from here (or handed over by the phone's scanner meanwhile) lands in this login.
    val scan = if (!isLogin) null else model.platform.codeScanner { model.offerCode(it) }
    val scanned = model.scannedCode
    LaunchedEffect(scanned) {
        // ONLY THE PERSON'S OWN SCAN, started from this editor, lands here by itself. A key handed over from outside
        // (a link any app or page can send) is offered below and taken by a yes (2026-12-24, docs/EUSAFE.md §14.46).
        if (scanned != null && isLogin && model.codeFrom == null) {
            totp = scanned.text
            if (title.isBlank()) title = scanned.title
            if (user.isBlank()) user = scanned.account
            model.dropCode()
        }
    }

    // LEAVING ASKS WHEN SOMETHING WAS TYPED (2026-11-21): Back used to drop the editor at once, so a
    // generated password already given to a site could be lost with one stray Back. Memory only, as before.
    val draftNow = EntryDraft(start.kind, title.trim(), user.trim(), password, urls.lines(), notes, totp, fields).normalized()
    // What counts as "nothing changed": the entry as it was (a resumed editor is compared with that, not with itself).
    val initial = remember(uid) {
        if (resume == null) draftNow
        else EntryDraft(start.kind, start.title.trim(), start.user.trim(), start.password, start.urls, start.notes, start.totp, start.fields).normalized()
    }
    var askLeave by remember { mutableStateOf(false) }
    // Closing by the person's choice (saved or left): nothing of this editor is kept.
    val close: (String?) -> Unit = { model.editorClosed(); done(it) }
    val leave: () -> Unit = { if (draftNow != initial) askLeave = true else close(null) }

    // KEPT THROUGH A LOCK (2026-11-21): when the vault locks (30 s away, idle, Lock now) or the window
    // goes, the model seals what is typed here with the vault's key and puts it back after the unlock.
    // Only changed text is kept; as typed, so it reopens exactly.
    val changed by androidx.compose.runtime.rememberUpdatedState(draftNow != initial)
    val raw by androidx.compose.runtime.rememberUpdatedState(EntryDraft(start.kind, title, user, password, urls.lines(), notes, totp, fields))
    val now = remember(uid) { { if (changed) LockModel.EditorNow(uid, raw) else null } }
    androidx.compose.runtime.DisposableEffect(now) {
        model.editorOpened(now)
        onDispose { model.editorGone(now) }
    }

    val canSave = !model.busy && !model.readOnly && (title.isNotBlank() || password.isNotBlank() || notes.isNotBlank() || totp.isNotBlank() ||
        (kindDef != null && (user.isNotBlank() || fields.any { it.value.isNotBlank() })))
    // a kind of the table is saved as the table has it: named after its naming field when no name was typed, its hidden fields hidden
    // (where the entry was when this editor opened: a save lands there or nowhere, docs/EUSAFE.md §14.48)
    val openedIn = remember(uid) { uid?.let { model.vault.entry(it)?.place } }
    val saveNow = { model.save(uid, com.eumeter.keys.core.Kinds.finished(EntryDraft(start.kind, title.trim(), user.trim(), password, urls.lines(), notes, totp, fields)), openedIn) { close(it) } }
    // Save is in the bar, always in reach (2026-11-22: it was the last thing on a long scrolling form), and at the end too.
    Page(if (uid == null) (if (first) (if (isNote) "Your first secret" else "Your first login") else if (isNote) "Keep something safe" else kindDef?.one ?: "New login") else if (fromMade) "Save as a login" else "Edit", onBack = leave, actions = {
        FilledTonalButton(onClick = saveNow, enabled = canSave, modifier = Modifier.padding(end = 8.dp)) { Label("Save") }
    }) {
        if (model.readOnly) Warning("This vault was written by a newer eusafe. Nothing can be saved until eusafe is updated.")
        // THE FIRST ENTRY OF A NEW VAULT: where the person is, and the way past it, before any empty field
        if (first) Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, EuShapes.Card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("eusafe is set up", style = MaterialTheme.typography.titleMedium)
            Hint(if (isNote) "Here you can keep your first secret: give it a name, put it in, and Save. Or skip this and see what eusafe holds."
                else "Here you can add your first login: fill in what you have, and Save. Or skip this and see what eusafe holds; “Bring in passwords” is there too.")
            TextButton(onClick = leave) { Label("Skip for now") }
        }
        com.eumeter.look.EuOutlinedTextField(title, { title = it }, label = { Label(if (isNote) "What it is" else "Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (kindDef != null) {
            if (uid == null && kindDef.nameFrom != null) Hint("Left empty, the name is taken from \"${kindDef.nameFrom}\".")
            KindFields(model, kindDef, secrets = fields.filter { it.hidden }.map { it.name }.toSet(),
                value = { f -> when (f.slot) {
                    com.eumeter.keys.core.Kinds.Slot.USER -> user; com.eumeter.keys.core.Kinds.Slot.PASSWORD -> password
                    com.eumeter.keys.core.Kinds.Slot.URLS -> urls; com.eumeter.keys.core.Kinds.Slot.NOTES -> notes
                    com.eumeter.keys.core.Kinds.Slot.TOTP -> totp
                    com.eumeter.keys.core.Kinds.Slot.FIELD -> fields.firstOrNull { it.name == f.name }?.value.orEmpty()
                } },
                onChange = { f, v -> when (f.slot) {
                    com.eumeter.keys.core.Kinds.Slot.USER -> user = v; com.eumeter.keys.core.Kinds.Slot.PASSWORD -> password = v
                    com.eumeter.keys.core.Kinds.Slot.URLS -> urls = v; com.eumeter.keys.core.Kinds.Slot.NOTES -> notes = v
                    com.eumeter.keys.core.Kinds.Slot.TOTP -> totp = v
                    com.eumeter.keys.core.Kinds.Slot.FIELD -> {
                        // "More fields" below keeps its eyes by position: they follow when a field of the kind comes or goes above them
                        val before = fields
                        fields = com.eumeter.keys.core.Kinds.withField(fields, kindDef, f, v)
                        if (fields.size != before.size) shownFields = shownFields.mapNotNull { i -> before.getOrNull(i)?.let { old -> fields.indexOfFirst { it === old }.takeIf { it >= 0 } } }.toSet()
                    }
                } },
                startShown = uid == null && resume == null, onGenerate = { generating = true })
        } else if (!isNote) {
            com.eumeter.look.EuOutlinedTextField(user, { user = it }, label = { Label("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            // (a secret to the keyboard too, shown or dotted: SecretBox)
            SecretBox(password, { password = it }, "Password", shown = showPassword,
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RevealToggle(showPassword) { showPassword = !showPassword }
                        // Copied as a secret, cleared again like any other (selecting the text left it on the clipboard for good).
                        if (password.isNotEmpty()) IconAction(Icons.Outlined.ContentCopy, "Copy the password", onClick = { model.copy(password, sensitive = true, what = "Password copied") })
                    }
                })
            TextButton(onClick = { generating = true }) { Label("Generate…") }
            com.eumeter.look.EuOutlinedTextField(urls, { urls = it }, label = { Label("Websites (one per line)") }, minLines = 1, modifier = Modifier.fillMaxWidth())
            // What came from outside while this editor stood open: offered, never taken unasked.
            val linkedFrom = model.codeFrom
            if (scanned != null && linkedFrom != null) {
                Warning(CodeWords.linked(linkedFrom, model.codeAt) + " " + CodeWords.offered(scanned.shown))
                FilledTonalButton(onClick = { model.dropCode() }, modifier = Modifier.fillMaxWidth()) { Label("Don't take it") }
                TextButton(onClick = {
                    totp = scanned.text
                    if (title.isBlank()) title = scanned.title
                    if (user.isBlank()) user = scanned.account
                    model.dropCode()
                }) { Label("Put it in this login") }
            } else if (model.scannedBatch != null) Hint("An authenticator app's export is waiting. eusafe shows it once you have saved or left this login.")
            // (the setup key makes every code this login will ever have: shown as typed, and a secret to the keyboard)
            SecretBox(totp, { totp = it }, "Authenticator code (optional)", shown = true, mono = false,
                trailingIcon = if (scan == null) null else ({ IconAction(Icons.Outlined.QrCodeScanner, "Scan the QR code", scan) }))
            if (totp.isBlank()) {
                Hint("For sites that ask for six digits after the password: " + (if (scan != null) "scan the QR code the site shows, or paste its setup key." else "paste the setup key the site shows."))
                if (scan != null) TextButton(onClick = scan) { IconLabel(Icons.Outlined.QrCodeScanner, "Scan the QR code") }
            }
            if (totp.isNotBlank()) Hint(when {
                Totp.parse(totp) == null -> "Not recognised. Paste the setup key the site gave you" +
                    (if (scan != null) ", or scan its QR code." else ".")
                start.totp.isNotBlank() && totp.trim() != start.totp -> "Recognised. It replaces the key this login had; the old one stays in its history."
                else -> "Recognised. The code will show with this login."
            })
        }
        // The other secret's text is the stored "notes" field (the kind's stored value stays "note").
        if (kindDef != null) Unit
        else if (isNote) {
            SecretBox(notes, { notes = it }, "The secret", shown = true, singleLine = false, minLines = 3)
            Hint("A recovery code, a PIN, a card number, a key. It is hidden until you ask to see it.")
        } else com.eumeter.look.EuOutlinedTextField(notes, { notes = it }, label = { Label("Notes") }, minLines = 3, modifier = Modifier.fillMaxWidth())
        Text("More fields", style = MaterialTheme.typography.labelLarge)
        fields.forEachIndexed { i, f ->
            // a field of the kind has its box above; here are the entry's other fields
            if (kindDef != null && f.name in kindDef.fieldNames && fields.indexOfFirst { it.name == f.name } == i) return@forEachIndexed
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, EuShapes.Small).padding(8.dp)) {
                com.eumeter.look.EuOutlinedTextField(f.name, { v -> fields = fields.toMutableList().also { it[i] = f.copy(name = v) } },
                    label = { Label("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (f.hidden) SecretBox(f.value, { v -> fields = fields.toMutableList().also { it[i] = f.copy(value = v) } }, "Value", shown = i in shownFields, mono = false,
                    // A hidden field gets the password's own eye (2026-11-21: it could not be shown while editing).
                    trailingIcon = { RevealToggle(i in shownFields) { shownFields = if (i in shownFields) shownFields - i else shownFields + i } })
                else com.eumeter.look.EuOutlinedTextField(f.value, { v -> fields = fields.toMutableList().also { it[i] = f.copy(value = v) } },
                    label = { Label("Value") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.hidden, { v -> fields = fields.toMutableList().also { it[i] = f.copy(hidden = v) } })
                    Text("Hidden", modifier = Modifier.weight(1f), maxLines = 1)
                    IconAction(Icons.Outlined.Delete, "Remove this field", onClick = {
                        fields = fields.toMutableList().also { it.removeAt(i) }
                        shownFields = shownFields.filter { it != i }.map { if (it > i) it - 1 else it }.toSet()
                    },
                        tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        TextButton(onClick = { fields = fields + EntryVersion.Field("", "", true) }) { IconLabel(Icons.Outlined.Add, "Add a field") }
        FilledTonalButton(onClick = saveNow, enabled = canSave, modifier = Modifier.fillMaxWidth()) { Label("Save") }
        if (uid != null) Hint("Saving keeps the previous version in its history.")
    }
    if (generating) GeneratorDialog(onUse = { password = it; showPassword = true; generating = false }, onDismiss = { generating = false })
    if (askLeave) AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Leave without saving?") },
        text = { Text("What you typed here isn't kept. Save first to keep it" + (if (uid != null) "; the entry stays as it was." else ".")) },
        confirmButton = { TextButton(onClick = { askLeave = false; close(null) }) { Text("Leave", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askLeave = false }) { Label("Keep editing") } },
    )
}

/** The show/hide eye of a secret field in the editor: the password's and every hidden field's. */
@Composable
internal fun RevealToggle(shown: Boolean, onToggle: () -> Unit) =
    IconAction(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Hide" else "Show", onClick = onToggle)

/** What is made and how it is made: one page, in the editor's dialog and in the computer's panel at the tray. A new [seed] makes another; [made] is told each one. */
@Composable
fun GeneratorBody(seed: Int, modifier: Modifier = Modifier, made: (String) -> Unit) {
    var words by remember { mutableStateOf(false) }
    var length by remember { mutableStateOf(20f) }
    var count by remember { mutableStateOf(6f) }
    var upper by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    val value = remember(words, length.toInt(), count.toInt(), upper, digits, symbols, seed) {
        if (words) Generator.passphrase(count.toInt()) else Generator.password(length.toInt(), upper, digits, symbols)
    }
    androidx.compose.runtime.SideEffect { made(value) }
    // (scrolls by itself: neither the dialog's text slot nor the panel does; on a short screen the sliders would be cut off)
    Column(modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = !words, onClick = { words = false }, label = { Label("Characters") })
            FilterChip(selected = words, onClick = { words = true }, label = { Label("Words") })
        }
        if (words) {
            Text("${count.toInt()} words")
            Slider(count, { count = it }, valueRange = 4f..12f, steps = 7)
        } else {
            Text("${length.toInt()} characters")
            Slider(length, { length = it }, valueRange = 8f..64f, steps = 55)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(upper, { upper = it }); Text("Capitals") }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(digits, { digits = it }); Text("Digits") }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(symbols, { symbols = it }); Text("Symbols") }
        }
    }
}

@Composable
fun GeneratorDialog(onUse: (String) -> Unit, onDismiss: () -> Unit) {
    var seed by remember { mutableStateOf(0) }
    val value = remember { arrayOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate") },
        text = { GeneratorBody(seed) { value[0] = it } },
        confirmButton = { TextButton(onClick = { onUse(value[0]) }) { Label("Use") } },
        dismissButton = {
            Row {
                TextButton(onClick = { seed++ }) { Label("Another") }
                TextButton(onClick = onDismiss) { Label("Cancel") }
            }
        },
    )
}
