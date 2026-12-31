package de.bjrke.factorio.optimizer.js.component

import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.BeltEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.ChestEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.LayoutEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.MachineEntity
import de.bjrke.factorio.optimizer.common.blueprint.layout.entity.PipeEntity
import de.bjrke.factorio.optimizer.common.blueprint.preview.DEFAULT_SPRITE_VARIANT
import de.bjrke.factorio.optimizer.common.blueprint.preview.SpriteCatalog
import de.bjrke.factorio.optimizer.common.blueprint.preview.SpriteEntry
import de.bjrke.factorio.optimizer.common.blueprint.preview.SpriteRef
import de.bjrke.factorio.optimizer.common.blueprint.printing.model.Blueprint
import de.bjrke.factorio.optimizer.common.core.model.Area
import de.bjrke.factorio.optimizer.common.core.model.Direction
import de.bjrke.factorio.optimizer.common.core.model.areaTile
import de.bjrke.factorio.optimizer.common.fixtures.BaseGameCtxTest
import de.bjrke.factorio.optimizer.common.fixtures.GameCtxTestMixin
import de.bjrke.factorio.optimizer.common.fixtures.ironPlate
import de.bjrke.factorio.optimizer.common.fixtures.water
import de.bjrke.factorio.optimizer.common.game.prototype.Factory
import de.bjrke.test.ComponentTest
import de.bjrke.test.RenderResult
import de.bjrke.test.assertAll
import de.bjrke.test.normalizedTransform
import de.bjrke.test.render
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import react.create
import web.cssom.constants.none
import web.cssom.functions.matrix
import web.cssom.getComputedStyle
import web.cssom.px
import web.dom.Element

/** The preview's baked-sprite path: placement, rotation fallback and the shadow pass. */
class BlueprintSpriteTest : ComponentTest(), GameCtxTestMixin by BaseGameCtxTest() {

    private fun renderView(vararg entities: LayoutEntity, catalog: SpriteCatalog) =
        render(
            blueprintView.create {
                blueprint = Blueprint("test", entities = entities.toList())
                issues = emptyList()
                this.catalog = catalog
            },
        )

    private fun RenderResult.image(name: String): Element? =
        container.querySelector("img[alt=\"$name\"]")

    private fun RenderResult.footprint(titleStart: String): Element? =
        container.querySelector("div[title^=\"$titleStart\"]")

    // The sprites directory holds only the committed art and the test bundle serves jsMain
    // resources, so a fake SpriteRef must point at a real icon in the test bundle to avoid a
    // karma 404; real sprites are covered by updateSprites fixtures and SpriteCatalogCoverageTest.
    // The fake catalog points at real icons, so the browser test serves them instead of logging
    // 404s.
    private val realChest = "../icons/wooden-chest.png"
    private val realPipe = "../icons/pipe.png"
    private val realMachine = "../icons/assembling-machine-3.png"
    private val realBelt = "../icons/fast-transport-belt.png"
    private val realShadow = "../icons/transport-belt.png"

    private fun spriteRef(
        file: String,
        x: Double = 0.0,
        y: Double = 0.0,
        w: Double = 1.0,
        h: Double = 1.0,
    ) = SpriteRef(file, x, y, w, h)

    private fun catalogOf(name: String, vararg variants: Pair<String, SpriteEntry>) =
        SpriteCatalog(mapOf(name to variants.toMap()))

    @Test
    fun anEntityWithoutABakedPictureDrawsNoIconFallback() {
        val result =
            renderView(
                ChestEntity(areaTile(0, 0), "wooden-chest"),
                catalog = SpriteCatalog(emptyMap()),
            )

        assertAll(
            { assertNull(result.image("wooden-chest")) },
            { assertNotNull(result.footprint("#1 wooden-chest")) },
        )
    }

    @Test
    fun aBakedSpriteReplacesTheEntityIcon() {
        val catalog = catalogOf("wooden-chest", "default" to SpriteEntry(spriteRef(realChest)))
        val result = renderView(ChestEntity(areaTile(0, 0), "wooden-chest"), catalog = catalog)
        val image = assertNotNull(result.image("wooden-chest"))
        val footprint = assertNotNull(result.footprint("#1 wooden-chest"))

        assertAll(
            { assertEquals("sprites/$realChest", image.getAttribute("src")) },
            { assertNull(image.getAttribute("title")) },
            { assertEquals("#1 wooden-chest\nat (0, 0) 1x1", footprint.getAttribute("title")) },
        )
    }

