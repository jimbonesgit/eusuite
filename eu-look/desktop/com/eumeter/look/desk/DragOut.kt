@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.eumeter.look.desk

import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draganddrop.DragAndDropTransferable
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import com.eumeter.desk.DragOut

/**
 * THIS CAN BE DRAGGED OUT OF THE WINDOW, into another program or to another place in this one: the family's one
 * starter for a Compose window (eu-desk [DragOut] has the why of each part: the drop that lands on a dense screen,
 * copy unless Shift moves, what other programs read, the picture beside the pointer, the note of each drag).
 *
 * [app] is the program's own name ("eufiles"). [what] is asked once the pointer has really moved, with the keys held
 * then, and says what is carried ([DragOut.files], [DragOut.text]); null and the press stays a press.
 */
@Composable
fun Modifier.dragOut(app: String, what: (ctrl: Boolean, shift: Boolean) -> DragOut.Carried?): Modifier {
    val ask by rememberUpdatedState(what)
    return dragAndDropSource(drawDragDecoration = {}) {
        detectDragOut { ctrl, shift ->
            val c = ask(ctrl, shift) ?: return@detectDragOut
            DragOut.starting(app, c, ctrl && !c.copyOnly, shift && !c.copyOnly)
            val began = runCatching {
                startTransfer(DragAndDropTransferData(
                    transferable = DragAndDropTransferable(c.transfer),
                    // all three offered, so Shift (move) and Ctrl+Shift (link) work anywhere; DragOut makes copy the suggestion
                    // (offering copy alone left AWT's drag hanging under X: from a place never changed, the app's own drop
                    // copies and other programs are suggested a copy, as GNOME's Files does)
                    supportedActions = listOf(DragAndDropTransferAction.Copy, DragAndDropTransferAction.Move, DragAndDropTransferAction.Link),
                ))
            }.isSuccess
            if (began) DragOut.started(c) else DragOut.abandoned()
        }
    }
}

/**
 * A DRAG STARTS ONCE THE POINTER HAS REALLY MOVED (8 dp). Compose's own drag starts a mouse drag within a pixel, so a
 * click with the least tremble in it became a drag that went nowhere, and the thing was never opened.
 */
private suspend fun PointerInputScope.detectDragOut(start: (ctrl: Boolean, shift: Boolean) -> Unit) {
    val slop = 8 * density
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        while (true) {
            val e = awaitPointerEvent()
            val c = e.changes.firstOrNull { it.id == down.id } ?: break
            if (!c.pressed || c.isConsumed) break
            if ((c.position - down.position).getDistance() > slop) {
                c.consume(); start(e.keyboardModifiers.isCtrlPressed, e.keyboardModifiers.isShiftPressed); break
            }
        }
    }
}
