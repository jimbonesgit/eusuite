package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desk.FamilyTray
import com.eumeter.desk.PanelTone
import com.eumeter.desk.Pixmap
import com.eumeter.desk.StayTray
import com.eumeter.desk.TrayMark
import com.eumeter.keys.ui.EusafeMark
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.SecretField
import java.awt.image.BufferedImage
import kotlin.math.hypot

/**
 * What eusafe's tray icon says. ONE STATE, ONE SOURCE: the picture, the menu's first line, the lines under it and
 * the tooltip are all made from one of these, itself made from the model's own two facts ([SafeTray.state]).
 */
internal enum class SafeState {
    /** A vault is here and its key is NOT in memory. */
    LOCKED,
    /** The vault's key is in memory (or the words just typed are, on the page that offers a passphrase). */
    UNLOCKED,
    /** No vault on this computer yet: nothing to lock or unlock. */
    NO_VAULT,
    /** This computer's own record of the vault cannot be read ([LockModel.Screen.Damaged]): eusafe's window says what to do. */
    DAMAGED,
    /** eusafe has not read its record yet (the first moment of a start). */
    STARTING,
}

/**
 * EUSAFE IN THE TRAY: LOCKED OR UNLOCKED, AND THE QUICK WAY TO EITHER (docs/EUSAFE.md §14.35; Jim, 2026-12-23).
 *
 * The icon is eusafe's own mark, bitone like every family tray icon: as it is while locked (a closed padlock), and
 * with its arc of dots swung open while the vault is unlocked ([swung]); the menu, which the desktop draws, begins with the state in words and then offers the
 * one act that state has: Unlock… or Lock now. Open eusafe and Quit eusafe follow (eu-desk StayTray).
 *
 * WHAT IT CAN DO WITHOUT A SECRET: lock. Unlock… only brings up eusafe's own small box, where the passphrase is
 * typed and checked by the model's own unlock (the same counting of wrong tries, the same waits). Nothing of what is
 * kept is in the menu or the tooltip: no names, no counts.
 */
internal object SafeTray {
    /**
     * The state, from the model: [keyHeld] is true exactly while the vault's key is in memory (LockModel.keyHeld), so
     * a vault whose page already says locked but whose key a running save has not let go of yet is still UNLOCKED
     * here, and one whose key was wiped is never shown as unlocked, whatever page is up.
     */
    fun state(screen: LockModel.Screen, keyHeld: Boolean): SafeState = when {
        keyHeld || screen is LockModel.Screen.Quick -> SafeState.UNLOCKED
        screen is LockModel.Screen.Locked || screen is LockModel.Screen.Open -> SafeState.LOCKED
        screen is LockModel.Screen.Loading -> SafeState.STARTING
        screen is LockModel.Screen.Damaged -> SafeState.DAMAGED
        else -> SafeState.NO_VAULT
    }

    /** The first line of the menu; null: none. */
    fun words(s: SafeState): String? = when (s) {
        SafeState.LOCKED -> "eusafe is locked"
        SafeState.UNLOCKED -> "eusafe is unlocked"
        SafeState.NO_VAULT -> "eusafe has no vault on this computer yet"
        SafeState.DAMAGED -> "eusafe cannot read its record on this computer"
        SafeState.STARTING -> null
    }

    fun tooltip(s: SafeState): String = when (s) {
        SafeState.LOCKED -> "eusafe: locked"
        SafeState.UNLOCKED -> "eusafe: unlocked"
        else -> "eusafe"
    }

    const val UNLOCK = "Unlock\u2026"
    const val LOCK = "Lock now"
    const val FIND = "Find a login\u2026"

