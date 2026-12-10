package de.lulurobb.nckalender.core.sync

/**
 * How the app gets the events of a subscription (FR-04). The one switch is [SubscriptionPolicy.STRATEGY].
 *
 * Decision of S2-5 (sources: Nextcloud `apps/dav/lib/CalDAV/WebcalCaching/Plugin.php`, `CalendarHome.php`,
 * `CachedSubscription.php`, prototyp-ergebnisse 9.7): Nextcloud refreshes subscriptions on the server itself and serves the
 * cached events over CalDAV when a request carries `X-NC-CalDAV-Webcal-Caching: On`; the subscription is then a read-only
 * calendar. It is read by the ETag listing (`calendar-query`) plus multiget, never by `sync-collection`: the server keeps no
 * sync-changes log for subscription objects, so that report is always empty (see CalendarDownloader). So the app never contacts the subscribed address (SE-03 stays as narrow as possible).
 */
enum class SubscriptionStrategy {
    /** Read the server's cached copy with the webcal caching header (ETag listing, no sync-collection), read-only. */
    SERVER_CACHE,

    /**
     * Show the subscriptions (drawer group, settings) without events. The fallback if the real server shows that its cache
     * cannot be read (servercheck b14); fetching the ICS address from the device is not built (SE-03).
     */
    LIST_ONLY,
}

/** The place to switch the subscription strategy (FR-04). */
object SubscriptionPolicy {
    val STRATEGY: SubscriptionStrategy = SubscriptionStrategy.SERVER_CACHE
}
