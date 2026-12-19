package de.bjrke.factorio.optimizer.js

import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals
import tanstack.history.CreateMemoryHistoryOpts
import tanstack.history.createMemoryHistory

/** A pasted URL with only the normalize target and target still routes to that target. */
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
