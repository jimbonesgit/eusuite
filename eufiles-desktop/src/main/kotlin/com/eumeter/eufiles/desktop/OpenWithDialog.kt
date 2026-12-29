package com.eumeter.eufiles.desktop

import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.eumeter.desk.DesktopApps
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.OpenWithApp
import com.eumeter.ui.cabinet.OpenWithKind
import com.eumeter.ui.cabinet.OpenWithMenu

/** "OPEN WITH…" ON THE DESKTOP: the family's one menu (ui-core OpenWithMenu) over this computer's apps for the file's kind. */
@Composable
fun OpenWithDialog(lib: DesktopLibrary) {
    val ask = lib.openWithAsk ?: return
    val c = ask.choice
    val byId = c?.let { (it.forType + it.others).associateBy { a -> a.id } }.orEmpty()
    OpenWithMenu(
        fileName = ask.file.name,
        kind = c?.let { openWithKind(it) },
        onOpen = { a, always -> byId[a.id]?.let { lib.openWithApp(it, always) } },
        onClose = { lib.openWithAsk = null },
        // the same app, its tab in this window (docs/SHARED_TABS.md)
        extraRow = { a -> if (a.id == "euview.desktop" && lib.openInTabHere != null) FoldRow("${a.name}, in a tab here", detail = "", onClick = { lib.openAskedInTabHere() }) },
        scrollbar = { s -> com.eumeter.look.desk.EuScrollbar(androidx.compose.foundation.rememberScrollbarAdapter(s), Modifier.matchParentSize().wrapContentWidth(androidx.compose.ui.Alignment.End)) },
    )
}

/** A desktop's choice as the family's menu shows it. */
internal fun openWithKind(c: DesktopApps.Choice): OpenWithKind {
    fun app(a: DesktopApps.App) = OpenWithApp(a.id, a.name, a.comment.orEmpty())
    return OpenWithKind(c.mime, c.forType.map(::app), c.others.map(::app), c.default?.id)
}
