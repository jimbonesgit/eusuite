package com.eumeter.keys

import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import com.eumeter.keys.ui.OwnText

/**
 * The bar over a selection, eusafe's own (2026-12-25, the fifth read's finding 1). It holds what eusafe put there
 * (Copy, Paste, Cut, Select all, each only where the text allows it) and nothing else: no Share, no Web search,
 * no Translate, nothing that hands a selected secret to another app, whatever a later Compose or Android adds to
 * its own bar. The menu is emptied and filled again each time it is shown, so nothing added from outside stays.
 */
class OwnToolbar(private val view: View) : TextToolbar {
    private var mode: ActionMode? = null
    private var rect = Rect.Zero
    private var actions: Map<Int, () -> Unit> = emptyMap()
    override var status = TextToolbarStatus.Hidden; private set

    override fun showMenu(rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?) {
        this.rect = rect
        actions = offered(onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested)
        val m = mode
        if (m == null) { status = TextToolbarStatus.Shown; mode = view.startActionMode(callback, ActionMode.TYPE_FLOATING) } else m.invalidate()
    }

    override fun hide() { status = TextToolbarStatus.Hidden; mode?.finish(); mode = null }

    private val callback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean { fill(menu); return true }
        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean { fill(menu); return true }
        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val act = actions[item.itemId] ?: return false
            act(); mode.finish(); return true
        }
        override fun onDestroyActionMode(mode: ActionMode) { this@OwnToolbar.mode = null; status = TextToolbarStatus.Hidden }
        override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
            outRect.set(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    private fun fill(menu: Menu) {
        menu.clear()
        for (id in actions.keys) menu.add(0, id, id, WORDS.getValue(id)).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
    }

    companion object {
        const val COPY = 1; const val PASTE = 2; const val CUT = 3; const val ALL = 4
        /** Everything the bar can ever hold. */
        val WORDS = mapOf(COPY to android.R.string.copy, PASTE to android.R.string.paste, CUT to android.R.string.cut, ALL to android.R.string.selectAll)

        /** What one showing offers, in the bar's order: the actions the text gave, and no other. */
        fun offered(copy: (() -> Unit)?, paste: (() -> Unit)?, cut: (() -> Unit)?, all: (() -> Unit)?): Map<Int, () -> Unit> =
            listOf(COPY to copy, PASTE to paste, CUT to cut, ALL to all).mapNotNull { (id, f) -> f?.let { id to it } }.toMap(LinkedHashMap())
    }
}

/**
 * The root of each of eusafe's three activities: one clipboard and one selection bar for everything under it
 * ([OwnText], [OwnToolbar]). [copy] is the model's own copy of a secret.
 */
@Composable
fun OwnTextRoot(copy: (String) -> Unit, content: @Composable () -> Unit) {
    // (the bar is made for the window it is asked in: a dialog's own view, not the activity's)
    OwnText(copy, { val view = LocalView.current; remember(view) { OwnToolbar(view) } }, content)
}
