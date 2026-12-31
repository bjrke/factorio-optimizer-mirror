package de.bjrke.factorio.optimizer.common.fixtures

import de.bjrke.factorio.optimizer.common.game.context.GameContext
import de.bjrke.factorio.optimizer.common.game.context.MaterialRegistry

/**
 * Base for suites that need a game registry: one fresh [GameContext] per suite instance with
 * [TEST_FLUID_NAMES] marked as fluids, so reference-equal materials never mix between suites.
 * `TEST_FLUID_NAMES` holds the real dump fluids (`TestFluidNamesTest` keeps the sets equal); a
 * suite that needs another fluid set builds its own [MaterialRegistry], and one that genuinely
 * needs every material solid passes `emptySet()` explicitly.
 */
open class BaseGameCtxTest : GameCtxTestMixin {

    override val gameCtx = GameContext(MaterialRegistry(TEST_FLUID_NAMES))
}
