package de.lulurobb.nckalender.ui.calendars

import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarShare
import de.lulurobb.nckalender.model.ShareeCandidate
import de.lulurobb.nckalender.model.ShareeType
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.drawer.DrawerGroupKind
import de.lulurobb.nckalender.ui.drawer.buildDrawerState
import de.lulurobb.nckalender.ui.drawer.testCalendar
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FR-01, FR-02, FR-04, FR-05, KA-06, KA-07: the sharing and subscription state holders and the drawer group. */
@OptIn(ExperimentalCoroutinesApi::class)
class SharingModelTest {

    private val own = CalendarId(1)
    private val sub = CalendarId(4)
    private val ben = CalendarShare("principal:principals/users/ben", "Ben Beispiel", ShareeType.USER, readWrite = false)
    private val anna = ShareeCandidate("principal:principals/users/anna", "Anna Muster", ShareeType.USER, "anna@example.org")
    private val hannah = ShareeCandidate("principal:principals/users/clara", "Clara Test", ShareeType.USER)

    private class Env(val platform: FakeAppPlatform, val controller: AppController, val shares: ShareModel, val admin: CalendarAdminModel) {
        val failures = mutableListOf<CalendarActionResult>()
        val prompts = mutableListOf<CalendarPrompt>()
    }

    private fun withEnv(block: suspend TestScope.(Env) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        platform.account.value = TEST_ACCOUNT
        platform.calendars.value = listOf(
            testCalendar(1, "Persönlich"),
            testCalendar(3, "Familie", CalendarKind.SHARED, readOnly = true),
            testCalendar(4, "Schulferien", CalendarKind.SUBSCRIPTION, readOnly = true).copy(subscriptionSource = "https://ics.example.org/f.ics"),
        )
        val controller = AppController(platform, backgroundScope, testTime())
        val env = Env(platform, controller, ShareModel(platform, controller, backgroundScope, debounceMillis = 100), CalendarAdminModel(platform, controller, backgroundScope))
        env.shares.showFailure = { env.failures += it }
        env.admin.showPrompt = { env.prompts += it }
        block(env)
    }

    // ---- navigation ----

    @Test
    fun `FR-01 FR-05 the new screens are routes above the main view`() = withEnv { e ->
        e.controller.openCalendarSettings(own)
        e.controller.openShares(own)
        assertEquals(AppRoute.Shares(own), e.controller.state.value.route)
        e.controller.openShareSearch(own)
        assertEquals(AppRoute.ShareSearch(own), e.controller.state.value.route)
        assertTrue(e.controller.onBack())
        assertEquals(AppRoute.Shares(own), e.controller.state.value.route)
        e.controller.popScreen()
        e.controller.popScreen()
        e.controller.openDrawer()
        e.controller.openAddSubscription()
        assertEquals(AppRoute.AddSubscription, e.controller.state.value.route)
        assertFalse(e.controller.state.value.drawerOpen)
    }

    // ---- share list (FR-02) ----

    @Test
    fun `FR-02 load shows the server's list, a failure is kept for the inline notice`() = withEnv { e ->
        e.platform.sharesByCalendar[own] = listOf(ben)
        e.shares.load(own)
        assertEquals(listOf(ben), e.shares.state(own).value.shares)
        assertNull(e.shares.state(own).value.loadFailure)

        e.platform.calendarActionResult = CalendarActionResult.OFFLINE
        e.shares.load(own)
        assertEquals(CalendarActionResult.OFFLINE, e.shares.state(own).value.loadFailure)
        assertEquals(listOf(ben), e.shares.state(own).value.shares, "the last known list stays")
        assertFalse(e.shares.state(own).value.loading)
    }

    @Test
    fun `FR-02 change rights and remove follow the server, the same value sends nothing, failures show a dialog`() = withEnv { e ->
        e.platform.sharesByCalendar[own] = listOf(ben)
        e.shares.load(own)

        e.shares.setAccess(own, ben, readWrite = false)
        assertTrue(e.platform.calendarActions.none { it.startsWith("access:") })

        e.shares.setAccess(own, ben, readWrite = true)
        assertEquals(listOf(true), e.shares.state(own).value.shares!!.map { it.readWrite })

        e.platform.calendarActionResult = CalendarActionResult.NO_PERMISSION
        e.shares.remove(own, ben)
        assertEquals(listOf(CalendarActionResult.NO_PERMISSION), e.failures)
        assertEquals(1, e.shares.state(own).value.shares!!.size, "a failed change leaves the list (KA-06)")

        e.platform.calendarActionResult = CalendarActionResult.DONE
        e.shares.remove(own, ben)
        assertTrue(e.shares.state(own).value.shares!!.isEmpty())
        assertFalse(e.shares.state(own).value.busy)
    }

    // ---- search and share (FR-01) ----

    @Test
    fun `FR-01 the search waits for a pause, needs two characters and hides who already has a share`() = withEnv { e ->
        e.platform.shareeDirectory = listOf(anna, hannah, ShareeCandidate(ben.principal, "Ben Beispiel", ShareeType.USER))
        e.platform.sharesByCalendar[own] = listOf(ben)
        e.shares.load(own)

        e.shares.onQuery(own, "a")
        advanceTimeBy(200)
        assertTrue(e.shares.search.value.tooShort)
        assertTrue(e.platform.shareeSearches.isEmpty())

        e.shares.onQuery(own, "an")
        e.shares.onQuery(own, "anna")
        advanceTimeBy(50)
        assertTrue(e.platform.shareeSearches.isEmpty(), "debounced")
        advanceTimeBy(60)
        runCurrent()
        assertEquals(listOf("anna"), e.platform.shareeSearches)
        assertEquals(listOf(anna), e.shares.search.value.candidates)

        e.shares.onQuery(own, "e")
        assertTrue(e.shares.search.value.candidates.isEmpty())
        e.shares.onQuery(own, "be")
        advanceTimeBy(150)
        assertTrue(e.shares.search.value.candidates.none { it.principal == ben.principal })
        assertEquals("be", e.shares.search.value.searchedTerm)
    }

