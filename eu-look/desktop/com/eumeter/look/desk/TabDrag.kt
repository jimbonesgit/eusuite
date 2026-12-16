@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.eumeter.look.desk

import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draganddrop.DragAndDropTransferable
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.unit.dp
import com.eumeter.desk.TabDragKind
import com.eumeter.desk.TabWire
import com.eumeter.look.FamilyTabsRules

/**
 * A tab pulled well out of its strip becomes a drag another family app can take. [carry]: what it carries (null:
 * it stays). [ended]: the drag is over, taken or not.
 *
 * WHERE IT LANDS. With eushell there ([me] given: this app's name), the tab is let go wherever the pointer is and
 * eushell says which family app's window that is; the tab is offered to that app over its socket. That is what
 * carries a tab between a program on XWayland (the JVM apps) and one on Wayland (eubrowser, eumail), which the
 * desktop's own drag and drop does not (docs/SHARED_TABS.md §3, §13). Without eushell: the desktop's drag and
 * drop, between programs that both take it.
 */
@Composable
fun Modifier.tabDragOut(key: Any, carry: () -> TabWire.Drag?, begun: (() -> Unit)? = null, me: String? = null, outside: (() -> Unit)? = null, ended: () -> Unit): Modifier {
    val what by rememberUpdatedState(carry)
    val over by rememberUpdatedState(ended)
    val begins by rememberUpdatedState(begun)
    // the same ones every time: new ones while the tab follows the pointer would begin the gesture again
    val drawn = remember<androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit> { { drawRoundRect(Color(0xFFFBB82E), Offset.Zero, Size(size.width, size.height), CornerRadius(8.dp.toPx())) } }
    val gesture = remember<suspend androidx.compose.foundation.draganddrop.DragAndDropSourceScope.() -> Unit>(key) { {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type != PointerEventType.Press || !e.buttons.isPrimaryPressed) continue
                val from = e.changes.first().position
                while (true) {
                    val m = awaitPointerEvent(PointerEventPass.Initial)
                    if (m.type == PointerEventType.Release || !m.buttons.isPrimaryPressed) break
                    val at = m.changes.first().position
                    if (!FamilyTabsRules.out(at.y - from.y, size.height.toFloat()) && kotlin.math.abs(at.y - from.y) < 1.6f * size.height) continue
                    val d = what() ?: break
                    if (me != null && com.eumeter.desk.EuShell.seen) {
                        begins?.invoke()
                        // held until let go, wherever that is (the pointer stays this window's while the button is down)
                        while (true) { val w = awaitPointerEvent(PointerEventPass.Initial); if (w.type == PointerEventType.Release || !w.buttons.isPrimaryPressed) break }
                        Thread({
                            val there = com.eumeter.desk.EuShell.under()
                            if (there != null && there != me) com.eumeter.desk.TabDoor.offer(there, d)
                            // let go over no family window (the desktop, another program): [outside] (a guest: back to its own app)
                            else if (there == null) outside?.invoke()
                            java.awt.EventQueue.invokeLater { over() }
                        }, "eu-tab-let-go").apply { isDaemon = true }.start()
                        break
                    }
                    // what covers the way (a guest's page, a window of its own) stands aside first: a drag begun with
                    // the pointer over another window ends at once
                    val aside = begins
                    if (aside != null) {
                        aside()
                        val letGo = withTimeoutOrNull(300) { var up = false; while (!up) { val w = awaitPointerEvent(PointerEventPass.Initial); up = w.type == PointerEventType.Release || !w.buttons.isPrimaryPressed }; true }
                        if (letGo != null) { over(); break }
                    }
                    startTransfer(DragAndDropTransferData(DragAndDropTransferable(TabDragKind(d)), listOf(DragAndDropTransferAction.Move),
                        dragDecorationOffset = Offset(20f, 12f), onTransferCompleted = { over() }))
                    break
                }
            }
        }
    } }
    return dragAndDropSource(drawn, gesture)
}

/** A family app's tab may be dropped here. */
@Composable
fun Modifier.tabDropTarget(take: (TabWire.Drag) -> Unit): Modifier {
    val now by rememberUpdatedState(take)
    val target = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val d = TabDragKind.read(event.awtTransferable) ?: return false
                now(d)
                return true
            }
        }
    }
    return dragAndDropTarget(shouldStartDragAndDrop = { runCatching { TabDragKind.carried(it.awtTransferable) }.getOrDefault(false) }, target = target)
}

/** The drag of a guest's tab out of a host's strip (on to a third app, or back home), the same in every host. */
object TabDragHelp {
    /** One of the app's own tabs dragged out of its strip, to another family app ([me]: this one's name). */
    @Composable
    fun tabDragOutOwn(key: Any, me: String, extras: com.eumeter.look.StripExtras, carry: () -> TabWire.Drag?): Modifier =
        Modifier.tabDragOut(key, carry, begun = { extras.dragging = true }, me = me) { extras.dragging = false; extras.dragsEnded++ }

    @Composable
    fun tabDragOutFor(host: HostTabs, extras: com.eumeter.look.StripExtras, id: String): Modifier =
        Modifier.tabDragOut(id, { host.dragOf(id) }, { extras.dragging = true }, me = host.app, outside = { host.giveBack(id) }) { extras.dragging = false; extras.dragsEnded++ }
}