    /** The menu's lines above Open and Quit. */
    fun lines(s: SafeState, onUnlock: () -> Unit, onLock: () -> Unit, rest: String? = null, onFind: () -> Unit = {}, onOutside: () -> Unit = {}): List<FamilyTray.Item> = buildList {
        words(s)?.let { add(FamilyTray.Item.Line(it)) }
        // (questions from other programs rest: said here, where the person looks, instead of a window they did not ask for; AskRest)
        rest?.let { add(FamilyTray.Item.Line(it)) }
        // LOCKED AND UNLOCKED, THE SAME NUMBER OF LINES (Find greyed while locked): a menu left open while the state changes is
        // pressed by a line's number, and "Open eusafe" must not have become "Quit eusafe" by then (2026-12-29).
        // Pressed by a program that is not the tray, both lines are an ask from outside ([onOutside]).
        if (s == SafeState.LOCKED || s == SafeState.UNLOCKED) add(FamilyTray.Item.Action(FIND, enabled = s == SafeState.UNLOCKED, outside = onOutside, run = onFind))
        if (s == SafeState.LOCKED) add(FamilyTray.Item.Action(UNLOCK, outside = onOutside, run = onUnlock))
        if (s == SafeState.UNLOCKED) add(FamilyTray.Item.Action(LOCK, run = onLock))
    }

    /** Everything the icon says, handed over as one piece and in one order. */
    fun show(tray: StayTray, mark: BufferedImage?, s: SafeState, onUnlock: () -> Unit, onLock: () -> Unit, rest: String? = null, onFind: () -> Unit = {}, onOutside: () -> Unit = {}) {
        mark?.let { tray.picture(pixmaps(it, s)) }
        tray.tooltip(tooltip(s))
        tray.lines(lines(s, onUnlock, onLock, rest, onFind, onOutside))
    }

