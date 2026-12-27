package de.bjrke.factorio.optimizer.buildlogic

/**
 * Substitutes `${key}` placeholders with [values] escaped for a Kotlin double-quoted string
 * literal.
 *
 * Escaping backslashes, quotes and `$` keeps a valid Git ref such as `feature/"quoted"` or
 * `feature/$HOME` from producing invalid Kotlin or an unintended string template. Substitution runs
 * in one pass so a value containing `${...}` cannot trigger a later placeholder.
 */
fun substituteKotlinStringValues(template: String, values: Map<String, String>): String =
    Regex("""\$\{([^}]+)\}""").replace(template) { match ->
        values[match.groupValues[1]]?.let(::kotlinStringLiteral) ?: match.value
    }

private fun kotlinStringLiteral(value: String): String =
    buildString(value.length) {
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else ->
                    if (c < ' ') {
                        append("\\u")
                        append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        append(c)
                    }
            }
        }
    }
