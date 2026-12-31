package de.bjrke.factorio.optimizer.common.fixtures

import de.bjrke.factorio.optimizer.common.game.context.GameContext
import de.bjrke.factorio.optimizer.common.game.production.RecipeLoader
import de.bjrke.factorio.optimizer.common.game.prototype.Surface
import de.bjrke.factorio.optimizer.common.game.prototype.forSurface

/**
 * Context-parameterized test helpers: every material and fixture recipe comes from the suite's own
 * [gameCtx] (equality is reference equality, so never mix materials from two contexts).
 * `forActiveMods`/`forSurface` build a fresh dump-backed [ParsedRecipe] in that registry and cache
 * nothing, sharing only the immutable prototype dump; the context must already know every fluid a
 * kept recipe uses, because the parse throws on a disagreement rather than routing it as a solid.
 */
interface GameCtxTestMixin {

    val gameCtx: GameContext

    val materialRegistry
        get() = gameCtx.materialRegistry

    fun Material(name: String) = gameCtx.materialRegistry.Material(name)

    /** The dump parsed into this game's registry; only the immutable dump is shared. */
    fun forActiveMods(spaceAge: Boolean = true) = RecipeLoader.parse(spaceAge, gameCtx)

    /** The dump filtered to [surface] in this game's registry. */
    fun forSurface(surface: Surface, spaceAge: Boolean = true) =
        RecipeLoader.parse(spaceAge, gameCtx).forSurface(surface)
}