    /**
     * THE ICON FOLLOWS THE MODEL, IN ONE LANE AND IN ORDER: each state's picture, tooltip and menu are handed over
     * together before the next state is looked at, so the icon is never left on an older state than its words, nor
     * either on an older one than the vault. The first state puts the icon in the tray. Runs until cancelled.
     */
    suspend fun follow(model: LockModel, tray: StayTray, mark: BufferedImage?, onUnlock: () -> Unit, onLock: () -> Unit, said: (SafeState) -> Unit = {}, rest: () -> String? = { null }, onFind: () -> Unit = {}, onOutside: () -> Unit = {}) {
        // (both pictures are drawn before the first state is shown, so no change of state waits for a drawing)
        mark?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { pixmaps(it, SafeState.LOCKED); pixmaps(it, SafeState.UNLOCKED) } } }
        androidx.compose.runtime.snapshotFlow { state(model.screen, model.keyHeld) to rest() }.collect { (s, resting) ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { show(tray, mark, s, onUnlock, onLock, resting, onFind, onOutside); tray.set(true) }
                    .onFailure { System.err.println("eusafe tray: ${it.javaClass.simpleName}: ${it.message}") }
            }
            said(s)
        }
    }

    // ── the picture ───────────────────────────────────────────────────────────

    /**
     * LOCKED IS THE MARK AS IT IS: a padlock, the arc of dots its closed shackle. UNLOCKED IS THE SAME MARK WITH THAT
     * ARC SWUNG OPEN: mirrored about its right foot, the way a padlock's shackle turns round on its long leg and
     * stands open to the side. One foot stays over the body, the arc hangs out past the body's edge. Nothing is
     * added: no dot, ring or tick (three such signs were drawn and Jim rejected them, 2026-12-23: "just flip the dot
     * arc horizontally, like the way a lock piece rotates around. the dots are that part of the lock they can
     * unlock like that"). This is the tray's unlocked picture only; the app's mark and every other icon are untouched.
     *
     * [swung] makes it from the mark's own pixels: the body where it was, each pixel of the arc at its mirror place.
     * The open padlock is wider than the closed one, so it is drawn a little smaller to fit the same square; [grow]
     * thickens the arc's dots by that many of the mark's pixels, used only at a bar's small sizes, where a dot
     * drawn smaller than a pixel would break up (the dots then stand about as large as they do in the locked picture).
     */
    fun swung(mark: BufferedImage, grow: Int = 0): BufferedImage {
        val a = arc(mark) ?: return mark
        val w = mark.width; val h = mark.height
        val span = a.right + 1 - a.left
        val pivot = a.right + 1 - DOT * span      // the centre of the right foot's dot
        val out = BufferedImage(w + span + 2 * grow + 2, h, BufferedImage.TYPE_INT_ARGB)
        val ink = 0xFFFFFFFF.toInt()
        for (y in 0 until h) for (x in 0 until w) if (TrayMark.inMark(mark.getRGB(x, y))) {
            if (y >= a.split) { out.setRGB(x, y, ink); continue }
            val nx = Math.round(2 * pivot - x - 1).toInt()
            for (dy in -grow..grow) for (dx in -grow..grow) if (dx * dx + dy * dy <= grow * grow) {
                val px = nx + dx; val py = y + dy
                if (px in 0 until out.width && py in 0 until h) out.setRGB(px, py, ink)
            }
        }
        return out
    }

    /** The arc of dots in the mark: the row where the body begins ([split]: the first row that is mostly ink) and the arc's own width, above it. */
    internal class Arc(val split: Int, val left: Int, val right: Int)

    internal fun arc(mark: BufferedImage): Arc? {
        val count = IntArray(mark.height) { y -> (0 until mark.width).count { x -> TrayMark.inMark(mark.getRGB(x, y)) } }
        val wide = count.maxOrNull() ?: 0
        val split = (0 until mark.height).firstOrNull { wide > 0 && count[it] >= wide * 0.6 } ?: return null
        var left = Int.MAX_VALUE; var right = -1
        for (y in 0 until split) for (x in 0 until mark.width) if (TrayMark.inMark(mark.getRGB(x, y))) { if (x < left) left = x; if (x > right) right = x }
        return if (right < 0) null else Arc(split, left, right)
    }

    /** A dot's radius as a part of the arc's whole width, in the mark's own drawing (3.04 of 36.5). */
    private const val DOT = 0.0833

    /**
     * How much the arc's dots are thickened for a picture of [size]: nothing where a dot's radius is a good pixel
     * (32 points and up), a little at 22 and 24, most at 16; never by more than two fifths of the dot's own radius.
     */
    internal fun growFor(mark: BufferedImage, size: Int): Int {
        val a = arc(mark) ?: return 0
        val side = TrayMark.box(swung(mark))?.get(2) ?: return 0
        val r = DOT * (a.right + 1 - a.left)
        return Math.round(1.12 * side / size - r).toInt().coerceIn(0, Math.round(0.4 * r).toInt())
    }

    /** The tray's picture for [s] at [size], bitone (eu-desk TrayMark: every pixel the tone or nothing). */
    fun picture(mark: BufferedImage, s: SafeState, size: Int, white: Boolean): BufferedImage =
        if (s == SafeState.UNLOCKED) TrayMark.bitone(swung(mark, growFor(mark, size)), size, white) else TrayMark.bitone(mark, size, white)

    /** One picture per size the desktop is handed, for [s]. */
    fun pixmaps(mark: BufferedImage, s: SafeState, white: Boolean = !PanelTone.light()): List<Pixmap> {
        // DRAWN ONCE, KEPT: there are two pictures (the mark, and the mark swung open) in two tones. Drawing the open one
        // from the mark's pixels takes a good part of a second; drawn anew at every change, the icon said "unlocked"
        // for that long after a lock that followed an unlock closely (seen in SafeTrayTest, 2026-12-23).
        val key = Triple(System.identityHashCode(mark), s == SafeState.UNLOCKED, white)
        return drawn.getOrPut(key) { TrayMark.SIZES.map { TrayMark.pixmap(picture(mark, s, it, white)) } }
    }
    private val drawn = java.util.concurrent.ConcurrentHashMap<Triple<Int, Boolean, Boolean>, List<Pixmap>>()

    /** What the person's own click on the icon, or its menu's Unlock… and Find a login…, brings. */
    enum class Click { QUESTION, WAIT, WINDOW, PANEL }

    /**
     * With no passphrase here, no vault or a damaged record there is nothing a small panel can do, and while a new passphrase is being
     * chosen ([LockModel.Screen.Quick]) there is nothing to unlock: eusafe's window has the page for each.
     */
    fun click(screen: LockModel.Screen, keyHeld: Boolean, asking: Boolean, canType: Boolean): Click {
        val s = state(screen, keyHeld)
        return when {
            asking -> Click.QUESTION
            s == SafeState.STARTING -> Click.WAIT
            screen is LockModel.Screen.Quick || (s != SafeState.UNLOCKED && !asksInBox(s, canType)) -> Click.WINDOW
            else -> Click.PANEL
        }
    }

    // ── asked to lock or unlock, by the key's command ─────────────────────────

    /** The family socket's word for it (`eusafe --toggle-lock`). It carries nothing and nothing in it is read. */
    const val OP = "toggle-lock"
    const val ARG = "--toggle-lock"

    /** What the one key does in each state. */
    enum class Toggle { LOCK, ASK, OPEN, WAIT }

    fun toggle(s: SafeState): Toggle = when (s) {
        SafeState.UNLOCKED -> Toggle.LOCK
        SafeState.LOCKED -> Toggle.ASK
        SafeState.NO_VAULT, SafeState.DAMAGED -> Toggle.OPEN
        SafeState.STARTING -> Toggle.WAIT
    }

    /**
     * The family socket's answer to [OP]. NOTHING IN THE REQUEST IS READ (it is not even handed here): without a
     * secret this can only lock, or make eusafe ask for the passphrase in its own box. The answer says which of the
     * two it did, and nothing of the vault. [ask] is run by the caller's window thread. THE ANSWER "locked" IS TRUE
     * WHEN IT IS GIVEN (2026-12-24: it was given before the lock had run): the lock is asked here and the answer waits
     * until the key is out of memory; where running vault work still holds it after [LOCK_WAIT_MS], the answer is
     * "locking" (the page is locked, the key goes as that work ends).
     */
    fun asked(model: LockModel, lock: () -> Unit, ask: () -> Unit): org.json.JSONObject {
        val did = toggle(state(model.screen, model.keyHeld))
        var gone = true
        if (did == Toggle.LOCK) {
            lock()
            val until = System.nanoTime() + LOCK_WAIT_MS * 1_000_000
            while (model.keyHeld && System.nanoTime() < until) Thread.sleep(10)
            gone = !model.keyHeld
        } else ask()
        return com.eumeter.desk.FamilySocket.ok().put("did", when (did) { Toggle.LOCK -> if (gone) "locked" else "locking"; Toggle.OPEN -> "opened its window"; else -> "asks for the passphrase" })
    }
    const val LOCK_WAIT_MS = 3_000L

    /**
     * Enter (or Unlock) in the small box counts only once the box has had the keyboard for [ENTER_MS]: the box takes
     * the keyboard from whatever the person was typing into, and a line they were finishing there must not be taken
     * as a wrong passphrase and counted.
     */
    /**
     * The box asked for: (how many times it was SHOWN, how many times only BROUGHT FORWARD). Asked for while it is
     * up (a second program, the key pressed again), it is brought forward and nothing else: shown again it started
     * empty, and what the person was typing was gone (2026-12-24).
     */
    fun boxAsked(up: Boolean, shown: Int, raised: Int): Pair<Int, Int> = if (up) shown to raised + 1 else shown + 1 to raised

    /**
     * This computer opens the vault with a passphrase, as far as a look at the record's words goes: enough to put the box up before
     * anything is read properly. Only a hint: where the record says otherwise once read, the window's page takes the box's place.
     */
    fun boxAtStart(config: java.io.File): Boolean = runCatching { Regex("\"quick\"\\s*:\\s*\\{").containsMatchIn(java.io.File(config, "device.json").readText()) }.getOrDefault(false)

    fun enterCounts(sinceFrontMs: Long): Boolean = sinceFrontMs >= ENTER_MS
    const val ENTER_MS = LockModel.ASK_ARM_MS

    /**
     * Where the passphrase is asked for: eusafe's panel at the tray, whether or not its window is up (T33: Jim, 2026-12-28, "instead of
     * big whole panel new window needing to be forced up could drop down from the tray icon"). Only the window's locked page has the
     * words and a damaged PIN: with no passphrase here, it is the window.
     */
    fun asksInBox(s: SafeState, hasPassphrase: Boolean): Boolean = s == SafeState.LOCKED && hasPassphrase
}