    @Test
    fun spriteImagesIgnorePointerEventsAndTheFootprintCarriesTheTitle() {
        val catalog =
            catalogOf(
                "wooden-chest",
                DEFAULT_SPRITE_VARIANT to
                    SpriteEntry(
                        spriteRef(realChest),
                        shadow = spriteRef(realShadow),
                    ),
            )
        val result =
            renderView(
                ChestEntity(areaTile(0, 0), "wooden-chest"),
                catalog = catalog,
            )
        val body = assertNotNull(result.image("wooden-chest"))
        val shadow = assertNotNull(result.container.querySelector("img[alt=\"\"]"))
        val footprint = assertNotNull(result.footprint("#1 wooden-chest"))

        assertAll(
            { assertEquals(none, getComputedStyle(body).pointerEvents) },
            { assertEquals(none, getComputedStyle(shadow).pointerEvents) },
            { assertEquals(0.px, getComputedStyle(footprint).left) },
            { assertEquals(0.px, getComputedStyle(footprint).top) },
            { assertEquals(24.px, getComputedStyle(footprint).width) },
            { assertEquals(24.px, getComputedStyle(footprint).height) },
            { assertEquals("#1 wooden-chest\nat (0, 0) 1x1", footprint.getAttribute("title")) },
        )
    }

    @Test
    fun aSpriteSitsAtItsCentreRelativeBox() {
        val box = spriteRef(realPipe, x = -0.5, y = -0.5, w = 2.0, h = 2.0)
        val catalog = catalogOf("pipe", "default" to SpriteEntry(box))
        val image =
            assertNotNull(
                renderView(PipeEntity(areaTile(0, 0), "pipe", water), catalog = catalog)
                    .image("pipe"),
            )

        assertAll(
            // the anchor sits on the entity centre, one half tile in from the corner
            {
                assertEquals(12.px, getComputedStyle(assertNotNull(image.parentElement)).left)
            },
            {
                assertEquals(12.px, getComputedStyle(assertNotNull(image.parentElement)).top)
            },
            // and the 2x2 tile picture hangs off it
            { assertEquals((-12).px, getComputedStyle(image).left) },
            { assertEquals(48.px, getComputedStyle(image).width) },
        )
    }

    @Test
    fun anUprightSpriteServesAnotherFacingByRotation() {
        val catalog =
            catalogOf(
                "assembling-machine-3",
                "n" to SpriteEntry(spriteRef(realMachine, w = 3.0, h = 3.0)),
            )
        val image =
            assertNotNull(
                renderView(
                        MachineEntity(
                            Factory.ASSEMBLING_MACHINE_3,
                            Area(0, 0, 3, 3),
                            "iron-gear-wheel",
                            Direction.EAST,
                        ),
                        catalog = catalog,
                    )
                    .image("assembling-machine-3"),
            )

        assertEquals(
            normalizedTransform(matrix(0.0, 1.0, -1.0, 0.0, 0.0, 0.0)),
            getComputedStyle(assertNotNull(image.parentElement)).transform,
        )
    }

    @Test
    fun aShadowKeepsItsUprightPoseWhenThePictureTurns() {
        val catalog =
            catalogOf(
                "assembling-machine-3",
                "n" to
                    SpriteEntry(
                        spriteRef(realMachine, w = 3.0, h = 3.0),
                        shadow = spriteRef(realShadow, y = 1.0),
                    ),
            )
        val result =
            renderView(
                MachineEntity(
                    Factory.ASSEMBLING_MACHINE_3,
                    Area(0, 0, 3, 3),
                    "iron-gear-wheel",
                    Direction.EAST,
                ),
                catalog = catalog,
            )

        val body = assertNotNull(result.image("assembling-machine-3"))
        val shadow = assertNotNull(result.container.querySelector("img[alt=\"\"]"))
        assertAll(
            {
                assertEquals(
                    normalizedTransform(matrix(0.0, 1.0, -1.0, 0.0, 0.0, 0.0)),
                    getComputedStyle(assertNotNull(body.parentElement)).transform,
                )
            },
            {
                assertEquals(none, getComputedStyle(assertNotNull(shadow.parentElement)).transform)
            },
        )
    }

