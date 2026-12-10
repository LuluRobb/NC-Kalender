package de.lulurobb.nckalender.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme

/** The display name of a license by its SPDX id; an id without a text of its own is shown as it is. */
@StringRes
internal fun licenseNameRes(spdx: String): Int? = when (spdx) {
    "Apache-2.0" -> R.string.license_name_apache_2_0
    "MPL-2.0" -> R.string.license_name_mpl_2_0
    "GPL-3.0" -> R.string.license_name_gpl_3_0
    "LicenseRef-MapLibre-Native" -> R.string.license_name_maplibre_native
    "LicenseRef-MapLibre-Gestures" -> R.string.license_name_maplibre_gestures
    else -> null
}

@Composable
internal fun licenseName(spdx: String): String = licenseNameRes(spdx)?.let { stringResource(it) } ?: spdx

/** The licenses of an entry as one line: "Apache License 2.0, Mozilla Public License 2.0". */
@Composable
private fun licenseNames(licenses: List<String>): String = licenses.map { licenseName(it) }.joinToString(", ")

/**
 * The licenses list (10.5): the app itself first (GPLv3), then the libraries of `third_party.tsv` sorted by name, each
 * with its license. A tap opens the detail with the license text.
 */
@Composable
fun LicensesScreen(
    state: LicenseListState,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsFrame(onBack, bottomBarHeight = 0.dp, modifier = modifier) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item { NcLargeTitle(stringResource(R.string.licenses_title)) }
            when (state) {
                LicenseListState.Loading -> item { StatusText(stringResource(R.string.licenses_loading)) }
                LicenseListState.Failed -> item { StatusText(stringResource(R.string.licenses_failed)) }
                is LicenseListState.Ready -> {
                    item { NcSectionHeader(stringResource(R.string.licenses_section_app)) }
                    item { NcGroup { LicenseRow(state.app, onOpen) } }
                    item { NcSectionHeader(stringResource(R.string.licenses_section_libraries)) }
                    item {
                        NcGroup {
                            state.libraries.forEachIndexed { index, entry ->
                                if (index > 0) NcRowDivider(startInset = 16.dp)
                                LicenseRow(entry, onOpen)
                            }
                        }
                    }
                    item { NcSectionHeader(stringResource(R.string.licenses_section_services)) }
                    item { NcGroup { ServiceRows() } }
                    item { StatusText(stringResource(R.string.licenses_services_note)) }
                }
            }
        }
    }
}

@Composable
private fun LicenseRow(entry: LicenseEntry, onOpen: (String) -> Unit) {
    NcListRow(
        title = entry.name,
        subtitle = licenseNames(entry.licenses),
        onClick = { onOpen(entry.id) },
        trailing = { NcIcon(NcIcons.ChevronRight, contentDescription = null, tint = NcTheme.colors.label3, size = 20.dp) },
    )
}

/** The map data and services of the map screen (TE-03): not libraries, but the ODbL data and the services that deliver it. */
@Composable
private fun ServiceRows() {
    val rows = listOf(
        R.string.licenses_service_osm_title to R.string.licenses_service_osm_subtitle,
        R.string.licenses_service_nominatim_title to R.string.licenses_service_nominatim_subtitle,
        R.string.licenses_service_openfreemap_title to R.string.licenses_service_openfreemap_subtitle,
        R.string.licenses_service_openmaptiles_title to R.string.licenses_service_openmaptiles_subtitle,
    )
    rows.forEachIndexed { index, (title, subtitle) ->
        if (index > 0) NcRowDivider(startInset = 16.dp)
        NcListRow(title = stringResource(title), subtitle = stringResource(subtitle))
    }
}

@Composable
private fun StatusText(text: String) {
    Text(
        text,
        style = NcTheme.type.bodySmall,
        color = NcTheme.colors.label2,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
    )
}

/**
 * One license (10.5): the name as large title, the license (or licenses) and the project address as a value group, then
 * the license text as paragraphs. An entry with several licenses shows each text under its own heading. A missing text
 * says so instead of an empty page.
 */
@Composable
fun LicenseDetailScreen(
    state: LicenseDetailState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsFrame(onBack, bottomBarHeight = 0.dp, modifier = modifier) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            when (state) {
                LicenseDetailState.Loading -> item { StatusText(stringResource(R.string.licenses_loading)) }
                LicenseDetailState.Failed -> item { StatusText(stringResource(R.string.licenses_failed)) }
                LicenseDetailState.NotFound -> item { StatusText(stringResource(R.string.licenses_not_found)) }
                is LicenseDetailState.Ready -> {
                    item { NcLargeTitle(state.entry.name) }
                    item {
                        val key = if (state.entry.licenses.size > 1) R.string.licenses_key_licenses else R.string.licenses_key_license
                        val rows = buildList {
                            add(stringResource(key) to licenseNames(state.entry.licenses))
                            state.entry.url?.let { add(stringResource(R.string.licenses_key_project) to it) }
                        }
                        KeyValueGroup(rows)
                    }
                    state.texts.forEach { part ->
                        if (state.texts.size > 1) item { NcSectionHeader(licenseName(part.spdx)) }
                        if (part.missing) {
                            item { StatusText(stringResource(R.string.licenses_text_missing)) }
                        } else {
                            item { Spacer(Modifier.height(16.dp)) }
                            items(part.blocks.size) { index -> LicenseParagraph(part.blocks[index]) }
                        }
                    }
                }
            }
        }
    }
}

/** One paragraph of a license text: 14/20, indented by its level, centred for the headings. */
@Composable
private fun LicenseParagraph(block: LicenseBlock) {
    Text(
        block.text,
        style = NcTheme.type.bodySmall,
        color = NcTheme.colors.label,
        textAlign = if (block.centered) TextAlign.Center else TextAlign.Start,
        modifier = Modifier.fillMaxWidth().padding(start = 32.dp + 16.dp * block.indent, end = 32.dp, top = 6.dp, bottom = 6.dp),
    )
}
