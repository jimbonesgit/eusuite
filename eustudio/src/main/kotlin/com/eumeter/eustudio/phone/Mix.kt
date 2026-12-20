package com.eumeter.eustudio.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eustudio.Project
import com.eumeter.eustudio.studio.Studio
import com.eumeter.look.EuLabel

/** THE MIX: how loud each track is, where it stands between left and right, and which are silent. The whole song's level is last. */
@Composable
internal fun MixPage(s: Studio, p: Project) {
    if (p.tracks.isEmpty()) { Empty(Modifier.fillMaxSize(), "Nothing to balance yet", "When the song has tracks, here you set how loud each one is."); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Press Play, then move these while you listen.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (t in p.tracks) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                FilterChip(t.mute, { s.setTrack(t.copy(mute = !t.mute)) }, { EuLabel("Mute") })
                FilterChip(t.solo, { s.setTrack(t.copy(solo = !t.solo)) }, { EuLabel("Solo") })
            }
            Dial(s, "Level", t.gain, 0.0, 1.5, "", ::percent) { v -> s.setTrack(t.copy(gain = v), save = false) }
            Dial(s, "Left or right", t.pan, -1.0, 1.0, "", ::side) { v -> s.setTrack(t.copy(pan = v), save = false) }
            if (t.effects.isNotEmpty()) Text("Has effects, set on the computer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
        }
        Text("The whole song", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
        Dial(s, "Level", p.masterGain, 0.0, 1.5, "", ::percent) { v -> s.edit(save = false) { it.copy(masterGain = v) } }
        if (p.masterEffects.isNotEmpty()) Text("Has effects, set on the computer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
    }
}
