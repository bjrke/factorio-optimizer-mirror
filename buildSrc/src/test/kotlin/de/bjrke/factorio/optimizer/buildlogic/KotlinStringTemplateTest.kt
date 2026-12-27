package de.bjrke.factorio.optimizer.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals

class KotlinStringTemplateTest {
    @Test
    fun `escapes backslashes, quotes and dollars`() {
        val values = mapOf("branch" to "feature/\"quoted\"\$HOME\\path")
        val template = "const val branch = \"\${branch}\""

        val actual = substituteKotlinStringValues(template, values)

        assertEquals("const val branch = \"feature/\\\"quoted\\\"\\\$HOME\\\\path\"", actual)
    }

    @Test
    fun `a value containing a placeholder is not substituted again`() {
        val values = mapOf("branch" to "\${commit}", "commit" to "abc")
        val template = "const val branch = \"\${branch}\""

        val actual = substituteKotlinStringValues(template, values)

        assertEquals("const val branch = \"\\\${commit}\"", actual)
    }
}
