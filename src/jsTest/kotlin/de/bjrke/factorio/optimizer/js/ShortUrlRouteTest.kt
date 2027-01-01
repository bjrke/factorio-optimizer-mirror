package de.bjrke.factorio.optimizer.js

import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import tanstack.history.CreateMemoryHistoryOpts
import tanstack.history.createMemoryHistory

/**
 * A pasted URL with only the normalize target and target still routes to that target.
 *
 * `matchRoutes` does not predict the live render's params for every URL: an empty segment can make
 * later values slide into earlier params, or fall back to a shorter route, and an initial load can
 * render two or three different param sets. Route-parsing behavior that depends on that belongs in
 * a render test reading `useParams`, not `matchRoutes`.
 */
class ShortUrlRouteTest {
    @Test
    fun aTwoSegmentUrlShowsTheTargetAtItsNormalizeTarget() {
        val path = "/4.5/advanced-circuit"
        val history = createMemoryHistory(CreateMemoryHistoryOpts(initialEntries = arrayOf(path)))
        val matches = createAppRouter(history).asDynamic().matchRoutes(path)
        val match = matches[matches.length - 1]

        assertAll(
            { assertEquals($$"/$normalizeTarget/$target", match.fullPath) },
            { assertEquals("4.5", match.params.normalizeTarget) },
            { assertEquals("advanced-circuit", match.params.target) },
        )
    }
}
