package de.lulurobb.nckalender.ical.zone

/**
 * A time budget for work that hostile input could make endless (RRULE, VTIMEZONE). The clock is injected (a
 * monotonic source such as `System::nanoTime`), so tests stay deterministic. A single call into lib-recur cannot
 * be interrupted; the budget is checked between calls, and the rule bounds of `RuleIteration` keep one call short.
 */
internal class Budget(private val nanoClock: () -> Long, limitNanos: Long) {
    private val deadline = nanoClock() + limitNanos

    fun expired(): Boolean = nanoClock() - deadline >= 0
}
