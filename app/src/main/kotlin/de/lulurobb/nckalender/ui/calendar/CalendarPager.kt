package de.lulurobb.nckalender.ui.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import de.lulurobb.nckalender.ui.theme.NcMotion
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.period.Period

/** Share of the width the pages slide sideways while paging (DESIGN 8: 24 %). */
internal const val PAGING_SHIFT = 0.24f

/**
 * Direction of the paging from [from] to [to]: 1 forward (the new period lies later, the page comes in from the
 * right), -1 backward, 0 when the kind of period changes (switcher, day view) or nothing changes.
 */
internal fun pagingDirection(from: Period, to: Period): Int {
    if (from::class != to::class) return 0
    return Integer.signum(to.firstDay.compareTo(from.firstDay))
}

/**
 * The transition between two periods (GE-10, DESIGN 8): paging slides 24 % sideways and fades, 300 ms with `ease-out`;
 * a change of the kind of period (switcher) only fades, 200 ms; with reduced motion only a fade of 100 ms.
 */
internal fun pagingTransition(initial: Period, target: Period, reducedMotion: Boolean): ContentTransform {
    val direction = pagingDirection(initial, target)
    if (reducedMotion) return fadeIn(tween(NcMotion.DUR_1)) togetherWith fadeOut(tween(NcMotion.DUR_1))
    if (direction == 0) return fadeIn(tween(NcMotion.DUR_2, easing = NcMotion.easeOut)) togetherWith fadeOut(tween(NcMotion.DUR_2, easing = NcMotion.easeOut))
    val enter = slideInHorizontally(tween(NcMotion.DUR_3, easing = NcMotion.easeOut)) { (direction * it * PAGING_SHIFT).toInt() } +
        fadeIn(tween(NcMotion.DUR_3, easing = NcMotion.easeOut))
    val exit = slideOutHorizontally(tween(NcMotion.DUR_3, easing = NcMotion.easeOut)) { (-direction * it * PAGING_SHIFT).toInt() } +
        fadeOut(tween(NcMotion.DUR_3, easing = NcMotion.easeOut))
    return enter togetherWith exit
}

/**
 * The paging container for all calendar views (9.6): `AnimatedContent` keyed by the [period], so a period change
 * slides and fades the old and the new page ([pagingTransition]). [content] draws one page for the period it gets.
 * [dragOffset] shifts the container sideways while a swipe is in progress (the content follows the finger damped to
 * 40 % of the way, GE-10); the gesture package supplies it, the default is no offset. It is read in the draw phase.
 */
@Composable
fun CalendarPager(
    period: Period,
    modifier: Modifier = Modifier,
    dragOffset: () -> Float = { 0f },
    content: @Composable (Period) -> Unit,
) {
    val reduced = NcTheme.reducedMotion
    AnimatedContent(
        targetState = period,
        modifier = modifier.fillMaxSize().graphicsLayer { translationX = dragOffset() },
        transitionSpec = { pagingTransition(initialState, targetState, reduced) },
        label = "calendar-page",
    ) { page -> content(page) }
}
