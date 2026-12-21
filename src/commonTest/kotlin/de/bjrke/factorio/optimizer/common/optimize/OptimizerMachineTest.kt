package de.bjrke.factorio.optimizer.common.optimize

import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.concrete
import de.bjrke.factorio.optimizer.common.fixtures.concreteRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperCable
import de.bjrke.factorio.optimizer.common.fixtures.copperCableRecipe
import de.bjrke.factorio.optimizer.common.fixtures.copperPlate
import de.bjrke.factorio.optimizer.common.fixtures.factoryOf
import de.bjrke.factorio.optimizer.common.fixtures.fluoroketoneHot
import de.bjrke.factorio.optimizer.common.fixtures.gear
import de.bjrke.factorio.optimizer.common.fixtures.heavyOil
import de.bjrke.factorio.optimizer.common.fixtures.ironGearWheelRecipe
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.nutrients
import de.bjrke.factorio.optimizer.common.fixtures.nutrientsFromBiterEggRecipe
import de.bjrke.factorio.optimizer.common.fixtures.oilRefinery
import de.bjrke.factorio.optimizer.common.fixtures.oilRefineryRecipe
import de.bjrke.factorio.optimizer.common.fixtures.petroleum
import de.bjrke.factorio.optimizer.common.fixtures.plasticBar
import de.bjrke.factorio.optimizer.common.fixtures.plasticBarRecipe
import de.bjrke.factorio.optimizer.common.fixtures.production
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessor
import de.bjrke.factorio.optimizer.common.fixtures.quantumProcessorRecipe
import de.bjrke.factorio.optimizer.common.fixtures.solidFuel
import de.bjrke.factorio.optimizer.common.fixtures.solidFuelFromLightOilRecipe
import de.bjrke.factorio.optimizer.common.fixtures.sulfuricAcid
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.fixtures.waterPumpingRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Category
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.factorio.optimizer.common.game.prototype.ParsedRecipe
import de.bjrke.factorio.optimizer.common.game.prototype.Recipe
import de.bjrke.test.TOLERANCE
import de.bjrke.test.assertAll
import de.bjrke.test.assertTableOf
import kotlin.test.Test
import kotlin.test.assertEquals

class OptimizerMachineTest : BaseGameCtxTest() {

