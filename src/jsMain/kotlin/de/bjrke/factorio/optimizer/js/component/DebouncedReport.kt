package de.bjrke.factorio.optimizer.js.component

import kotlinx.browser.window
import react.RefObject
import react.useRef
import web.html.HTMLInputElement

/**
 * How long a number field lets its text rest before it reports the edit. A keystroke must not
 * replan the factory on every press, but an arrow-key or spinner step must land without the field
 * losing focus, so the field reports once the edits pause instead of only on Enter or blur.
 */
internal const val REPORT_PAUSE_MS = 300

/**
 * Schedules [report] for when the edits pause, replacing the previous pending report, so only the
 * last edit of a burst reaches the URL. [element] is the field the edits come from: a pending
 * report is dropped once the field has left the page or its text changed under the edit (an icon
 * click or another row rewrote it), which no effect cleanup would catch. The timeout invokes the
 * latest [report], so a rerender during the pause cannot apply the edit with stale URL state.
 */
internal fun useDebouncedReport(
    element: RefObject<HTMLInputElement>,
    report: (String) -> Unit,
): (String) -> Unit {
    val pending = useRef<Int>()
    val latestReport = useRef(report)
    latestReport.current = report
    return { candidate ->
        pending.current?.let { window.clearTimeout(it) }
        pending.current =
            window.setTimeout(
                {
                    val field = element.current
                    if (field?.isConnected == true && field.value == candidate) {
                        latestReport.current?.invoke(candidate)
                    }
                },
                REPORT_PAUSE_MS,
            )
    }
}
