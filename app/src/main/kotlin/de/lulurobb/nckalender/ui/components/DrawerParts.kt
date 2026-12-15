package de.lulurobb.nckalender.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/*
 * Generic parts of the drawer content (DESIGN 6.6). The calendar rows themselves (colour dot, switch) belong to
 * the calendar package; these are the account head, headings, hints and list entries around them.
 */

/** The account head: 24 above, 28 at the sides, avatar 40 (the profile picture of [avatar], else initials on the palette colour of [seed]; without a seed the plain initials), name 16/600 and server 14 `label-2`, 1 px `sep` below. */
@Composable
fun NcDrawerAccountHeader(
    initials: String,
    name: String,
    server: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    avatar: AccountAvatar? = null,
    seed: String? = null,
    description: String? = null,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
                .padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // With a [description] the row is one node for screen readers and the texts inside are not read twice.
            val hidden = if (description != null) Modifier.clearAndSetSemantics {} else Modifier
            if (seed != null) NcAccountAvatar(initials, seed, avatar, hidden) else NcAvatar(initials, hidden)
            Column(Modifier.weight(1f).then(hidden)) {
                Text(
                    name,
                    style = NcTheme.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = NcTheme.colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    server,
                    style = NcTheme.type.bodySmall,
                    color = NcTheme.colors.label2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        NcSeparator(Modifier.padding(horizontal = 28.dp))
    }
}

/** A group heading in the drawer: 14/500 `label-2`, 16 above, 8 below, 28 at the sides. */
@Composable
fun NcDrawerSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = NcTheme.type.bodySmallMedium,
        color = NcTheme.colors.label2,
        modifier = modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** A list entry of the drawer: at least 56 high, 28 at the sides, icon 24 `label-2`, text 14/500. */
@Composable
fun NcDrawerItem(@DrawableRes icon: Int, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NcTheme.dimens.listRow)
            .ncFocusRing(NcShapes.field)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(icon, contentDescription = null, tint = NcTheme.colors.label2)
        Text(text, style = NcTheme.type.bodySmallMedium, color = NcTheme.colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