    @Test
    fun biochamberIsPreferredOverAssembler() {
        assertEquals(
            Factory.BIOCHAMBER,
            factoryOf(
                nutrients,
                listOf(nutrientsFromBiterEggRecipe),
                setOf(
                    Factory.BIOCHAMBER,
                    Factory.ASSEMBLING_MACHINE_3,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            ),
        )
    }

    @Test
    fun cryogenicPlantIsPreferredOverChemicalPlant() {
        assertEquals(
            Factory.CRYOGENIC_PLANT,
            factoryOf(
                plasticBar,
                listOf(plasticBarRecipe),
                setOf(
                    Factory.CRYOGENIC_PLANT,
                    Factory.CHEMICAL_PLANT,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            ),
        )
    }

    @Test
    fun electromagneticPlantIsNotUsedForCrafting() {
        // the electromagnetic plant only runs electromagnetics recipes, not plain crafting ones
        assertEquals(
            Factory.ASSEMBLING_MACHINE_3,
            factoryOf(
                gear,
                listOf(ironGearWheelRecipe),
                setOf(
                    Factory.ELECTROMAGNETIC_PLANT,
                    Factory.ASSEMBLING_MACHINE_3,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            ),
        )
    }

    @Test
    fun cryogenicPlantIsNotUsedForChemistry() {
        // the cryogenic plant only runs cryogenics recipes, not plain chemistry ones (e.g. solid
        // fuel from light oil)
        assertEquals(
            Factory.CHEMICAL_PLANT,
            factoryOf(
                solidFuel,
                listOf(solidFuelFromLightOilRecipe),
                setOf(
                    Factory.CRYOGENIC_PLANT,
                    Factory.CHEMICAL_PLANT,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            ),
        )
    }

    @Test
    fun assemblingMachine1IsNotUsedForFluidRecipes() {
        // AM1 lacks the crafting-with-fluid category, so a fluid recipe cannot run on it and its
        // product is imported instead. Fluid handling is AM1's only restriction; ingredient slots
        // are unlimited on every assembling machine since Factorio 0.17.
        val pumpWater = waterPumpingRecipe

        val result =
            Optimizer(
                ParsedRecipe(
                    emptyList(),
                    listOf(concreteRecipe, pumpWater),
                    gameCtx = gameCtx,
                ),
                setOf(
                    Factory.ASSEMBLING_MACHINE_1,
                    Factory.OFFSHORE_PUMP,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            )[concrete]

        assertAll(
            { assertEquals(Factory.NO_FACTORY, result.production(concrete).factory) },
            {
                assertEquals(
                    emptyList(),
                    result.factories.values.filter { it.factory == Factory.ASSEMBLING_MACHINE_1 },
                )
            },
        )
    }

    @Test
    fun assemblingMachine1HasNoIngredientLimit() {
        // Regression: the pre-0.17 caps (AM1 = 2, AM2 = 4 ingredients) were removed, so all
        // assemblers accept any number of ingredients; a five-ingredient crafting recipe runs on
        // AM1.
        assertEquals(
            Factory.ASSEMBLING_MACHINE_1,
            factoryOf(
                oilRefinery,
                listOf(oilRefineryRecipe),
                setOf(Factory.ASSEMBLING_MACHINE_1, Factory.NO_FACTORY, Factory.SCIENCE_LAB),
            ),
        )
    }

    /**
     * A machine is only a candidate when it has a pipe for every fluid the recipe takes and gives,
     * because the lanes and the target drain are the only fluid feed. A recipe with more fluids
     * than the machine's ports is imported instead, like an AM1 fluid recipe.
     */
    @Test
    fun aMachineWithTooFewFluidPortsIsNotUsed() =
        assertTableOf(
            // (fluid ingredients, fluid results) -> the chemical plant's 2 in / 2 out
            Triple(3, 1, Factory.NO_FACTORY),
            Triple(2, 1, Factory.CHEMICAL_PLANT),
            Triple(0, 3, Factory.NO_FACTORY),
            Triple(0, 2, Factory.CHEMICAL_PLANT),
        ) { (inputs, outputs, expected) ->
            val fluids = listOf(water, petroleum, heavyOil)
            val recipe =
                Recipe(
                    name = "port-fit-${inputs}-${outputs}",
                    ingredients =
                        if (inputs == 0) mapOf(ironPlate to 1.0)
                        else fluids.take(inputs).associateWith { 1.0 },
                    result = (listOf(sulfuricAcid) + fluids).take(outputs).associateWith { 1.0 },
                    time = 1.0,
                    categories = setOf(Category.CHEMISTRY),
                )

            assertEquals(
                expected,
                factoryOf(
                    sulfuricAcid,
                    listOf(recipe),
                    setOf(Factory.CHEMICAL_PLANT, Factory.NO_FACTORY, Factory.SCIENCE_LAB),
                ),
            )
        }

    @Test
    fun factoryChoiceIsCachedPerRecipe() {
        val catalog =
            MachineCatalog(
                ParsedRecipe(emptyList(), listOf(ironGearWheelRecipe), gameCtx = gameCtx),
                setOf(
                    Factory.ASSEMBLING_MACHINE_3,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            )

        val first = catalog.findFactory(ironGearWheelRecipe)
        val second = catalog.findFactory(ironGearWheelRecipe)
        assertAll(
            { assertEquals(Factory.ASSEMBLING_MACHINE_3, first) },
            { assertEquals(first, second) },
        )
    }

    @Test
    fun builtInProductivityBoostsOutputWithoutExtraInput() {
        val optimizer =
            Optimizer(
                ParsedRecipe(emptyList(), listOf(copperCableRecipe), gameCtx = gameCtx),
                setOf(
                    Factory.ELECTROMAGNETIC_PLANT,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            )

        val production = optimizer[copperCable].production(copperCable)
        assertAll(
            { assertEquals(Factory.ELECTROMAGNETIC_PLANT, production.factory) },
            // one machine makes 2 * 1.5 outputs per 0.5 s at speed 2 = 12/s, so 1/s needs 1/12
            { assertEquals(1.0 / 12.0, production.amount, TOLERANCE) },
            { assertEquals(1.0, production.production(copperCable), TOLERANCE) },
            // the bonus does not change the input consumption: 2 / 0.5 = 4 plates/s per machine
            { assertEquals(1.0 / 3.0, production.consumption(copperPlate), TOLERANCE) },
        )
    }

    @Test
    fun productivityExemptionsApplyToEachResultIndependently() {
        val quantum =
            production(
                quantumProcessorRecipe,
                Factory.ELECTROMAGNETIC_PLANT,
                material = quantumProcessor,
            )
        val partial =
            production(
                quantumProcessorRecipe.copy(
                    result = mapOf(quantumProcessor to 2.0),
                    time = 1.0,
                    ignoredByProductivity = mapOf(quantumProcessor to 1.0),
                ),
                Factory.ELECTROMAGNETIC_PLANT,
            )

        assertAll(
            { assertEquals(0.1, quantum.outputPerMachine(quantumProcessor), TOLERANCE) },
            { assertEquals(1.0 / 3.0, quantum.outputPerMachine(fluoroketoneHot), TOLERANCE) },
            { assertEquals(5.0, partial.outputPerMachine(quantumProcessor), TOLERANCE) },
        )
    }

    @Test
    fun productivityExemptionSizesTheLpFromTheExemptResult() {
        val result =
            Optimizer(
                ParsedRecipe(emptyList(), listOf(quantumProcessorRecipe), gameCtx = gameCtx),
                setOf(
                    Factory.ELECTROMAGNETIC_PLANT,
                    Factory.NO_FACTORY,
                    Factory.SCIENCE_LAB,
                ),
            )[fluoroketoneHot]
        val production = result.targetProduction

        assertAll(
            { assertEquals(Factory.ELECTROMAGNETIC_PLANT, production.factory) },
            { assertEquals(3.0, production.amount, TOLERANCE) },
            { assertEquals(1.0, production.production(fluoroketoneHot), TOLERANCE) },
            { assertEquals(0.3, production.production(quantumProcessor), TOLERANCE) },
        )
    }
}
