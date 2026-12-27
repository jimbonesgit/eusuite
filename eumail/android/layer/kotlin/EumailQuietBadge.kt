package net.thunderbird.feature.navigation.drawer.dropdown.ui.folder

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import net.thunderbird.components.ui.bolt.atom.text.TextLabelMedium
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.ui.common.labelForCount

/**
 * eumail (layer file, laid by eumail/android/apply.py into the drawer module; docs/EUMAIL.md §17; Jim,
 * 2026-12-08: "drafts can be numbered but … the bright orange makes it feel like action needed or new info when
 * there isnt"; 2026-12-09: "the only folder that should be the orange notif colour as really actually new info i
 * wouldnt know is inbox, the rest is either known or not so relevant"). A folder whose figure is not news: every
 * folder but an inbox (an account's, or the unified one, which is not a mail folder of one account). Its count is
 * plain muted figures in the smaller label type, with no dot and no accent, whether the row is selected or not.
 */
internal fun eumailIsQuietFolder(folder: DisplayFolder): Boolean =
    (folder is MailDisplayFolder && folder.folder.type != FolderType.INBOX) ||
        eumailUnifiedIsOurs(folder) // every account's Drafts, Sent, Spam… together: never news either (§25)

@Composable
internal fun EumailQuietBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    TextLabelMedium(
        text = labelForCount(count = count, resources = LocalResources.current),
        color = BoltTheme.colors.onSurfaceVariant,
        modifier = modifier,
    )
}
