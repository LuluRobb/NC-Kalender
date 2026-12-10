package de.lulurobb.nckalender.ui.search

import de.lulurobb.nckalender.model.search.SearchLogic
import de.lulurobb.nckalender.model.search.SearchResult
import de.lulurobb.nckalender.state.AppPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The hits for the search text [term] (trimmed, at least 2 characters). */
data class SearchState(val term: String, val result: SearchResult)

/**
 * The state of the search tab (SU-01, SU-02): the text of the field, and the hits for it. The hits follow the text after
 * [debounceMs] of quiet (a shorter text than [SearchLogic.MIN_LENGTH] gives none at once) and follow the data: the platform
 * flow emits again when a sync changes events. The model lives as long as the screens, so the text and the scroll position
 * stay when a hit opens its detail view and the user comes back.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchModel(
    private val platform: AppPlatform,
    scope: CoroutineScope,
    private val debounceMs: Long = DEBOUNCE_MS,
) {
    private val mutableQuery = MutableStateFlow("")

    /** The text of the search field as typed (not trimmed). */
    val query: StateFlow<String> = mutableQuery.asStateFlow()

    /** The hits of the last settled text, null while there are none to show (text too short, or the first result is pending). */
    val results: StateFlow<SearchState?> = mutableQuery
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce { if (it.length < SearchLogic.MIN_LENGTH) 0L else debounceMs }
        .flatMapLatest { term ->
            if (term.length < SearchLogic.MIN_LENGTH) {
                flowOf(null)
            } else {
                platform.searchEvents(term).map { SearchState(term, it) }
            }
        }
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The term for which the list was scrolled to the first upcoming hit; the list moves only when the term changes. */
    var placedTerm: String? = null

    /** Scroll position of the list, kept while the detail view covers the tab. */
    var scrollIndex: Int = 0
    var scrollOffset: Int = 0

    fun onQueryChange(text: String) {
        mutableQuery.value = text
    }

    fun clear() {
        mutableQuery.value = ""
        placedTerm = null
        scrollIndex = 0
        scrollOffset = 0
    }

    companion object {
        const val DEBOUNCE_MS = 250L
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
