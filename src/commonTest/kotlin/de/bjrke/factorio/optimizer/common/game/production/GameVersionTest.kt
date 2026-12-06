package de.bjrke.factorio.optimizer.common.game.production

import de.bjrke.test.assertAll
import kotlin.test.Test
import kotlin.test.assertEquals

class GameVersionTest {

    @Test
    fun packsTheVersionForTheBlueprintEnvelope() =
        assertAll(
            { assertEquals(562954250027008L, GameVersion(2, 1, 25).packed) },
            { assertEquals("2.1.25", GameVersion(2, 1, 25).toString()) },
        )

    @Test
    fun parsesTheGeneratedVersionFile() {
        assertEquals(
            GameVersion(2, 1, 25),
            parseGameVersion("""{"major":2,"minor":1,"patch":25}"""),
        )
    }
}
