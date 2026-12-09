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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/*
 * Generic parts of the drawer content (DESIGN 5.6). The calendar rows themselves (colour dot, switch) belong to
 * the calendar package; these are the account head, headings, hints and list entries around them.
 */

/** The account head: 24 above, 28 at the sides, avatar 40, name 16/600 and server 14 `label-2`, 1 px `sep` below. */
@Composable
fun NcDrawerAccountHeader(
    initials: String,
    name: String,
    server: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NcAvatar(initials)
            Column(Modifier.weight(1f)) {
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

/** A hint text in the drawer: 12/16 `label-2`, 28 at the sides. */
@Composable
fun NcDrawerNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = NcTheme.type.label.copy(fontWeight = FontWeight.Normal),
        color = NcTheme.colors.label2,
        modifier = modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 16.dp),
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