/**
 * THE SMALL UNLOCK BOX: what the panel at the tray ([TrayPop], titled "Unlock eusafe" then) holds while eusafe is locked:
 * one field and nothing else of eusafe. What is typed goes to the model's own unlock ([LockModel.unlockTyped]): the same check, the same count of
 * wrong tries and the same waits as the window's locked page, said here in the same words. The field is empty every
 * time the box comes up; nothing is ever put into it but by the keyboard. A new [caret] asks for the caret again (the panel got the keyboard).
 */
@Composable
fun UnlockBox(model: LockModel, shown: Int, cancel: () -> Unit, inWindow: () -> Unit, raised: Int = 0, caret: Int = 0) {
    var secret by remember(shown) { mutableStateOf("") }
    androidx.compose.runtime.SideEffect { if (secret.isNotEmpty()) model.keys.typed = true }
    // (when it last came in front: each showing, and each time it was only brought forward again, which keeps what is typed)
    val frontAt = remember(shown, raised) { System.nanoTime() }
    // what is said in the error colour is this box's own try and nothing else of eusafe's
    var tried by remember(shown) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    // (Enter before the record is read, in the first moment of a start: kept, and done as soon as it is)
    var early by remember(shown) { mutableStateOf(false) }
    val go: () -> Unit = { if (model.screen is LockModel.Screen.Loading) early = secret.isNotEmpty() else if (secret.isNotEmpty() && !model.busy && SafeTray.enterCounts((System.nanoTime() - frontAt) / 1_000_000) && model.enterArmed()) { val s = secret.toCharArray(); secret = ""; model.notice = null; tried = true; model.unlockTyped(s) } }
    androidx.compose.runtime.LaunchedEffect(model.screen, early) {
        // (what keeps a stray Enter out, [SafeTray.ENTER_MS], is waited for here and not in vain)
        if (early && model.screen is LockModel.Screen.Locked) { while (!SafeTray.enterCounts((System.nanoTime() - frontAt) / 1_000_000) || !model.enterArmed()) kotlinx.coroutines.delay(20); early = false; go() }
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EusafeMark(36.dp)
            SelectionContainer { Text("eusafe is locked", style = MaterialTheme.typography.titleMedium) }
        }
        // why it is asked, when another program asked (eubrowser for a login box, ssh, the terminal command)
        model.attention?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) } }
        androidx.compose.runtime.SideEffect { Steps.once("box composed") }
        SecretField(secret, { if (secret.isEmpty()) Steps.at("first letter in the box"); secret = it; if (model.notice != null) model.notice = null }, model.typedLabel, focus = true, again = Triple(shown, caret, model.busy), onGo = go)
        if (tried) model.notice?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.error, modifier = Modifier.fillMaxWidth()) } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            TextButton(onClick = cancel) { Label("Cancel") }
            FilledTonalButton(onClick = go, enabled = secret.isNotEmpty() && !model.busy && !early) { Label(if (model.busy || early) "Opening\u2026" else "Unlock") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = inWindow) { Label("Open eusafe") }
            com.eumeter.keys.ui.QuitLine(model)
        }
    }
}