    @Test
    fun aMachineWithoutDirectionArtIsNotTurned() {
        val catalog =
            catalogOf(
                "assembling-machine-3",
                DEFAULT_SPRITE_VARIANT to SpriteEntry(spriteRef(realMachine, w = 3.0, h = 3.0)),
                "default-m" to SpriteEntry(spriteRef(realMachine, w = 3.0, h = 3.0)),
            )
        val image =
            assertNotNull(
                renderView(
                        MachineEntity(
                            Factory.ASSEMBLING_MACHINE_3,
                            Area(0, 0, 3, 3),
                            "iron-gear-wheel",
                            Direction.SOUTH,
                        ),
                        catalog = catalog,
                    )
                    .image("assembling-machine-3"),
            )

        assertEquals(none, getComputedStyle(assertNotNull(image.parentElement)).transform)
    }

    @Test
    fun picturesFollowThePlanFromItsTopToItsBottom() {
        val catalog =
            SpriteCatalog(
                mapOf(
                    "wooden-chest" to
                        mapOf(DEFAULT_SPRITE_VARIANT to SpriteEntry(spriteRef(realChest))),
                    "pipe" to mapOf(DEFAULT_SPRITE_VARIANT to SpriteEntry(spriteRef(realPipe))),
                ),
            )
        val result =
            renderView(
                // listed south first: the render order follows the positions, not this list
                PipeEntity(areaTile(0, 2), "pipe", water),
                ChestEntity(areaTile(0, 0), "wooden-chest"),
                catalog = catalog,
            )

        val images = result.container.querySelectorAll("img")
        val alts =
            (0 until images.length)
                .mapNotNull { images.item(it)?.getAttribute("alt") }
                .filter { it.isNotEmpty() }
        assertEquals(listOf("wooden-chest", "pipe"), alts)
    }

    @Test
    fun theViewCoversArtThatSticksOutOfItsFootprint() {
        val overhanging = spriteRef(realChest, x = -1.5, y = -1.5, w = 3.0, h = 3.0)
        val catalog = catalogOf("wooden-chest", DEFAULT_SPRITE_VARIANT to SpriteEntry(overhanging))
        val result = renderView(ChestEntity(areaTile(0, 0), "wooden-chest"), catalog = catalog)
        val picture = assertNotNull(result.image("wooden-chest"))
        // the image hangs off its zero-size anchor, which sits in the preview's tile grid
        val view = assertNotNull(picture.parentElement?.parentElement)
        val viewRect = view.getBoundingClientRect()
        val pictureRect = picture.getBoundingClientRect()

        assertAll(
            // a picture reaching a tile past each side makes the view three tiles wide
            { assertEquals(72.px, getComputedStyle(view).width) },
            { assertEquals(72.px, getComputedStyle(view).height) },
            { assertEquals(viewRect.left, pictureRect.left, 0.5) },
            { assertEquals(viewRect.top, pictureRect.top, 0.5) },
            { assertEquals(viewRect.right, pictureRect.right, 0.5) },
            { assertEquals(viewRect.bottom, pictureRect.bottom, 0.5) },
        )
    }

    @Test
    fun shadowsAreDrawnBeforeEveryPicture() {
        val catalog =
            SpriteCatalog(
                mapOf(
                    "transport-belt" to
                        mapOf(
                            "n-s" to
                                SpriteEntry(
                                    spriteRef(realBelt),
                                    shadow = spriteRef(realShadow, y = 0.5),
                                ),
                        ),
                    "wooden-chest" to mapOf("default" to SpriteEntry(spriteRef(realChest))),
                ),
            )
        val result =
            renderView(
                BeltEntity(areaTile(0, 0), "transport-belt", ironPlate, Direction.NORTH),
                ChestEntity(areaTile(1, 0), "wooden-chest"),
                catalog = catalog,
            )

        val nodes = result.container.querySelectorAll("img")
        val sources = (0 until nodes.length).mapNotNull { nodes.item(it)?.getAttribute("src") }
        assertEquals(
            listOf("sprites/$realShadow", "sprites/$realBelt", "sprites/$realChest"),
            sources,
        )
    }
}
