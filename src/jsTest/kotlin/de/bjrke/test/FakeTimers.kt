package de.bjrke.test

import kotlinx.browser.window

/**
 * Captures the page timers so a test can fire a debounced report instead of sleeping. [install]
 * replaces `setTimeout`/`clearTimeout`, [runPending] runs every captured callback once, and
 * [uninstall] restores the page timers.
 */
class FakeTimers {
    private val pending = LinkedHashMap<Int, () -> Unit>()
    private var nextId = 0
    private var pageSetTimeout: dynamic = null
    private var pageClearTimeout: dynamic = null

    fun install() {
        pageSetTimeout = window.asDynamic().setTimeout
        pageClearTimeout = window.asDynamic().clearTimeout
        window.asDynamic().setTimeout = { handler: () -> Unit, _: Int ->
            nextId++
            pending[nextId] = handler
            nextId
        }
        window.asDynamic().clearTimeout = { id: Int -> pending.remove(id) }
    }

    fun uninstall() {
        pending.clear()
        window.asDynamic().setTimeout = pageSetTimeout
        window.asDynamic().clearTimeout = pageClearTimeout
    }

    /** Runs every pending callback, like the page reaching the end of each pause. */
    fun runPending() {
        val callbacks = pending.values.toList()
        pending.clear()
        for (callback in callbacks) callback()
    }
}

/** Runs [block] with the page timers captured by a [FakeTimers] instance. */
fun withFakeTimers(block: FakeTimers.() -> Unit) {
    val timers = FakeTimers()
    timers.install()
    try {
        timers.block()
    } finally {
        timers.uninstall()
    }
}
