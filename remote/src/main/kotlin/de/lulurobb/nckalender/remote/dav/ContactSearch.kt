package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.http.DavResult

/**
 * The contact part of the attendee search of the event form (TN-01): CardDAV `addressbook-query` over the user's address books. The
 * Nextcloud users come from [DavClient.searchPrincipals]. Read only, online only, one request after the other. Interface plus OkHttp
 * implementation ([ContactSearchClient]); `:core` depends on the interface only.
 *
 * What a real server must confirm (servercheck): `addressbook-home-set` of the principal, the address book listing, the query with a
 * `contains` match on `FN` and `EMAIL` and the result limit.
 */
interface ContactSearch {

    /**
     * `PROPFIND <principal>` for `card:addressbook-home-set`, then `PROPFIND <home>` (Depth 1): the canonical hrefs of the address books
     * (collections with `card:addressbook` in their resource type). A principal without an address book home gives an empty list.
     */
    suspend fun addressBooks(principalHref: String): DavResult<List<String>>

    /**
     * `REPORT <addressbook>` (Depth 1) `addressbook-query` (anyof: `FN`, `EMAIL` contains [query], case-insensitive) with `FN` and `EMAIL`
     * of the hits, at most [limit] cards. One entry per mail address of a card; cards without a mail address are left out.
     */
    suspend fun searchContacts(addressBookHref: String, query: String, limit: Int = DEFAULT_LIMIT): DavResult<List<DirectoryEntry>>

    companion object {
        const val DEFAULT_LIMIT = 20
    }
}

/** One hit: a mail address (without `mailto:`) and the name to show. `toString` prints nothing personal (SE-02). */
data class DirectoryEntry(val address: String, val name: String?) {
    override fun toString(): String = "DirectoryEntry"
}
