package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuShapes

// What is typed to open eusafe, and the fresh proof asked before what matters most.

/**
 * THE KEYBOARD FOR ANYTHING SECRET (2026-12-24, docs/EUSAFE.md §14.45). A box that only draws dots is still an
 * ordinary text box to the phone's keyboard, which may learn its words, suggest them elsewhere and, with some
 * keyboards, send them away for "better suggestions". A box whose keyboard type is a password's is told apart by
 * every keyboard: nothing typed in it is learnt or suggested. Until this date the password box of a login's editor,
 * the hidden fields under "More fields" and the password box of "Save this login?" were ordinary text boxes.
 * Whether the text is SHOWN at the moment changes nothing here: shown or dotted, it is a secret to the keyboard.
 */
fun secretKeys(digits: Boolean = false, action: ImeAction = ImeAction.Default) = KeyboardOptions(
    capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None, autoCorrectEnabled = false,
    keyboardType = if (digits) KeyboardType.NumberPassword else KeyboardType.Password, imeAction = action)

/**
 * THE ONE BOX FOR A SECRET AMONG OTHER BOXES (a login's password, a one-time code's setup key, the text of a secret
 * note, a hidden field): its keyboard is always [secretKeys], so a new secret box cannot forget it, and it is
 * dotted unless [shown]. Every box in eusafe that hides its text is this one, [SecretField] (the PIN or passphrase)
 * or a kind's own box (KindScreens, by the same options); a test reads the sources and fails on any other
 * (eusafe SecretBoxesTest).
 */
@Composable
fun SecretBox(value: String, onChange: (String) -> Unit, label: String, shown: Boolean, modifier: Modifier = Modifier.fillMaxWidth(), singleLine: Boolean = true,
              minLines: Int = 1, digits: Boolean = false, mono: Boolean = true, trailingIcon: @Composable (() -> Unit)? = null) {
    com.eumeter.look.EuOutlinedTextField(value, onChange, label = { Label(label) }, singleLine = singleLine, minLines = minLines, modifier = modifier,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = secretKeys(digits),
        textStyle = if (mono) MaterialTheme.typography.bodyLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
        trailingIcon = trailingIcon)
}

/**
 * A field for a PIN or passphrase: hidden as typed, with the eye; the number
 * pad for a PIN of digits; Enter (and the keyboard's Done) does [onGo] — on
 * the desktop Enter did nothing, and the Unlock button had to be clicked.
 * [focus]: the caret is here as the page opens.
 */
@Composable
fun SecretField(value: String, onChange: (String) -> Unit, label: String, digits: Boolean = false, focus: Boolean = false, again: Any = Unit, onGo: (() -> Unit)? = null) {
    var show by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    // (again: a new value asks for the caret once more, as the window coming to the front does on the locked page)
    if (focus) LaunchedEffect(again) { runCatching { requester.requestFocus() } }
    com.eumeter.look.EuOutlinedTextField(
        value, onChange, label = { Label(label) }, singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = secretKeys(digits, if (onGo != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onGo?.invoke() }),
        trailingIcon = { RevealToggle(show) { show = !show } },
        modifier = Modifier.fillMaxWidth().focusRequester(requester).onPreviewKeyEvent { ev ->
            if (onGo != null && ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) { onGo(); true } else false
        },
    )
}

/**
 * A new PIN or passphrase, typed twice. [min] characters at least; [note] is
 * what the person should know before choosing; [between] sits above the button.
 */
@Composable
fun PassphrasePair(label: String, min: Int, note: String, confirmText: String, enabled: Boolean = true, between: @Composable () -> Unit = {}, onSet: (CharArray) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= min && a == b
    val go = { if (ok && enabled) { onSet(a.toCharArray()); a = ""; b = "" } }
    SecretField(a, { a = it }, label)
    SecretField(b, { b = it }, "The same again", onGo = go)
    Hint(when {
        a.isNotEmpty() && a.length < min -> "At least $min characters."
        b.isNotEmpty() && a != b -> "The two don't match."
        else -> note
    })
    between()
    FilledTonalButton(onClick = go, enabled = ok && enabled, modifier = Modifier.fillMaxWidth()) { Label(confirmText) }
}

/**
 * A FRESH proof, asked before what matters more than reading one password:
 * seeing the 24 words, changing how eusafe opens, exporting. Whatever opens
 * eusafe here is taken — the fingerprint, the PIN or passphrase — and only
 * where neither is set, the 24 words. [then] gets the phrase's bytes and
 * wipes them when done.
 */
@Composable
fun Reconfirm(model: LockModel, why: String, action: String = "Confirm", then: (ByteArray) -> Unit) {
    var secret by remember { mutableStateOf("") }
    var words by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    fun go(s: CharArray? = null, w: String? = null) {
        if (checking) return
        checking = true
        model.launch { try { model.fresh(s, w)?.let(then) } finally { checking = false } }
    }
    Hint(why)
    if (model.hasFinger) FilledTonalButton(onClick = { go() }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
        IconLabel(Icons.Outlined.Fingerprint, "$action with fingerprint")
    }
    if (model.hasTyped) {
        // (asked inside a question that came to the front by itself: an Enter landing with it is not a try, LockModel.enterArmed)
        val typed = { if (secret.isNotEmpty() && model.enterArmed()) { val s = secret.toCharArray(); secret = ""; go(s) } }
        SecretField(secret, { secret = it }, model.typedLabel, digits = model.typedIsDigits, onGo = typed)
        FilledTonalButton(onClick = typed, enabled = secret.isNotEmpty() && !checking, modifier = Modifier.fillMaxWidth()) { Label(action) }
    }
    if (!model.hasFinger && !model.hasTyped) {
        WordsField(words, { words = it }, "Your 24 words", minLines = 3)
        WordsFeedback(words)
        FilledTonalButton(onClick = { val w = words; words = ""; go(w = w) }, enabled = words.isNotBlank() && !checking, modifier = Modifier.fillMaxWidth()) { Label(action) }
    }
    if (checking) Hint("Checking…")
}

/**
 * A standing task on home: something left to do that puts what is kept at
 * risk until it is done. Said plainly, and the whole card is the button.
 */
@Composable
fun Task(icon: ImageVector, title: String, about: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, EuShapes.Card)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
    }
}
