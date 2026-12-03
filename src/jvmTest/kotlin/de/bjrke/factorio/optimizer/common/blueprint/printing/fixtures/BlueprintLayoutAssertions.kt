package de.bjrke.factorio.optimizer.common.blueprint.printing.fixtures

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.planning.plan.BlueprintPlan
import de.bjrke.test.assertAll
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * A blueprint's entities all sit at or east of column zero and at or south of row zero: the import
 * corridor and the north margin hold the layout origin there, so the string Factorio receives never
 * carries a negative coordinate.
 */
fun assertNonNegativeOrigin(entities: List<LayoutEntity>) =
    assertAll(
        {
            assertContains(
                0..Int.MAX_VALUE,
                entities.minOf { it.area.x },
                "a tile sits west of column zero",
            )
        },
        {
            assertContains(
                0..Int.MAX_VALUE,
                entities.minOf { it.area.y },
                "a tile sits north of row zero",
            )
        },
    )

/**
 * A material must reach a belt from one production only. The layout has one belt source per
 * material, so a second belt-fed producer would be built with a product belt no delivery ever uses
 * — the "factory with an unconnected output belt" a band already covers.
 */
fun assertOneBeltSourcePerMaterial(plan: BlueprintPlan) {
    // a band inserts its link machine to machine, so that producer never puts material on a belt
    val doubled =
        plan.rows
            .flatMap { row ->
                row.productions.flatMap { planned ->
                    planned.recipe.result.keys
                        .filter { material -> row.exports(planned, material) }
                        .map { material -> material to planned }
                }
            }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }

    assertEquals(emptyMap(), doubled, "material put on a belt by more than one production")
}
