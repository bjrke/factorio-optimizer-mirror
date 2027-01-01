package de.bjrke.factorio.optimizer.js

import de.bjrke.test.ComponentTest
import de.bjrke.test.TestingLibrary
import de.bjrke.test.render
import de.bjrke.test.screen
import kotlin.test.Test
import react.FC
import react.create
import tanstack.history.CreateMemoryHistoryOpts
import tanstack.history.createMemoryHistory
import tanstack.react.router.RouterProvider

/**
 * Urls shorter than the canonical seven segments still show the target they name.
 *
 * Route-parsing behavior that depends on empty segments sliding into params belongs in a render
 * test reading the real component, not `matchRoutes`.
 */
class ShortUrlRouteTest : ComponentTest() {
    private fun assertUrlShowsTarget(path: String, expectedTarget: String): dynamic {
        val history = createMemoryHistory(CreateMemoryHistoryOpts(initialEntries = arrayOf(path)))
        val appRouter = createAppRouter(history)
        // the React provider otherwise suspends until its layout effect loads the router
        return appRouter.asDynamic().load().then {
            val app = FC { RouterProvider { router = appRouter } }
            render(app.create())

            return@then TestingLibrary.waitFor(
                { screen.getByPlaceholderText(expectedTarget) },
            )
        }
    }

    @Test
    fun aTwoSegmentUrlShowsTheTargetAtItsNormalizeTarget(): dynamic =
        assertUrlShowsTarget("/4.5/advanced-circuit", "advanced-circuit")

    @Test
    fun aThreeSegmentUrlShowsTheTargetAtItsNormalizeTarget(): dynamic =
        assertUrlShowsTarget("/4.5/advanced-circuit/CFSXbmr", "advanced-circuit")

    @Test
    fun aFourSegmentUrlShowsTheTargetAtItsNormalizeTarget(): dynamic =
        assertUrlShowsTarget("/4.5/advanced-circuit/CFSXbmr/1", "advanced-circuit")
}
