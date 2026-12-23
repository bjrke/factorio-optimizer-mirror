package de.bjrke.factorio.optimizer.common.game.production

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RecipeParserResultTest : BaseGameCtxTest() {

    @Test
    fun singularResultUsesDefaultAndExplicitCounts() {
        val recipes =
            parsePrototypes(
                    """
                    {"recipe":{
                      "default-count":{"result":"iron-plate"},
                      "explicit-count":{"result":"copper-plate","result_count":3}
                    }}
                    """,
                    gameCtx,
                )
                .recipes
                .associateBy(Recipe::name)

        assertTableOf(
            "default-count" to mapOf(ironPlate to 1.0),
            "explicit-count" to mapOf(copperPlate to 3.0),
        ) { (name, expected) ->
            assertEquals(expected, recipes.getValue(name).result)
        }
    }

    @Test
    fun singularResultRejectsNonPositiveCounts() =
        assertTableOf(0, -1) { count ->
            assertFailsWith<IllegalArgumentException> {
                parsePrototypes(
                    """{"recipe":{"bad":{"result":"iron-plate","result_count":$count}}}""",
                    gameCtx,
                )
            }
        }
}
