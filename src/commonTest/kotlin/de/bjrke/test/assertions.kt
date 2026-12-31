package de.bjrke.test

import de.bjrke.factorio.optimizer.common.util.EPSILON
import kotlin.test.fail

/**
 * Shared absolute delta (1e-9) for floating-point `assertEquals` in tests. Keep a coarser local
 * delta only when the expectation is deliberately rounded or measured (display pixels, a
 * three-decimal value, the URL round-trip's 12-digit precision).
 */
internal const val TOLERANCE = EPSILON

/**
 * Runs independent assertions about one subject and prints every failure together. It rejects an
 * empty list; repeated assertions over cases belong in [assertTable]/[assertTableOf], never a list
 * of case lambdas. Convert a collection check to the equality form rather than `assertTrue` so the
 * failing elements are printed; a conversion can push a test method past Detekt's `LongMethod`, so
 * build repeated rows in a fixture instead of suppressing the rule.
 */
fun assertAll(vararg assertions: () -> Unit) = assertAll(assertions.toList())

fun assertAll(assertions: Iterable<() -> Unit>) {
    assertAll(assertions.toList())
}

fun assertAll(assertionList: List<() -> Unit>) {
    if (assertionList.isEmpty()) fail("Expected at least one assertion")
    val failures = assertionList.mapNotNull { runCatching(it).exceptionOrNull() }
    if (failures.isNotEmpty()) {
        throw AssertionError(
            "${failures.size} of ${assertionList.size} assertions failed:\n\n" +
                failures.withIndex().joinToString("\n\n") { (i, failure) ->
                    "${i + 1}) ${shortMessage(failure)}"
                },
        )
    }
}

/**
 * Asserts [iterable] does not contain [element], printing the full contents on failure. Use the
 * shared collection helpers for absence (`assertContainsNot`), membership (`assertContains`),
 * emptiness (`assertEquals(emptyList(), actual)` etc.) and searches instead of `assertTrue` over a
 * collection.
 */
fun <T> assertContainsNot(iterable: Iterable<T>, element: T, message: String? = null) {
    if (iterable.contains(element)) {
        fail(containsNotMessage(message, "collection", element, iterable))
    }
}

fun <K, V> assertContainsNot(map: Map<K, V>, key: K, message: String? = null) {
    if (map.containsKey(key)) {
        fail(containsNotMessage(message, "map keys", key, map.keys))
    }
}

fun <T> assertContainsNot(sequence: Sequence<T>, element: T, message: String? = null) =
    assertContainsNot(sequence.toList(), element, message)

fun <T> assertContainsNot(array: Array<T>, element: T, message: String? = null) {
    if (array.contains(element)) {
        fail(containsNotMessage(message, "array", element, array.toList()))
    }
}

fun assertContainsNot(
    charSequence: CharSequence,
    other: CharSequence,
    ignoreCase: Boolean = false,
    message: String? = null,
) {
    if (charSequence.contains(other, ignoreCase)) {
        fail(containsNotMessage(message, "string", other, charSequence))
    }
}

private fun containsNotMessage(
    message: String?,
    what: String,
    element: Any?,
    contents: Any?,
): String = buildString {
    if (message != null) appendLine(message)
    append("Expected the $what to not contain $element, but it does: $contents")
}

/**
 * Table-driven assertions: [assertTable] labels each failure with `case: <value>` and rejects an
 * empty case list, so a loop over dump-derived or filtered production tables still needs its own
 * per-group non-empty check. Case elements should be a `String`, `Pair`/`Triple` or local data
 * class.
 */
fun <T> assertTableOf(vararg cases: T, assertion: (T) -> Unit) =
    assertTable(cases.asIterable(), assertion)

/** The iterable form of [assertTableOf]; see its KDoc for the case-label and empty rules. */
fun <T> assertTable(cases: Iterable<T>, assertion: (T) -> Unit) {
    val caseList = cases.toList()
    if (caseList.isEmpty()) fail("Expected at least one test case")
    assertAll(
        caseList.map {
            {
                val failure = runCatching { assertion(it) }.exceptionOrNull()
                if (failure != null) {
                    fail("case: $it\n${failure.message ?: failure.toString()}", failure)
                }
            }
        },
    )
}

internal expect fun shortMessage(failure: Throwable): String
