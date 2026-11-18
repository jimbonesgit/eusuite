package com.eumeter.eumessages

import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * THE TRAY PAGE: what waits, newest first. A tap opens one where it came
 * from (and lets it go from the tray); the cross lets one go unopened;
 * Clear lets them all go. Nothing here sounds or pops up.
 */
@Composable
fun TrayScreen(store: Store, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items = loaded(store, initial = null as List<Tray.Item>?) { Tray.items(context) }
    val only = loaded(store, initial = false) { Tray.onlyInBell(store) }
    val keep = loaded(store, initial = "off") { store.bellKeep }
    val since = loaded(store, initial = 0L) { Tray.since(store) }
    val where = loaded(store, initial = "") { store.roomHoldName }
    Column(Modifier.fillMaxSize()) {
        EuTopBar("The bell", back) {
            if (!items.isNullOrEmpty()) TextButton(onClick = { scope.launch(Dispatchers.IO) { Tray.clear(context) } }) { EuLabel("Clear") }
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(
            when {
                only && store.bellOnly -> "Notifications show only here, and the phone is kept quiet."
                only && where.isNotBlank() -> "Notifications show only here while in $where, since ${clock(context, since)}."
                keep == "all" -> "Every notification is kept here as well as arriving as usual."
                keep == "messages" -> "Messages are kept here as well as arriving as usual."
                else -> "Keeping nothing now (eumessages › Settings › eumeter's bell)."
            },
            style = MaterialTheme.typography.bodySmall, color = muted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        when {
            items == null -> {}
            items.isEmpty() -> Quiet("Nothing in the bell.", waiting = false)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { it ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            context.startActivity(Intent(context, HeldActivity::class.java).putExtra(HeldActivity.EXTRA_ID, it.id))
                        }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        AppIcon(it.pkg, 26)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(appLabel(context, it.pkg), style = MaterialTheme.typography.labelMedium, color = muted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(DateUtils.getRelativeTimeSpanString(it.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(), style = MaterialTheme.typography.labelSmall, color = muted)
                            }
                            SelectionContainer {
                                Column {
                                    if (it.title.isNotBlank()) Text(it.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (it.text.isNotBlank()) Text(it.text, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        IconButton(onClick = { scope.launch(Dispatchers.IO) { Tray.remove(context, listOf(it.id)) } }) {
                            Icon(Icons.Outlined.Close, "Let it go", Modifier.size(18.dp), tint = muted)
                        }
                    }
                }
            }
        }
    }
}
