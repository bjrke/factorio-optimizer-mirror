package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.layout.BeltEnd
import de.bjrke.factorio.optimizer.common.blueprint.layout.INFINITY_CHEST
import de.bjrke.factorio.optimizer.common.blueprint.layout.INFINITY_PIPE
import de.bjrke.factorio.optimizer.common.blueprint.layout.PIPE
import de.bjrke.factorio.optimizer.common.blueprint.layout.PIPE_TO_GROUND
import de.bjrke.factorio.optimizer.common.blueprint.layout.PowerPole
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinityPipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InfinitySettings
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.InserterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LoaderEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MarkerEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeToGroundEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PoleEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.Signal
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.SplitterEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.UndergroundBeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.preview.NeighbourLookup
import de.bjrke.factorio.optimizer.common.blueprint.preview.placement
import de.bjrke.factorio.optimizer.common.blueprint.preview.spriteNeighbours
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.BeltTier
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.InserterTier
import de.bjrke.factorio.optimizer.common.game.prototype.SpoilingChest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The committed bake must cover every entity the layout can emit. */
class SpriteCatalogCoverageTest : GameCtxTestMixin by BaseGameCtxTest() {

    private val centre = areaTile(1, 1)

    @Test
    fun everyLayoutEntityHasABakedPlacement() {
        val cases = machineCases() + beltCases() + pipeCases() + chestAndMarkerCases() + poleCases()
        val missing = cases.filter { (entity, neighbours) ->
            spriteCatalog.placement(entity, neighbours) == null
        }
        assertEquals(emptyList(), missing.map { it.first }, "entities without a baked placement")
    }

    private fun machineCases() =
        Factory.entries
            .filterNot { it == Factory.SPOILING || it == Factory.NO_FACTORY }
            .flatMap { factory ->
                Direction.entries.flatMap { direction ->
                    listOf(false, true).map { mirror ->
                        MachineEntity(factory, centre, "iron-gear-wheel", direction, mirror) to
                            NeighbourLookup.EMPTY
                    }
                }
            } + inserterCases()

    private fun inserterCases() =
        InserterTier.entries.flatMap { tier ->
            Direction.entries.flatMap { direction ->
                listOf(false, true).map { mirror ->
                    InserterEntity(
                        centre,
                        tier.identifier,
                        setOf(ironPlate),
                        direction,
                        long = tier == InserterTier.LONG_HANDED_INSERTER,
                        mirror = mirror,
                    ) to NeighbourLookup.EMPTY
                }
            }
        }

    private fun beltCases() =
        BeltTier.entries.flatMap { tier ->
            val straightAndBent =
                Direction.entries.flatMap { direction ->
                    listOf(null, direction.left(), direction.right(), direction.opposite()).map {
                        side ->
                        val belt = BeltEntity(centre, tier.identifier, ironPlate, direction)
                        if (side == null) {
                            belt to NeighbourLookup.EMPTY
                        } else {
                            val feeder =
                                BeltEntity(
                                    areaTile(centre.x + side.step.x, centre.y + side.step.y),
                                    tier.identifier,
                                    ironPlate,
                                    side.opposite(),
                                )
                            belt to listOf(belt, feeder).spriteNeighbours()
                        }
                    }
                }
            val ends =
                Direction.entries.flatMap { direction ->
                    Io.entries.flatMap { io ->
                        listOf(
                            UndergroundBeltEntity(
                                centre,
                                tier.undergroundBelt,
                                ironPlate,
                                direction,
                                io,
                            ) to NeighbourLookup.EMPTY,
                            LoaderEntity(
                                centre,
                                tier.loader,
                                ironPlate,
                                io,
                                direction,
                            ) to NeighbourLookup.EMPTY,
                        )
                    }
                }
            val splitters =
                Direction.entries.map { direction ->
                    SplitterEntity(centre, tier.splitter, ironPlate, direction) to
                        NeighbourLookup.EMPTY
                }
            straightAndBent + ends + splitters
        }

    private fun pipeCases() =
        (0..15).flatMap { mask ->
            listOf(
                pipeCase(PipeEntity(centre, PIPE, water), mask, water),
                pipeCase(InfinityPipeEntity(centre, INFINITY_PIPE, water), mask, water),
            )
        } +
            Direction.entries.flatMap { direction ->
                Io.entries.map { io ->
                    PipeToGroundEntity(centre, PIPE_TO_GROUND, water, direction, io) to
                        NeighbourLookup.EMPTY
                }
            }

    private fun pipeCase(
        base: LayoutEntity,
        mask: Int,
        fluid: Material,
    ): Pair<LayoutEntity, NeighbourLookup> {
        val neighbors =
            Direction.entries
                .filter { mask and (1 shl it.ordinal) != 0 }
                .map { side ->
                    PipeEntity(
                        areaTile(centre.x + side.step.x, centre.y + side.step.y),
                        PIPE,
                        fluid,
                    )
                }
        return base to (listOf(base) + neighbors).spriteNeighbours()
    }

    private fun chestAndMarkerCases() =
        BeltEnd.entries.map { end ->
            when (end) {
                BeltEnd.CONSTANT_COMBINATOR ->
                    MarkerEntity(centre, end.identifier, Signal(ironPlate)) to NeighbourLookup.EMPTY
                BeltEnd.INFINITY_CHEST ->
                    InfinityChestEntity(centre, INFINITY_CHEST, InfinitySettings()) to
                        NeighbourLookup.EMPTY
                else -> ChestEntity(centre, end.identifier) to NeighbourLookup.EMPTY
            }
        } +
            SpoilingChest.entries.map { chest ->
                ChestEntity(centre, chest.identifier) to NeighbourLookup.EMPTY
            }

    private fun poleCases() =
        PowerPole.entries
            .filterNot { it == PowerPole.NONE }
            .map { pole -> PoleEntity(centre, pole.identifier) to NeighbourLookup.EMPTY }

    private fun Direction.left() = Direction.entries[(ordinal + 3) % Direction.entries.size]

    private fun Direction.right() = Direction.entries[(ordinal + 1) % Direction.entries.size]
}