    @Test
    fun `FR-01 a failed search shows why, a reset clears everything`() = withEnv { e ->
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE
        e.shares.onQuery(own, "Anna")
        advanceTimeBy(150)
        assertEquals(CalendarActionResult.OFFLINE, e.shares.search.value.failure)
        e.shares.resetSearch()
        assertEquals(ShareSearchState(), e.shares.search.value)
    }

    @Test
    fun `FR-01 picking a hit shares read only, closes the search and says Mit Anna Muster geteilt`() = withEnv { e ->
        e.controller.openShares(own)
        e.controller.openShareSearch(own)

        e.shares.pick(own, anna)

        assertEquals(listOf(CalendarShare(anna.principal, "Anna Muster", ShareeType.USER, false)), e.shares.state(own).value.shares)
        assertEquals(InAppScreen.Shares(own), e.controller.state.value.stack.last())
        assertEquals(UiMessage.SharedWith("Anna Muster"), e.controller.messages.message.value)
    }

    @Test
    fun `FR-01 a share the server skipped says konnte nicht geteilt werden and keeps the search open`() = withEnv { e ->
        e.controller.openShares(own)
        e.controller.openShareSearch(own)
        e.platform.unknownSharees += hannah.principal

        e.shares.pick(own, hannah)

        assertEquals(UiMessage.ShareNotApplied("Clara Test"), e.controller.messages.message.value)
        assertEquals(InAppScreen.ShareSearch(own), e.controller.state.value.stack.last())
        assertTrue(e.shares.state(own).value.shares!!.isEmpty())
    }

    // ---- subscriptions (FR-04, FR-05) ----

    @Test
    fun `FR-04 the settings state of a subscription carries the address`() = withEnv { e ->
        val state = e.admin.current(sub)!!
        assertTrue(state.subscription)
        assertFalse(state.own)
        assertEquals("https://ics.example.org/f.ics", state.source)
        assertFalse(e.admin.current(own)!!.subscription)
    }

    @Test
    fun `FR-05 add normalises nothing itself, ignores bad addresses and takes the name from the address when blank`() = withEnv { e ->
        e.controller.openAddSubscription()

        e.admin.addSubscription("ftp://ics.example.org/f.ics", "Ferien", 0x123456)
        assertTrue(e.platform.calendarActions.isEmpty())

        e.admin.addSubscription(" webcal://ics.example.org/Ferien_NDS.ics ", "  ", 0xFF123456.toInt())
        assertEquals(listOf("subscribe:https://ics.example.org/Ferien_NDS.ics:Ferien NDS"), e.platform.calendarActions)
        val added = e.platform.calendars.value.last()
        assertEquals(CalendarKind.SUBSCRIPTION, added.kind)
        assertEquals(0xFF123456.toInt(), added.color)
        assertTrue(e.controller.state.value.stack.isEmpty())
        assertEquals(UiMessage.SubscriptionAdded, e.controller.messages.message.value)
    }

    @Test
    fun `FR-05 a refused add keeps the dialog open and shows why`() = withEnv { e ->
        e.controller.openAddSubscription()
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE
        e.admin.addSubscription("https://ics.example.org/f.ics", "Ferien", 0)
        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.OFFLINE)), e.prompts)
        assertEquals(InAppScreen.AddSubscription, e.controller.state.value.stack.last())
    }

    @Test
    fun `FR-04 removing a subscription asks first, then closes its settings with Abonnement entfernt`() = withEnv { e ->
        e.controller.openCalendarSettings(sub)
        e.admin.requestRemoveSubscription(own)
        assertTrue(e.prompts.isEmpty(), "only subscriptions")

        e.admin.requestRemoveSubscription(sub)
        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.ConfirmUnsubscribe(sub, "Schulferien")), e.prompts)

        e.admin.confirmRemoveSubscription(sub)
        assertTrue(e.platform.calendars.value.none { it.id == sub })
        assertTrue(e.controller.state.value.stack.isEmpty())
        assertEquals(UiMessage.SubscriptionRemoved, e.controller.messages.message.value)
    }

    // ---- drawer (KA-07, FR-04) ----

    @Test
    fun `KA-07 FR-04 subscriptions have their own drawer group after own and shared, marked as subscription`() {
        val state = buildDrawerState(
            TEST_ACCOUNT,
            listOf(
                testCalendar(4, "Schulferien", CalendarKind.SUBSCRIPTION, readOnly = true),
                testCalendar(1, "Persönlich"),
                testCalendar(3, "Familie", CalendarKind.SHARED, readOnly = true),
            ),
        )
        assertEquals(listOf(DrawerGroupKind.OWN, DrawerGroupKind.SHARED, DrawerGroupKind.SUBSCRIPTIONS), state.groups.map { it.kind })
        val row = state.groups.last().calendars.single()
        assertTrue(row.subscription)
        assertFalse(row.canNotify)
        assertFalse(state.groups[1].calendars.single().subscription)
    }
}
