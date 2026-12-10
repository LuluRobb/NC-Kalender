package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.remote.dav.PrincipalMatch
import de.lulurobb.nckalender.remote.dav.PrincipalType
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Offline: which search hit the group colour probe may share with. */
class GroupSelectionTest {

    private fun group(id: String, name: String?) = PrincipalMatch("principal:principals/groups/$id", name, PrincipalType.GROUP, null)
    private fun user(id: String, name: String?) = PrincipalMatch("principal:principals/users/$id", name, PrincipalType.USER, null)

    @Test
    fun `an exact id or display name matches, ignoring case`() {
        val a = GroupSelection.select(listOf(group("team-a", "Team A"), group("team-ab", "Team AB")), "TEAM-A")
        assertEquals(GroupSelection.Pick.Found("principal:principals/groups/team-a"), a)
        val b = GroupSelection.select(listOf(group("g1", "Team A"), group("g2", "Team AB")), "team a")
        assertEquals(GroupSelection.Pick.Found("principal:principals/groups/g1"), b)
    }

    @Test
    fun `a substring hit alone is skipped`() {
        val pick = GroupSelection.select(listOf(group("team-ab", "Team AB")), "team-a")
        assertTrue(pick is GroupSelection.Pick.Skipped)
    }

    @Test
    fun `users with the same name are not groups`() {
        val pick = GroupSelection.select(listOf(user("team-a", "Team A")), "team-a")
        assertTrue(pick is GroupSelection.Pick.Skipped)
    }

    @Test
    fun `two matching groups are not unique and an empty search is skipped`() {
        val two = GroupSelection.select(listOf(group("team-a", "Other"), group("x", "Team-A")), "team-a")
        assertTrue(two is GroupSelection.Pick.Skipped)
        assertTrue(GroupSelection.select(emptyList(), "team-a") is GroupSelection.Pick.Skipped)
    }

    @Test
    fun `an encoded id is decoded before the comparison`() {
        val pick = GroupSelection.select(listOf(group("Familie%20M", null)), "familie m")
        assertEquals(GroupSelection.Pick.Found("principal:principals/groups/Familie%20M"), pick)
    }

    @Test
    fun `a malformed escape does not throw and compares as the raw id`() {
        val pick = GroupSelection.select(listOf(group("bad%zz", null)), "bad%zz")
        assertEquals(GroupSelection.Pick.Found("principal:principals/groups/bad%zz"), pick)
        assertTrue(GroupSelection.select(listOf(group("bad%", null)), "other") is GroupSelection.Pick.Skipped)
    }

    @Test
    fun `a plus in the id is a plus and not a space`() {
        assertEquals(
            GroupSelection.Pick.Found("principal:principals/groups/a+b"),
            GroupSelection.select(listOf(group("a+b", null)), "a+b"),
        )
        assertTrue(GroupSelection.select(listOf(group("a+b", null)), "a b") is GroupSelection.Pick.Skipped)
    }

    @Test
    fun `a trailing slash after the id is ignored`() {
        val pick = GroupSelection.select(listOf(group("team-a/", null)), "team-a")
        assertEquals(GroupSelection.Pick.Found("principal:principals/groups/team-a/"), pick)
    }

    @Test
    fun `the same principal twice counts once`() {
        val hit = group("team-a", "Team A")
        assertEquals(GroupSelection.Pick.Found("principal:principals/groups/team-a"), GroupSelection.select(listOf(hit, hit), "team-a"))
    }
}
