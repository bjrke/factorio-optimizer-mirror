package de.bjrke.factorio.optimizer.js

import de.bjrke.test.ComponentTest
import de.bjrke.test.TestingLibrary
import de.bjrke.test.render
import de.bjrke.test.screen
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import react.FC
import react.create
import tanstack.history.CreateMemoryHistoryOpts
import tanstack.history.createMemoryHistory
import tanstack.react.router.RouterProvider
import web.html.HTMLInputElement

/** A pasted URL with only the normalize target and target still routes to that target. */
class ShortUrlRouteTest : ComponentTest() {
    @Test
    fun aTwoSegmentUrlShowsTheTargetAtItsNormalizeTarget(): dynamic {
        val history =
            createMemoryHistory(
                CreateMemoryHistoryOpts(initialEntries = arrayOf("/4.5/advanced-circuit")),
            )
        val appRouter = createAppRouter(history)
        // the React provider otherwise suspends until its layout effect loads the router
        return appRouter.asDynamic().load().then {
            val app = FC { RouterProvider { router = appRouter } }
            val rendered = render(app.create())

            return@then TestingLibrary.waitFor(
                    {
                        screen.getByPlaceholderText("advanced-circuit")
                    },
                )
                .then {
                    val amounts =
                        rendered.container.querySelectorAll("input[type=number]").let { inputs ->
                            (0 until inputs.length).map {
                                (inputs.item(it) as HTMLInputElement).value
                            }
                        }

                    val material = screen.getByPlaceholderText("advanced-circuit")
                    assertEquals("advanced-circuit", material.getAttribute("placeholder"))
                    assertContains(amounts, "4.5", amounts.toString())
                }
        }
    }
}
