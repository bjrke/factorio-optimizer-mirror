package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.game.prototype.MAX_INTERMEDIATE_LIMIT
import de.bjrke.factorio.optimizer.common.game.prototype.MIN_INTERMEDIATE_LIMIT
import de.bjrke.test.ComponentTest
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import de.bjrke.test.changeTo
import de.bjrke.test.fireEvent
import de.bjrke.test.key
import de.bjrke.test.render
import de.bjrke.test.screen
import de.bjrke.test.withFakeTimers
import kotlin.test.Test
import kotlin.test.assertEquals
import react.create
import web.html.HTMLInputElement

class IntermediateLimitInputTest : ComponentTest() {

    private val changes = mutableListOf<Int>()

    private fun renderInput(value: Int = 10) =
        render(
            intermediateLimitInput.create {
                this.value = value
                change = { changes += it }
            },
        )

    private fun input(): HTMLInputElement =
        screen.getByTitle("Maximum intermediate materials built") as HTMLInputElement

    @Test
    fun typingTheLimitDoesNotReportUntilTheEditsPause() = withFakeTimers {
        renderInput()

        fireEvent.change(input(), changeTo("2"))

        assertAll(
            // a keystroke must not replan the factory
            { assertEquals(emptyList(), changes) },
            { assertEquals("2", input().value) },
        )

        runPending()

        assertEquals(listOf(2), changes)
    }

    @Test
    fun aStepReportsTheLimitWithoutTheFieldLosingFocus() = withFakeTimers {
        renderInput()

        // the browser steps the native value and fires change, exactly like an ArrowUp press
        fireEvent.change(input(), changeTo("11"))
        runPending()

        assertEquals(listOf(11), changes)
    }

    @Test
    fun typingAgainReplacesThePendingReport() = withFakeTimers {
        renderInput()

        fireEvent.change(input(), changeTo("2"))
        fireEvent.change(input(), changeTo("3"))
        runPending()

        assertEquals(listOf(3), changes)
    }

    @Test
    fun aPendingEditUsesTheLatestChangeCallback() = withFakeTimers {
        val latestChanges = mutableListOf<Int>()
        val rendered = renderInput()

        fireEvent.change(input(), changeTo("7"))
        rendered.rerender(
            intermediateLimitInput.create {
                value = 10
                change = { latestChanges += it }
            },
        )
        runPending()

        assertAll(
            { assertEquals(emptyList(), changes) },
            { assertEquals(listOf(7), latestChanges) },
        )
    }

    @Test
    fun typingTheCurrentLimitReportsNothing() = withFakeTimers {
        renderInput()

        fireEvent.change(input(), changeTo("10"))
        runPending()

        assertEquals(emptyList(), changes)
    }

    @Test
    fun typingAValueTheCommitHasToClampReportsNothing() = withFakeTimers {
        renderInput()

        fireEvent.change(input(), changeTo("99"))
        runPending()

        assertEquals(emptyList(), changes)
    }

    @Test
    fun aLimitChangedElsewhereDropsThePendingEdit() = withFakeTimers {
        val rendered = renderInput()

        fireEvent.change(input(), changeTo("7"))
        rendered.rerender(
            intermediateLimitInput.create {
                value = 12
                change = { changes += it }
            },
        )
        runPending()

        assertAll(
            { assertEquals("12", input().value) },
            { assertEquals(emptyList(), changes) },
        )
    }

    @Test
    fun anEmptyFieldStaysEditableAndFallsBackOnBlur() {
        renderInput()

        fireEvent.change(input(), changeTo(""))

        assertAll(
            { assertEquals(emptyList(), changes) },
            { assertEquals("", input().value) },
        )

        fireEvent.blur(input())

        assertAll(
            { assertEquals(emptyList(), changes) },
            { assertEquals("10", input().value) },
        )
    }

    @Test
    fun aCommittedValueIsClamped() {
        renderInput()

        assertTableOf(
            7 to 7,
            99 to MAX_INTERMEDIATE_LIMIT,
            0 to MIN_INTERMEDIATE_LIMIT,
        ) { (typed, expected) ->
            changes.clear()
            fireEvent.change(input(), changeTo(typed.toString()))
            fireEvent.keyDown(input(), key("Enter"))

            assertEquals(listOf(expected), changes, typed.toString())
        }
    }
}
