package de.bjrke.factorio.optimizer.common.game.production

import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class JsonFieldsTest {

    /**
     * Block body with a local `json`: an expression-body `JsonObject(...).energyValue(...)` made
     * detekt 2.0.0-alpha.6 fail with `No receiver found in qualified expression`; keep the local.
     */
    private fun energyValue(text: String): Double? {
        val json = JsonObject(mapOf("value" to JsonPrimitive(text)))
        return json.energyValue("value")
    }

    @Test
    fun everySupportedSiSuffixScalesTheBaseUnitValue() =
        assertTableOf(
            "J" to 2.0,
            "kJ" to 2e3,
            "MJ" to 2e6,
            "GJ" to 2e9,
            "TJ" to 2e12,
            "W" to 2.0,
            "kW" to 2e3,
            "MW" to 2e6,
            "GW" to 2e9,
        ) { (unit, expected) ->
            assertEquals(expected, energyValue("2$unit"))
        }

    @Test
    fun unknownAndMalformedSiValuesAreIgnored() =
        assertTableOf("2PW", "MJ", ".MJ", "2 MJ", "") { text ->
            assertNull(energyValue(text))
        }
}
