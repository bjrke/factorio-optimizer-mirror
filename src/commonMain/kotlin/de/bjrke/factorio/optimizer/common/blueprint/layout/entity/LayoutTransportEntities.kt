package de.bjrke.factorio.optimizer.common.blueprint.layout.entity

import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.Io
import de.bjrke.factorio.optimizer.common.core.model.Material

data class BeltEntity(
    override val area: Area,
    override val name: String,
    override val material: Material,
    override val direction: Direction,
    /** The two lanes; [material] is one of them, the primary the entity is labelled with. */
    override val load: LaneLoad = LaneLoad.full(material),
) : BeltLikeEntity {

    init {
        require(load.has(material)) { "primary $material is not on the belt $load" }
    }

    constructor(
        area: Area,
        name: String,
        direction: Direction,
        load: LaneLoad,
    ) : this(area, name, load.material, direction, load)

    override fun withArea(area: Area) = copy(area = area)
}

/** Whether this conveyor carries only [material]; a mixed belt carries two materials. */
fun ConveyorEntity.isSingleMaterial(material: Material): Boolean =
    !load.isMixed && load.has(material)

/** Reach of a hand-built underground belt; placement supplies the selected prototype's reach. */
private const val DEFAULT_UNDERGROUND_BELT_RANGE = 5

data class UndergroundBeltEntity(
    override val area: Area,
    override val name: String,
    override val material: Material,
    override val direction: Direction,
    override val io: Io,
    /** The two lanes the run carries; a tunnel keeps both. */
    override val load: LaneLoad = LaneLoad.full(material),
    override val undergroundRange: Int = DEFAULT_UNDERGROUND_BELT_RANGE,
) : BeltLikeEntity, UndergroundEntity {

    init {
        require(load.has(material)) { "primary $material is not on the underground belt $load" }
    }

    override fun withArea(area: Area) = copy(area = area)
}

data class SplitterEntity(
    override val area: Area,
    override val name: String,
    override val material: Material,
    override val direction: Direction,
    /** The two lanes the splitter carries; both outputs keep them. */
    override val load: LaneLoad = LaneLoad.full(material),
) : ConveyorEntity {

    init {
        require(load.has(material)) { "primary $material is not on the splitter $load" }
    }

    override fun withArea(area: Area) = copy(area = area)
}

data class InserterEntity(
    override val area: Area,
    override val name: String,
    /** Every material this inserter moves; a real inserter moves at least one. */
    override val materials: Set<Material>,
    val direction: Direction,
    val long: Boolean,
    /** Whether this is the mirrored variant of the inserter facing [direction]. */
    val mirror: Boolean = false,
    val circuitCondition: CircuitCondition? = null,
    /**
     * The materials the game is told to filter for, if any. Output-belt inserters of a multi-solid
     * recipe take one product, and spoiling inserters keep unspoiled items out of the output;
     * direct machine-to-machine inserters need none because their destination accepts only its
     * recipe's ingredients.
     */
    val filters: Set<Material> = emptySet(),
    /** The already-spoiled result a spoiling input inserter also accepts from its source belt. */
    val spoilResult: Material? = null,
) : TransportEntity {

    init {
        require(materials.isNotEmpty()) { "an inserter must move at least one material" }
    }

    override val isPowered = true

    override fun withArea(area: Area) = copy(area = area)
}

data class LoaderEntity(
    override val area: Area,
    override val name: String,
    val material: Material,
    val io: Io,
    val direction: Direction,
) : TransportEntity {
    override val materials: Set<Material>
        get() = setOf(material)

    override fun hasMaterial(material: Material) = this.material == material

    override fun withArea(area: Area) = copy(area = area)
}
